package io.mszymanski.orknux.mobile.task

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.navArgument
import io.mszymanski.orknux.mobile.agent.AgentApi
import io.mszymanski.orknux.mobile.agent.AgentSummary
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.MarkdownText
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import io.mszymanski.orknux.mobile.chat.ThinkingLine
import io.mszymanski.orknux.mobile.chat.ToolLine
import io.mszymanski.orknux.mobile.chat.rememberSafeUriHandler
import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.design.ABOVE_NEW_BUTTON
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.NewButton
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SecondaryButton
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.feed.Centred
import io.mszymanski.orknux.mobile.feed.Feeds
import io.mszymanski.orknux.mobile.feed.ToTop
import io.mszymanski.orknux.mobile.feed.TopBar
import io.mszymanski.orknux.mobile.issue.FilterChip
import io.mszymanski.orknux.mobile.shell.Perspective
import io.mszymanski.orknux.mobile.shell.PerspectiveContext
import io.mszymanski.orknux.mobile.shell.PerspectiveMenu
import kotlinx.coroutines.launch

private const val GRAPH = "tasks"
private const val LIST = "tasks/list"
private const val READ = "tasks/read/{id}"

/** Where one task is drawn; any perspective may go there, as an issue's page does. */
fun taskRoute(id: String) = "tasks/read/$id"

/** AI -> Tasks on the web: an agent given a problem, working at it until it is done. */
val TasksPerspective = Perspective(
    route = GRAPH,
    label = "Tasks",
    icon = OrkIcons.ListChecks,
    module = "ai.tasks",
) { context ->
    navigation(startDestination = LIST, route = GRAPH) {
        composable(LIST) { entry ->
            TaskListScreen(tasksModel(context, entry), onOpen = { context.navController.navigate(taskRoute(it)) }, onPerspective = context.switchTo)
        }
        composable(READ, listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            val id = entry.arguments?.getString("id").orEmpty()
            val model: TaskViewModel = viewModel(factory = viewModelFactory { initializer { TaskViewModel(TaskApi(context.client), id, ChatApi(context.client)) } })
            val session = context.session
            TaskScreen(
                model,
                context.client,
                promptFolded = session.taskPromptFolded,
                onFoldPrompt = { session.taskPromptFolded = it },
                onChat = { workspace, chat -> context.navController.navigate("chat/$workspace/$chat") },
                onBack = { context.navController.popBackStack() },
            )
        }
    }
}

@Composable
private fun tasksModel(context: PerspectiveContext, entry: NavBackStackEntry): TasksViewModel {
    val owner = remember(entry) { context.navController.getBackStackEntry(GRAPH) }
    return viewModel(
        owner,
        factory = viewModelFactory {
            initializer {
                val session = context.session
                TasksViewModel(TaskApi(context.client), ChatApi(context.client), AgentApi(context.client), { session.lastWorkspace }, { session.lastWorkspace = it })
            }
        },
    )
}

