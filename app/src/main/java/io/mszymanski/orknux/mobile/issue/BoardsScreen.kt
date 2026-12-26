package io.mszymanski.orknux.mobile.issue

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.mszymanski.orknux.mobile.chat.rememberSafeUriHandler
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.JetBrainsMono
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.NewItemSheet
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.feed.Centred
import io.mszymanski.orknux.mobile.feed.Feeds
import io.mszymanski.orknux.mobile.feed.TopBar
import kotlinx.coroutines.launch

/**
 * Workspace -> Issues -> Boards on the web, a column at a time: a phone is one column wide, so the columns are
 * pages to swipe between, with their names and counts in a row above as tabs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoardsScreen(model: BoardsViewModel, base: String, onIssue: (Int) -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsState()
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }
    var menu by remember { mutableStateOf(false) }
    /** The board being written: an empty one for a new board. */
    var editing by remember { mutableStateOf<IssueBoard?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<IssueCard?>(null) }
    var addingTo by rememberSaveable { mutableStateOf<String?>(null) }
    val links = rememberSafeUriHandler()
    val chosen = state.boards?.firstOrNull { it.id == state.chosen }
    val drawn = state.drawn?.takeIf { it.board.id == state.chosen }

    Column(Modifier.fillMaxSize()) {
        TopBar(chosen?.name ?: "Boards", onBack) {
            OrkIconButton(OrkIcons.Plus, "New board", { model.forgetCheck(); editing = IssueBoard() }, iconSize = 18.dp)
            if (chosen != null) {
                Box {
                    OrkIconButton(OrkIcons.ChevronDown, "More", { menu = true }, iconSize = 18.dp)
                    DropdownMenu(menu, { menu = false }, containerColor = Ork.surfaceRaised) {
                        DropdownMenuItem({ Text("Edit board") }, { menu = false; model.forgetCheck(); editing = chosen; model.check(chosen.query) })
                        DropdownMenuItem({ Text("Open on the web") }, { menu = false; links.openUri(Boards.webAddress(base, chosen)) })
                        DropdownMenuItem({ Text("Delete board", color = Ork.danger) }, { menu = false; deleting = true })
                    }
                }
            }
        }
        val boards = state.boards
        if (!boards.isNullOrEmpty() && boards.size > 1) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(boards, key = { it.id }) { board -> FilterChip(board.name, board.id == state.chosen) { model.choose(board.id) } }
            }
        }
        state.error?.let { Banner(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        when {
            boards == null -> Centred(if (state.error == null) "Loading…" else "")
            boards.isEmpty() -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("No boards yet. A board is a query: the issues it finds, in a column for each status.", style = MaterialTheme.typography.bodyMedium, color = Ork.textSecondary)
                PrimaryButton("New board", { model.forgetCheck(); editing = IssueBoard() })
            }
            drawn == null -> Centred(if (state.error == null) "Loading…" else "")
            else -> Board(drawn, state.refreshing, { model.refresh(pulled = true) }, onIssue, onMove = { moving = it }, onAdd = { model.forgetAddError(); addingTo = it })
        }
    }

    editing?.let { board ->
        BoardEditor(
            board,
            state.check,
            state.busy,
            state.saveError,
            onQuery = model::check,
            onSave = { name, query -> model.save(board.id.ifEmpty { null }, name, query) { editing = null } },
            onDismiss = { editing = null },
        )
    }
    moving?.let { card ->
        MoveSheet(card, drawn?.columns.orEmpty(), onMove = { status -> moving = null; model.move(card, status) }, onDismiss = { moving = null })
    }
    addingTo?.let { status ->
        val column = drawn?.columns?.firstOrNull { it.status == status }
        NewItemSheet(
            "Add to ${column?.label ?: Issues.spoken(status)}",
            "What is wrong",
            state.adding,
            state.addError,
            onDismiss = { addingTo = null },
            onCreate = { title -> model.add(status, title) { addingTo = null } },
            note = "Filed straight into this column.",
        )
    }
    if (deleting && chosen != null) {
        ConfirmDialog(
            "Delete ${chosen.name}?",
            "Only the board goes: its issues stay where they are.",
            "Delete",
            onConfirm = { deleting = false; model.delete(chosen.id) },
            onDismiss = { deleting = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Board(
    drawn: BoardDrawn,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onIssue: (Int) -> Unit,
    onMove: (IssueCard) -> Unit,
    onAdd: (String) -> Unit,
) {
    val columns = drawn.columns
    val pager = rememberPagerState(pageCount = { columns.size })
    val tabs = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // The tab in view follows the column swiped to.
    LaunchedEffect(pager.currentPage) { if (columns.isNotEmpty()) tabs.animateScrollToItem(pager.currentPage) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(Boards.total(drawn), style = MonoLabel, color = if (drawn.cut) Ork.amber else Ork.textMuted)
            if (drawn.board.query.isNotBlank()) {
                Text(drawn.board.query, style = TextStyle(fontFamily = JetBrainsMono, fontSize = 11.sp), color = Ork.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyRow(state = tabs, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(columns, key = { _, column -> column.status }) { index, column ->
                FilterChip("${column.label} ${column.total}", pager.currentPage == index, Issues.colour(column.status(), column.status)) {
                    scope.launch { pager.animateScrollToPage(index) }
                }
            }
        }
        HorizontalDivider(color = Ork.border)
        PullToRefreshBox(refreshing, onRefresh, Modifier.weight(1f)) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { columns[it].status }) { page ->
                val column = columns[page]
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "add") {
                        Text(
                            "+ Add issue",
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable { onAdd(column.status) }.padding(vertical = 8.dp, horizontal = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = Ork.textSecondary,
                        )
                    }
                    if (column.issues.isEmpty()) {
                        item(key = "none") { Text("Nothing here.", Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
                    }
                    items(column.issues, key = { it.id }) { card -> Card(card, drawn.board.project?.key, { onIssue(card.number) }, { onMove(card) }) }
                    if (column.total > column.issues.size) {
                        item(key = "more") {
                            Text("${column.total - column.issues.size} more not drawn.", Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                        }
                    }
                }
            }
        }
    }
}

private fun BoardColumn.status() = IssueStatus(key = status, label = label, color = color, closed = closed)

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun Card(card: IssueCard, key: String?, onOpen: () -> Unit, onMove: () -> Unit) {
    val shape = RoundedCornerShape(Ork.radius8)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Ork.surfaceRaised).border(1.dp, Ork.border, shape)
            .combinedClickable(onClick = onOpen, onLongClick = onMove, onLongClickLabel = "Move to another column")
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(listOfNotNull(key, "#${card.number}").joinToString(" "), card.type, card.assignee, Feeds.shortAge(card.updatedAt).takeIf { it.isNotEmpty() }).joinToString(" · "),
                style = MonoLabel,
                color = Ork.textMuted,
            )
            if (card.labels.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    card.labels.forEach { LabelTag(it) }
                }
            }
        }
        OrkIconButton(OrkIcons.ChevronDown, "Move #${card.number} to another column", onMove, iconSize = 16.dp, tint = Ork.textMuted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoveSheet(card: IssueCard, columns: List<BoardColumn>, onMove: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).navigationBarsPadding()) {
            Text("Move #${card.number} to", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
            Text(card.title, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            columns.forEach { column ->
                val here = column.status == card.status
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !here) { onMove(column.status) }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Issues.colour(column.status(), column.status)))
                    Text(column.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = if (here) Ork.textMuted else Ork.textPrimary)
                    if (here) Text("Here now", style = MonoLabel, color = Ork.textMuted)
                }
            }
        }
    }
}

