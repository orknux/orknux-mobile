package io.mszymanski.orknux.mobile.issue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.Workspace
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

data class IssuesState(
    val workspaces: List<Workspace> = emptyList(),
    val workspace: Workspace? = null,
    val statuses: List<IssueStatus> = emptyList(),
    /** The status key shown, or null for every one. */
    val status: String? = null,
    val query: String = "",
    /** The workspace's open projects, from server 1.8; the filter is offered where there are two or more. */
    val projects: List<IssueProject> = emptyList(),
    /** The project shown, by id, or null for every one. */
    val project: String? = null,
    /** Null while loading. */
    val issues: List<Issue>? = null,
    /** How many there are in all, of which [issues] is the first pages. */
    val total: Int = 0,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val creating: Boolean = false,
    val createError: String? = null,
) {
    val more: Boolean get() = (issues?.size ?: 0) < total
}

/** Workspace -> Issues on the web: a workspace's issues by status, newest first, and a search through them. */
class IssuesViewModel(
    private val api: IssueApi,
    private val chats: ChatApi,
    private val rememberedWorkspace: () -> String?,
    private val rememberWorkspace: (String) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(IssuesState())
    val state: StateFlow<IssuesState> = _state.asStateFlow()
    private var listing: Job? = null

    /** Workspaces, statuses and the first page again: on the way in, on return and on a pull. */
    fun refresh(pulled: Boolean = false) {
        viewModelScope.launch {
            if (pulled) _state.update { it.copy(refreshing = true) }
            try {
                val workspaces = chats.workspaces()
                val wanted = rememberedWorkspace()
                val chosen = workspaces.firstOrNull { it.id == wanted } ?: workspaces.firstOrNull()
                // Another perspective chose a different workspace meanwhile: this one follows it.
                if (chosen?.id != _state.value.workspace?.id) {
                    _state.update { it.copy(statuses = emptyList(), status = null, issues = null, query = "", projects = emptyList(), project = null) }
                }
                _state.update { it.copy(workspaces = workspaces, workspace = chosen, error = null) }
                if (chosen != null) load(chosen.id) else _state.update { it.copy(issues = emptyList(), total = 0) }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The issues could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun load(workspaceId: String) {
        val statuses = api.statuses(workspaceId).sortedBy { it.position }
        // A status removed meanwhile is every status again.
        val status = _state.value.status?.takeIf { key -> statuses.any { it.key == key } }
        val projects = runCatching { api.projects(workspaceId) }.getOrDefault(emptyList())
        val project = _state.value.project?.takeIf { id -> projects.any { it.id == id } }
        _state.update { it.copy(statuses = statuses, status = status, projects = projects, project = project) }
        val page = api.issues(workspaceId, status, _state.value.query, 0, PAGE, project)
        if (_state.value.status == status) _state.update { it.copy(issues = page.content, total = page.totalElements) }
    }

    fun chooseWorkspace(workspace: Workspace) {
        rememberWorkspace(workspace.id)
        _state.update { it.copy(workspace = workspace, statuses = emptyList(), status = null, issues = null, query = "", projects = emptyList(), project = null, error = null) }
        relist { load(workspace.id) }
    }

    fun chooseStatus(key: String?) {
        if (key == _state.value.status) return
        _state.update { it.copy(status = key, issues = null, error = null) }
        relist { firstPage() }
    }

    fun chooseProject(id: String?) {
        if (id == _state.value.project) return
        _state.update { it.copy(project = id, issues = null, error = null) }
        relist { firstPage() }
    }

    /** Searched as the words are typed, a moment after the last key. */
    fun search(query: String) {
        _state.update { it.copy(query = query) }
        relist {
            delay(SEARCH_PAUSE_MS)
            firstPage()
        }
    }

    private suspend fun firstPage() {
        val workspace = _state.value.workspace ?: return
        val asked = _state.value
        val page = api.issues(workspace.id, asked.status, asked.query, 0, PAGE, asked.project)
        _state.update { it.copy(issues = page.content, total = page.totalElements, error = null) }
    }

    private fun relist(block: suspend () -> Unit) {
        listing?.cancel()
        listing = viewModelScope.launch {
            try {
                block()
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The issues could not be read.") }
            }
        }
    }

    /** The next page, as the end of the list comes into view. */
    fun more() {
        val now = _state.value
        val workspace = now.workspace ?: return
        val shown = now.issues ?: return
        if (!now.more || now.loadingMore) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val page = api.issues(workspace.id, now.status, now.query, shown.size / PAGE, PAGE, now.project)
                // Only onto the list it was asked for: a filter changed meanwhile has its own.
                if (_state.value.issues === shown) {
                    val known = shown.mapTo(HashSet()) { it.id }
                    _state.update { it.copy(issues = shown + page.content.filter { issue -> issue.id !in known }, total = page.totalElements) }
                }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The issues could not be read.") }
            } finally {
                _state.update { it.copy(loadingMore = false) }
            }
        }
    }

    /** Files one with a title, then hands its number to [onMade] to be opened and filled in. */
    fun create(title: String, onMade: (workspaceId: String, number: Int) -> Unit) {
        val workspace = _state.value.workspace ?: return
        _state.update { it.copy(creating = true, createError = null) }
        viewModelScope.launch {
            try {
                // Into the project being looked at; with none, the server files it in the last one used.
                val made = api.create(workspace.id, title, null, projectId = _state.value.project)
                _state.update { it.copy(creating = false) }
                onMade(workspace.id, made.number)
            } catch (failure: IOException) {
                _state.update { it.copy(creating = false, createError = failure.message ?: "The issue could not be filed.") }
            }
        }
    }

    fun forgetCreateError() = _state.update { it.copy(createError = null) }

    companion object {
        /** As many as a phone's list holds a few screens of; the next page comes as the end is reached. */
        const val PAGE = 30
        private const val SEARCH_PAUSE_MS = 300L
    }
}
