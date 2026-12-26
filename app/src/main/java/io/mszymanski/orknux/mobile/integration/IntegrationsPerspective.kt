package io.mszymanski.orknux.mobile.integration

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.IconPath
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.NewButton
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SecondaryButton
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.design.orkIcon
import io.mszymanski.orknux.mobile.feed.Centred
import io.mszymanski.orknux.mobile.feed.TopBar
import io.mszymanski.orknux.mobile.issue.FilterChip
import io.mszymanski.orknux.mobile.shell.Perspective
import io.mszymanski.orknux.mobile.shell.PerspectiveContext
import io.mszymanski.orknux.mobile.shell.PerspectiveMenu

private const val GRAPH = "integrations"
private const val LIST = "integrations/list"
private const val CONNECTION = "integrations/connection/{w}/{id}"
private const val MCP = "integrations/mcp/{w}/{id}"
private const val BOX = "integrations/box/{id}"

/** "new" in place of an id: the form adds one. */
private const val NEW = "new"

private val Plug by lazy {
    orkIcon(
        "Plug", 24f,
        IconPath("M12 22v-5", true, 2f, false), IconPath("M9 8V2", true, 2f, false), IconPath("M15 8V2", true, 2f, false),
        IconPath("M18 8v5a4 4 0 0 1-4 4h-4a4 4 0 0 1-4-4V8Z", true, 2f, false),
    )
}

private val Saved = Color(0xFF34D399)

/** Workspace -> Integrations on the web: connections and MCP servers, and the installation's boxes beside them. */
val IntegrationsPerspective = Perspective(
    route = GRAPH,
    label = "Integrations",
    icon = Plug,
    module = "workspace.integrations",
) { context ->
    navigation(startDestination = LIST, route = GRAPH) {
        composable(LIST) { entry ->
            IntegrationsScreen(
                listModel(context, entry),
                onConnection = { w, id -> context.navController.navigate("integrations/connection/$w/${id ?: NEW}") },
                onMcp = { w, id -> context.navController.navigate("integrations/mcp/$w/${id ?: NEW}") },
                onBox = { id -> context.navController.navigate("integrations/box/${id ?: NEW}") },
                onPerspective = context.switchTo,
            )
        }
        val ids = listOf(navArgument("w") { type = NavType.StringType }, navArgument("id") { type = NavType.StringType })
        composable(CONNECTION, ids) { entry ->
            val w = entry.arguments?.getString("w").orEmpty()
            val id = entry.arguments?.getString("id")?.takeIf { it != NEW }
            val model: ConnectionEditor = viewModel(factory = viewModelFactory { initializer { ConnectionEditor(IntegrationApi(context.client), w, id) } })
            ConnectionScreen(model, onBack = { context.navController.popBackStack() }) { opened ->
                context.navController.popBackStack()
                context.navController.navigate("integrations/connection/$w/${opened.id}")
            }
        }
        composable(MCP, ids) { entry ->
            val w = entry.arguments?.getString("w").orEmpty()
            val id = entry.arguments?.getString("id")?.takeIf { it != NEW }
            val model: McpEditor = viewModel(factory = viewModelFactory { initializer { McpEditor(IntegrationApi(context.client), w, id) } })
            McpScreen(model, onBack = { context.navController.popBackStack() }) { opened ->
                context.navController.popBackStack()
                context.navController.navigate("integrations/mcp/$w/${opened.id}")
            }
        }
        composable(BOX, listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            val id = entry.arguments?.getString("id")?.takeIf { it != NEW }
            val model: BoxEditor = viewModel(factory = viewModelFactory { initializer { BoxEditor(IntegrationApi(context.client), id) } })
            BoxScreen(model, onBack = { context.navController.popBackStack() }) { opened ->
                context.navController.popBackStack()
                context.navController.navigate("integrations/box/${opened.id}")
            }
        }
    }
}

@Composable
private fun listModel(context: PerspectiveContext, entry: NavBackStackEntry): IntegrationsViewModel {
    val owner = remember(entry) { context.navController.getBackStackEntry(GRAPH) }
    return viewModel(
        owner,
        factory = viewModelFactory {
            initializer {
                val session = context.session
                IntegrationsViewModel(IntegrationApi(context.client), ChatApi(context.client), { session.lastWorkspace }, { session.lastWorkspace = it })
            }
        },
    )
}