/** The states a list is narrowed to, in the order the web's filter has them. */
private val FILTERS = listOf(TaskStatus.WAITING, TaskStatus.RUNNING, TaskStatus.QUEUED, TaskStatus.DONE, TaskStatus.FAILED, TaskStatus.STOPPED)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskListScreen(model: TasksViewModel, onOpen: (String) -> Unit, onPerspective: (Perspective) -> Unit) {
    val state by model.state.collectAsState()
    var starting by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PerspectiveMenu(GRAPH, state.workspace, state.workspaces, model::chooseWorkspace, onPerspective, Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(48.dp))
        }
        HorizontalDivider(color = Ork.border)
        if (starting) {
            StartTaskSheet(
                state.agents,
                state.starting,
                state.startError,
                onDismiss = { starting = false },
                onStart = { agent, prompt -> model.start(agent, prompt) { id -> starting = false; onOpen(id) } },
            )
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OrkField(state.query, model::search, "Search tasks…", leading = OrkIcons.Search)
            state.error?.let { Banner(it) }
        }
        val chips = rememberLazyListState()
        val narrowable = state.since180 && !state.doers.isNullOrEmpty()
        // The agent chip arrives after the rest: brought into view rather than left off to the left.
        LaunchedEffect(narrowable) { if (narrowable) chips.scrollToItem(0) }
        LazyRow(state = chips, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.since180 && !state.doers.isNullOrEmpty()) item(key = "agent") { AgentFilter(state.doers!!, state.agentId, model::chooseAgent) }
            item(key = "all") { FilterChip("All", state.status == null) { model.chooseStatus(null) } }
            items(FILTERS, key = { it.name }) { status ->
                FilterChip(Tasks.label(status), state.status == status, Tasks.colour(status)) { model.chooseStatus(status) }
            }
        }
        HorizontalDivider(color = Ork.border)
        PullToRefreshBox(state.refreshing, { model.refresh(pulled = true) }, Modifier.weight(1f)) {
            val list = rememberLazyListState()
            val tasks = state.tasks
            when {
                tasks == null -> Centred(if (state.error == null) "Loading…" else "")
                tasks.isEmpty() && state.query.isNotBlank() -> Centred("No task is called that.")
                tasks.isEmpty() && state.agentId != null -> Centred("This agent has no such task.")
                tasks.isEmpty() && state.status != null -> Centred("No task is ${Tasks.label(state.status!!).lowercase()}.")
                tasks.isEmpty() -> Centred("No agent has been set a task here yet. The + below sets one.")
                else -> LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 84.dp)) {
                    items(tasks, key = { it.id }) { task ->
                        TaskRow(task) { onOpen(task.id) }
                        HorizontalDivider(color = Ork.border)
                    }
                    if (state.more) item(key = "more") { Centred(if (state.loadingMore) "Loading…" else "", Modifier.fillMaxWidth().height(56.dp)) }
                }
            }
            LaunchedEffect(list, tasks) {
                snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                    .collect { last -> if (tasks != null && last >= tasks.size - 5) model.more() }
            }
            val scope = rememberCoroutineScope()
            val down by remember { derivedStateOf { list.firstVisibleItemIndex >= 3 } }
            ToTop(down, lift = ABOVE_NEW_BUTTON) { scope.launch { list.animateScrollToItem(0) } }
            NewButton("New task", state.workspace != null) { model.forgetStartError(); model.askAgents(); starting = true }
        }
    }
}

/** One task in a list: what it is, who is doing it, and how it is going. */
@Composable
internal fun TaskRow(task: OrkTask, padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp), onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(padding),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).background(Tasks.colour(task.status)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(task.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Tasks.label(task.status), style = MonoLabel, color = Tasks.colour(task.status))
                Text(
                    listOfNotNull(task.agentName, Tasks.turns(task), Feeds.shortAge(task.startedAt ?: task.createdAt).takeIf { it.isNotEmpty() })
                        .joinToString(" · "),
                    style = MonoLabel,
                    color = Ork.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (task.live) {
                task.paused?.let { Text(it.reason, style = MaterialTheme.typography.bodySmall, color = Ork.amber, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Tasks.queued(task)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (task.paused == null) Tasks.doing(task)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Progress(task)
        }
    }
}

/** The agent's estimate of how far it has got, as the web's bar beside a task: percent, and time left while it works. */
@Composable
internal fun Progress(task: OrkTask) {
    val percent = task.progressPercent ?: return
    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.width(96.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Ork.border)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(percent.coerceIn(0, 100) / 100f).background(Ork.accent))
        }
        Text("$percent%", style = MonoLabel, color = Ork.textSecondary)
        Tasks.left(task)?.let { Text(it, style = MonoLabel, color = Ork.textMuted) }
    }
}

