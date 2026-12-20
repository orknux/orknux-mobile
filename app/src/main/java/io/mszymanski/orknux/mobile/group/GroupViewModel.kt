package io.mszymanski.orknux.mobile.group

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.core.ApiException
import io.mszymanski.orknux.mobile.issue.Assignee
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** The channels and direct conversations of the workspace the chat list shows. */
data class GroupListState(
    val workspaceId: String? = null,
    val channels: List<GroupChat>? = null,
    val directs: List<GroupChat> = emptyList(),
    val people: List<GroupPerson>? = null,
    val agents: List<GroupAgentCandidate> = emptyList(),
    val error: String? = null,
    val refreshing: Boolean = false,
    /** Switched off on the server, in Admin Settings → Modules: the tab is not offered. */
    val off: Boolean = false,
)

class GroupListViewModel(private val api: GroupApi) : ViewModel() {
    private val _state = MutableStateFlow(GroupListState())
    val state: StateFlow<GroupListState> = _state.asStateFlow()

    fun show(workspaceId: String?) {
        if (workspaceId == null || workspaceId == _state.value.workspaceId) return
        _state.value = GroupListState(workspaceId = workspaceId, off = _state.value.off)
        refresh()
    }

    fun switchedOff(off: Boolean) = _state.update { it.copy(off = off) }

    fun refresh() {
        val w = _state.value.workspaceId ?: return
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                val channels = api.channels(w)
                val directs = api.directs(w)
                _state.update { if (it.workspaceId == w) it.copy(channels = channels, directs = directs, error = null) else it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The channels could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    /** Who may be put in a channel of this workspace, for a new one or a direct conversation. */
    fun loadCandidates() {
        val w = _state.value.workspaceId ?: return
        viewModelScope.launch {
            runCatching { api.candidates(w) }
                .onSuccess { found -> _state.update { it.copy(people = found.people, agents = found.agents.filter { a -> a.usable }) } }
                .onFailure { failure -> _state.update { it.copy(people = emptyList(), error = failure.message) } }
        }
    }

    fun create(title: String, people: List<String>, agents: Map<String, String>, onMade: (GroupChat) -> Unit) {
        val w = _state.value.workspaceId ?: return
        viewModelScope.launch {
            runCatching { api.create(w, title.trim(), people, agents) }
                .onSuccess { made -> refresh(); onMade(made) }
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "Could not create it.") } }
        }
    }

    fun message(username: String, onMade: (GroupChat) -> Unit) {
        val w = _state.value.workspaceId ?: return
        viewModelScope.launch {
            runCatching { api.startDirect(w, username) }
                .onSuccess { made -> refresh(); onMade(made) }
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "The conversation could not be started.") } }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}

data class GroupState(
    val group: GroupChat? = null,
    val messages: List<GroupMessage> = emptyList(),
    val notices: List<GroupNotice> = emptyList(),
    val notes: List<GroupLine.Noted> = emptyList(),
    val reads: List<GroupRead> = emptyList(),
    /** The agents answering now. */
    val working: List<AgentRef> = emptyList(),
    /** An agent deciding whether a person's message is for it. */
    val reading: AgentRef? = null,
    val queued: List<AgentRef> = emptyList(),
    val loading: Boolean = true,
    val sending: Boolean = false,
    val error: String? = null,
    /** Deleted, left, or the reader taken out: the screen closes. */
    val gone: Boolean = false,
    /** The reader's username, for their own lines, reactions and receipts. */
    val me: String = "",
    /** Reactions and read receipts: a server from 1.7.0. */
    val since170: Boolean = false,
    /** Who could be added: the workspace's people and agents that can answer. */
    val candidates: GroupCandidates? = null,
) {
    val lines: List<GroupLine> get() = Groups.timeline(messages, notices, notes)
    val seen: Map<Int, List<GroupRead>> get() = if (since170) Groups.seenAt(reads, messages, me) else emptyMap()
    val agents: List<GroupMember> get() = group?.members?.filter { it.agent }.orEmpty()
}

