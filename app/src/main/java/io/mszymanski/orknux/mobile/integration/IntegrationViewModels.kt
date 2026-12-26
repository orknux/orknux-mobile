package io.mszymanski.orknux.mobile.integration

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.Workspace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

enum class IntegrationTab(val label: String) { CONNECTIONS("Connections"), MCP("MCP servers"), BOXES("Boxes") }

data class IntegrationsState(
    val workspaces: List<Workspace> = emptyList(),
    val workspace: Workspace? = null,
    val tab: IntegrationTab = IntegrationTab.CONNECTIONS,
    /** Each null while it is read. */
    val connections: List<Connection>? = null,
    val mcp: List<McpServer>? = null,
    /** Every box of the installation, for an administrator. */
    val boxes: List<Box>? = null,
    /** The workspace's view of them, for anybody else, from 1.7.0. */
    val workspaceBoxes: List<WorkspaceBox>? = null,
    val admin: Boolean = false,
    val since170: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
)

/** Workspace -> Integrations on the web, with Admin -> Boxes beside it for an administrator. */
class IntegrationsViewModel(
    private val api: IntegrationApi,
    private val chats: ChatApi,
    private val rememberedWorkspace: () -> String?,
    private val rememberWorkspace: (String) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(IntegrationsState())
    val state: StateFlow<IntegrationsState> = _state.asStateFlow()
    private var reading: Job? = null

    fun refresh(pulled: Boolean = false) {
        reading?.cancel()
        reading = viewModelScope.launch {
            if (pulled) _state.update { it.copy(refreshing = true) }
            try {
                val workspaces = chats.workspaces()
                val wanted = rememberedWorkspace()
                val chosen = workspaces.firstOrNull { it.id == wanted } ?: workspaces.firstOrNull()
                val admin = runCatching { api.admin() }.getOrDefault(false)
                val since170 = runCatching { api.since170() }.getOrDefault(false)
                _state.update { it.copy(workspaces = workspaces, workspace = chosen, admin = admin, since170 = since170, error = null) }
                read()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The integrations could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun read() {
        val workspace = _state.value.workspace ?: return
        val s = _state.value
        val connections = api.connections(workspace.id)
        val mcp = api.mcpServers(workspace.id)
        val boxes = if (s.admin) runCatching { api.boxes() }.getOrNull() else null
        val seen = if (!s.admin && s.since170) runCatching { api.workspaceBoxes(workspace.id) }.getOrNull() else null
        _state.update { it.copy(connections = connections, mcp = mcp, boxes = boxes, workspaceBoxes = seen) }
    }

    fun chooseWorkspace(workspace: Workspace) {
        rememberWorkspace(workspace.id)
        _state.update { it.copy(workspace = workspace, connections = null, mcp = null, workspaceBoxes = null) }
        refresh()
    }

    fun chooseTab(tab: IntegrationTab) = _state.update { it.copy(tab = tab) }
}

/** Adding or changing one of the workspace's connections. */
class ConnectionEditor(private val api: IntegrationApi, private val workspaceId: String, private val id: String?) : ViewModel() {
    private val _state = MutableStateFlow(ConnectionForm())
    val state: StateFlow<ConnectionForm> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val since170 = runCatching { api.since170() }.getOrDefault(false)
            val since180 = runCatching { api.since180() }.getOrDefault(false)
            _state.update { it.copy(since170 = since170, since180 = since180) }
            if (id == null) {
                _state.update { it.copy(draft = Integrations.newDraft(), start = Integrations.newDraft()) }
            } else {
                _state.update { it.copy(loading = true) }
                try {
                    val found = api.connection(id)
                    if (found == null) _state.update { it.copy(missing = true, loading = false) }
                    else _state.update { it.copy(original = found, draft = Integrations.draftOf(found), start = Integrations.draftOf(found), loading = false) }
                } catch (failure: IOException) {
                    _state.update { it.copy(loading = false, error = failure.message ?: "That connection could not be read.") }
                }
            }
        }
    }

    fun fields(s: ConnectionForm = _state.value): List<Field> =
        Integrations.connectionFields(s.draft["type"] ?: "HTTP", s.draft["authType"] ?: "NONE", s.since180, s.original)

    fun change(key: String, value: String) = _state.update { s ->
        val draft = when (key) {
            "type" -> Integrations.retyped(s.draft, value)
            "smtpSecurity" -> Integrations.secured(s.draft, value)
            else -> s.draft + (key to value)
        }
        s.copy(draft = draft, check = null, said = null)
    }

    fun test() {
        val s = _state.value
        val original = s.original
        viewModelScope.launch {
            _state.update { it.copy(checking = true, check = null, error = null) }
            try {
                val check = when {
                    original == null -> api.testNewConnection(Integrations.connectionInput(workspaceId, s.draft, fields(s))).let { it.ok to it.message }
                    !s.changed -> api.testConnection(original.id).let { now ->
                        _state.update { it.copy(original = now) }
                        (now.status == "CONNECTED") to (now.lastCheckMessage ?: Integrations.statusLabel(now.status))
                    }
                    else -> api.testEditedConnection(original.id, Integrations.connectionChanges(original, s.draft, fields(s))).let { (it.ok) to "${it.message} (with unsaved changes)" }
                }
                _state.update { it.copy(check = check) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "Could not test the connection.") }
            } finally {
                _state.update { it.copy(checking = false) }
            }
        }
    }

    fun save(onAdded: (Connection) -> Unit) {
        val s = _state.value
        Integrations.missing(s.draft, fields(s), needName = s.original?.inherited != true)?.let { wanted ->
            _state.update { it.copy(error = "Still needed: $wanted.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            try {
                val original = s.original
                if (original == null) {
                    onAdded(api.createConnection(Integrations.connectionInput(workspaceId, s.draft, fields(s))))
                } else {
                    val now = api.updateConnection(original.id, Integrations.connectionChanges(original, s.draft, fields(s)))
                    _state.update { it.copy(original = now, draft = Integrations.draftOf(now), start = Integrations.draftOf(now), said = "Saved.") }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: if (s.original == null) "Could not add the connection." else "Could not save the credentials.") }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }

    fun duplicate(onMade: (Connection) -> Unit) {
        val original = _state.value.original ?: return
        viewModelScope.launch {
            runCatching { api.duplicateConnection(original.id) }.onSuccess(onMade)
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "Could not copy the connection.") } }
        }
    }

    fun disconnect() {
        val original = _state.value.original ?: return
        viewModelScope.launch {
            runCatching { api.disconnect(original.id) }.onSuccess { _state.update { it.copy(gone = true) } }
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "Could not disconnect it.") } }
        }
    }
}