/** "Any agent ▾": the list narrowed to one agent's tasks. */
@Composable
private fun AgentFilter(agents: List<io.mszymanski.orknux.mobile.agent.AgentSummary>, chosen: String?, onChoose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip((agents.firstOrNull { it.id == chosen }?.name ?: "Any agent") + " ▾", chosen != null) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            DropdownMenuItem({ Text("Any agent") }, { open = false; onChoose(null) })
            agents.forEach { agent -> DropdownMenuItem({ Text(agent.name) }, { open = false; onChoose(agent.id) }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartTaskSheet(agents: List<AgentSummary>?, starting: Boolean, error: String?, onDismiss: () -> Unit, onStart: (String, String) -> Unit) {
    var prompt by rememberSaveable { mutableStateOf("") }
    var agentId by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    // The only agent there is needs no choosing.
    LaunchedEffect(agents) { if (agentId == null && agents?.size == 1) agentId = agents.first().id }
    val agent = agents?.firstOrNull { it.id == agentId }
    ModalBottomSheet({ if (!starting) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("New task", style = MaterialTheme.typography.titleMedium)
            Text("An agent works at it on its own until it is done, and asks when it needs something.", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
            OrkField(prompt, { prompt = it }, "What should it do?", Modifier.heightIn(min = 120.dp, max = 280.dp), singleLine = false, enabled = !starting)
            Box {
                val shape = RoundedCornerShape(Ork.radius6)
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(Ork.surfaceRaised).border(1.dp, Ork.border, shape)
                        .clickable(enabled = !starting && !agents.isNullOrEmpty(), role = Role.Button) { picking = true }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(OrkIcons.Bot, null, Modifier.size(16.dp), tint = Ork.textMuted)
                    Spacer(Modifier.size(8.dp))
                    Text(
                        when {
                            agents == null -> "Loading the agents…"
                            agents.isEmpty() -> "This workspace has no agent to give it to."
                            else -> agent?.name ?: "Choose the agent…"
                        },
                        Modifier.weight(1f),
                        color = if (agent != null) Ork.textPrimary else Ork.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(OrkIcons.ChevronDown, null, Modifier.size(16.dp), tint = Ork.textMuted)
                }
                DropdownMenu(picking, { picking = false }, containerColor = Ork.surfaceRaised) {
                    agents.orEmpty().forEach { one ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(one.name)
                                    one.modelName?.let { Text(it, style = MonoLabel, color = Ork.textMuted) }
                                }
                            },
                            trailingIcon = { if (one.id == agentId) Icon(OrkIcons.Check, "Chosen", Modifier.size(14.dp), tint = Ork.accent) },
                            onClick = { picking = false; agentId = one.id },
                        )
                    }
                }
            }
            error?.let { Banner(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Cancel", onDismiss, Modifier.weight(1f), enabled = !starting)
                PrimaryButton(
                    if (starting) "Starting…" else "Start",
                    { agentId?.let { onStart(it, prompt) } },
                    Modifier.weight(1f),
                    enabled = !starting && prompt.isNotBlank() && agentId != null,
                )
            }
        }
    }
}

// One task.

@Composable
private fun TaskScreen(
    model: TaskViewModel,
    client: OrknuxClient,
    promptFolded: Boolean,
    onFoldPrompt: (Boolean) -> Unit,
    onChat: (workspaceId: String, chatId: String) -> Unit,
    onBack: () -> Unit,
) {
    var continuing by remember { mutableStateOf(false) }
    var folded by remember { mutableStateOf(promptFolded) }
    val state by model.state.collectAsState()
    LifecycleResumeEffect(Unit) {
        model.watch()
        onPauseOrDispose { model.unwatch() }
    }
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }
    var menu by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val links = rememberSafeUriHandler()
    val task = state.task
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(task?.title ?: "Task", onBack) {
            if (task != null) {
                Box {
                    OrkIconButton(OrkIcons.ChevronDown, "More", { menu = true }, iconSize = 18.dp)
                    DropdownMenu(menu, { menu = false }, containerColor = Ork.surfaceRaised) {
                        DropdownMenuItem({ Text("Open on the web") }, { menu = false; links.openUri(Tasks.webAddress(client.base, task)) })
                        // As the web offers it: once it has stopped, or while it waits for its person.
                        if (task.sessionId != null && (!task.live || task.status == TaskStatus.WAITING)) {
                            DropdownMenuItem({ Text("Continue in chat") }, { menu = false; continuing = true })
                        }
                        if (task.live) DropdownMenuItem({ Text("Stop", color = Ork.danger) }, { menu = false; model.stop() })
                        else DropdownMenuItem({ Text("Delete", color = Ork.danger) }, { menu = false; deleting = true })
                    }
                }
            }
        }
        when {
            state.missing -> Centred("This task is gone, or not one you can see.")
            task == null -> Centred(state.error ?: "Loading…")
            else -> Box(Modifier.weight(1f).fillMaxWidth()) {
              val list = rememberLazyListState()
              var oldestFirst by rememberSaveable { mutableStateOf(false) }
              val scope = rememberCoroutineScope()
              LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item(key = "head") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(task.title, style = MaterialTheme.typography.titleLarge)
                        // One line that wraps as words do, its state in its colour.
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = Tasks.colour(task.status))) { append(Tasks.label(task.status)) }
                                Tasks.summary(task).takeIf { it.isNotEmpty() }?.let { append(" · $it") }
                            },
                            style = MonoLabel,
                            color = Ork.textMuted,
                        )
                        state.spent?.let { Text(it, style = MonoLabel, color = Ork.textMuted) }
                        if (task.live) {
                            task.paused?.let { Text("Paused - ${it.reason}", style = MaterialTheme.typography.bodyMedium, color = Ork.amber) }
                            Tasks.queued(task)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary) }
                        }
                        Progress(task)
                        task.progressNote?.takeIf { it.isNotBlank() && task.progressPercent != null }?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary)
                        }
                        if (task.live && task.paused == null) Tasks.doing(task)?.let { Text("Now: $it", style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        task.endedBecause?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary) }
                    }
                }
                state.error?.let { error -> item(key = "error") { Banner(error) } }
                task.open?.let { request -> item(key = "asks") { Waiting(request, state.busy, model, client.base) } }
                task.outcome?.takeIf { it.isNotBlank() }?.let { outcome ->
                    item(key = "outcome") { Block("What came of it") { MarkdownText(outcome, client.base) } }
                }
                item(key = "prompt") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider(color = Ork.border)
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius4))
                                .clickable(onClickLabel = if (folded) "Show the whole prompt" else "Fold the prompt") { folded = !folded; onFoldPrompt(folded) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionLabel("Prompt")
                            Spacer(Modifier.weight(1f))
                            Text(if (folded) "Show ▾" else "Fold ▴", style = MonoLabel, color = Ork.accent)
                        }
                        // Folded, its first lines as plain text: enough to know which task this is.
                        if (folded) Text(task.prompt.lines().filter(String::isNotBlank).joinToString(" "), style = MaterialTheme.typography.bodyMedium, color = Ork.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        else MarkdownText(task.prompt, client.base)
                    }
                }
                val decided = task.requests.filter { it.decision != null }
                if (decided.isNotEmpty()) {
                    item(key = "decided") {
                        Block("What it asked") {
                            decided.forEach { request ->
                                Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    MarkdownText(request.asks, client.base)
                                    Text(Tasks.decided(request), style = MonoLabel, color = Ork.textMuted)
                                }
                            }
                        }
                    }
                }
                if (task.messages.isNotEmpty()) {
                    item(key = "said") {
                        Block("What it was told") {
                            task.messages.forEach { message ->
                                Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(message.body, style = MaterialTheme.typography.bodyMedium, color = Ork.textBody)
                                    Text(
                                        listOfNotNull(message.saidBy, Feeds.shortAge(message.sentAt).takeIf { it.isNotEmpty() }, if (message.readAt == null) "not read yet" else "read")
                                            .joinToString(" · "),
                                        style = MonoLabel,
                                        color = if (message.readAt == null) Ork.amber else Ork.textMuted,
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "log") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("WHAT IT DID", Modifier.weight(1f), style = MonoLabel, color = Ork.textSecondary)
                        if (state.log.isNotEmpty()) {
                            Text("${state.log.size} lines", style = MonoLabel, color = Ork.textMuted)
                            // The web's: newest first, which is what a task is opened for; a tap turns it round.
                            Text(
                                if (oldestFirst) "Oldest first ↑" else "Newest first ↓",
                                Modifier.padding(start = 8.dp).clip(RoundedCornerShape(Ork.radius4)).clickable { oldestFirst = !oldestFirst }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                style = MonoLabel,
                                color = Ork.accent,
                            )
                        }
                    }
                }
                if (state.log.isEmpty()) {
                    item(key = "log-none") {
                        Text(
                            if (task.sessionId == null) "Nothing yet: it has not started." else "Nothing has happened yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Ork.textMuted,
                        )
                    }
                }
                if (oldestFirst && state.logTotal > state.log.size) {
                    item(key = "log-earlier") {
                        Text(
                            "${state.logTotal - state.log.size} older lines are on the web, under Open on the web.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Ork.textMuted,
                        )
                    }
                }
                items(if (oldestFirst) state.log else state.log.asReversed(), key = { "log-${it.id}" }) { line -> LogLineView(line, client.base, still = task.live) }
                if (!oldestFirst && state.logTotal > state.log.size) {
                    item(key = "log-earlier-end") {
                        Text(
                            "${state.logTotal - state.log.size} older lines are on the web, under Open on the web.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Ork.textMuted,
                        )
                    }
                }
              }
              // What it did last is at the bottom, under the prompt and the log: the way there in one tap.
              val more by remember { derivedStateOf { list.canScrollForward } }
              // Just above the composer, which already stands clear of the navigation bar.
              ToTop(more, down = true, insets = task.open != null) { scope.launch { Tasks.toEnd(list) } }
            }
        }
        if (task != null && task.open == null) {
            Composer(if (task.live) "Tell it something…" else "Ask it to carry on…", state.busy) { text, sent -> model.say(text, sent) }
        }
    }
    if (continuing && task != null) {
        ConfirmDialog(
            "Continue in a shared chat",
            "What you say is written into this session, and everybody in the workspace can read it: ${task.title}" +
                if (task.status == TaskStatus.WAITING) "\n\nThe task is stopped first, since it is waiting for you." else "",
            "Continue",
            danger = false,
            onConfirm = { continuing = false; model.continueInChat(onChat) },
            onDismiss = { continuing = false },
        )
    }
    if (deleting) {
        ConfirmDialog(
            "Delete this task?",
            "It goes with everything it did. What it made elsewhere stays.",
            "Delete",
            onConfirm = { deleting = false; model.delete() },
            onDismiss = { deleting = false },
        )
    }
}