@Composable
private fun IntegrationsScreen(
    model: IntegrationsViewModel,
    onConnection: (String, String?) -> Unit,
    onMcp: (String, String?) -> Unit,
    onBox: (String?) -> Unit,
    onPerspective: (Perspective) -> Unit,
) {
    val state by model.state.collectAsState()
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }
    val w = state.workspace?.id
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PerspectiveMenu(GRAPH, state.workspace, state.workspaces, model::chooseWorkspace, onPerspective, Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(48.dp))
        }
        HorizontalDivider(color = Ork.border)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(IntegrationTab.entries, key = { it.name }) { tab -> FilterChip(tab.label, state.tab == tab) { model.chooseTab(tab) } }
        }
        HorizontalDivider(color = Ork.border)
        state.error?.let { Banner(it, modifier = Modifier.padding(16.dp)) }
        PullToRefreshBox(state.refreshing, { model.refresh(pulled = true) }, Modifier.weight(1f)) {
            when (state.tab) {
                IntegrationTab.CONNECTIONS -> Listing(
                    state.connections, "No connections yet. The + below adds one.",
                    "Connections inherited from admin defaults hold their own credentials here.",
                ) { c ->
                    Item(c.name, listOfNotNull(Integrations.typeLabel(c), c.description?.takeIf { it.isNotBlank() }).joinToString(" · "),
                        Integrations.statusLabel(c.status), statusColour(c.status)) { w?.let { onConnection(it, c.id) } }
                }
                IntegrationTab.MCP -> Listing(state.mcp, "No MCP servers yet. The + below adds one.", "Servers this workspace's agents may connect to.") { s ->
                    Item(s.name, listOfNotNull(s.address, s.description?.takeIf { it.isNotBlank() }).joinToString(" · "),
                        Integrations.mcpStatus(s), when (s.reachable) { true -> Saved; false -> Ork.danger; null -> Ork.textMuted }) { w?.let { onMcp(it, s.id) } }
                }
                IntegrationTab.BOXES -> when {
                    state.admin -> Listing(state.boxes, "No boxes yet. The + below adds one.", "Sandboxes agents can run commands in. They are the installation's, not only this workspace's.") { b ->
                        Item(
                            b.name,
                            listOfNotNull(if (b.local) "Local" else "Remote", b.label?.let { "label $it" }, Integrations.boxSessions(b), b.capacity?.let { "${it.free} / ${it.max} free" })
                                .joinToString(" · "),
                            Integrations.boxHealth(b), when (b.health?.status) { "UP" -> Saved; "DOWN" -> Ork.danger; else -> Ork.textMuted },
                        ) { onBox(b.id) }
                    }
                    state.since170 -> Listing(state.workspaceBoxes, "There are no boxes yet. An administrator sets them up.", "The sandboxes this workspace's agents can run commands in. An administrator sets them up.") { b ->
                        Item(
                            b.name,
                            listOfNotNull(if (b.kind == "LOCAL") "Local" else "Remote", b.label?.let { "label $it" }, "${b.agents} ${if (b.agents == 1) "agent" else "agents"}").joinToString(" · "),
                            "${b.shownRecipes} recipes", Ork.textMuted, null,
                        )
                    }
                    else -> Centred("Boxes are set up by an administrator.")
                }
            }
            val canAdd = w != null && (state.tab != IntegrationTab.BOXES || state.admin)
            if (canAdd) {
                NewButton(
                    when (state.tab) { IntegrationTab.CONNECTIONS -> "Add connection"; IntegrationTab.MCP -> "Add MCP server"; IntegrationTab.BOXES -> "Add box" },
                    true,
                ) {
                    when (state.tab) {
                        IntegrationTab.CONNECTIONS -> onConnection(w!!, null)
                        IntegrationTab.MCP -> onMcp(w!!, null)
                        IntegrationTab.BOXES -> onBox(null)
                    }
                }
            }
        }
    }
}

private fun statusColour(status: String) = when (status) {
    "CONNECTED" -> Saved
    "FAILED" -> Ork.danger
    else -> Ork.textMuted
}

