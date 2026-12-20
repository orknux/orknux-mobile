package io.mszymanski.orknux.mobile.sheet

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import io.mszymanski.orknux.mobile.design.NewButton
import io.mszymanski.orknux.mobile.design.NewItemSheet
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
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
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SecondaryButton
import io.mszymanski.orknux.mobile.feed.Centred
import io.mszymanski.orknux.mobile.feed.Feeds
import io.mszymanski.orknux.mobile.feed.TopBar
import io.mszymanski.orknux.mobile.shell.Perspective
import io.mszymanski.orknux.mobile.shell.PerspectiveContext
import io.mszymanski.orknux.mobile.shell.PerspectiveMenu

private const val GRAPH = "sheets"
private const val LIST = "sheets/list"
private fun openRoute(id: String) = "sheets/open/$id"

/** The web's narrowest column and the one a column is until somebody widens it, in its pixels, drawn as dp. */
private const val WIDTH_LEAST = 48
private const val WIDTH_USUAL = 100
/** Blank rows and columns past what is filled, to type into, and the least a grid shows so it reads as one. */
private const val SPARE = 1
private const val LEAST_COLUMNS = 4
private const val LEAST_ROWS = 20
private val ROW_HEIGHT = 34.dp
private val HEADER_WIDTH = 40.dp

/** Design -> Sheets on the web: each sheet's tabs as a grid of what the cells come to, and a cell changed at a time. */
val SheetsPerspective = Perspective(
    route = GRAPH,
    label = "Sheets",
    icon = OrkIcons.Sheet,
    module = "design.sheets",
) { context ->
    navigation(startDestination = LIST, route = GRAPH) {
        composable(LIST) { entry ->
            SheetListScreen(sheetsModel(context, entry), onOpen = { context.navController.navigate(openRoute(it)) }, onPerspective = context.switchTo)
        }
        composable("sheets/open/{id}", listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            SheetScreen(sheetsModel(context, entry), context.client.base, entry.arguments?.getString("id").orEmpty(), onBack = { context.navController.popBackStack() })
        }
    }
}

