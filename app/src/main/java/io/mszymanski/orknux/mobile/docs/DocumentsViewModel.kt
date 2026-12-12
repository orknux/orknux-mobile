package io.mszymanski.orknux.mobile.docs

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

data class DocumentsState(
    val workspaces: List<Workspace> = emptyList(),
    val workspace: Workspace? = null,
    val catalogs: List<DocumentCatalog>? = null,
    /** The folder shown, or null for every folder. */
    val catalog: String? = null,
    val query: String = "",
    /** Null while loading. */
    val documents: List<DesignDocument>? = null,
    /** What the search found, with the passage; null when nothing is searched for. */
    val hits: List<DocumentHit>? = null,
    val refreshing: Boolean = false,
    val error: String? = null,
    /** A new document on its way to the server, and why the last one did not get there. */
    val creating: Boolean = false,
    val createError: String? = null,
)

/** Design -> Documents on the web, to read: the workspace's folders, what is in them and a search across all of them. */
class DocumentsViewModel(
    private val api: DocumentApi,
    private val chats: ChatApi,
    private val rememberedWorkspace: () -> String?,
    private val rememberWorkspace: (String) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(DocumentsState())
    val state: StateFlow<DocumentsState> = _state.asStateFlow()
    private var searching: Job? = null

    /** Workspaces, folders and documents again: on the way in, on return and on a pull. */
    fun refresh(pulled: Boolean = false) {
        viewModelScope.launch {
            if (pulled) _state.update { it.copy(refreshing = true) }
            try {
                val workspaces = chats.workspaces()
                val wanted = rememberedWorkspace()
                val chosen = workspaces.firstOrNull { it.id == wanted } ?: workspaces.firstOrNull()
                // Another perspective chose a different workspace meanwhile: this one follows it.
                if (chosen?.id != _state.value.workspace?.id) {
                    _state.update { it.copy(catalog = null, catalogs = null, documents = null, hits = null, query = "") }
                }
                _state.update { it.copy(workspaces = workspaces, workspace = chosen, error = null) }
                if (chosen != null) load(chosen.id) else _state.update { it.copy(catalogs = emptyList(), documents = emptyList()) }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The documents could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun load(workspaceId: String) {
        val catalogs = api.catalogs(workspaceId)
        // A folder deleted meanwhile is every folder again.
        val catalog = _state.value.catalog?.takeIf { id -> catalogs.any { it.id == id } }
        val documents = api.documents(workspaceId, catalog)
        _state.update { it.copy(catalogs = catalogs, catalog = catalog, documents = documents) }
        if (_state.value.query.isNotBlank()) runSearch()
    }

    fun chooseWorkspace(workspace: Workspace) {
        rememberWorkspace(workspace.id)
        _state.update { it.copy(workspace = workspace, catalogs = null, catalog = null, documents = null, hits = null, query = "", error = null) }
        viewModelScope.launch {
            try {
                load(workspace.id)
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The documents could not be read.") }
            }
        }
    }

    fun chooseCatalog(catalogId: String?) {
        val workspace = _state.value.workspace ?: return
        _state.update { it.copy(catalog = catalogId, documents = null, error = null) }
        viewModelScope.launch {
            try {
                val documents = api.documents(workspace.id, catalogId)
                if (_state.value.catalog == catalogId) _state.update { it.copy(documents = documents) }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The documents could not be read.") }
            }
        }
    }

    /** Searched as the words are typed, a moment after the last key, as the web's search box does. */
    fun search(query: String) {
        _state.update { it.copy(query = query) }
        searching?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(hits = null) }
            return
        }
        searching = viewModelScope.launch {
            delay(SEARCH_PAUSE_MS)
            runSearch()
        }
    }

    private suspend fun runSearch() {
        val workspace = _state.value.workspace ?: return
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        try {
            val hits = api.search(workspace.id, query)
            if (_state.value.query.trim() == query) _state.update { it.copy(hits = hits, error = null) }
        } catch (failure: IOException) {
            _state.update { it.copy(error = failure.message ?: "The search failed.") }
        }
    }

    /**
     * Makes an empty document in the folder shown (or the server's choice, with every folder shown), then hands its
     * id to [onMade] to be opened and written in.
     */
    fun create(name: String, onMade: (String) -> Unit) {
        val workspace = _state.value.workspace ?: return
        _state.update { it.copy(creating = true, createError = null) }
        viewModelScope.launch {
            try {
                val made = api.create(workspace.id, _state.value.catalog, name)
                _state.update { it.copy(creating = false) }
                onMade(made.id)
            } catch (failure: IOException) {
                _state.update { it.copy(creating = false, createError = failure.message ?: "The document could not be made.") }
            }
        }
    }

    fun forgetCreateError() = _state.update { it.copy(createError = null) }

    private companion object {
        const val SEARCH_PAUSE_MS = 300L
    }
}