class GroupViewModel(
    private val api: GroupApi,
    val id: String,
    private val whoAmI: suspend () -> String,
) : ViewModel() {
    private val _state = MutableStateFlow(GroupState())
    val state: StateFlow<GroupState> = _state.asStateFlow()

    private var followJob: Job? = null
    private var noteIds = 0L
    private var visible = false

    init {
        viewModelScope.launch {
            runCatching { whoAmI() }.onSuccess { me -> _state.update { it.copy(me = me) } }
            runCatching { api.since170() }.onSuccess { yes -> _state.update { it.copy(since170 = yes) } }
        }
    }

    /** In view: read it again, and follow it live until [pause]. */
    fun resume() {
        visible = true
        if (followJob?.isActive == true) return
        followJob = viewModelScope.launch {
            var wait = 1_000L
            while (!_state.value.gone) {
                reload()
                try {
                    api.follow(id, ::apply)
                    wait = 1_000L
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (refused: ApiException) {
                    // Signed out, taken out of it, or it is gone: asking again would be refused again.
                    if (refused.status in 400..499) {
                        _state.update { it.copy(error = refused.message) }
                        return@launch
                    }
                } catch (_: IOException) {
                    // A dropped connection: followed again, a little later each time.
                }
                delay(wait)
                wait = (wait * 2).coerceAtMost(30_000L)
            }
        }
    }

    fun pause() {
        visible = false
        followJob?.cancel()
        followJob = null
    }

    private suspend fun reload() {
        try {
            val group = api.group(id)
            if (group == null) {
                _state.update { it.copy(gone = true, loading = false) }
                return
            }
            val messages = api.messages(id)
            val notices = runCatching { api.notices(id) }.getOrDefault(_state.value.notices)
            val reads = runCatching { api.reads(id) }.getOrDefault(_state.value.reads)
            _state.update { it.copy(group = group, messages = messages, notices = notices, reads = reads, loading = false, error = null) }
            if (visible) runCatching { api.markRead(id) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            _state.update { it.copy(loading = false, error = if (it.messages.isEmpty()) failure.message ?: "The channel could not be read." else it.error) }
        }
    }

    private suspend fun apply(event: GroupEvent) {
        when (event) {
            is GroupEvent.State -> _state.update { it.copy(working = event.working, reading = event.reading, queued = event.queued) }
            is GroupEvent.Message -> {
                _state.update { s ->
                    val held = s.messages.filterNot { it.index == event.message.index }
                    s.copy(
                        messages = (held + event.message).sortedBy { it.index },
                        // Whoever wrote is no longer reading it; what they were doing ends with the message.
                        reading = s.reading?.takeUnless { it.agentId == event.message.agentId },
                    )
                }
                if (visible && event.message.username != _state.value.me) runCatching { api.markRead(id) }
            }
            is GroupEvent.Notice -> _state.update { s -> s.copy(notices = s.notices.filterNot { it.id == event.notice.id } + event.notice) }
            is GroupEvent.Reading -> _state.update { it.copy(reading = event.agent) }
            is GroupEvent.Queued -> _state.update { it.copy(queued = event.agents) }
            is GroupEvent.Read -> _state.update { it.copy(reads = Groups.withRead(it.reads, event.read)) }
            is GroupEvent.Reaction -> _state.update { it.copy(messages = Groups.reacted(it.messages, event.index, event.reaction, event.on)) }
            is GroupEvent.Working -> _state.update { s ->
                s.copy(
                    working = s.working.filterNot { it.agentId == event.agent.agentId } + event.agent,
                    reading = s.reading?.takeUnless { it.agentId == event.agent.agentId },
                    queued = s.queued.filterNot { it.agentId == event.agent.agentId },
                )
            }
            is GroupEvent.Idle -> _state.update { s -> s.copy(working = s.working.filterNot { it.agentId == event.agentId }) }
            is GroupEvent.Note -> _state.update { s ->
                val after = s.messages.maxOfOrNull { it.index } ?: -1
                s.copy(
                    notes = s.notes + GroupLine.Noted(++noteIds, after, Groups.note(event)),
                    reading = s.reading?.takeUnless { it.agentId == event.agentId },
                    working = if (event.kind == "held") s.working else s.working.filterNot { it.agentId == event.agentId },
                )
            }
            GroupEvent.Members -> api.group(id)?.let { group -> _state.update { it.copy(group = group) } }
                ?: _state.update { it.copy(gone = true) }
            GroupEvent.Gone -> _state.update { it.copy(gone = true) }
        }
    }

    fun send(text: String, onSent: () -> Unit) {
        val body = text.trim()
        if (body.isEmpty() || _state.value.sending) return
        viewModelScope.launch {
            _state.update { it.copy(sending = true) }
            try {
                val said = api.send(id, body)
                _state.update { s -> s.copy(messages = (s.messages.filterNot { it.index == said.index } + said).sortedBy { it.index }) }
                onSent()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                fail(failure.message ?: "That could not be sent.")
            } finally {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    /** The reader's [emoji] on the message of [index]: put on, or taken back where it was theirs. */
    fun react(index: Int, emoji: String) {
        val s = _state.value
        val message = s.messages.firstOrNull { it.index == index } ?: return
        val on = message.reactions.none { it.emoji == emoji && it.kind == "PERSON" && it.username == s.me }
        val mine = GroupReaction(emoji, "PERSON", s.me, null, s.me)
        _state.update { it.copy(messages = Groups.reacted(it.messages, index, mine, on)) }
        viewModelScope.launch {
            runCatching { api.react(id, index, emoji, on) }
                .onSuccess { now -> _state.update { st -> st.copy(messages = st.messages.map { if (it.index == index) it.copy(reactions = now) else it }) } }
                .onFailure { failure ->
                    _state.update { it.copy(messages = Groups.reacted(it.messages, index, mine, !on)) }
                    fail(failure.message ?: "The reaction could not be saved.")
                }
        }
    }

    fun stop(agentId: String) {
        viewModelScope.launch { runCatching { api.stopAgent(id, agentId) }.onFailure { fail(it.message ?: "It could not be stopped.") } }
    }

    /** Members the composer's @ offers: everybody in it but the reader, by what names them. */
    fun mentionable(search: String): List<Assignee> {
        val s = _state.value
        val wanted = search.lowercase()
        return s.group?.members.orEmpty()
            .filterNot { !it.agent && it.username == s.me }
            .filter { wanted.isEmpty() || it.mention.lowercase().contains(wanted) || it.name.lowercase().contains(wanted) }
            .map { Assignee(if (it.agent) "AGENT" else "USER", it.id, it.mention, if (it.name != it.mention) it.name else "", it.providerType) }
    }

    fun loadCandidates() {
        val w = _state.value.group?.workspaceId ?: return
        viewModelScope.launch { runCatching { api.candidates(w) }.onSuccess { found -> _state.update { it.copy(candidates = found) } } }
    }

    private fun change(what: String, call: suspend () -> GroupChat) {
        viewModelScope.launch {
            runCatching { call() }
                .onSuccess { group -> _state.update { it.copy(group = group) } }
                .onFailure { fail(it.message ?: "$what could not be done.") }
        }
    }

    fun rename(title: String) = change("The rename") { api.rename(id, title.trim()) }
    fun addPerson(username: String) = change("Adding them") { api.addPerson(id, username) }
    fun addAgent(agentId: String, replies: String = "MENTIONED") = change("Adding it") { api.addAgent(id, agentId, replies) }
    fun setReplies(member: GroupMember, replies: String) {
        val agent = member.agentId ?: return
        change("The change") { api.addAgent(id, agent, replies) }
    }
    fun remove(member: GroupMember) = change("Taking them out") { api.remove(id, member.id) }

    /** Leaves a channel, or hides a direct conversation. */
    fun leave() = ending("Leaving") { api.leave(id) }
    fun delete() = ending("Deleting") { api.delete(id) }

    private fun ending(what: String, call: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { call() }
                .onSuccess { pause(); _state.update { it.copy(gone = true) } }
                .onFailure { fail(it.message ?: "$what did not work.") }
        }
    }

    private fun fail(message: String) = _state.update { it.copy(error = message) }
    fun dismissError() = _state.update { it.copy(error = null) }
}
