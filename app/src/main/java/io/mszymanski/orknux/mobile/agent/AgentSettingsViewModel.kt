package io.mszymanski.orknux.mobile.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** How long the share slider must be still before its figures are asked for. */
private const val PREVIEW_PAUSE_MS = 150L

data class AgentSettingsState(
    val agent: AgentSettings? = null,
    val edit: AgentEdit? = null,
    val models: List<ModelChoice> = emptyList(),
    val budget: MemoryBudget? = null,
    /** What the grant lists choose from; null until it has been read. */
    val catalogues: Catalogues? = null,
    val loading: Boolean = true,
    val saving: Boolean = false,
    /** Set once a save has gone through, and cleared by the next change. */
    val saved: Boolean = false,
    val deleted: Boolean = false,
    val error: String? = null,
) {
    val changed: Boolean get() = agent != null && edit != null && edit != AgentEdit.of(agent)

    /** Why Save is off, or null when it is on. A refused share is the server's own sentence. */
    val blocked: String? get() = when {
        edit == null -> "Loading"
        edit.name.isBlank() -> "An agent needs a name."
        edit.maxRounds != null && edit.maxRounds !in 2..10000 -> "Tool rounds go from 2 to 10000."
        edit.maxTools != null && edit.maxTools !in 5..1024 -> "Tools carried at once go from 5 to 1024."
        edit.modelId != null && edit.memoryShare != null && budget?.refusal != null -> budget?.refusal
        else -> null
    }
}

class AgentSettingsViewModel(
    private val api: AgentApi,
    private val workspaceId: String,
    private val agentId: String,
) : ViewModel() {
    private val _state = MutableStateFlow(AgentSettingsState())
    val state: StateFlow<AgentSettingsState> = _state.asStateFlow()
    private var previewJob: Job? = null

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val agent = api.agent(agentId)
                if (agent == null) {
                    _state.update { it.copy(loading = false, error = "That agent does not exist, or you do not have access to it.") }
                    return@launch
                }
                _state.update { it.copy(agent = agent, edit = AgentEdit.of(agent), loading = false) }
                preview()
                launch { _state.update { it.copy(models = runCatching { api.models(workspaceId) }.getOrDefault(emptyList())) } }
                launch {
                    val catalogues = api.catalogues(workspaceId, agentId)
                    _state.update { it.copy(catalogues = catalogues) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(loading = false, error = failure.message ?: "Could not load the agent.") }
            }
        }
    }

    fun change(transform: (AgentEdit) -> AgentEdit) {
        val before = _state.value.edit ?: return
        val after = transform(before)
        _state.update { it.copy(edit = after, saved = false) }
        if (after.modelId != before.modelId || after.memoryShare != before.memoryShare) preview()
    }

    fun setOrknux(on: Boolean) = change { Grants.withOrknux(it, on, _state.value.catalogues) }

    fun press(kind: GrantKind, value: String) {
        val catalogues = _state.value.catalogues ?: return
        change { Grants.press(kind, value, it, catalogues) }
    }

    fun pressAll(kind: GrantKind, values: List<String>, grant: Boolean) {
        val catalogues = _state.value.catalogues ?: return
        change { Grants.pressAll(kind, values, grant, it, catalogues) }
    }

    fun discard() {
        val agent = _state.value.agent ?: return
        _state.update { it.copy(edit = AgentEdit.of(agent), saved = false, error = null) }
        preview()
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun save() {
        val held = _state.value
        val agent = held.agent ?: return
        val edit = held.edit ?: return
        if (held.saving || held.blocked != null) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                val saved = api.save(agent, edit)
                _state.update { it.copy(agent = saved, edit = AgentEdit.of(saved), saving = false, saved = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(saving = false, error = failure.message ?: "Could not save the agent.") }
            }
        }
    }

    fun delete() {
        val agent = _state.value.agent ?: return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                api.delete(agent.id)
                _state.update { it.copy(saving = false, deleted = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(saving = false, error = failure.message ?: "Could not delete the agent.") }
            }
        }
    }

    /** The figures under the slider, never worked out here; a failure leaves them off rather than adding an error. */
    private fun preview() {
        val edit = _state.value.edit ?: return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            delay(PREVIEW_PAUSE_MS)
            val share = if (edit.modelId == null) null else edit.memoryShare
            val budget = try {
                api.budget(workspaceId, edit.modelId, share)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                null
            }
            _state.update { it.copy(budget = budget) }
        }
    }
}
