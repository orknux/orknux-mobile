package io.mszymanski.orknux.mobile.issue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

data class BoardsState(
    /** Null until read. */
    val boards: List<IssueBoard>? = null,
    val chosen: String? = null,
    val drawn: BoardDrawn? = null,
    val refreshing: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    /** The board being written: its query checked as it is typed. */
    val check: QueryCheck? = null,
    val saveError: String? = null,
    /** A card being filed into a column. */
    val adding: Boolean = false,
    val addError: String? = null,
)

/** One workspace's boards, and the one being looked at. */
class BoardsViewModel(
    private val boards: BoardApi,
    private val issues: IssueApi,
    val workspaceId: String,
    private val rememberedBoard: () -> String?,
    private val rememberBoard: (String?) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(BoardsState())
    val state: StateFlow<BoardsState> = _state.asStateFlow()
    private var checking: Job? = null

    /** The boards, and the chosen one drawn again: on the way in, on return and on a pull. */
    fun refresh(pulled: Boolean = false) {
        _state.update { it.copy(refreshing = pulled) }
        viewModelScope.launch {
            try {
                val all = boards.boards(workspaceId)
                val chosen = _state.value.chosen?.takeIf { id -> all.any { it.id == id } }
                    ?: rememberedBoard()?.takeIf { id -> all.any { it.id == id } }
                    ?: all.firstOrNull()?.id
                _state.update { it.copy(boards = all, chosen = chosen, drawn = if (chosen == null) null else it.drawn, error = null) }
                chosen?.let { draw(it) }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The boards could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    fun choose(id: String) {
        rememberBoard(id)
        _state.update { it.copy(chosen = id, drawn = it.drawn?.takeIf { drawn -> drawn.board.id == id }) }
        viewModelScope.launch { draw(id) }
    }

    private suspend fun draw(id: String) {
        try {
            val drawn = boards.board(id)
            if (_state.value.chosen == id) _state.update { it.copy(drawn = drawn, error = null) }
        } catch (failure: IOException) {
            _state.update { it.copy(error = failure.message ?: "The board could not be drawn.") }
        }
    }

    /** The card into [status]'s column at once, then as the server has it. */
    fun move(card: IssueCard, status: String) {
        val before = _state.value.drawn ?: return
        if (card.status == status) return
        _state.update { it.copy(drawn = Boards.moved(before, card, status), error = null) }
        viewModelScope.launch {
            try {
                issues.update(card.id, IssueChange(status = status))
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The issue could not be moved.") }
            }
            _state.value.chosen?.let { draw(it) }
        }
    }

    /** A new issue filed straight into [status]'s column. */
    fun add(status: String, title: String, onAdded: () -> Unit) {
        _state.update { it.copy(adding = true, addError = null) }
        viewModelScope.launch {
            try {
                issues.create(workspaceId, title, null, status)
                _state.update { it.copy(adding = false) }
                onAdded()
                _state.value.chosen?.let { draw(it) }
            } catch (failure: IOException) {
                _state.update { it.copy(adding = false, addError = failure.message ?: "The issue could not be filed.") }
            }
        }
    }

    fun forgetAddError() = _state.update { it.copy(addError = null) }

    /** The query read by the server as it is typed: a moment after the last key. */
    fun check(query: String) {
        checking?.cancel()
        checking = viewModelScope.launch {
            delay(CHECK_PAUSE_MS)
            val found = runCatching { boards.check(workspaceId, query) }.getOrNull()
            _state.update { it.copy(check = found) }
        }
    }

    fun forgetCheck() {
        checking?.cancel()
        _state.update { it.copy(check = null, saveError = null) }
    }

    /** A new board when [id] is null, or that one written again; chosen once saved. */
    fun save(id: String?, name: String, query: String, onSaved: () -> Unit) {
        _state.update { it.copy(busy = true, saveError = null) }
        viewModelScope.launch {
            try {
                val saved = if (id == null) boards.create(workspaceId, name, query) else boards.update(id, name, query)
                _state.update { state ->
                    state.copy(
                        busy = false,
                        boards = (state.boards.orEmpty().filterNot { it.id == saved.id } + saved).sortedBy { it.name.lowercase() },
                        chosen = saved.id,
                    )
                }
                rememberBoard(saved.id)
                onSaved()
                draw(saved.id)
            } catch (failure: IOException) {
                _state.update { it.copy(busy = false, saveError = failure.message ?: "The board could not be saved.") }
            }
        }
    }

    /** The board goes; its issues stay. */
    fun delete(id: String) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                boards.delete(id)
                rememberBoard(null)
                _state.update { it.copy(busy = false, chosen = null, drawn = null) }
                refresh()
            } catch (failure: IOException) {
                _state.update { it.copy(busy = false, error = failure.message ?: "The board could not be deleted.") }
            }
        }
    }

    private companion object {
        const val CHECK_PAUSE_MS = 400L
    }
}
