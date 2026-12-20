package io.mszymanski.orknux.mobile.agent

import io.mszymanski.orknux.mobile.design.AgentFace
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.navArgument
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.Workspace
import io.mszymanski.orknux.mobile.design.AvatarIcon
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.design.Tag
import io.mszymanski.orknux.mobile.shell.Perspective
import io.mszymanski.orknux.mobile.shell.PerspectiveMenu
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

private const val LIST = "agents/list"

/** Set on an entry whose agent was saved or deleted, so it reads its agents again. */
const val AGENT_SAVED = "agentSaved"

/** The route of one agent's settings, which a chat opens too. */
fun agentSettingsRoute(workspaceId: String, agentId: String) = "agents/$workspaceId/$agentId"

/** The workspace's agents, each opening its settings: the web's Agents page. */
val AgentsPerspective = Perspective(
    route = "agents",
    label = "Agents",
    icon = OrkIcons.Bot,
    module = "ai.agents",
) { context ->
    navigation(startDestination = LIST, route = "agents") {
        composable(LIST) { entry ->
            val chats = remember(context.client) { ChatApi(context.client) }
            val api = remember(context.client) { AgentApi(context.client) }
            val model: AgentListViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { AgentListViewModel(chats, api, { context.session.lastWorkspace }) { context.session.lastWorkspace = it } }
                },
            )
            AgentListScreen(model, context.switchTo) { workspace, agent -> context.navController.navigate(agentSettingsRoute(workspace, agent)) }
        }
        composable(
            "agents/{workspace}/{agent}",
            listOf(navArgument("workspace") { type = NavType.StringType }, navArgument("agent") { type = NavType.StringType }),
        ) { entry ->
            val workspace = entry.arguments?.getString("workspace").orEmpty()
            val agent = entry.arguments?.getString("agent").orEmpty()
            val api = remember(context.client) { AgentApi(context.client) }
            val model: AgentSettingsViewModel = viewModel(
                factory = viewModelFactory { initializer { AgentSettingsViewModel(api, workspace, agent) } },
            )
            val tell = { context.navController.previousBackStackEntry?.savedStateHandle?.set(AGENT_SAVED, System.currentTimeMillis()) }
            AgentSettingsScreen(
                model,
                onSaved = { tell() },
                onDeleted = { tell(); context.navController.popBackStack() },
                onBack = { context.navController.popBackStack() },
            )
        }
    }
}

data class AgentListState(
    val workspaces: List<Workspace> = emptyList(),
    val workspace: Workspace? = null,
    val agents: List<AgentSummary>? = null,
    val refreshing: Boolean = false,
    val error: String? = null,
)

class AgentListViewModel(
    private val chats: ChatApi,
    private val api: AgentApi,
    private val rememberedWorkspace: () -> String?,
    private val rememberWorkspace: (String) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(AgentListState())
    val state: StateFlow<AgentListState> = _state.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                val workspaces = chats.workspaces()
                val wanted = rememberedWorkspace()
                val chosen = workspaces.firstOrNull { it.id == wanted } ?: workspaces.firstOrNull()
                val agents = chosen?.let { api.agents(it.id) }.orEmpty()
                _state.update { it.copy(workspaces = workspaces, workspace = chosen, agents = agents, error = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The agents could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    fun chooseWorkspace(workspace: Workspace) {
        rememberWorkspace(workspace.id)
        _state.update { it.copy(workspace = workspace, agents = null) }
        refresh()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentListScreen(model: AgentListViewModel, onPerspective: (Perspective) -> Unit, onOpen: (workspaceId: String, agentId: String) -> Unit) {
    val state by model.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            PerspectiveMenu("agents", state.workspace, state.workspaces, model::chooseWorkspace, onPerspective)
            Spacer(Modifier.weight(1f))
        }
        HorizontalDivider(color = Ork.border)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OrkField(query, { query = it }, "Search agents…", leading = OrkIcons.Search)
            state.error?.let { Banner(it) }
        }
        PullToRefreshBox(state.refreshing, model::refresh, Modifier.weight(1f)) {
            val agents = state.agents
            val found = agents?.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }.orEmpty()
            when {
                agents == null -> Centred(if (state.error == null) "Loading…" else "")
                agents.isEmpty() -> Centred("This workspace has no agents yet. They are made on the web.")
                found.isEmpty() -> Centred("No agent is called that.")
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(found, key = { it.id }) { agent ->
                        AgentRow(agent) { state.workspace?.let { onOpen(it.id, agent.id) } }
                        HorizontalDivider(color = Ork.border)
                    }
                }
            }
        }
    }
}

@Composable
private fun Centred(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Ork.textMuted)
    }
}

@Composable
private fun AgentRow(agent: AgentSummary, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AgentFace(agent.providerType)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(agent.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!agent.enabled) Tag("Disabled", Ork.textSecondary, Ork.surfaceHover)
            }
            Text(
                agent.modelName ?: "No model",
                style = MaterialTheme.typography.bodySmall,
                color = if (agent.modelName == null) Ork.amber else Ork.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            agent.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(OrkIcons.ChevronDown, null, Modifier.size(16.dp).rotate(-90f), tint = Ork.textMuted)
    }
}