@Composable
private fun <T> Listing(items: List<T>?, empty: String, note: String, row: @Composable (T) -> Unit) {
    when {
        items == null -> Centred("Loading…")
        items.isEmpty() -> Centred(empty)
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 84.dp)) {
            item { Text(note, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
            items(items) { one ->
                row(one)
                HorizontalDivider(color = Ork.border)
            }
        }
    }
}

@Composable
private fun Item(title: String, detail: String, status: String, colour: Color, onOpen: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).background(colour))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(status, style = MonoLabel, color = colour, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The form's frame: a bar with its title, what it holds, and the check, save and danger rows under it. */
@Composable
private fun Form(
    title: String,
    loading: Boolean,
    missing: String?,
    onBack: () -> Unit,
    menu: (@Composable (close: () -> Unit) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(title, onBack) {
            if (menu != null) {
                Box {
                    io.mszymanski.orknux.mobile.design.OrkIconButton(io.mszymanski.orknux.mobile.design.OrkIcons.ChevronDown, "More", { open = true }, iconSize = 18.dp)
                    DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) { menu { open = false } }
                }
            }
        }
        when {
            missing != null -> Centred(missing)
            loading -> Centred("Loading…")
            else -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        }
    }
}

@Composable
private fun DraftFields(fields: List<Field>, draft: Draft, enabled: Boolean, onChange: (String, String) -> Unit) {
    fields.forEach { field ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(field.label + if (field.required) " *" else "", style = MaterialTheme.typography.titleSmall)
            if (field.choices.isNotEmpty()) {
                Choice(field.choices, draft[field.key].orEmpty(), enabled) { onChange(field.key, it) }
            } else {
                OrkField(
                    draft[field.key].orEmpty(), { onChange(field.key, it) }, field.placeholder, Modifier.fillMaxWidth(),
                    singleLine = !field.multiline,
                    visualTransformation = if (field.secret && !field.multiline) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = if (field.number) KeyboardType.Number else if (field.secret) KeyboardType.Password else KeyboardType.Text),
                    enabled = enabled,
                )
            }
            field.hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
        }
    }
}

@Composable
private fun Choice(choices: List<Pair<String, String>>, chosen: String, enabled: Boolean, onChoose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Ork.radius6)
    Box {
        Text(
            (choices.firstOrNull { it.first == chosen }?.second ?: chosen.ifEmpty { "Choose…" }) + "  ▾",
            Modifier.fillMaxWidth().clip(shape).background(Ork.surfaceRaised).border(1.dp, Ork.border, shape)
                .clickable(enabled = enabled) { open = true }.padding(horizontal = 14.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyLarge,
        )
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            choices.forEach { (value, label) -> DropdownMenuItem({ Text(label) }, { open = false; onChoose(value) }) }
        }
    }
}

@Composable
private fun Toggle(title: String, detail: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
        }
        Switch(
            on, null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Ork.accent, checkedThumbColor = Ork.onAccent,
                uncheckedTrackColor = Ork.surfaceHover, uncheckedThumbColor = Ork.textSecondary, uncheckedBorderColor = Ork.border,
            ),
        )
    }
}

/** Where the last check left it, and the buttons that check and save. */
@Composable
private fun Actions(
    status: Pair<Color, String>,
    checking: Boolean,
    saving: Boolean,
    adding: Boolean,
    changed: Boolean,
    said: String?,
    error: String?,
    onTest: () -> Unit,
    onSave: () -> Unit,
) {
    HorizontalDivider(color = Ork.border)
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(status.first))
        Text(status.second, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary)
    }
    error?.let { Banner(it) }
    said?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Saved) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryButton(if (checking) "Testing…" else "Test connection", onTest, enabled = !checking)
        PrimaryButton(if (saving) "Saving…" else if (adding) "Add" else "Save changes", onSave, enabled = !saving && (adding || changed))
    }
}

@Composable
private fun Danger(title: String, detail: String, button: String, confirm: String, onConfirm: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = Ork.border)
    SectionLabel("Danger zone")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
        }
        TextButton({ asking = true }) { Text(button, color = Ork.danger) }
    }
    if (asking) ConfirmDialog(title, confirm, button, onConfirm = { asking = false; onConfirm() }, onDismiss = { asking = false })
}

