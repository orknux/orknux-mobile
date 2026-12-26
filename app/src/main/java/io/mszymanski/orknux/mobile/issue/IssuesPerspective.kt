package io.mszymanski.orknux.mobile.issue

import io.mszymanski.orknux.mobile.design.AgentFace
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.MarkdownText
import io.mszymanski.orknux.mobile.chat.rememberSafeUriHandler
import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.design.ABOVE_NEW_BUTTON
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.NewButton
import io.mszymanski.orknux.mobile.design.NewItemSheet
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.design.TextDialog
import io.mszymanski.orknux.mobile.design.UserAvatar
import io.mszymanski.orknux.mobile.feed.Centred
import io.mszymanski.orknux.mobile.feed.Feeds
import io.mszymanski.orknux.mobile.feed.ToTop
import io.mszymanski.orknux.mobile.feed.TopBar
import io.mszymanski.orknux.mobile.shell.Perspective
import io.mszymanski.orknux.mobile.shell.PerspectiveContext
import io.mszymanski.orknux.mobile.shell.PerspectiveMenu
import io.mszymanski.orknux.mobile.task.TaskRow
import io.mszymanski.orknux.mobile.task.taskRoute
import kotlinx.coroutines.launch

private const val GRAPH = "issues"
private const val LIST = "issues/list"
private const val READ = "issues/read/{workspace}/{number}"
private const val BOARDS = "issues/boards/{workspace}"

/** Where one issue is drawn: by its workspace and the number people say. */
fun issueRoute(workspaceId: String, number: Int) = "issues/read/$workspaceId/$number"

/** Workspace -> Issues on the web: what is wrong with the workspace's work, and who is looking at it. */
val IssuesPerspective = Perspective(
    route = GRAPH,
    label = "Issues",
    icon = OrkIcons.Alert,
    module = "workspace.issues",
) { context ->
    navigation(startDestination = LIST, route = GRAPH) {
        composable(LIST) { entry ->
            IssueListScreen(
                issuesModel(context, entry),
                onOpen = { workspace, number -> context.navController.navigate(issueRoute(workspace, number)) },
                onBoards = { workspace -> context.navController.navigate("issues/boards/$workspace") },
                onPerspective = context.switchTo,
            )
        }
        composable(BOARDS, listOf(navArgument("workspace") { type = NavType.StringType })) { entry ->
            val workspace = entry.arguments?.getString("workspace").orEmpty()
            val session = context.session
            val model: BoardsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        BoardsViewModel(BoardApi(context.client), IssueApi(context.client), workspace, { session.lastBoard(workspace) }, { session.rememberBoard(workspace, it) })
                    }
                },
            )
            BoardsScreen(
                model,
                context.client.base,
                onIssue = { context.navController.navigate(issueRoute(workspace, it)) },
                onBack = { context.navController.popBackStack() },
            )
        }
        composable(
            READ,
            listOf(navArgument("workspace") { type = NavType.StringType }, navArgument("number") { type = NavType.IntType }),
        ) { entry ->
            val workspace = entry.arguments?.getString("workspace").orEmpty()
            val number = entry.arguments?.getInt("number") ?: 0
            val model: IssueViewModel = viewModel(factory = viewModelFactory { initializer { IssueViewModel(IssueApi(context.client), workspace, number) } })
            IssueScreen(
                model,
                context.client,
                onIssue = { context.navController.navigate(issueRoute(workspace, it)) },
                onTask = { context.navController.navigate(taskRoute(it)) },
                onBack = { context.navController.popBackStack() },
            )
        }
    }
}