/** A board's name and query, the query checked by the server as it is typed. */
@Composable
private fun BoardEditor(
    board: IssueBoard,
    check: QueryCheck?,
    busy: Boolean,
    error: String?,
    onQuery: (String) -> Unit,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(board.name) }
    var query by rememberSaveable { mutableStateOf(board.query) }
    val reads = check?.valid != false
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Ork.surface,
        title = { Text(if (board.id.isEmpty()) "New board" else "Edit board", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OrkField(name, { name = it }, "Name, like My work")
                OrkField(query, { query = it; onQuery(it) }, "Query; empty is every issue", Modifier.heightIn(min = 80.dp, max = 200.dp), singleLine = false)
                Boards.said(check)?.let { Text(it, style = MonoLabel, color = if (check?.valid == true) Ork.textMuted else Ork.danger) }
                Text(
                    "For example: status in (Open, \"In progress\") AND assignee = currentUser() ORDER BY updated DESC",
                    style = TextStyle(fontFamily = JetBrainsMono, fontSize = 11.sp, lineHeight = 15.sp),
                    color = Ork.textMuted,
                )
                error?.let { Banner(it) }
            }
        },
        confirmButton = {
            TextButton({ onSave(name.trim(), query.trim()) }, enabled = !busy && name.isNotBlank() && reads) {
                Text("Save", color = if (!busy && name.isNotBlank() && reads) Ork.accent else Ork.textMuted)
            }
        },
        dismissButton = { TextButton({ onDismiss() }, enabled = !busy) { Text("Cancel", color = Ork.textSecondary) } },
    )
}