@Composable
private fun sheetsModel(context: PerspectiveContext, entry: NavBackStackEntry): SheetsViewModel {
    val owner = remember(entry) { context.navController.getBackStackEntry(GRAPH) }
    return viewModel(
        owner,
        factory = viewModelFactory {
            initializer {
                val session = context.session
                SheetsViewModel(SheetApi(context.client), ChatApi(context.client), { session.lastWorkspace }, { session.lastWorkspace = it })
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetListScreen(model: SheetsViewModel, onOpen: (String) -> Unit, onPerspective: (Perspective) -> Unit) {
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
        }
        HorizontalDivider(color = Ork.border)
        if (making) {
            NewItemSheet(
                "New sheet",
                "Name",
                state.creating,
                state.createError,
                onDismiss = { making = false },
                onCreate = { name -> model.create(name) { id -> making = false; onOpen(id) } },
            )
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OrkField(state.query, model::search, "Search sheets…", leading = OrkIcons.Search)
            state.error?.let { Banner(it) }
        }
        HorizontalDivider(color = Ork.border)
        PullToRefreshBox(state.refreshing, { model.refresh(pulled = true) }, Modifier.weight(1f)) {
            val listed = state.listed
            when {
                listed == null -> Centred(if (state.error == null) "Loading…" else "")
                listed.isEmpty() && state.query.isNotBlank() -> Centred("No sheet is called that.")
                listed.isEmpty() -> Centred("This workspace has no sheets yet. The + below starts one.")
                else -> LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = PaddingValues(bottom = 84.dp)) {
                    items(listed, key = { it.id }) { sheet ->
                        Column(
                            Modifier.fillMaxWidth().clickable { onOpen(sheet.id) }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(sheet.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(Feeds.shortAge(sheet.updatedAt), style = MonoLabel, color = Ork.textMuted)
                            }
                            Text(
                                listOfNotNull(
                                    if (sheet.tabCount == 1) "1 tab" else "${sheet.tabCount} tabs",
                                    if (sheet.cellCount == 1) "1 cell" else "${sheet.cellCount} cells",
                                    sheet.updatedBy.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                                style = MonoLabel,
                                color = Ork.textMuted,
                            )
                        }
                        HorizontalDivider(color = Ork.border)
                    }
                }
            }
            NewButton("New sheet", state.workspace != null) { model.forgetCreateError(); making = true }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetScreen(model: SheetsViewModel, base: String, id: String, onBack: () -> Unit) {
    val state by model.state.collectAsState()
    val open = state.open
    // Read again on every return, so what was changed on the web meanwhile is what is shown.
    LifecycleResumeEffect(id) {
        model.open(id)
        onPauseOrDispose { }
    }
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        TopBar(open.sheet?.name.orEmpty(), onBack) {
            open.sheet?.let { sheet ->
                OrkIconButton(OrkIcons.ExternalLink, "Open on the web", {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${base.trimEnd('/')}/workspace/${sheet.workspaceId}/design/sheets/${sheet.id}"))) }
                }, iconSize = 18.dp)
            }
        }
        val tab = open.tabs.getOrNull(open.tab)
        when {
            open.error != null -> Column(Modifier.padding(16.dp)) {
                Banner(open.error)
                TextButton({ model.open(id) }) { Text("Try again", color = Ork.accent) }
            }
            open.sheet == null || open.id != id -> Centred("Loading…")
            tab == null -> Centred("This sheet has no tabs.")
            else -> {
                Box(Modifier.weight(1f)) { Grid(tab, open.editing, model::edit) }
                if (open.tabs.size > 1) {
                    HorizontalDivider(color = Ork.border)
                    LazyRow(
                        Modifier.navigationBarsPadding(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(open.tabs) { at, one -> TabChip(one.name, at == open.tab) { model.chooseTab(at) } }
                    }
                }
            }
        }
    }

    val address = open.editing
    if (address != null && tab(open) != null) {
        ModalBottomSheet(model::stopEditing, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
            CellEditor(address, tab(open)!!, open, model)
        }
    }
}

private fun tab(open: OpenSheet) = open.tabs.getOrNull(open.tab)

@Composable
private fun TabChip(name: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Ork.radius6)
    Text(
        name,
        Modifier.clip(shape).background(if (selected) Ork.accentSoft else Ork.surfaceRaised)
            .border(1.dp, if (selected) Ork.accent else Ork.border, shape)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) Ork.textPrimary else Ork.textSecondary,
    )
}

/**
 * The tab as a grid of what each cell comes to: numbers to the right as a spreadsheet sets them, errors in red. It
 * scrolls both ways, the column letters with it sideways; one more row and column than is filled, to type into.
 */
@Composable
private fun Grid(tab: SheetTab, editing: String?, onCell: (String) -> Unit) {
    val columns = maxOf(tab.columns + SPARE, LEAST_COLUMNS)
    val rows = maxOf(tab.rows + SPARE, LEAST_ROWS)
    val widths = remember(tab, columns) {
        (0 until columns).map { (tab.widths[Cells.column(it)] ?: WIDTH_USUAL).coerceAtLeast(WIDTH_LEAST).dp }
    }
    val total = HEADER_WIDTH + widths.fold(0.dp) { sum, w -> sum + w }
    Column(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
        Row(Modifier.background(Ork.surface)) {
            HeaderCell("", HEADER_WIDTH)
            widths.forEachIndexed { at, width -> HeaderCell(Cells.column(at), width) }
        }
        LazyColumn(Modifier.width(total).weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(rows, key = { it }) { row ->
                Row {
                    HeaderCell("${row + 1}", HEADER_WIDTH)
                    widths.forEachIndexed { column, width ->
                        val address = Cells.address(column, row)
                        Cell(tab.values[address], tab.cells[address], width, address == editing) { onCell(address) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, width: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.width(width).height(ROW_HEIGHT).background(Ork.surface).border(0.5.dp, Ork.border),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MonoLabel, color = Ork.textMuted, maxLines = 1)
    }
}

@Composable
private fun Cell(value: CellValue?, typed: String?, width: androidx.compose.ui.unit.Dp, selected: Boolean, onClick: () -> Unit) {
    // What it comes to; a cell the server has not worked out yet shows what was typed.
    val shown = value?.shown ?: typed.orEmpty()
    Box(
        Modifier.width(width).height(ROW_HEIGHT)
            .background(if (selected) Ork.accentSoft else Ork.bg)
            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) Ork.accent else Ork.border)
            .clickable(onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = if (value?.number == true) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Text(
            shown,
            style = MaterialTheme.typography.bodySmall,
            color = if (value?.error == true) Ork.danger else Ork.textBody,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            textAlign = if (value?.number == true) TextAlign.End else TextAlign.Start,
        )
    }
}

/** One cell: what was typed into it, which may be a formula, and what that comes to now. */
@Composable
private fun CellEditor(address: String, tab: SheetTab, open: OpenSheet, model: SheetsViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(address) { runCatching { focus.requestFocus() } }
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(address, style = MaterialTheme.typography.titleMedium, color = Ork.textPrimary)
            Text(tab.name, style = MonoLabel, color = Ork.textMuted)
        }
        OrkField(
            open.typed,
            model::type,
            "Text, a number, or a formula such as =SUM(A1:A4)",
            Modifier.focusRequester(focus),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { model.save() }),
            enabled = !open.saving,
        )
        val value = tab.values[address]
        val typed = tab.cells[address].orEmpty()
        // What it comes to, where that is not simply what was typed: a formula's answer, or its error.
        if (value != null && typed.startsWith("=")) {
            Text("= ${value.shown}", style = MaterialTheme.typography.bodyMedium, color = if (value.error) Ork.danger else Ork.textSecondary)
        }
        open.saveError?.let { Banner("$it The sheet has been read again; Save puts this cell into it as it is now.") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("Cancel", model::stopEditing, Modifier.weight(1f), enabled = !open.saving)
            PrimaryButton(if (open.saving) "Saving…" else "Save", model::save, Modifier.weight(1f), enabled = !open.saving && open.typed != typed)
        }
    }
}
