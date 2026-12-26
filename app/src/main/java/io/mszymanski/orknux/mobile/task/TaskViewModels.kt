package io.mszymanski.orknux.mobile.task

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.agent.AgentApi
import io.mszymanski.orknux.mobile.agent.AgentSummary
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.Workspace
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

data class TasksState(
    val workspaces: List<Workspace> = emptyList(),
    val workspace: Workspace? = null,
    /** The state shown, or null for every one. */
    val status: TaskStatus? = null,
    val query: String = "",
    /** Null while loading. */
    val tasks: List<OrkTask>? = null,
    val total: Int = 0,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    /** The agents a new task can be given to; null until asked for. */
    val agents: List<AgentSummary>? = null,
    val starting: Boolean = false,
    val startError: String? = null,
    /** Narrowing the list to one agent's tasks: a server from 1.8.0. */
    val since180: Boolean = false,
    /** The agent whose tasks are shown, or null for every agent's. */
    val agentId: String? = null,
    /** Every agent of the workspace, for that narrowing; null until asked for. */
    val doers: List<AgentSummary>? = null,
) {
    val more: Boolean get() = (tasks?.size ?: 0) < total
}

/** AI -> Tasks on the web: what the workspace's agents have been set to do, newest first. */
class TasksViewModel(
    private val api: TaskApi,
    private val chats: ChatApi,
    private val agentApi: AgentApi,
    private val rememberedWorkspace: () -> String?,
    private val rememberWorkspace: (String) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(TasksState())
    val state: StateFlow<TasksState> = _state.asStateFlow()
    private var listing: Job? = null

    fun refresh(pulled: Boolean = false) {
        viewModelScope.launch {
            if (pulled) _state.update { it.copy(refreshing = true) }
            try {
                val workspaces = chats.workspaces()
                val wanted = rememberedWorkspace()
                val chosen = workspaces.firstOrNull { it.id == wanted } ?: workspaces.firstOrNull()
                if (chosen?.id != _state.value.workspace?.id) {
                    _state.update { it.copy(tasks = null, query = "", status = null, agents = null, agentId = null, doers = null) }
                }
                val newer = runCatching { api.since180() }.getOrDefault(false)
                _state.update { it.copy(workspaces = workspaces, workspace = chosen, error = null, since180 = newer) }
                if (newer && chosen != null && _state.value.doers == null) {
                    runCatching { agentApi.agents(chosen.id) }.onSuccess { all -> _state.update { it.copy(doers = all) } }
                }
                if (chosen != null) firstPage() else _state.update { it.copy(tasks = emptyList(), total = 0) }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The tasks could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun firstPage() {
        val workspace = _state.value.workspace ?: return
        val asked = _state.value
        val page = api.tasks(workspace.id, asked.status, asked.query, 0, PAGE, asked.agentId)
        if (_state.value.status == asked.status && _state.value.query == asked.query && _state.value.agentId == asked.agentId) {
            _state.update { it.copy(tasks = page.content, total = page.totalElements, error = null) }
        }
    }

    fun chooseWorkspace(workspace: Workspace) {
        rememberWorkspace(workspace.id)
        _state.update { it.copy(workspace = workspace, tasks = null, query = "", status = null, agents = null, agentId = null, doers = null, error = null) }
        relist {
            firstPage()
            if (_state.value.since180) runCatching { agentApi.agents(workspace.id) }.onSuccess { all -> _state.update { it.copy(doers = all) } }
        }
    }

    fun chooseAgent(agentId: String?) {
        if (agentId == _state.value.agentId) return
        _state.update { it.copy(agentId = agentId, tasks = null, error = null) }
        relist { firstPage() }
    }

    fun chooseStatus(status: TaskStatus?) {
        if (status == _state.value.status) return
        _state.update { it.copy(status = status, tasks = null, error = null) }
        relist { firstPage() }
    }

    fun search(query: String) {
        _state.update { it.copy(query = query) }
        relist {
            delay(SEARCH_PAUSE_MS)
            firstPage()
        }
    }

    private fun relist(block: suspend () -> Unit) {
        listing?.cancel()
        listing = viewModelScope.launch {
            try {
                block()
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The tasks could not be read.") }
            }
        }
    }

    fun more() {
        val now = _state.value
        val workspace = now.workspace ?: return
        val shown = now.tasks ?: return
        if (!now.more || now.loadingMore) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val page = api.tasks(workspace.id, now.status, now.query, shown.size / PAGE, PAGE, now.agentId)
                if (_state.value.tasks === shown) {
                    val known = shown.mapTo(HashSet()) { it.id }
                    _state.update { it.copy(tasks = shown + page.content.filter { task -> task.id !in known }, total = page.totalElements) }
                }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The tasks could not be read.") }
            } finally {
                _state.update { it.copy(loadingMore = false) }
            }
        }
    }

    /** The agents a task can be given to: the enabled ones, as the web's picker offers them. */
    fun askAgents() {
        val workspace = _state.value.workspace ?: return
        _state.update { it.copy(startError = null) }
        viewModelScope.launch {
            try {
                val agents = agentApi.agents(workspace.id).filter { it.enabled }
                _state.update { it.copy(agents = agents) }
            } catch (failure: IOException) {
                _state.update { it.copy(agents = emptyList(), startError = failure.message ?: "The agents could not be read.") }
            }
        }
    }

    fun start(agentId: String, prompt: String, onStarted: (String) -> Unit) {
        val workspace = _state.value.workspace ?: return
        _state.update { it.copy(starting = true, startError = null) }
        viewModelScope.launch {
            try {
                val task = api.start(workspace.id, agentId, prompt.trim())
                _state.update { it.copy(starting = false) }
                onStarted(task.id)
            } catch (failure: IOException) {
                _state.update { it.copy(starting = false, startError = failure.message ?: "The task could not be started.") }
            }
        }
    }

    fun forgetStartError() = _state.update { it.copy(startError = null) }

    companion object {
        const val PAGE = 30
        private const val SEARCH_PAUSE_MS = 300L
    }
}

data class TaskState(
    val task: OrkTask? = null,
    val missing: Boolean = false,
    /** The tail of what it did, oldest first; [logTotal] says how much there is in all. */
    val log: List<LogLine> = emptyList(),
    val logTotal: Int = 0,
    /** What it has spent, in the web's words; null before anything was, where the workspace hides it, or on an older server. */
    val spent: String? = null,
    /** Something said or decided on its way: the controls wait for it. */
    val busy: Boolean = false,
    val error: String? = null,
    val deleted: Boolean = false,
)

/** One task, followed while it works: what it was asked, what it asks, and what came of it. */
class TaskViewModel(private val api: TaskApi, private val id: String, private val chats: ChatApi? = null) : ViewModel() {
    private val _state = MutableStateFlow(TaskState())
    val state: StateFlow<TaskState> = _state.asStateFlow()

    private var following: Job? = null
    private var looking = false
    /** The workspace's switch, asked once. */
    private var costShown: Boolean? = null
    /** False once the server has turned the question down: one before 1.7.0 never will answer it. */
    private var spendKnown = true

    /** Read now, then every few seconds for as long as it is still going; [unwatch] when nobody is looking. */
    fun watch() {
        looking = true
        following?.cancel()
        following = viewModelScope.launch {
            while (isActive) {
                read()
                if (_state.value.task?.live != true) break
                delay(FOLLOW_MS)
            }
        }
    }

    fun unwatch() {
        looking = false
        following?.cancel()
    }

    private suspend fun read() {
        try {
            val task = api.task(id)
            if (task == null) _state.update { it.copy(missing = true, task = null) } else _state.update { it.copy(task = task, missing = false) }
            if (task != null) spend(task)
            // A log that cannot be read leaves the task drawn: what it is waiting for matters more than what it did.
            task?.sessionId?.let { session ->
                runCatching { api.log(session, LOG_SIZE) }.onSuccess { page -> _state.update { it.copy(log = page.content, logTotal = page.totalElements) } }
            }
        } catch (failure: IOException) {
            _state.update { it.copy(error = failure.message ?: "The task could not be read.") }
        }
    }

    private suspend fun spend(task: OrkTask) {
        if (!spendKnown) return
        val shown = costShown ?: runCatching { api.costShown(task.workspaceId) }.getOrDefault(true).also { costShown = it }
        if (!shown) return
        runCatching { api.spent(task.id) }
            .onSuccess { spent -> _state.update { it.copy(spent = spent?.let(Tasks::spent)) } }
            // Only the server's own "no such field" stops it asking; a dropped connection is asked again next time.
            .onFailure { failure -> if (failure.message.orEmpty().contains("spent")) spendKnown = false }
    }

    /**
     * A chat that carries on the task's session, which everybody in the workspace can read. A task waiting for its
     * person is stopped first, so the chat is the only thing writing into the session; the agent is left for the
     * server to read off the session, as the web leaves it.
     */
    fun continueInChat(onOpened: (workspaceId: String, chatId: String) -> Unit) {
        val task = _state.value.task ?: return
        val session = task.sessionId ?: return
        val chats = chats ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                if (task.status == TaskStatus.WAITING) api.stop(task.id)
                val chat = chats.start(task.workspaceId, null, task.title, session)
                _state.update { it.copy(busy = false) }
                onOpened(task.workspaceId, chat.id)
            } catch (failure: IOException) {
                _state.update { it.copy(busy = false, error = failure.message ?: "That conversation could not be continued.") }
            }
        }
    }

    fun approve(requestId: String) = act { api.approve(requestId) }
    fun refuse(requestId: String) = act { api.refuse(requestId) }
    fun answer(requestId: String, said: String, onSent: () -> Unit) = act(onSent) { api.answer(requestId, said.trim()) }
    fun say(said: String, onSent: () -> Unit) = act(onSent) { api.say(id, said.trim()) }
    fun stop() = act { api.stop(id) }

    fun delete() {
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                api.delete(id)
                _state.update { it.copy(busy = false, deleted = true) }
            } catch (failure: IOException) {
                _state.update { it.copy(busy = false, error = failure.message ?: "The task could not be deleted.") }
            }
        }
    }

    private fun act(onDone: () -> Unit = {}, block: suspend () -> OrkTask) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val task = block()
                _state.update { it.copy(task = task, busy = false) }
                onDone()
                // Set going again by what was said: followed again.
                if (task.live && looking && following?.isActive != true) watch()
            } catch (failure: IOException) {
                _state.update { it.copy(busy = false, error = failure.message ?: "That did not reach the task.") }
            }
        }
    }

    private companion object {
        const val FOLLOW_MS = 3_000L
        /** The web's tail too. */
        const val LOG_SIZE = 100
    }
}