@Composable
private fun ConnectionScreen(model: ConnectionEditor, onBack: () -> Unit, onOpen: (Connection) -> Unit) {
    val s by model.state.collectAsState()
    LaunchedEffect(s.gone) { if (s.gone) onBack() }
    val original = s.original
    val adding = original == null
    Form(
        original?.name ?: "Add connection", s.loading,
        "That connection does not exist, or you do not have access to it.".takeIf { s.missing }, onBack,
        menu = original?.let { { close -> DropdownMenuItem({ Text("Duplicate") }, { close(); model.duplicate(onOpen) }) } },
    ) {
        val type = s.draft["type"] ?: "HTTP"
        if (adding) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Type *", style = MaterialTheme.typography.titleSmall)
                Choice(Integrations.connectionTypes(s.since170), type, !s.saving) { model.change("type", it) }
                Text("Plugin kinds and presets, custom headers, certificates and secrets read from variables are set on the web.", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
            }
        } else {
            Text(
                listOfNotNull(Integrations.typeLabel(original!!), "inherited from an admin default".takeIf { original.inherited }).joinToString(" · "),
                style = MonoLabel, color = Ork.textMuted,
            )
            if (original.inherited) Text("Default address: ${original.url}", style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary)
        }
        if (original?.inherited != true) DraftFields(listOf(Field("name", "Name", "e.g. Slack", required = true)), s.draft, !s.saving, model::change)
        DraftFields(listOf(Field("description", "Description", "What it is for, e.g. production Jira, the support project")), s.draft, !s.saving, model::change)
        val fields = model.fields(s)
        DraftFields(fields, s.draft, !s.saving, model::change)
        if (original?.secretVariableMissing == true) {
            Banner("The workspace secret this credential was read from is gone. Give it a value of its own, or point it at another secret on the web.")
        }
        Toggle("Grant to new agents", "A new agent starts with it granted; agents already made are left as they are.", s.draft[Integrations.GRANT_NEW] == "true") {
            model.change(Integrations.GRANT_NEW, it.toString())
        }
        if (Integrations.callableAtPath(type)) {
            Toggle("Agents may call it at a path", "Through the HTTP tools, with the credential added on the server.", s.draft[Integrations.AT_PATH] == "true") {
                model.change(Integrations.AT_PATH, it.toString())
            }
        }
        val status = s.check?.let { (ok, said) -> (if (ok) Saved else Ork.danger) to (if (ok) "Connected: $said" else "Failed: $said") }
            ?: original?.let { statusColour(it.status) to listOfNotNull(Integrations.statusLabel(it.status), it.lastCheckMessage).joinToString(" - ") }
            ?: (Ork.textMuted to "Not checked")
        Actions(status, s.checking, s.saving, adding, s.changed, s.said, s.error, model::test) { model.save(onOpen) }
        if (original != null) {
            if (original.inherited) {
                Danger("Disconnect ${original.name}", "Clear the credentials this workspace stored and reset to admin defaults.", "Disconnect",
                    "Its credentials here are cleared, and it goes back to the administrator's default.", model::disconnect)
            } else {
                Danger("Disconnect ${original.name}", "Permanently remove this connection from the workspace.", "Disconnect",
                    "It is removed from the workspace, and agents granted it lose it.", model::disconnect)
            }
        }
    }
}