/** What a parked task stopped for, and the answer it needs to carry on. */
@Composable
private fun Waiting(request: TaskRequest, busy: Boolean, model: TaskViewModel, base: String) {
    val shape = RoundedCornerShape(Ork.radius8)
    var answer by rememberSaveable(request.id) { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Ork.amberSoft).border(1.dp, Ork.amber.copy(alpha = 0.4f), shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(if (request.kind == "QUESTION") "IT ASKS" else "IT ASKS FOR PERMISSION", style = MonoLabel, color = Ork.amber)
        if (request.kind != "QUESTION") Text(Tasks.capability(request).replaceFirstChar(Char::uppercase), style = MonoLabel, color = Ork.textSecondary)
        // Markdown, as the web draws it from 1.7.0.
        MarkdownText(request.asks, base)
        if (request.kind == "QUESTION") {
            OrkField(answer, { answer = it }, "Your answer…", Modifier.heightIn(max = 160.dp), singleLine = false, enabled = !busy)
            PrimaryButton("Answer", { model.answer(request.id, answer) { answer = "" } }, Modifier.fillMaxWidth(), enabled = !busy && answer.isNotBlank())
        } else {
            Text("Only for this task, and only what it asked for.", style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Refuse", { model.refuse(request.id) }, Modifier.weight(1f), enabled = !busy, color = Ork.danger)
                PrimaryButton("Allow", { model.approve(request.id) }, Modifier.weight(1f), enabled = !busy)
            }
        }
    }
}

