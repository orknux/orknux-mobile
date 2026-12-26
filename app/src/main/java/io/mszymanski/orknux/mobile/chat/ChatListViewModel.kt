package io.mszymanski.orknux.mobile.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.mszymanski.orknux.mobile.notify.Bell
import io.mszymanski.orknux.mobile.notify.BellApi
import io.mszymanski.orknux.mobile.notify.BellItem
import java.io.IOException

data class ChatListState(
    val workspaces: List<Workspace> = emptyList(),
    val workspace: Workspace? = null,
    val chats: List<ChatSession>? = null,
    /** The chats an agent is answering now, marked in the list. */
    val answering: Set<String> = emptySet(),
    /** Server 1.8 and newer: a Notifications tab beside the chats. */
    val since180: Boolean = false,
    /** News from chats and channels, newest first; null until asked for. */
    val notes: List<BellItem>? = null,
    val unreadOnly: Boolean = false,
    val notesError: String? = null,
    val refreshing: Boolean = false,
    val error: String? = null,
) {
    val noWorkspaces: Boolean get() = !refreshing && error == null && chats != null && workspace == null
}

class ChatListViewModel(
    private val api: ChatApi,
    private val bell: BellApi?,
    private val rememberedWorkspace: () -> String?,
    private val rememberWorkspace: (String) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(ChatListState())
    val state: StateFlow<ChatListState> = _state.asStateFlow()

    /**
     * While the list is in view: quietly, because nobody asked and a failed look is no news. Which chats are being
     * answered is asked every beat, as the web does, and the chats themselves every few.
     */
    suspend fun keepFresh() {
        var beat = 0
        while (true) {
            delay(ANSWERING_EVERY_MS)
            val workspace = _state.value.workspace ?: continue
            runCatching { api.answering(workspace.id) }.onSuccess { ids ->
                _state.update { if (it.workspace?.id == workspace.id && it.answering != ids) it.copy(answering = ids) else it }
            }
            if (++beat % CHATS_EVERY_BEATS != 0) continue
            runCatching { api.sessions(workspace.id) }.onSuccess { found ->
                val chats = found.filter { it.lastMessageAt != null }
                _state.update { if (it.workspace?.id == workspace.id) it.copy(chats = chats) else it }
            }
        }
    }

    /** The news from chats and channels, as the web's chat page lists it beside the chats. */
    fun loadNotes() {
        val bell = bell ?: return
        viewModelScope.launch {
            try {
                val notes = bell.recent(NOTES_ASKED).filter(Bell::fromChats)
                _state.update { it.copy(notes = notes, notesError = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(notes = it.notes ?: emptyList(), notesError = failure.message ?: "The notifications could not be read.") }
            }
        }
    }

    fun showUnreadOnly(only: Boolean) = _state.update { it.copy(unreadOnly = only) }

    /** Opened: that one is read, the rest stay waiting. */
    fun readNote(note: BellItem) {
        if (!note.unread) return
        _state.update { it.copy(notes = it.notes?.map { one -> if (one.id == note.id) one.copy(unread = false) else one }) }
        viewModelScope.launch { runCatching { bell?.read(note.id) } }
    }

    fun readAllNotes() {
        val bell = bell ?: return
        viewModelScope.launch {
            try {
                bell.readAll()
                _state.update { it.copy(notes = it.notes?.map { one -> one.copy(unread = false) }, notesError = null) }
            } catch (failure: IOException) {
                _state.update { it.copy(notesError = "Could not mark them as read.") }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                val workspaces = api.workspaces()
                val wanted = rememberedWorkspace()
                val chosen = workspaces.firstOrNull { it.id == wanted } ?: workspaces.firstOrNull()
                // A chat opened and never spoken in is nothing to come back to; it is made on opening, and a killed app cannot tidy it up.
                val chats = chosen?.let { api.sessions(it.id) }.orEmpty().filter { it.lastMessageAt != null }
                val since180 = runCatching { api.since180() }.getOrDefault(false)
                val answering = chosen?.let { runCatching { api.answering(it.id) }.getOrNull() }.orEmpty()
                _state.update { it.copy(workspaces = workspaces, workspace = chosen, chats = chats, answering = answering, since180 = since180, error = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The chats could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    fun chooseWorkspace(workspace: Workspace) {
        rememberWorkspace(workspace.id)
        _state.update { it.copy(workspace = workspace, chats = null, answering = emptySet()) }
        refresh()
    }

    fun setPinned(chat: ChatSession, pinned: Boolean) = change { api.setPinned(chat.id, pinned) }

    fun rename(chat: ChatSession, title: String) = change { api.rename(chat.id, title) }

    fun delete(chat: ChatSession) {
        viewModelScope.launch {
            try {
                api.delete(chat.id)
                _state.update { it.copy(chats = it.chats?.filterNot { one -> one.id == chat.id }) }
            } catch (refused: IOException) {
                _state.update { it.copy(error = refused.message ?: "It could not be deleted.") }
            }
        }
    }

    private fun change(act: suspend () -> ChatSession) {
        viewModelScope.launch {
            try {
                val fresh = act()
                _state.update { it.copy(chats = it.chats?.map { one -> if (one.id == fresh.id) fresh else one }) }
            } catch (refused: IOException) {
                _state.update { it.copy(error = refused.message ?: "That could not be changed.") }
            }
        }
    }
}

/** How often the list asks which chats are being answered, as the web's list does. */
private const val ANSWERING_EVERY_MS = 4_000L

/** The chats themselves, every this many beats: every 8 seconds. */
private const val CHATS_EVERY_BEATS = 2

/** As many as the web's chat page asks for. */
private const val NOTES_ASKED = 50