@Composable
private fun issuesModel(context: PerspectiveContext, entry: NavBackStackEntry): IssuesViewModel {
    val owner = remember(entry) { context.navController.getBackStackEntry(GRAPH) }
    return viewModel(
        owner,
        factory = viewModelFactory {
            initializer {
                val session = context.session
                IssuesViewModel(IssueApi(context.client), ChatApi(context.client), { session.lastWorkspace }, { session.lastWorkspace = it })
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IssueListScreen(model: IssuesViewModel, onOpen: (String, Int) -> Unit, onBoards: (String) -> Unit, onPerspective: (Perspective) -> Unit) {
    val state by model.state.collectAsState()
    var making by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PerspectiveMenu(GRAPH, state.workspace, state.workspaces, model::chooseWorkspace, onPerspective, Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(48.dp))
            state.workspace?.let { workspace -> TextButton({ onBoards(workspace.id) }) { Text("Boards", color = Ork.accent) } }
        }
        HorizontalDivider(color = Ork.border)
        if (making) {
            NewItemSheet(
                "New issue",
                "What is wrong",
                state.creating,
                state.createError,
                onDismiss = { making = false },
                onCreate = { title -> model.create(title) { workspace, number -> making = false; onOpen(workspace, number) } },
                note = "Describe it, label it and assign it once it is filed.",
            )
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OrkField(state.query, model::search, "Search issues…", leading = OrkIcons.Search)
            state.error?.let { Banner(it) }
        }
        if (state.statuses.isNotEmpty()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.projects.size > 1) item(key = "project") { ProjectFilter(state.projects, state.project, model::chooseProject) }
                item(key = "all") { FilterChip("All", state.status == null) { model.chooseStatus(null) } }
                items(state.statuses, key = { it.key }) { status ->
                    FilterChip(status.label, state.status == status.key, Issues.colour(status)) { model.chooseStatus(status.key) }
                }
            }
        } else {
            Spacer(Modifier.height(10.dp))
        }
        HorizontalDivider(color = Ork.border)
        PullToRefreshBox(state.refreshing, { model.refresh(pulled = true) }, Modifier.weight(1f)) {
            val list = rememberLazyListState()
            val issues = state.issues
            when {
                issues == null -> Centred(if (state.error == null) "Loading…" else "")
                issues.isEmpty() && state.query.isNotBlank() -> Centred("No issue holds those words.")
                issues.isEmpty() && state.status != null -> Centred("No issue is in that state.")
                issues.isEmpty() && state.project != null -> Centred("Nothing is wrong in this project. The + below files an issue in it.")
                issues.isEmpty() -> Centred("Nothing is wrong yet. The + below files an issue.")
                else -> LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 84.dp)) {
                    items(issues, key = { it.id }) { issue ->
                        IssueRow(issue, state.statuses) { onOpen(issue.workspaceId.ifEmpty { state.workspace?.id.orEmpty() }, issue.number) }
                        HorizontalDivider(color = Ork.border)
                    }
                    if (state.more) item(key = "more") { Centred(if (state.loadingMore) "Loading…" else "", Modifier.fillMaxWidth().height(56.dp)) }
                }
            }
            // The next page as the end comes into view.
            LaunchedEffect(list, issues) {
                snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                    .collect { last -> if (issues != null && last >= issues.size - 5) model.more() }
            }
            val scope = rememberCoroutineScope()
            val down by remember { derivedStateOf { list.firstVisibleItemIndex >= 3 } }
            ToTop(down, lift = ABOVE_NEW_BUTTON) { scope.launch { list.animateScrollToItem(0) } }
            NewButton("New issue", state.workspace != null) { model.forgetCreateError(); making = true }
        }
    }
}

@Composable
internal fun FilterChip(label: String, selected: Boolean, dot: Color? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Ork.radius6)
    Row(
        Modifier.clip(shape).background(if (selected) Ork.accentSoft else Ork.surfaceRaised)
            .border(1.dp, if (selected) Ork.accent else Ork.border, shape)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dot != null) Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) Ork.textPrimary else Ork.textSecondary)
    }
}