@Composable
private fun Block(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = Ork.border)
        SectionLabel(title)
        content()
    }
}

@Composable
private fun Composer(placeholder: String, sending: Boolean, onSend: (String, () -> Unit) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Column {
        HorizontalDivider(color = Ork.border)
        Row(
            Modifier.fillMaxWidth().background(Ork.surface).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).navigationBarsPadding(),
            verticalAlignment = Alignment.Bottom,
        ) {
            OrkField(text, { text = it }, placeholder, Modifier.weight(1f).heightIn(max = 160.dp), singleLine = false, enabled = !sending)
            OrkIconButton(OrkIcons.Send, "Send it to the task", { onSend(text) { text = "" } }, tint = Ork.accent, enabled = text.isNotBlank() && !sending)
        }
    }
}

/** The words and colours a task is drawn with, as the web draws them. */
object Tasks {
    /**
     * What it has spent, in the words the web's task page uses: "19,383,678 tokens (16,299,530 cached) · $0.8300".
     * The money only where a model carried a price, with a "+" where some calls had none; null before anything was spent.
     */
    fun spent(spend: TaskSpend): String? {
        val tokens = (spend.inputTokens + spend.outputTokens).toLong()
        if (tokens == 0L) return null
        val cached = spend.cachedInputTokens.toLong()
        val count = if (cached > 0) "${grouped(tokens)} tokens (${grouped(cached)} cached)" else "${grouped(tokens)} tokens"
        val cost = spend.cost?.toDoubleOrNull()?.takeIf { it > 0 } ?: return count
        return "$count · ${money(cost)}${if (spend.partlyUnpriced) "+" else ""}"
    }

