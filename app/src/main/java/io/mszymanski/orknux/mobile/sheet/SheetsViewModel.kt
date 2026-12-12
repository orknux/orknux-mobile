package io.mszymanski.orknux.mobile.sheet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.Workspace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

data class SheetsState(
    val workspaces: List<Workspace> = emptyList(),
    val workspace: Workspace? = null,
    /** Null while loading. */
    val sheets: List<Sheet>? = null,
    val query: String = "",
    val refreshing: Boolean = false,
    val error: String? = null,
    val open: OpenSheet = OpenSheet(),
    /** A new sheet on its way to the server, and why the last one did not get there. */
    val creating: Boolean = false,
    val createError: String? = null,
) {
    val listed: List<Sheet>? get() = sheets?.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
}

/** The sheet on screen. */
data class OpenSheet(
    val id: String? = null,
    val sheet: Sheet? = null,
    val tabs: List<SheetTab> = emptyList(),
    val tab: Int = 0,
    val error: String? = null,
    /** The cell being changed, by address, and what is typed so far. */
    val editing: String? = null,
    val typed: String = "",
    val saving: Boolean = false,
    val saveError: String? = null,
)

/** Design -> Sheets on the web: the workspace's sheets, each one's tabs as a grid, and a cell changed at a time. */
class SheetsViewModel(
    private val api: SheetApi,
    private val chats: ChatApi,
    private val rememberedWorkspace: () -> String?,
    private val rememberWorkspace: (String) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(SheetsState())
    val state: StateFlow<SheetsState> = _state.asStateFlow()

    fun refresh(pulled: Boolean = false) {
        viewModelScope.launch {
            if (pulled) _state.update { it.copy(refreshing = true) }
            try {
                val workspaces = chats.workspaces()
                val wanted = rememberedWorkspace()
                val chosen = workspaces.firstOrNull { it.id == wanted } ?: workspaces.firstOrNull()
                if (chosen?.id != _state.value.workspace?.id) _state.update { it.copy(sheets = null, query = "") }
                _state.update { it.copy(workspaces = workspaces, workspace = chosen, error = null) }
                val sheets = chosen?.let { api.sheets(it.id) }.orEmpty()
                _state.update { it.copy(sheets = sheets) }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The sheets could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    fun chooseWorkspace(workspace: Workspace) {
        rememberWorkspace(workspace.id)
        _state.update { it.copy(workspace = workspace, sheets = null, query = "", error = null) }
        viewModelScope.launch {
            try {
                val sheets = api.sheets(workspace.id)
                if (_state.value.workspace?.id == workspace.id) _state.update { it.copy(sheets = sheets) }
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The sheets could not be read.") }
            }
        }
    }

    fun search(query: String) = _state.update { it.copy(query = query) }

    /** Reads the sheet again, keeping the tab chosen where it is still there. */
    /** Makes an empty sheet, then hands its id to [onMade] to be opened. */
    fun create(name: String, onMade: (String) -> Unit) {
        val workspace = _state.value.workspace ?: return
        _state.update { it.copy(creating = true, createError = null) }
        viewModelScope.launch {
            try {
                val made = api.create(workspace.id, name)
                _state.update { it.copy(creating = false) }
                onMade(made.id)
            } catch (failure: IOException) {
                _state.update { it.copy(creating = false, createError = failure.message ?: "The sheet could not be made.") }
            }
        }
    }

    fun forgetCreateError() = _state.update { it.copy(createError = null) }

    fun open(id: String) {
        val keepTab = if (_state.value.open.id == id) _state.value.open.tab else 0
        _state.update { it.copy(open = if (it.open.id == id) it.open.copy(error = null) else OpenSheet(id = id)) }
        viewModelScope.launch {
            try {
                val sheet = api.sheet(id)
                if (sheet == null) {
                    _state.update { it.copy(open = it.open.copy(error = "This sheet is gone.")) }
                } else {
                    show(sheet, keepTab)
                }
            } catch (failure: IOException) {
                _state.update { it.copy(open = it.open.copy(error = failure.message ?: "The sheet could not be read.")) }
            }
        }
    }

    private fun show(sheet: Sheet, tab: Int) {
        val tabs = Workbooks.tabs(sheet)
        _state.update { it.copy(open = it.open.copy(sheet = sheet, tabs = tabs, tab = tab.coerceIn(0, (tabs.size - 1).coerceAtLeast(0)), error = null)) }
    }

    fun chooseTab(tab: Int) = _state.update { it.copy(open = it.open.copy(tab = tab)) }

    fun edit(address: String) {
        val open = _state.value.open
        val typed = open.tabs.getOrNull(open.tab)?.cells?.get(address).orEmpty()
        _state.update { it.copy(open = open.copy(editing = address, typed = typed, saveError = null)) }
    }

    fun type(text: String) = _state.update { it.copy(open = it.open.copy(typed = text)) }

    fun stopEditing() = _state.update { it.copy(open = it.open.copy(editing = null, typed = "", saveError = null)) }

    /**
     * The one cell written into the workbook as it was read, and saved against its revision. Refused because it was
     * saved elsewhere meanwhile, the sheet is read again and the editor stays open, so saving again changes this cell
     * in what is there now rather than writing over the rest.
     */
    fun save() {
        val open = _state.value.open
        val sheet = open.sheet ?: return
        val address = open.editing ?: return
        if (open.saving) return
        _state.update { it.copy(open = it.open.copy(saving = true, saveError = null)) }
        viewModelScope.launch {
            try {
                val saved = api.save(sheet.id, Workbooks.withCell(sheet.workbook, open.tab, address, open.typed), sheet.revision)
                show(saved, open.tab)
                _state.update { it.copy(open = it.open.copy(editing = null, typed = "", saving = false)) }
            } catch (failure: IOException) {
                _state.update { it.copy(open = it.open.copy(saving = false, saveError = failure.message ?: "The cell could not be saved.")) }
                runCatching { api.sheet(sheet.id) }.getOrNull()?.let { show(it, open.tab) }
            }
        }
    }
}
