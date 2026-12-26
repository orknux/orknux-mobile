package io.mszymanski.orknux.mobile.chat

import io.mszymanski.orknux.mobile.design.Unread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.core.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface LiveStep {
    data class Call(val at: Int, val tool: String, val arguments: String, val result: String? = null, val failed: Boolean = false) : LiveStep
    data class Said(val text: String) : LiveStep
    data class Thought(val text: String, val millis: Long) : LiveStep
    /** Written during the turn: it waits in the agent's inbox until its next step takes it in. */
    data class Person(val text: String, val read: Boolean = false) : LiveStep
    data class Picture(val markdown: String) : LiveStep

    val isQueued: Boolean get() = this is Person && !read
}

/** The turn being written, drawn apart from the history until the history holds it. */
data class LiveTurn(
    val thinking: String = "",
    val steps: List<LiveStep> = emptyList(),
    val answer: String = "",
    val status: String? = null,
    /** What the agent's side attached during this turn; the history puts them under the answer when it ends. */
    val files: List<Attachment> = emptyList(),
)

data class PendingFile(val attachment: Attachment)

data class ConversationState(
    val chat: ChatSession? = null,
    val lines: List<ChatMessage> = emptyList(),
    val loading: Boolean = false,
    val live: LiveTurn? = null,
    val error: String? = null,
    /** Given back to the composer when a message was refused. */
    val returnedDraft: String? = null,
    val lastTurn: String? = null,
    val agents: List<Agent> = emptyList(),
    /** A new chat's choices, held until its first message makes it. */
    val pickedAgent: Agent? = null,
    /** A new chat put on a model alone, held as [pickedAgent] is. */
    val pickedModel: ModelName? = null,
    /** A server from 1.7.0: models in the picker beside agents, and a finished goal that can be put away. */
    val since170: Boolean = false,
    /** Why the last question has no answer, where a turn failed on it; null where it did not, or the server cannot say. */
    val failure: ChatFailure? = null,
    val pickedMode: ChatMode = ChatMode.AUTO,
    val effort: ChatEffort? = null,
    val requests: List<InteractionRequest> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val pending: List<Attachment> = emptyList(),
    /** Files picked here, by attachment id: what to draw until the server has tied them to the chat. */
    val previews: Map<String, String> = emptyMap(),
    val uploading: Boolean = false,
    val workspace: Workspace? = null,
    val deleted: Boolean = false,
    /** What can be typed after a slash; empty where the server offers none, and the slash is then a slash. */
    val commands: List<ChatCommand> = emptyList(),
    /** The word that starts a skill command, and what it can name. */
    val commandMarker: String? = null,
    val skillOffers: List<SkillOffer> = emptyList(),
    val progressCommands: List<ProgressCommand> = emptyList(),
    /** The chat's newest goal, for the line under the conversation; null where it has none. */
    val goal: ChatGoal? = null,
    /** The workspace's chat models, for `/goal … reviewer <model>`. */
    val goalModels: List<ModelName> = emptyList(),
    /** The first answer unread when the chat was opened, by its place in [lines], and how many were: kept for the visit. */
    val unreadFrom: Int? = null,
    val unreadCount: Int = 0,
) {
    /** The server's commands and `/goal`, which is the chat's own: it acts on this chat, not the workspace. */
    val allCommands: List<ChatCommand> get() = commands + GoalCommand

    /** The agent answering this chat, as the agent list holds it. */
    val currentAgent: Agent? get() = (chat?.agentId ?: pickedAgent?.id)?.let { id -> agents.firstOrNull { it.id == id } }

    /** What a skill command here may name: the progress words where there is an agent, then its skills. */
    val skillsOffered: List<SkillOffer>
        get() {
            val agent = currentAgent
            val progress = if (chat?.agentId != null || pickedAgent != null) Commands.progressOffers(progressCommands) else emptyList()
            return progress + Commands.reachable(skillOffers, agent)
        }

    val mode: ChatMode get() = chat?.mode ?: pickedMode
    val answeredBy: String? get() = chat?.answeredBy ?: pickedAgent?.name ?: pickedModel?.name

    /** The kind of provider behind whoever answers, for its mark; null on a server before 1.7.0. */
    val answererProvider: String?
        get() = chat?.providerType ?: currentAgent?.providerType ?: pickedModel?.providerType

    /** The chat models the picker offers, where it offers any. */
    val chatModels: List<ModelName> get() = if (since170) goalModels else emptyList()

    /** On a model alone, chosen or about to be. */
    val onModel: Boolean get() = chat?.onModel ?: (pickedModel != null)
    val openRequests: List<InteractionRequest> get() = requests.filter { it.isOpen }
}