    private fun grouped(count: Long): String = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(count)

    /** The web's: cents from a dollar up, four places below, and what four places cannot show said in words. */
    fun money(cost: Double): String = when {
        cost < 0.0001 -> "under $0.0001"
        cost >= 1 -> "$" + java.text.DecimalFormat("#,##0.00", java.text.DecimalFormatSymbols(java.util.Locale.US)).format(cost)
        else -> "$" + String.format(java.util.Locale.US, "%.4f", cost)
    }

    /**
     * To the very end of [list]. One jump is not enough: lines not drawn yet are guessed at, and markdown and
     * coloured code grow once they are, so the end moves after the jump. It goes on until nothing is left below.
     */
    suspend fun toEnd(list: LazyListState) {
        list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
        repeat(20) {
            if (!list.canScrollForward) return
            list.scrollBy(list.layoutInfo.viewportSize.height.toFloat())
            withFrameNanos { }
        }
    }

    /** Who a log line is from, in the web's words; an agent's own line is its name. */
    fun speaker(line: LogLine): String = when (line.kind) {
        "AGENT" -> line.actor
        "USER" -> "Asked"
        "AGENT_DETAILS" -> "Agent details"
        "TOOL" -> "Tool"
        else -> "Note"
    }

    fun label(status: TaskStatus): String = when (status) {
        TaskStatus.QUEUED -> "Queued"
        TaskStatus.RUNNING -> "Running"
        TaskStatus.WAITING -> "Waiting for you"
        TaskStatus.DONE -> "Done"
        TaskStatus.FAILED -> "Failed"
        TaskStatus.STOPPED -> "Stopped"
        TaskStatus.OTHER -> "Unknown"
    }

    fun colour(status: TaskStatus): Color = when (status) {
        TaskStatus.QUEUED -> Ork.textSecondary
        TaskStatus.RUNNING -> Ork.accent
        TaskStatus.WAITING -> Ork.amber
        TaskStatus.DONE -> Color(0xFF34D399)
        TaskStatus.FAILED -> Ork.danger
        TaskStatus.STOPPED, TaskStatus.OTHER -> Ork.textMuted
    }

    /** "12/40 turns"; nothing before it has any to count. */
    fun turns(task: OrkTask): String? = if (task.turnsAllowed > 0) "${task.turnsSpent}/${task.turnsAllowed} turns" else null