/** Which project's issues are listed: every one, or one of them. */
@Composable
private fun ProjectFilter(projects: List<IssueProject>, chosen: String?, onChoose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip((projects.firstOrNull { it.id == chosen }?.key ?: "All projects") + " ▾", chosen != null) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            DropdownMenuItem({ Text("All projects") }, { open = false; onChoose(null) })
            projects.forEach { one -> DropdownMenuItem({ Text("${one.key} · ${one.name}") }, { open = false; onChoose(one.id) }) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IssueRow(issue: Issue, statuses: List<IssueStatus>, onOpen: () -> Unit) {
    val status = statuses.firstOrNull { it.key == issue.status }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).background(Issues.colour(status, issue.status)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(issue.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusBadge(status, issue.status)
                Text(
                    listOfNotNull(issue.reference, issue.type?.name, issue.assignee?.name, Feeds.shortAge(issue.lastModifiedAt).takeIf { it.isNotEmpty() })
                        .joinToString(" · "),
                    Modifier.align(Alignment.CenterVertically),
                    style = MonoLabel,
                    color = Ork.textMuted,
                )
            }
            if (issue.labels.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    issue.labels.forEach { LabelTag(it) }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(status: IssueStatus?, key: String, modifier: Modifier = Modifier) {
    val colour = Issues.colour(status, key)
    Text(
        (status?.label ?: Issues.spoken(key)).uppercase(),
        modifier.clip(RoundedCornerShape(Ork.radius4)).background(colour.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 2.dp),
        style = MonoLabel,
        color = colour,
    )
}

@Composable
internal fun LabelTag(label: String, onRemove: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(Ork.radius4)
    Row(
        Modifier.clip(shape).border(1.dp, Ork.border, shape)
            .then(if (onRemove != null) Modifier.clickable(onClickLabel = "Take $label off", onClick = onRemove) else Modifier)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = MonoLabel, color = Ork.textSecondary)
        if (onRemove != null) Text("×", style = MonoLabel, color = Ork.textMuted)
    }
}

// One issue.

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IssueScreen(model: IssueViewModel, client: OrknuxClient, onIssue: (Int) -> Unit, onTask: (String) -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsState()
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }
    var menu by remember { mutableStateOf(false) }
    var editingTitle by remember { mutableStateOf(false) }
    var editingDescription by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var assigning by remember { mutableStateOf(false) }
    var labelling by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<IssueComment?>(null) }
    val issue = state.issue
    val links = rememberSafeUriHandler()
    val appLinks = io.mszymanski.orknux.mobile.chat.rememberAppUriHandler()
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(issue?.reference ?: "Issue", onBack) {
            if (issue != null) {
                OrkIconButton(
                    if (state.watching) OrkIcons.Eye else OrkIcons.EyeOff,
                    if (state.watching) "Stop watching this issue" else "Watch this issue",
                    { model.watch(!state.watching) },
                    tint = if (state.watching) Ork.accent else Ork.textSecondary,
                    enabled = !state.busy,
                    iconSize = 18.dp,
                )
                Box {
                    OrkIconButton(OrkIcons.ChevronDown, "More", { menu = true }, iconSize = 18.dp)
                    DropdownMenu(menu, { menu = false }, containerColor = Ork.surfaceRaised) {
                        DropdownMenuItem({ Text("Rename") }, { menu = false; editingTitle = true })
                        DropdownMenuItem({ Text("Open on the web") }, { menu = false; links.openUri(Issues.webAddress(client.base, issue)) })
                        DropdownMenuItem({ Text("Delete", color = Ork.danger) }, { menu = false; deleting = true })
                    }
                }
            }
        }
        when {
            state.missing -> Centred("This issue is gone, or not one you can see.")
            issue == null -> Centred(state.error ?: "Loading…")
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item(key = "head") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(issue.title, style = MaterialTheme.typography.titleLarge)
                        Text(Issues.opened(issue), style = MonoLabel, color = Ork.textMuted)
                    }
                }
                state.error?.let { error -> item(key = "error") { Banner(error) } }
                item(key = "fields") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPicker(state.statuses, issue.status, !state.busy, model::setStatus)
                        TypePicker(state.types, issue.type, !state.busy, model::setType)
                        ProjectPicker(state.projects, issue.project, !state.busy, model::moveTo)
                        Field(issue.assignee?.name ?: "No one", "Assignee", enabled = !state.busy) { model.findAssignees(""); assigning = true }
                    }
                }
                if (state.canStart) {
                    item(key = "start") {
                        PrimaryButton(if (state.busy) "Starting…" else "Start by AI", { model.startByAi(onTask) }, Modifier.fillMaxWidth(), enabled = !state.busy)
                    }
                }
                item(key = "labels") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        issue.labels.forEach { label -> LabelTag(label) { model.removeLabel(label) } }
                        Text(
                            "+ label",
                            Modifier.clip(RoundedCornerShape(Ork.radius4)).clickable(enabled = !state.busy) { labelling = true }.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MonoLabel,
                            color = Ork.accent,
                        )
                    }
                }
                item(key = "description") {
                    Section("Description", action = "Edit" to { editingDescription = true }) {
                        val description = issue.description
                        if (description.isNullOrBlank()) {
                            Text("Nothing written yet.", style = MaterialTheme.typography.bodyMedium, color = Ork.textMuted)
                        } else {
                            MarkdownText(description, client.base, workspace = model.workspaceId, onIssue = onIssue, mentions = state.mentionable)
                        }
                    }
                }
                if (state.tasks.isNotEmpty()) {
                    item(key = "tasks") {
                        Section("Tasks") {
                            state.tasks.forEach { task -> TaskRow(task, padding = PaddingValues(vertical = 8.dp)) { onTask(task.id) } }
                        }
                    }
                }
                if (issue.related.isNotEmpty()) {
                    item(key = "related") {
                        Section("Linked issues") {
                            issue.related.forEach { relation ->
                                val status = state.statuses.firstOrNull { it.key == relation.status }
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable { onIssue(relation.number) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(Issues.colour(status, relation.status)))
                                    Column(Modifier.weight(1f)) {
                                        Text("${Issues.relation(relation.kind).replaceFirstChar(Char::uppercase)} #${relation.number}", style = MonoLabel, color = Ork.textMuted)
                                        Text(relation.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                if (issue.links.isNotEmpty()) {
                    item(key = "links") {
                        Section("Links") {
                            issue.links.forEach { link ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable { appLinks.openUri(link.url) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(OrkIcons.ExternalLink, null, Modifier.size(14.dp), tint = Ork.textMuted)
                                    Text(link.title ?: link.github ?: link.url, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Ork.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                if (issue.attachments.isNotEmpty()) {
                    item(key = "attachments") {
                        Section("Attachments") {
                            issue.attachments.forEach { file -> Attachment(file) }
                            Text("Files open on the web.", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                        }
                    }
                }
                item(key = "comments-label") { SectionLabel(if (issue.comments.isEmpty()) "No comments yet" else "Comments") }
                // What changed, in time with what was said, as the web's issue page draws it.
                items(Issues.timeline(issue.comments, state.history), key = { m -> m.comment?.let { "c" + it.id } ?: ("e" + m.event?.id) }) { moment ->
                    val comment = moment.comment
                    if (comment != null) {
                        Comment(comment, client.base, model.workspaceId, state.mentionable, onIssue, onRemove = if (comment.mayRemove) ({ removing = comment }) else null)
                    } else moment.event?.let { event -> Change(event, state.statuses) }
                }
            }
        }
        if (issue != null) CommentComposer(state.commenting, model::mentionable, model::comment)
    }

    if (editingTitle && issue != null) {
        TextDialog("Title", issue.title, "Save", { model.setTitle(it); editingTitle = false }, { editingTitle = false })
    }
    if (editingDescription && issue != null) {
        LongTextDialog("Description", issue.description.orEmpty(), { model.setDescription(it); editingDescription = false }, { editingDescription = false }, model::mentionable)
    }
    if (labelling && issue != null) {
        LabelDialog(state.labels.filterNot { it in issue.labels }, { model.addLabel(it); labelling = false }, { labelling = false })
    }
    if (assigning) {
        AssigneeSheet(state.assignees, model::findAssignees, { model.assign(it); assigning = false }, { assigning = false })
    }
    if (deleting && issue != null) {
        ConfirmDialog(
            "Delete #${issue.number}?",
            "The issue goes with its comments, files and links. It cannot be brought back.",
            "Delete",
            onConfirm = { deleting = false; model.delete() },
            onDismiss = { deleting = false },
        )
    }
    removing?.let { comment ->
        ConfirmDialog(
            "Remove this comment?",
            "It is removed for good. The history keeps only that a comment by ${comment.author} was removed.",
            "Remove",
            onConfirm = { removing = null; model.removeComment(comment.id) },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun Section(title: String, action: Pair<String, () -> Unit>? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = Ork.border)
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(title, Modifier.weight(1f))
            action?.let { (label, onClick) ->
                Text(label, Modifier.clip(RoundedCornerShape(Ork.radius4)).clickable(onClick = onClick).padding(4.dp), style = MaterialTheme.typography.labelLarge, color = Ork.accent)
            }
        }
        content()
    }
}

/** A value under its name, that opens a choice when pressed. */
@Composable
private fun Field(value: String, label: String, colour: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Ork.radius6)
    Column(
        Modifier.clip(shape).background(Ork.surfaceRaised).border(1.dp, Ork.border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(label.uppercase(), style = MonoLabel, color = Ork.textMuted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (colour != null) Box(Modifier.size(7.dp).clip(CircleShape).background(colour))
            Text(value, style = MaterialTheme.typography.bodyMedium, color = Ork.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(OrkIcons.ChevronDown, null, Modifier.size(14.dp), tint = Ork.textMuted)
        }
    }
}

@Composable
private fun StatusPicker(statuses: List<IssueStatus>, key: String, enabled: Boolean, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val status = statuses.firstOrNull { it.key == key }
    Box {
        Field(status?.label ?: Issues.spoken(key), "Status", Issues.colour(status, key), enabled) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            statuses.forEach { one ->
                DropdownMenuItem(
                    text = { Text(one.label) },
                    leadingIcon = { Box(Modifier.size(8.dp).clip(CircleShape).background(Issues.colour(one))) },
                    trailingIcon = { if (one.key == key) Icon(OrkIcons.Check, "Current", Modifier.size(14.dp), tint = Ork.accent) },
                    onClick = { open = false; if (one.key != key) onPick(one.key) },
                )
            }
        }
    }
}

@Composable
private fun TypePicker(types: List<IssueType>, type: IssueType?, enabled: Boolean, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // A workspace that files nothing by type has nothing to offer here.
    if (types.isEmpty() && type == null) return
    Box {
        Field(type?.name ?: "Untyped", "Type", enabled = enabled) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            DropdownMenuItem({ Text("Untyped") }, { open = false; if (type != null) onPick(null) })
            types.forEach { one ->
                DropdownMenuItem(
                    text = { Text(one.name) },
                    trailingIcon = { if (one.id == type?.id) Icon(OrkIcons.Check, "Current", Modifier.size(14.dp), tint = Ork.accent) },
                    onClick = { open = false; if (one.id != type?.id) onPick(one.id) },
                )
            }
        }
    }
}

/** A change between the comments: a dot, the sentence, and when. */
@Composable
private fun Change(event: IssueEvent, statuses: List<IssueStatus>) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 6.dp).size(6.dp).clip(CircleShape).background(Ork.textMuted))
        Text(
            listOfNotNull(Issues.said(event, statuses), Issues.ago(event.at)).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = Ork.textSecondary,
        )
    }
}

/** Which project it is in; moving it keeps its number. Drawn only where the server has projects. */
@Composable
private fun ProjectPicker(projects: List<IssueProject>, project: IssueProjectRef?, enabled: Boolean, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (project == null) return
    Box {
        Field("${project.key} · ${project.name}", "Project", enabled = enabled && projects.size > 1) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            projects.forEach { one ->
                DropdownMenuItem(
                    text = { Text("${one.key} · ${one.name}") },
                    trailingIcon = { if (one.id == project.id) Icon(OrkIcons.Check, "Current", Modifier.size(14.dp), tint = Ork.accent) },
                    onClick = { open = false; if (one.id != project.id) onPick(one.id) },
                )
            }
        }
    }
}

@Composable
private fun Attachment(file: IssueAttachment) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(OrkIcons.File, null, Modifier.size(14.dp), tint = Ork.textMuted)
        Text(file.filename, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(Issues.size(file.sizeBytes), style = MonoLabel, color = Ork.textMuted)
    }
}

@Composable
private fun Comment(comment: IssueComment, base: String, workspace: String, mentions: List<String>, onIssue: (Int) -> Unit, onRemove: (() -> Unit)?) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        UserAvatar(comment.author, 28.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(comment.author, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(Issues.ago(comment.createdAt), "edited".takeIf { comment.editedAt != null }).joinToString(" · "),
                    Modifier.weight(1f),
                    style = MonoLabel,
                    color = Ork.textMuted,
                )
                if (onRemove != null) {
                    Text("Remove", Modifier.clip(RoundedCornerShape(Ork.radius4)).clickable(onClick = onRemove).padding(4.dp), style = MaterialTheme.typography.labelMedium, color = Ork.textMuted)
                }
            }
            MarkdownText(comment.content, base, workspace = workspace, onIssue = onIssue, mentions = mentions)
            comment.attachments.forEach { Attachment(it) }
        }
    }
}