/** Whoever wants to hear a turn as it happens; the voice panel. */
interface TurnListener {
    fun onTurnBegan()
    fun onTurnEvent(event: TurnEvent)
    fun onTurnOver()
}

/**
 * One chat. The server keeps the record; this draws it and follows what is
 * being written. A turn goes on being answered when the screen is left, so
 * opening a chat always asks whether one is running.
 */
class ConversationViewModel(
    private val api: ChatApi,
    private val workspaceId: String,
    chatId: String?,
    private val cache: ChatCache? = null,
) : ViewModel() {
    private var id: String? = chatId
    private val _state = MutableStateFlow(
        // On the first frame rather than a moment after, or the list has nothing to restore its place in.
        chatId?.let { cache?.read(it) }?.takeIf { it.lines.isNotEmpty() }
            ?.let { ConversationState(chat = it.chat, lines = it.lines) }
            ?: ConversationState(loading = chatId != null),
    )
    val state: StateFlow<ConversationState> = _state.asStateFlow()

    var listener: TurnListener? = null

    private var turnJob: Job? = null
    private var followJob: Job? = null
    private var pollJob: Job? = null
    private var startJob: Job? = null
    private var goalJob: Job? = null
    /** Made by opening this screen, so it is ours to take away if nothing is ever said in it. */
    private var madeHere = false

    /** Where the unread answers began is read once, from the count the server had before this visit read them. */
    private var unreadDecided = false
    /** The commands run here and what they answered, which no reload brings back. */
    private val commandLines = mutableListOf<ChatMessage>()
    private val reader = TurnReader(follow = { onFrame -> api.follow(id!!, onFrame = onFrame) })

    init {
        // Made on opening, as the web's + New does: only a chat can say which efforts its model takes.
        if (chatId == null) startJob = viewModelScope.launch { makeChat() }
        viewModelScope.launch {
            runCatching { api.workspace(workspaceId) }.onSuccess { w -> _state.update { it.copy(workspace = w) } }
        }
        viewModelScope.launch {
            runCatching { api.agents(workspaceId) }.onSuccess { list ->
                _state.update { it.copy(agents = list.filter(Agent::usable)) }
            }
        }
        // Read once: a catalogue fetched per keystroke would open empty and fill in under the person typing.
        viewModelScope.launch {
            runCatching { api.commands(workspaceId) }.onSuccess { found -> _state.update { it.copy(commands = found) } }
        }
        viewModelScope.launch {
            runCatching { api.chatModels(workspaceId) }.onSuccess { found -> _state.update { it.copy(goalModels = found) } }
            runCatching { api.modelsChattable() }.onSuccess { offered -> _state.update { it.copy(since170 = offered) } }
        }
        viewModelScope.launch {
            val marker = runCatching { api.commandMarker(workspaceId) }.getOrNull() ?: return@launch
            _state.update { it.copy(commandMarker = marker) }
            runCatching { api.progressCommands() }.onSuccess { found -> _state.update { it.copy(progressCommands = found) } }
            runCatching { api.skillOffers(workspaceId) }.onSuccess { found -> _state.update { it.copy(skillOffers = found) } }
        }
    }

    private suspend fun makeChat() {
        try {
            val agent = _state.value.pickedAgent?.id
            val made = api.start(workspaceId, agent, modelId = _state.value.pickedModel?.id)
            id = made.id
            madeHere = true
            val moded = runCatching { api.setMode(made.id, ChatMode.AUTO) }.getOrDefault(made)
            _state.update { it.copy(chat = moded) }
            refreshEffort()
            startFollowing()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            // Said now, and tried again by the first message.
            fail(failure.message ?: "The chat could not be started.")
        }
    }

    override fun onCleared() {
        val empty = id.takeIf { madeHere && _state.value.lines.isEmpty() && _state.value.live == null } ?: return
        // Outlives this model on purpose: its own scope has just ended.
        CoroutineScope(Dispatchers.IO).launch { runCatching { api.delete(empty) } }
    }

    /** The screen came into view. */
    fun resume() {
        if (id != null && turnJob?.isActive != true) {
            viewModelScope.launch { reload(markRead = true) }
            startFollowing()
        }
        // A goal's turns and reviews happen on the server whether or not anybody types; its line is how they are watched.
        if (goalJob?.isActive != true) {
            goalJob = viewModelScope.launch {
                while (isActive) {
                    readGoal()
                    delay(GOAL_POLL_MS)
                }
            }
        }
        if (pollJob?.isActive != true) {
            pollJob = viewModelScope.launch {
                while (isActive) {
                    if (_state.value.live != null) refreshRequests()
                    delay(REQUEST_POLL_MS)
                }
            }
        }
    }

    /** The screen left view: an answer being written goes on, and is read back on return. */
    fun pause() {
        followJob?.cancel()
        pollJob?.cancel()
        goalJob?.cancel()
    }

    private suspend fun reload(markRead: Boolean) {
        val chat = id ?: return
        try {
            val session = api.session(chat)
            val lines = withCommands(api.messages(chat))
            val decided = !unreadDecided && session != null
            if (decided) unreadDecided = true
            val unread = session?.unreadCount ?: 0
            val firstUnread = if (decided) Unread.firstOf(lines, unread) { it.isAnswer && !it.local } else null
            _state.update {
                it.copy(
                    unreadFrom = if (decided) firstUnread else it.unreadFrom,
                    unreadCount = if (decided && firstUnread != null) unread.coerceAtMost(lines.count { line -> line.isAnswer && !line.local }) else it.unreadCount,
                    chat = session ?: it.chat,
                    // A turn being drawn already holds what it says; the follow's `kept` trims this.
                    lines = if (it.live == null) lines else it.lines,
                    loading = false,
                )
            }
            if (session == null) {
                cache?.remove(chat)
                fail("That chat is no longer here.")
            } else if (_state.value.live == null) {
                cache?.write(chat, CachedChat(session, lines))
            }
            refreshEffort()
            refreshRequests()
            refreshFailure()
            if (markRead) runCatching { api.markRead(chat) }
            refreshSuggestions()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            _state.update { it.copy(loading = false) }
            // With a copy on screen, being offline for a moment is nothing to interrupt anybody about.
            if (_state.value.lines.isEmpty()) fail(failure.message ?: "The chat could not be read.")
        }
    }

    /** A chat whose effort cannot be read draws no control, as a model taking none does. */
    private suspend fun refreshEffort() {
        val chat = id ?: return
        val found = runCatching { api.effort(chat) }.getOrNull()
        _state.update { it.copy(effort = found) }
    }

    fun setEffort(effort: String?) {
        val chat = id ?: return
        viewModelScope.launch {
            try {
                val fresh = api.setEffort(chat, effort)
                _state.update { it.copy(effort = fresh) }
            } catch (refused: IOException) {
                fail(refused.message ?: "That could not be changed.")
            }
        }
    }

    private suspend fun refreshRequests() {
        val session = _state.value.chat?.llmSessionId ?: return
        runCatching { api.requests(session) }.onSuccess { found -> _state.update { it.copy(requests = found) } }
    }

    private suspend fun refreshSuggestions() {
        val chat = id ?: return
        val now = _state.value
        if (now.live != null || now.lines.lastOrNull()?.isAnswer != true || now.openRequests.isNotEmpty()) {
            _state.update { it.copy(suggestions = emptyList()) }
            return
        }
        runCatching { api.suggestions(chat) }.onSuccess { found ->
            _state.update { if (it.live == null) it.copy(suggestions = found) else it }
        }
    }

    /** Why the last question went unanswered, asked as the web asks it: only where the person's line is the last one. */
    private suspend fun refreshFailure() {
        val chat = id ?: return
        val last = _state.value.lines.lastOrNull()
        if (_state.value.live != null || last?.role != "user") {
            _state.update { it.copy(failure = null) }
            return
        }
        runCatching { api.failure(chat) }.onSuccess { found -> _state.update { it.copy(failure = found) } }
    }

    private fun fail(message: String) = _state.update { it.copy(error = message) }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun draftReturned() = _state.update { it.copy(returnedDraft = null) }

    /** Sends; while a turn is running, what is said goes into it for the agent's next round. */
    fun send(text: String, voice: Boolean = false) {
        val body = text.trim()
        val pending = _state.value.pending
        if (body.isEmpty() && pending.isEmpty()) return
        // Carried out rather than said to the model, which has no way to run a workflow and would answer as though it had.
        val head = body.removePrefix("/").substringBefore(' ')
        if (body.startsWith("/") && head.equals(GOAL, ignoreCase = true) && id != null) {
            viewModelScope.launch { runGoal(body, body.substring(1 + head.length).trim()) }
            return
        }
        Commands.parse(body, _state.value.commands)?.let { command ->
            viewModelScope.launch { runCommand(body, command) }
            return
        }
        Goals.unknownSlash(body, _state.value.allCommands, _state.value.commandMarker, _state.value.skillsOffered)?.let { name ->
            note(body, "There is no /$name. Try: ${_state.value.allCommands.joinToString(", ") { "/${it.name}" }}")
            return
        }
        if (_state.value.live != null) {
            viewModelScope.launch { sayDuringTurn(body, voice) }
            return
        }
        turnJob = viewModelScope.launch { runTurn(body, pending, voice) }
    }

    /**
     * Both halves go into the conversation, what was asked for and what came of it, as the web client does:
     * a command that acted and left no trace would be a run nobody can point at afterwards.
     */
    private suspend fun runCommand(said: String, command: TypedCommand) {
        val asked = ChatMessage(role = "user", content = said, local = true, at = java.time.Instant.now().toString())
        commandLines += asked
        _state.update { it.copy(lines = it.lines + asked, suggestions = emptyList()) }
        val answer = try {
            Commands.answerText(api.runCommand(workspaceId, command))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            failure.message ?: "The command could not be run."
        }
        val answered = ChatMessage(role = "assistant", content = answer, actor = "Orknux", local = true, at = java.time.Instant.now().toString())
        commandLines += answered
        _state.update { it.copy(lines = it.lines + answered) }
    }

    /** A command and what came of it, written into the conversation without anything being sent. */
    private fun note(said: String, answer: String) {
        val now = java.time.Instant.now().toString()
        val lines = listOf(ChatMessage(role = "user", content = said, local = true, at = now), ChatMessage(role = "assistant", content = answer, actor = "Orknux", local = true, at = now))
        commandLines += lines
        _state.update { it.copy(lines = it.lines + lines, suggestions = emptyList()) }
    }

    private suspend fun readGoal() {
        val chat = id ?: return
        runCatching { api.goal(chat) }.onSuccess { goal -> _state.update { it.copy(goal = goal) } }
    }

    /**
     * `/goal` shows the chat's goal, `/goal stop` stops it, and `/goal <what> until <condition> [max <n>]
     * [reviewer <model>]` sets one. The server judges everything else; what it refuses is said in its words.
     */
    private suspend fun runGoal(said: String, argument: String) {
        val chat = id ?: return
        try {
            when {
                argument.isEmpty() -> {
                    val held = api.goal(chat)
                    _state.update { it.copy(goal = held) }
                    note(said, held?.let(Goals::line) ?: "This chat has no goal. Set one with /goal ‹what› until ‹condition›.")
                }
                argument.equals("stop", ignoreCase = true) -> {
                    val held = api.stopGoal(chat)
                    _state.update { it.copy(goal = held) }
                    note(said, held?.let(Goals::line) ?: "This chat has no goal to stop.")
                }
                else -> when (val parsed = Goals.parse(argument)) {
                    is GoalRequest -> {
                        val reviewer = parsed.reviewer?.let { wanted -> _state.value.goalModels.firstOrNull { it.name.equals(wanted, ignoreCase = true) } }
                        if (parsed.reviewer != null && reviewer == null) {
                            note(said, "There is no model called ${parsed.reviewer} in this workspace.")
                            return
                        }
                        val held = api.startGoal(chat, parsed, reviewer?.id)
                        val asked = ChatMessage(role = "user", content = said, local = true, at = java.time.Instant.now().toString())
                        commandLines += asked
                        _state.update { it.copy(goal = held, lines = it.lines + asked, suggestions = emptyList()) }
                        // Its first turn starts on the server; follow it as any other.
                        startFollowing()
                    }
                    else -> note(said, parsed.toString())
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IOException) {
            note(said, failure.message ?: "The command could not be run.")
        }
    }

    /** Commands and their answers are this screen's, not the server's record: put back among what it holds, by time. */
    private fun withCommands(lines: List<ChatMessage>): List<ChatMessage> = Commands.merged(lines, commandLines)

    private suspend fun sayDuringTurn(text: String, voice: Boolean) {
        val chat = id ?: return
        try {
            if (api.postDuringTurn(chat, text)) {
                updateLive { it.copy(steps = it.steps + LiveStep.Person(text)) }
            } else {
                _state.first { it.live == null }
                send(text, voice)
            }
        } catch (failure: IOException) {
            fail(failure.message ?: "That could not be sent.")
            _state.update { it.copy(returnedDraft = text) }
        }
    }

    private suspend fun runTurn(text: String, attachments: List<Attachment>, voice: Boolean) {
        startJob?.join()
        followJob?.cancelAndJoin()
        val before = _state.value
        val mine = ChatMessage(role = "user", content = text, attachments = attachments)
        _state.update {
            it.copy(
                lines = it.lines + mine,
                live = LiveTurn(),
                pending = emptyList(),
                suggestions = emptyList(),
                error = null,
                failure = null,
                lastTurn = null,
            )
        }
        listener?.onTurnBegan()
        try {
            val chat = id ?: api.start(workspaceId, before.pickedAgent?.id, modelId = before.pickedModel?.id).let { made ->
                id = made.id
                val moded = if (before.pickedMode != ChatMode.DEFAULT) api.setMode(made.id, before.pickedMode) else made
                _state.update { it.copy(chat = moded) }
                madeHere = true
                refreshEffort()
                made.id
            }
            reader.read(
                first = { onFrame -> api.stream(chat, text, attachments.map(Attachment::id), voice, onFrame) },
                onEvent = ::apply,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (refused: IOException) {
            // Nothing was written: it is theirs again, rather than lost to a failed send.
            _state.update {
                it.copy(
                    lines = it.lines - mine,
                    pending = attachments,
                    returnedDraft = if (voice) null else text,
                    error = refused.message ?: "That could not be sent.",
                )
            }
            listener?.onTurnEvent(TurnEvent.Failed(refused.message ?: "That could not be sent."))
        }
        turnEnded()
    }

    fun regenerate() {
        val chat = id ?: return
        if (_state.value.live != null) return
        turnJob = viewModelScope.launch {
            followJob?.cancelAndJoin()
            _state.update {
                it.copy(
                    lines = it.lines.dropLastWhile { line -> !line.isUser },
                    live = LiveTurn(),
                    suggestions = emptyList(),
                    error = null,
                    failure = null,
                    lastTurn = null,
                )
            }
            listener?.onTurnBegan()
            try {
                reader.read(first = { onFrame -> api.regenerate(chat, onFrame) }, onEvent = ::apply)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refused: IOException) {
                fail(refused.message ?: "It could not be asked again.")
            }
            turnEnded()
        }
    }

    /** The history is the record: whatever was drawn live gives way to what it holds. */
    private suspend fun turnEnded() {
        val chat = id
        if (chat != null) {
            runCatching { api.messages(chat) }.onSuccess { lines -> _state.update { it.copy(lines = withCommands(lines)) } }
            runCatching { api.session(chat) }.onSuccess { s -> if (s != null) _state.update { it.copy(chat = s) } }
        }
        _state.update { it.copy(live = null) }
        listener?.onTurnOver()
        refreshRequests()
        refreshFailure()
        refreshEffort()
        if (chat != null) runCatching { api.markRead(chat) }
        refreshSuggestions()
        startFollowing()
    }

    /**
     * Keeps an open chat up to date with what happens to it elsewhere: an answer
     * written while nobody watched, a message sent from the web, a watcher firing.
     *
     * Asked again every few seconds rather than held open with `?wait=true`, which
     * the server only ends for a turn it started itself: a turn somebody sent from
     * another client would never have been heard of. Only while the screen is in
     * view; [pause] ends it.
     */
    private fun startFollowing() {
        if (followJob?.isActive == true || id == null) return
        followJob = viewModelScope.launch {
            var failures = 0
            while (isActive) {
                val chat = id ?: return@launch
                var began = false
                try {
                    reader.read(
                        first = { onFrame -> api.follow(chat, onFrame = onFrame) },
                        onEvent = { event ->
                            when {
                                // A turn left on screen when the app was backgrounded ended unseen.
                                event is TurnEvent.Idle && _state.value.live != null -> {
                                    _state.update { it.copy(live = null) }
                                    reload(markRead = true)
                                }
                                event is TurnEvent.Following -> {
                                    began = true
                                    enterFollowedTurn(chat, event.kept)
                                }
                                !event.isControl && began -> apply(event)
                            }
                        },
                        reading = { began },
                    )
                    failures = 0
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IOException) {
                    failures++
                    delay((FOLLOW_RETRY_MS * failures).coerceAtMost(FOLLOW_RETRY_MOST_MS))
                }
                if (began) endFollowedTurn(chat) else if (failures == 0) pickUpWhatChanged(chat)
                delay(IDLE_LOOK_MS)
            }
        }
    }

    /** Said elsewhere and already answered, or renamed: nothing a turn would have told us. */
    private suspend fun pickUpWhatChanged(chat: String) {
        val fresh = runCatching { api.session(chat) }.getOrNull() ?: return
        val held = _state.value.chat
        if (fresh.lastMessageAt != held?.lastMessageAt) reload(markRead = true) else if (fresh != held) _state.update { it.copy(chat = fresh) }
    }

    private suspend fun enterFollowedTurn(chat: String, kept: Int?) {
        val lines = runCatching { withCommands(api.messages(chat)) }.getOrDefault(_state.value.lines)
        _state.update { it.copy(lines = if (kept != null) lines.take(kept) else lines, live = LiveTurn(), suggestions = emptyList(), failure = null) }
        listener?.onTurnBegan()
    }

    private suspend fun endFollowedTurn(chat: String) {
        runCatching { api.messages(chat) }.onSuccess { lines -> _state.update { it.copy(lines = withCommands(lines)) } }
        runCatching { api.session(chat) }.onSuccess { s -> if (s != null) _state.update { it.copy(chat = s) } }
        _state.update { it.copy(live = null) }
        listener?.onTurnOver()
        refreshRequests()
        refreshFailure()
        runCatching { api.markRead(chat) }
        refreshSuggestions()
    }

    private fun apply(event: TurnEvent) {
        listener?.onTurnEvent(event)
        when (event) {
            is TurnEvent.Chunk -> updateLive { it.copy(answer = it.answer + event.text, status = null) }
            is TurnEvent.Thinking -> updateLive { it.copy(thinking = it.thinking + event.text, status = null) }
            is TurnEvent.Thought -> updateLive {
                it.copy(thinking = "", steps = it.steps + LiveStep.Thought(event.text, event.millis))
            }
            is TurnEvent.Said -> updateLive { it.copy(steps = it.steps + LiveStep.Said(event.text), status = null) }
            is TurnEvent.Call -> updateLive {
                it.copy(steps = it.steps + LiveStep.Call(event.at, event.tool, event.arguments), status = null)
            }
            is TurnEvent.Called -> {
                updateLive { live ->
                    live.copy(
                        steps = live.steps.map { step ->
                            if (step is LiveStep.Call && step.at == event.at) step.copy(result = event.result, failed = event.failed) else step
                        },
                    )
                }
                viewModelScope.launch { refreshRequests() }
            }
            is TurnEvent.PersonRead -> updateLive { it.copy(steps = markPersonRead(it.steps, event.text)) }
            is TurnEvent.Filed -> updateLive { it.copy(files = it.files + event.attachment) }
            is TurnEvent.Drew -> updateLive { it.copy(steps = it.steps + LiveStep.Picture(event.markdown)) }
            is TurnEvent.Writing -> updateLive {
                it.copy(status = if (event.tool != null) "Writing ${event.tool}…" else "Writing…")
            }
            is TurnEvent.Reading -> updateLive {
                val share = if (event.total > 0) event.processed * 100 / event.total else 0
                it.copy(status = "Reading the conversation… $share%")
            }
            TurnEvent.Compacting -> updateLive { it.copy(status = "Compacting the conversation…") }
            TurnEvent.Compacted -> updateLive { it.copy(status = null) }
            is TurnEvent.Session -> {
                _state.update { it.copy(chat = it.chat?.copy(llmSessionId = event.id)) }
                viewModelScope.launch { refreshRequests() }
            }
            is TurnEvent.Titled -> _state.update { it.copy(chat = it.chat?.copy(title = event.title)) }
            is TurnEvent.Done -> _state.update { it.copy(lastTurn = spendLine(event)) }
            is TurnEvent.Failed -> fail(event.reason)
            else -> Unit
        }
    }

    private fun updateLive(change: (LiveTurn) -> LiveTurn) = _state.update { s -> s.live?.let { s.copy(live = change(it)) } ?: s }

    /** Stop: the model is hung up on, and nothing of the answer is written to the history. */
    fun stop() {
        val chat = id ?: return
        viewModelScope.launch {
            runCatching { api.interrupt(chat) }.onFailure { fail(it.message ?: "It could not be stopped.") }
        }
    }

    /** For voice: said once whatever turn is closing has closed. */
    fun sayWhenFree(text: String) {
        viewModelScope.launch {
            _state.first { it.live == null }
            send(text, voice = true)
        }
    }

    fun answer(request: InteractionRequest, options: List<String>, text: String?) {
        viewModelScope.launch {
            try {
                api.answer(request.id, options, text?.takeIf(String::isNotBlank))
            } catch (refused: IOException) {
                fail(refused.message ?: "That answer could not be sent.")
            }
            refreshRequests()
            if (request.isPlan) {
                id?.let { chat ->
                    runCatching { api.session(chat) }.onSuccess { s -> if (s != null) _state.update { it.copy(chat = s) } }
                }
            }
        }
    }

    fun chooseAgent(agent: Agent) {
        val chat = id
        if (chat == null) {
            _state.update { it.copy(pickedAgent = agent, pickedModel = null) }
            return
        }
        viewModelScope.launch {
            try {
                val fresh = api.chooseAgent(chat, agent.id)
                _state.update { it.copy(chat = fresh) }
                // Another model may take other levels, or none.
                refreshEffort()
            } catch (refused: IOException) {
                fail(refused.message ?: "That could not be changed.")
            }
        }
    }

    /** The chat on [model] alone: no agent, and none of an agent's tools, skills, memory or instructions. */
    fun chooseModel(model: ModelName) {
        val chat = id
        if (chat == null) {
            _state.update { it.copy(pickedModel = model, pickedAgent = null) }
            return
        }
        viewModelScope.launch {
            try {
                val fresh = api.chooseModel(chat, model.id)
                _state.update { it.copy(chat = fresh) }
                refreshEffort()
            } catch (refused: IOException) {
                fail(refused.message ?: "That could not be changed.")
            }
        }
    }

    /** The finished goal put away, as the web's card offers once it is over. */
    fun dismissGoal() {
        val chat = id ?: return
        val held = _state.value.goal ?: return
        if (held.running) return
        _state.update { it.copy(goal = null) }
        viewModelScope.launch {
            runCatching { api.dismissGoal(chat) }.onFailure { failure ->
                _state.update { it.copy(goal = held) }
                fail(failure.message ?: "Could not dismiss the goal.")
            }
        }
    }

    /** The agent was edited elsewhere: its name, its model and the efforts that model takes may all have changed. */
    fun agentChanged() {
        viewModelScope.launch {
            runCatching { api.agents(workspaceId) }.onSuccess { list -> _state.update { it.copy(agents = list.filter(Agent::usable)) } }
            val chat = id ?: return@launch
            runCatching { api.session(chat) }.onSuccess { s -> if (s != null) _state.update { it.copy(chat = s) } }
            refreshEffort()
        }
    }

    fun setMode(mode: ChatMode) {
        val chat = id
        if (chat == null) {
            _state.update { it.copy(pickedMode = mode) }
            return
        }
        mutate { api.setMode(chat, mode) }
    }

    fun rename(title: String) {
        val chat = id ?: return
        mutate { api.rename(chat, title) }
    }

    fun setPinned(pinned: Boolean) {
        val chat = id ?: return
        mutate { api.setPinned(chat, pinned) }
    }

    fun delete() {
        val chat = id ?: return
        viewModelScope.launch {
            try {
                followJob?.cancel()
                api.delete(chat)
                cache?.remove(chat)
                _state.update { it.copy(deleted = true) }
            } catch (refused: IOException) {
                fail(refused.message ?: "It could not be deleted.")
            }
        }
    }

    private fun mutate(change: suspend () -> ChatSession) {
        viewModelScope.launch {
            try {
                val fresh = change()
                _state.update { it.copy(chat = fresh) }
            } catch (refused: IOException) {
                fail(refused.message ?: "That could not be changed.")
            }
        }
    }

    fun attach(filename: String, contentType: String, preview: String, read: () -> ByteArray) {
        viewModelScope.launch {
            _state.update { it.copy(uploading = true) }
            try {
                val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { read() }
                val kept = api.upload(workspaceId, filename, contentType, bytes)
                _state.update { it.copy(pending = it.pending + kept, previews = it.previews + kept.associate { file -> file.id to preview }) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refused: Exception) {
                fail(refused.message ?: "That file could not be uploaded.")
            } finally {
                _state.update { it.copy(uploading = false) }
            }
        }
    }

    fun removePending(attachment: Attachment) = _state.update { it.copy(pending = it.pending - attachment) }

    fun attachmentUrl(id: String) = _state.value.previews[id] ?: api.attachmentUrl(id)

    private companion object {
        const val REQUEST_POLL_MS = 3_000L
        /** How often the goal's line is read again, as on the web. */
        const val GOAL_POLL_MS = 3_000L
        const val IDLE_LOOK_MS = 4_000L
        const val FOLLOW_RETRY_MS = 3_000L
        const val FOLLOW_RETRY_MOST_MS = 30_000L
    }
}

/**
 * The oldest unread line saying this is now read, and it moves to where it was
 * read: what came before it did not have it to go on. One written from elsewhere
 * is added the same way.
 */
fun markPersonRead(steps: List<LiveStep>, text: String): List<LiveStep> {
    val at = steps.indexOfFirst { it is LiveStep.Person && !it.read && it.text == text }
    val others = if (at >= 0) steps.filterIndexed { index, _ -> index != at } else steps
    return others + LiveStep.Person(text, read = true)
}

/**
 * Which line carries the eye: the last thing the person said, once the agent has
 * shown it took it in by doing anything after it. Reading a long prompt does not
 * count, and neither does a question left unanswered by a stopped turn.
 */
fun readLineIndex(lines: List<ChatMessage>, live: LiveTurn?): Int? {
    // A command's lines are never the agent's to read: the eye goes on the last thing it was told.
    val last = lines.indexOfLast { it.isUser && !it.local }
    if (last < 0) return null
    val answeredInHistory = lines.drop(last + 1).any { !it.local }
    val workingOnIt = live != null && (live.answer.isNotEmpty() || live.thinking.isNotBlank() || live.steps.any { it !is LiveStep.Person })
    return last.takeIf { answeredInHistory || workingOnIt }
}

/** "Answered in 2 seconds · 1.2k in, 340 out · $0.0031". Nothing it does not know. */
fun spendLine(done: TurnEvent.Done): String {
    val parts = mutableListOf("Answered in ${thinkingTime(done.millis)}")
    if (done.inputTokens > 0 || done.outputTokens > 0) parts += "${tokens(done.inputTokens)} in, ${tokens(done.outputTokens)} out"
    done.cost?.takeIf { it > 0 }?.let { parts += "$" + String.format(java.util.Locale.ROOT, "%.4f", it) }
    return parts.joinToString(" · ")
}

fun thinkingTime(millis: Long): String {
    if (millis < 1000) return String.format(java.util.Locale.ROOT, "%.1f seconds", millis / 1000.0)
    val seconds = Math.round(millis / 1000.0)
    return "$seconds second${if (seconds == 1L) "" else "s"}"
}

private fun tokens(count: Long) =
    if (count < 1000) count.toString() else String.format(java.util.Locale.ROOT, "%.1fk", count / 1000.0)