    /** 45s, 12m, 2h, 1h 30m. */
    fun duration(seconds: Int): String = when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m"
        seconds % 3600 / 60 == 0 -> "${seconds / 3600}h"
        else -> "${seconds / 3600}h ${seconds % 3600 / 60}m"
    }

    /** "about 12 min left", "about 2 hr left" or "overdue", while it works and has said when it expects to finish. */
    fun left(task: OrkTask, now: java.time.Instant = java.time.Instant.now()): String? {
        if (task.status != TaskStatus.RUNNING && task.status != TaskStatus.QUEUED) return null
        val end = task.expectedFinishAt?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() } ?: return null
        val minutes = Math.ceil((end.toEpochMilli() - now.toEpochMilli()) / 60_000.0).toLong()
        return when {
            minutes <= 0 -> "overdue"
            minutes < 60 -> "about $minutes min left"
            else -> "about ${Math.ceil(minutes / 60.0).toLong()} hr left"
        }
    }

    /** Where a queued task stands while it waits for a place: "2nd in line - every agent turn is taken". */
    fun queued(task: OrkTask): String? {
        if (task.status != TaskStatus.QUEUED) return null
        val place = task.queuePosition?.let { "${ordinal(it)} in line" }
        return listOfNotNull(place, task.queuedBecause?.takeIf { it.isNotBlank() }).joinToString(" - ").ifEmpty { null }
    }

    private fun ordinal(n: Int): String = "$n" + when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }

    /** What a working task is doing now: the newest line of its session, as an issue's task list shows it. */
    fun doing(task: OrkTask): String? {
        val last = task.lastActivity ?: return null
        val text = last.text?.lines()?.firstOrNull { it.isNotBlank() }?.trim()
        return when {
            last.kind == "TOOL" -> listOfNotNull("Calling ${last.actor}", text).joinToString(": ")
            text != null -> "${last.actor}: $text"
            else -> null
        }
    }

    /** "Handover summariser · 40/40 turns · 0s of 2h · started 4min ago", as the web's line under the title. */
    fun summary(task: OrkTask, now: java.time.Instant = java.time.Instant.now()): String = listOfNotNull(
        task.agentName,
        turns(task),
        if (task.secondsAllowed > 0) "${duration(task.workedSeconds)} of ${duration(task.secondsAllowed)}" else null,
        Feeds.shortAge(task.startedAt ?: task.createdAt, now).takeIf { it.isNotEmpty() }?.let { if (it == "now") "started just now" else "started $it ago" },
    ).joinToString(" · ")

    /** What a permission is for, as somebody deciding would read it. */
    fun capability(request: TaskRequest): String {
        val what = when (request.capability) {
            "ORKNUX" -> "Orknux access"
            "TOOL" -> "a tool"
            "MCP_SERVER" -> "an MCP server"
            "SKILL_CATALOG" -> "a skill catalog"
            "MEMORY_CATALOG" -> "a memory catalog"
            null -> "something"
            else -> request.capability.lowercase().replace('_', ' ')
        }
        return request.subject?.takeIf { it.isNotBlank() }?.let { "$what: $it" } ?: what
    }

    /** "Allowed by alice", "Answered by alice: weekly". */
    fun decided(request: TaskRequest): String {
        val by = request.decidedBy?.let { " by $it" }.orEmpty()
        return when (request.decision) {
            "GRANTED" -> "Allowed$by"
            "REFUSED" -> "Refused$by"
            "ANSWERED" -> "Answered$by" + (request.answer?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
            else -> "Waiting"
        }
    }

    /** The page the web draws it on, with every step it took. */
    fun webAddress(base: String, task: OrkTask): String = "${base.trimEnd('/')}/workspace/${task.workspaceId}/tasks/${task.id}"
}

/** One line of what it did, drawn as the web's task page draws it. */
@Composable
private fun LogLineView(line: LogLine, base: String, still: Boolean) {
    when (line.kind) {
        "TOOL" -> ToolLine(line.actor, line.content.orEmpty(), line.result, running = still && line.result == null)
        // Still being thought only while the task is going: a process that died mid-thought leaves a line that never settled.
        "THINKING" -> ThinkingLine(line.content.orEmpty(), line.millis?.toLong(), running = still && line.millis == null)
        else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Tasks.speaker(line), style = MonoLabel, color = if (line.kind == "AGENT") Ork.accent else Ork.textSecondary)
                if (line.kind != "AGENT") Text(line.actor, Modifier.weight(1f, fill = false), style = MonoLabel, color = Ork.textMuted, maxLines = 1)
                Text(Feeds.shortAge(line.at), style = MonoLabel, color = Ork.textMuted)
            }
            val details = line.agentDetails
            when {
                line.kind == "AGENT_DETAILS" && details != null ->
                    Text(listOfNotNull(details.agent, details.model?.let { "on $it" }).joinToString(" "), style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary)
                line.kind == "AGENT_DETAILS" -> Unit
                !line.content.isNullOrBlank() -> MarkdownText(line.content, base)
            }
        }
    }
}