data class ConnectionForm(
    val original: Connection? = null,
    val draft: Draft = emptyMap(),
    val start: Draft = emptyMap(),
    val loading: Boolean = false,
    val missing: Boolean = false,
    val since170: Boolean = false,
    val since180: Boolean = false,
    val check: Pair<Boolean, String>? = null,
    val checking: Boolean = false,
    val saving: Boolean = false,
    val said: String? = null,
    val error: String? = null,
    val gone: Boolean = false,
) {
    val changed: Boolean get() = draft != start
}

data class McpForm(
    val original: McpServer? = null,
    val draft: Draft = emptyMap(),
    val start: Draft = emptyMap(),
    val loading: Boolean = false,
    val missing: Boolean = false,
    val check: Pair<Boolean, String>? = null,
    val checking: Boolean = false,
    val saving: Boolean = false,
    val said: String? = null,
    val error: String? = null,
    val gone: Boolean = false,
    /** The agents that lost it when it was removed. */
    val lost: List<String>? = null,
) {
    val changed: Boolean get() = draft != start
}

/** Adding or changing one of the workspace's MCP servers. */
class McpEditor(private val api: IntegrationApi, private val workspaceId: String, private val id: String?) : ViewModel() {
    private val _state = MutableStateFlow(McpForm())
    val state: StateFlow<McpForm> = _state.asStateFlow()

    init {
        if (id == null) {
            _state.update { it.copy(draft = Integrations.newMcpDraft(), start = Integrations.newMcpDraft()) }
        } else {
            viewModelScope.launch {
                _state.update { it.copy(loading = true) }
                try {
                    val found = api.mcpServer(id)
                    if (found == null) _state.update { it.copy(missing = true, loading = false) }
                    else _state.update { it.copy(original = found, draft = Integrations.mcpDraftOf(found), start = Integrations.mcpDraftOf(found), loading = false) }
                } catch (failure: IOException) {
                    _state.update { it.copy(loading = false, error = failure.message ?: "That MCP server could not be read.") }
                }
            }
        }
    }

    fun fields(s: McpForm = _state.value) = Integrations.mcpFields(s.draft["authType"] ?: "NONE", s.original)

    fun change(key: String, value: String) = _state.update { it.copy(draft = it.draft + (key to value), check = null, said = null) }