@Composable
private fun CommentComposer(sending: Boolean, find: suspend (String) -> List<Assignee>, onSend: (String, () -> Unit) -> Unit) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    Column {
        HorizontalDivider(color = Ork.border)
        Row(
            Modifier.fillMaxWidth().background(Ork.surface).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).navigationBarsPadding(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f)) {
                MentionField(field, { field = it }, "Comment… (@ to mention)", find, Modifier.heightIn(max = 160.dp), enabled = !sending)
            }
            OrkIconButton(OrkIcons.Send, "Send the comment", { onSend(field.text) { field = TextFieldValue("") } }, tint = Ork.accent, enabled = field.text.isNotBlank() && !sending)
        }
    }
}

/** Several lines of markdown, which may be emptied. */
@Composable
internal fun LongTextDialog(
    title: String,
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    find: (suspend (String) -> List<Assignee>)? = null,
) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val text = field.text
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ork.surface,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            val size = Modifier.heightIn(min = 140.dp, max = 360.dp)
            if (find != null) MentionField(field, { field = it }, "Markdown… (@ to mention)", find, size)
            else OrkField(field, { field = it }, "Markdown…", size)
        },
        confirmButton = { TextButton({ onSave(text.trim()) }) { Text("Save", color = Ork.accent) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = Ork.textSecondary) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelDialog(offered: List<String>, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val shown = offered.filter { text.isBlank() || it.contains(text.trim(), ignoreCase = true) }.take(20)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ork.surface,
        title = { Text("Add a label", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OrkField(text, { text = it }, "Label")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    shown.forEach { label ->
                        Text(
                            "+ $label",
                            Modifier.clip(RoundedCornerShape(Ork.radius4)).border(1.dp, Ork.border, RoundedCornerShape(Ork.radius4))
                                .clickable { onAdd(label) }.padding(horizontal = 6.dp, vertical = 3.dp),
                            style = MonoLabel,
                            color = Ork.textSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton({ onAdd(text) }, enabled = text.isNotBlank()) { Text("Add", color = Ork.accent) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = Ork.textSecondary) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssigneeSheet(found: List<Assignee>, onSearch: (String) -> Unit, onPick: (Assignee?) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Assign to", style = MaterialTheme.typography.titleMedium)
            OrkField(query, { query = it; onSearch(it) }, "A person, an agent or a model…", leading = OrkIcons.Search)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                item(key = "nobody") { AssigneeRow("No one", "Put it down again") { onPick(null) } }
                items(found, key = { it.kind + it.id }) { one -> AssigneeRow(one.name, Issues.assigneeHint(one), one.takeIf { it.kind != "USER" }?.providerType) { onPick(one) } }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AssigneeRow(name: String, hint: String, providerType: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // An agent or a model by its provider's mark, as the web's picker draws it; a person by initials.
        if (providerType != null) AgentFace(providerType, 28.dp) else UserAvatar(name, 28.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            if (hint.isNotBlank()) Text(hint, style = MonoLabel, color = Ork.textMuted)
        }
    }
}

/** The words and colours an issue is drawn with, as the web draws them. */
object Issues {
    /** The four every workspace starts with, coloured as the web colours them when the workspace has not. */
    private val DEFAULT_COLOURS = mapOf(
        "OPEN" to Color(0xFF4F7FC4),
        "IN_PROGRESS" to Color(0xFFF59E0B),
        "REVIEW" to Color(0xFFC084FC),
        "CLOSED" to Color(0xFF71717A),
    )

    fun colour(status: IssueStatus?, key: String = status?.key.orEmpty()): Color =
        status?.color?.let(::css) ?: DEFAULT_COLOURS[key.uppercase()] ?: if (status?.closed == true) Ork.textMuted else Ork.accent

    /** A CSS colour the phone can draw: #rgb, #rrggbb or #rrggbbaa; anything else is left to the defaults. */
    fun css(text: String): Color? {
        val hex = text.trim().removePrefix("#").takeIf { text.trim().startsWith("#") } ?: return null
        val full = when (hex.length) {
            3 -> hex.map { "$it$it" }.joinToString("") + "ff"
            6 -> hex + "ff"
            8 -> hex
            else -> return null
        }
        val value = full.toLongOrNull(16) ?: return null
        val rgb = value shr 8
        val alpha = value and 0xff
        return Color(((alpha shl 24) or rgb).toInt())
    }

    /** A key as somebody would say it: IN_PROGRESS is "In progress". */
    fun spoken(key: String): String = key.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)

    /** One relation read from this side: BLOCKED_BY is "is blocked by". */
    fun relation(kind: String): String = when (kind) {
        "RELATES_TO" -> "relates to"
        "BLOCKS" -> "blocks"
        "BLOCKED_BY" -> "is blocked by"
        "DUPLICATES" -> "duplicates"
        "DUPLICATED_BY" -> "is duplicated by"
        else -> spoken(kind).lowercase()
    }

    /** "opened by alice 3h ago". */
    fun opened(issue: Issue, now: java.time.Instant = java.time.Instant.now()): String =
        listOfNotNull("opened by ${issue.reporter}".takeIf { issue.reporter.isNotBlank() } ?: "opened", ago(issue.createdAt, now)).joinToString(" ")

    /** "3h ago", "just now"; null where the time cannot be read. */
    fun ago(iso: String, now: java.time.Instant = java.time.Instant.now()): String? = when (val age = Feeds.shortAge(iso, now)) {
        "" -> null
        "now" -> "just now"
        else -> "$age ago"
    }

    /** 408 B, 3.1 KB, 2.4 MB. */
    fun size(bytes: Double): String = when {
        bytes < 1024 -> "${bytes.toLong()} B"
        bytes < 1024 * 1024 -> "%.1f KB".format(java.util.Locale.ROOT, bytes / 1024)
        else -> "%.1f MB".format(java.util.Locale.ROOT, bytes / (1024 * 1024))
    }

    /** What the picker's second line says: their username, or what kind of thing it is. */
    fun assigneeHint(one: Assignee): String = when (one.kind) {
        "AGENT" -> listOf("Agent", one.hint).filter(String::isNotBlank).distinct().joinToString(" · ")
        "MODEL" -> listOf("Model", one.hint).filter(String::isNotBlank).distinct().joinToString(" · ")
        else -> one.hint
    }

    /** What is drawn among the comments: the changes, not the comments the history also holds. */
    private val TIMELINE = setOf("STATUS", "TYPE", "PROJECT", "LABEL", "ASSIGNEE", "OBSERVER", "LINK", "COMMENT_REMOVED")

    /** A comment, or a change made between comments. */
    data class Moment(val at: String, val comment: IssueComment? = null, val event: IssueEvent? = null)

    /**
     * The comments and the changes as one list, oldest first, as the web's issue page draws them. A comment and a
     * change at the same moment keep the comment first: what was said is what the change answered.
     */
    fun timeline(comments: List<IssueComment>, history: IssueHistory?): List<Moment> {
        val said = comments.map { Moment(it.createdAt, comment = it) }
        val changed = history?.entries.orEmpty().filter { it.kind in TIMELINE }.map { Moment(it.at, event = it) }
        return (said + changed).sortedWith(compareBy<Moment> { instant(it.at) }.thenBy { if (it.comment != null) 0 else 1 })
    }

    private fun instant(iso: String): java.time.Instant =
        runCatching { java.time.OffsetDateTime.parse(iso).toInstant() }.getOrDefault(java.time.Instant.EPOCH)

    /** One change as a sentence, in the web's words. Statuses are held by key, and read as what they are called today. */
    fun said(event: IssueEvent, statuses: List<IssueStatus>): String {
        val who = event.actor
        fun status(key: String?) = key?.let { k -> statuses.firstOrNull { it.key == k }?.label ?: spoken(k) } ?: "nothing"
        fun linked(text: String?): String {
            val (kind, issue) = text?.trim()?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return text.orEmpty()
            return "${relation(kind)} $issue"
        }
        return when (event.kind) {
            "OPENED" -> "$who opened this issue"
            "STATUS" -> "$who changed the status from ${status(event.was)} to ${status(event.became)}"
            "TYPE" -> when {
                event.was == null -> "$who filed this as a ${event.became}"
                event.became == null -> "$who took the type ${event.was} off"
                else -> "$who changed the type from ${event.was} to ${event.became}"
            }
            "PROJECT" -> "$who moved this from project ${event.was} to ${event.became}"
            "LABEL" -> if (event.became != null) "$who added the label ${event.became}" else "$who removed the label ${event.was}"
            "ASSIGNEE" -> when {
                event.was == null -> "$who assigned this to ${event.became}"
                event.became == null -> "$who took this away from ${event.was}"
                else -> "$who handed this from ${event.was} to ${event.became}"
            }
            "OBSERVER" -> if (event.became != null) "$who added ${event.became} as an observer" else "$who took ${event.was} off the observers"
            "LINK" -> if (event.became != null) "$who recorded that this ${linked(event.became)}" else "$who took off: this ${linked(event.was)}"
            "COMMENT_REMOVED" -> if (event.was == who) "$who removed a comment they wrote" else "$who removed a comment by ${event.was}"
            else -> "$who commented"
        }
    }

    /** The page the web draws it on, with what the phone has not: files, history, moving it. */
    fun webAddress(base: String, issue: Issue): String = "${base.trimEnd('/')}/workspace/${issue.workspaceId}/issues/${issue.number}"
}
