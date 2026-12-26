package io.mszymanski.orknux.mobile.issue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.task.OrkTask
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

data class IssueState(
    /** Null while loading, and after [missing]. */
    val issue: Issue? = null,
    val missing: Boolean = false,
    val statuses: List<IssueStatus> = emptyList(),
    val types: List<IssueType> = emptyList(),
    /** Every label in use in the workspace, to offer. */
    val labels: List<String> = emptyList(),
    /** What the issue has started, newest first. */
    val tasks: List<OrkTask> = emptyList(),
    /** What it could be handed to, as the picker is typed in. */
    val assignees: List<Assignee> = emptyList(),
    /** Who `@` can name here, as the comments mark them: display names, people's usernames and agents. */
    val mentionable: List<String> = emptyList(),
    /** A change on its way to the server: the controls wait for it. */
    val busy: Boolean = false,
    /** A comment on its way: what was typed stays until it has arrived. */
    val commenting: Boolean = false,
    val error: String? = null,
    val deleted: Boolean = false,
    /** What changed, drawn among the comments; null until read, and where it could not be. */
    val history: IssueHistory? = null,
    /** Where it may be moved to: the workspace's open projects, from server 1.8. */
    val projects: List<IssueProject> = emptyList(),
) {
    val watching: Boolean get() = issue?.observers?.any { it.mine } == true
    val closed: Boolean get() = statuses.firstOrNull { it.key == issue?.status }?.closed == true

    /** "Start by AI" is offered where an agent has it, it is not done, and nothing it started is still going. */
    val canStart: Boolean get() = issue?.assignee?.kind == "AGENT" && !closed && tasks.none { it.live }
}

/** One issue, as its page on the web: read, discussed, moved along. */
class IssueViewModel(
    private val api: IssueApi,
    val workspaceId: String,
    private val number: Int,
) : ViewModel() {
    private val _state = MutableStateFlow(IssueState())
    val state: StateFlow<IssueState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            try {
                val statuses = async { api.statuses(workspaceId).sortedBy { it.position } }
                val types = async { runCatching { api.types(workspaceId) }.getOrDefault(emptyList()) }
                val labels = async { runCatching { api.labels(workspaceId) }.getOrDefault(emptyList()) }
                val named = async { runCatching { api.assignees(workspaceId, null) }.getOrDefault(emptyList()) }
                val projects = async { runCatching { api.projects(workspaceId) }.getOrDefault(emptyList()) }
                val history = async { runCatching { api.history(workspaceId, number) }.getOrNull() }
                val issue = api.issue(workspaceId, number)
                if (issue == null) {
                    _state.update { it.copy(missing = true, issue = null) }
                    return@launch
                }
                val tasks = runCatching { api.tasks(issue.id) }.getOrDefault(emptyList())
                _state.update {
                    it.copy(
                        issue = issue,
                        statuses = statuses.await(),
                        types = types.await(),
                        labels = labels.await(),
                        tasks = tasks,
                        mentionable = Mentions.names(named.await()),
                        projects = projects.await(),
                        history = history.await(),
                        error = null,
                    )
                }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The issue could not be read.") }
            }
        }
    }

    fun setStatus(key: String) = change(IssueChange(status = key))
    fun setType(typeId: String?) = change(IssueChange(typeId = typeId.orEmpty()))
    fun setTitle(title: String) = change(IssueChange(title = title))
    fun moveTo(projectId: String) = change(IssueChange(projectId = projectId))
    fun setDescription(description: String) = change(IssueChange(description = description))

    /** Nobody, with [assignee] null. */
    fun assign(assignee: Assignee?) = change(IssueChange(assignee = assignee ?: Assignee(kind = "USER", id = "")))

    fun addLabel(label: String) {
        val issue = _state.value.issue ?: return
        val clean = label.trim()
        if (clean.isEmpty() || issue.labels.any { it.equals(clean, ignoreCase = true) }) return
        change(IssueChange(labels = issue.labels + clean))
    }

    fun removeLabel(label: String) {
        val issue = _state.value.issue ?: return
        change(IssueChange(labels = issue.labels - label))
    }

    private fun change(change: IssueChange) {
        val issue = _state.value.issue ?: return
        act { api.update(issue.id, change) }
    }

    fun watch(on: Boolean) {
        val issue = _state.value.issue ?: return
        act { api.watch(issue.id, on) }
    }

    /** [onSent] clears what was typed, once it is on the issue. */
    fun comment(text: String, onSent: () -> Unit) {
        val issue = _state.value.issue ?: return
        if (text.isBlank() || _state.value.commenting) return
        _state.update { it.copy(commenting = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = api.comment(issue.id, text.trim())
                _state.update { it.copy(issue = updated, commenting = false) }
                onSent()
                reread()
            } catch (failure: IOException) {
                _state.update { it.copy(commenting = false, error = failure.message ?: "The comment could not be added.") }
            }
        }
    }

    fun removeComment(commentId: String) = act { api.removeComment(commentId) }

    /** Who an @ can name in a comment or the description: the same people, agents and models as an assignee. */
    suspend fun mentionable(search: String): List<Assignee> =
        runCatching { api.assignees(workspaceId, search.ifBlank { null }) }.getOrDefault(emptyList())

    fun findAssignees(search: String) {
        viewModelScope.launch {
            val found = runCatching { api.assignees(workspaceId, search) }.getOrDefault(emptyList())
            _state.update { it.copy(assignees = found) }
        }
    }

    /** Sets the agent it is assigned to working on it, then hands the task to [onStarted]. */
    fun startByAi(onStarted: (String) -> Unit) {
        val issue = _state.value.issue ?: return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val task = api.startByAi(issue.id)
                _state.update { it.copy(busy = false, tasks = listOf(task) + it.tasks) }
                refresh()
                onStarted(task.id)
            } catch (failure: IOException) {
                _state.update { it.copy(busy = false, error = failure.message ?: "The agent could not be started.") }
            }
        }
    }

    fun delete() {
        val issue = _state.value.issue ?: return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                api.delete(issue.id)
                _state.update { it.copy(busy = false, deleted = true) }
            } catch (failure: IOException) {
                _state.update { it.copy(busy = false, error = failure.message ?: "The issue could not be deleted.") }
            }
        }
    }

    fun forgetError() = _state.update { it.copy(error = null) }

    /** A change is a line among the comments: read what happened again once one is made. */
    private suspend fun reread() {
        runCatching { api.history(workspaceId, number) }.getOrNull()?.let { found -> _state.update { it.copy(history = found) } }
    }

    private fun act(block: suspend () -> Issue) {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = block()
                _state.update { it.copy(issue = updated, busy = false) }
                reread()
            } catch (failure: IOException) {
                _state.update { it.copy(busy = false, error = failure.message ?: "That could not be changed.") }
            }
        }
    }
}