    fun test() {
        val s = _state.value
        val original = s.original
        viewModelScope.launch {
            _state.update { it.copy(checking = true, check = null, error = null) }
            try {
                val check = when {
                    original == null -> api.checkMcpDraft(Integrations.mcpInput(workspaceId, s.draft))
                    !s.changed -> api.checkMcp(original.id)
                    else -> api.checkMcpChanges(original.id, Integrations.mcpChanges(original, s.draft))
                }
                val tools = check.tools?.let { " ${if (it == 1) "1 tool" else "$it tools"}." } ?: ""
                _state.update { it.copy(check = check.reachable to (check.detail + tools)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The check could not be made.") }
            } finally {
                _state.update { it.copy(checking = false) }
            }
        }
    }

    fun save(onAdded: (McpServer) -> Unit) {
        val s = _state.value
        Integrations.missing(s.draft, fields(s), needName = false)?.let { wanted ->
            _state.update { it.copy(error = "Still needed: $wanted.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            try {
                val original = s.original
                if (original == null) onAdded(api.createMcp(Integrations.mcpInput(workspaceId, s.draft)))
                else {
                    val now = api.updateMcp(original.id, Integrations.mcpChanges(original, s.draft))
                    _state.update { it.copy(original = now, draft = Integrations.mcpDraftOf(now), start = Integrations.mcpDraftOf(now), said = "Saved.") }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: if (s.original == null) "Could not add the server." else "Could not save the server.") }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }

    fun duplicate(onMade: (McpServer) -> Unit) {
        val original = _state.value.original ?: return
        viewModelScope.launch {
            runCatching { api.duplicateMcp(original.id) }.onSuccess(onMade)
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "Could not copy the server.") } }
        }
    }

    fun remove() {
        val original = _state.value.original ?: return
        viewModelScope.launch {
            runCatching { api.removeMcp(original.id) }
                .onSuccess { lost -> _state.update { it.copy(lost = lost.orEmpty(), gone = lost.isNullOrEmpty()) } }
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "Could not remove the server.") } }
        }
    }

    fun leave() = _state.update { it.copy(gone = true) }
}

data class BoxForm(
    val original: Box? = null,
    val name: String = "",
    val label: String = "",
    val address: String = "",
    val token: String = "",
    val removeToken: Boolean = false,
    /** Labels in use, to choose among. */
    val labels: List<String> = emptyList(),
    val loading: Boolean = false,
    val missing: Boolean = false,
    val check: Pair<Boolean, String>? = null,
    val checking: Boolean = false,
    val saving: Boolean = false,
    val said: String? = null,
    val error: String? = null,
    val gone: Boolean = false,
) {
    val changed: Boolean
        get() = original == null || name != original.name || label != original.label.orEmpty() || address != original.address.orEmpty() ||
            token.isNotEmpty() || removeToken

    /** "Name, Label" for what is still to be filled in. */
    val wanted: String?
        get() = listOfNotNull("Name".takeIf { name.isBlank() }, "Label".takeIf { label.isBlank() }, "Address".takeIf { address.isBlank() })
            .takeIf { it.isNotEmpty() }?.joinToString(", ")
}

/** Admin -> Boxes: adding or changing one of the installation's boxes. */
class BoxEditor(private val api: IntegrationApi, private val id: String?) : ViewModel() {
    private val _state = MutableStateFlow(BoxForm())
    val state: StateFlow<BoxForm> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { api.boxLabels() }.onSuccess { labels -> _state.update { it.copy(labels = labels) } }
            if (id != null) {
                _state.update { it.copy(loading = true) }
                try {
                    val found = api.box(id)
                    if (found == null) _state.update { it.copy(missing = true, loading = false) } else shown(found)
                } catch (failure: IOException) {
                    _state.update { it.copy(loading = false, error = failure.message ?: "Could not load the box.") }
                }
            }
        }
    }

    private fun shown(box: Box) = _state.update {
        it.copy(original = box, name = box.name, label = box.label.orEmpty(), address = box.address.orEmpty(), token = "", removeToken = false, loading = false)
    }

    fun edit(change: (BoxForm) -> BoxForm) = _state.update { change(it).copy(check = null, said = null) }

    fun test() {
        val s = _state.value
        if (s.address.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(checking = true, check = null, error = null) }
            try {
                val found = api.testBox(Integrations.withScheme(s.address), s.token.takeIf { it.isNotEmpty() && !s.removeToken }, s.original?.id?.takeIf { !s.removeToken })
                _state.update { it.copy(check = found.ok to (found.message + (found.version?.let { v -> " (version $v)" } ?: ""))) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "Could not test the connection.") }
            } finally {
                _state.update { it.copy(checking = false) }
            }
        }
    }

    fun save(onAdded: (Box) -> Unit) {
        val s = _state.value
        s.wanted?.let { wanted ->
            _state.update { it.copy(error = "Fill in: $wanted.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            try {
                val address = Integrations.withScheme(s.address)
                val original = s.original
                if (original == null) onAdded(api.createBox(s.name.trim(), s.label.trim(), address, s.token))
                else {
                    // Null keeps the stored token, empty clears it.
                    val token = if (s.removeToken) "" else s.token.takeIf { it.isNotEmpty() }
                    shown(api.updateBox(original.id, s.name.trim(), s.label.trim(), address, token))
                    _state.update { it.copy(said = "Saved.") }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "Could not save the box.") }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }

    fun duplicate(onMade: (Box) -> Unit) {
        val original = _state.value.original ?: return
        viewModelScope.launch {
            runCatching { api.duplicateBox(original.id) }.onSuccess(onMade)
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "Could not copy the box.") } }
        }
    }

    fun delete() {
        val original = _state.value.original ?: return
        viewModelScope.launch {
            runCatching { api.deleteBox(original.id) }.onSuccess { _state.update { it.copy(gone = true) } }
                .onFailure { failure -> _state.update { it.copy(error = failure.message ?: "Could not delete the box.") } }
        }
    }
}