@Composable
private fun McpScreen(model: McpEditor, onBack: () -> Unit, onOpen: (McpServer) -> Unit) {
    val s by model.state.collectAsState()
    LaunchedEffect(s.gone) { if (s.gone) onBack() }
    val original = s.original
    Form(
        original?.name ?: "Add MCP server", s.loading,
        "That MCP server does not exist, or you do not have access to it.".takeIf { s.missing }, onBack,
        menu = original?.let { { close -> DropdownMenuItem({ Text("Duplicate") }, { close(); model.duplicate(onOpen) }) } },
    ) {
        if (original == null) Text("A server this workspace's agents may connect to. Custom headers are set on the web.", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
        DraftFields(model.fields(s), s.draft, !s.saving, model::change)
        if (original?.secretVariableMissing == true) {
            Banner("The workspace secret this token was read from is gone, so this server has nothing to authenticate with. Give it a value of its own, or point it at another secret on the web.")
        }
        val status = s.check?.let { (ok, said) -> (if (ok) Saved else Ork.danger) to (if (ok) "Connected: $said" else "Failed: $said") }
            ?: original?.let { o -> (when (o.reachable) { true -> Saved; false -> Ork.danger; null -> Ork.textMuted }) to listOfNotNull(Integrations.mcpStatus(o), o.checkDetail).joinToString(" - ") }
            ?: (Ork.textMuted to "Not checked. Ask the server whether it answers, before adding it.")
        Actions(status, s.checking, s.saving, original == null, s.changed, s.said, s.error, model::test) { model.save(onOpen) }
        if (original != null) {
            Danger("Remove ${original.name}", "Remove this server from the workspace; agents granted it lose it.", "Remove",
                "Agents granted it lose it, and its settings here are gone.", model::remove)
        }
    }
    s.lost?.takeIf { it.isNotEmpty() }?.let { lost ->
        ConfirmDialog("Removed", "These agents no longer have it: ${lost.joinToString(", ")}.", "Close", danger = false, onConfirm = model::leave, onDismiss = model::leave)
    }
}

@Composable
private fun BoxScreen(model: BoxEditor, onBack: () -> Unit, onOpen: (Box) -> Unit) {
    val s by model.state.collectAsState()
    LaunchedEffect(s.gone) { if (s.gone) onBack() }
    val original = s.original
    val local = original?.local == true
    Form(
        original?.name ?: "Add box", s.loading, "That box no longer exists.".takeIf { s.missing }, onBack,
        menu = original?.takeIf { !it.local }?.let { { close -> DropdownMenuItem({ Text("Duplicate") }, { close(); model.duplicate(onOpen) }) } },
    ) {
        if (original != null) {
            Text(listOfNotNull(if (local) "Local" else "Remote", Integrations.boxHealth(original), Integrations.boxSessions(original)).joinToString(" · "), style = MonoLabel, color = Ork.textMuted)
        }
        if (local) {
            Text("The local box runs inside this server, so there is nothing to reach and no token to hold. Its label is always local; its other settings are in Admin Settings on the web.", style = MaterialTheme.typography.bodyMedium, color = Ork.textSecondary)
            return@Form
        }
        BoxField("Name *", s.name, "e.g. build sandbox", "What an agent opens a session on this box by.") { v -> model.edit { it.copy(name = v) } }
        BoxField("Label *", s.label, "e.g. build", "What an agent is granted this box by. Several boxes may share a label.") { v -> model.edit { it.copy(label = v) } }
        if (s.labels.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(s.labels.filter { it != "local" }) { one -> FilterChip(one, s.label == one) { model.edit { it.copy(label = one) } } }
            }
        }
        BoxField("Address *", s.address, "sandbox.internal:8090", "Where the Orkbox answers. Reached through the proxy rules under Networking.") { v -> model.edit { it.copy(address = v) } }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("API token", style = MaterialTheme.typography.titleSmall)
            OrkField(
                s.token, { v -> model.edit { it.copy(token = v) } }, if (original?.hasToken == true) "Stored; type to replace" else "Optional", Modifier.fillMaxWidth(),
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = !s.removeToken,
            )
            Text("Stored encrypted. Leaving the field empty keeps whatever is already stored.", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
            if (original?.hasToken == true) Toggle("Remove the stored token", null, s.removeToken) { on -> model.edit { it.copy(removeToken = on, token = "") } }
        }
        val status = s.check?.let { (ok, said) -> (if (ok) Saved else Ork.danger) to said } ?: (Ork.textMuted to "Not checked")
        Actions(status, s.checking, s.saving, original == null, s.changed, s.said, s.error, model::test) { model.save(onOpen) }
        if (original != null) {
            Danger("Delete box", "Remove this box from the installation.", "Delete box", "Delete ${original.name}? Agents holding its label lose it.", model::delete)
        }
    }
}

@Composable
private fun BoxField(label: String, value: String, placeholder: String, hint: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        OrkField(value, onChange, placeholder, Modifier.fillMaxWidth())
        Text(hint, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
    }
}
