package io.mszymanski.orknux.mobile.feed

import androidx.compose.foundation.layout.navigationBarsPadding
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.semantics.Role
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.MarkdownText
import io.mszymanski.orknux.mobile.chat.whenLine
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.FieldLabel
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SecondaryButton
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.design.Tag
import io.mszymanski.orknux.mobile.shell.Perspective
import io.mszymanski.orknux.mobile.shell.PerspectiveMenu
import io.mszymanski.orknux.mobile.shell.PerspectiveContext

private const val GRAPH = "feeds"
private const val LIST = "feeds/list"
private const val SOURCES = "feeds/sources"
private const val ADD = "feeds/add"
private fun readRoute(itemId: String) = "feeds/read/$itemId"

/** Explore -> Feeds on the web: the workspace's news, one line an entry, each opening in a reader. */
val FeedsPerspective = Perspective(
    route = GRAPH,
    label = "Feeds",
    icon = OrkIcons.Newspaper,
    module = "explore.feeds",
) { context ->
    navigation(startDestination = LIST, route = GRAPH) {
        composable(LIST) { entry ->
            val model = feedsModel(context, entry)
            FeedListScreen(
                model,
                context.client.base,
                onOpen = { context.navController.navigate(readRoute(it)) },
                onSources = { context.navController.navigate(SOURCES) },
                onPerspective = context.switchTo,
            )
        }
        composable("feeds/read/{item}", listOf(navArgument("item") { type = NavType.StringType })) { entry ->
            val model = feedsModel(context, entry)
            FeedReaderScreen(model, context.client.base, entry.arguments?.getString("item").orEmpty(), onBack = { context.navController.popBackStack() })
        }
        composable(SOURCES) { entry ->
            val model = feedsModel(context, entry)
            FeedSourcesScreen(
                model,
                onBack = { context.navController.popBackStack() },
                onAdd = { model.startAdding(); context.navController.navigate(ADD) },
            )
        }
        composable(ADD) { entry ->
            val model = feedsModel(context, entry)
            AddFeedScreen(
                model,
                onBack = { context.navController.popBackStack() },
                // Back to the list, where the new source is the one chosen.
                onAdded = { context.navController.popBackStack(LIST, inclusive = false) },
            )
        }
    }
}

/** One model for the whole tab, so the reader opens the entry the list holds and the list sees what the reader marked. */
@Composable
private fun feedsModel(context: PerspectiveContext, entry: NavBackStackEntry): FeedsViewModel {
    val owner = remember(entry) { context.navController.getBackStackEntry(GRAPH) }
    val language = Feeds.language(LocalConfiguration.current.locales[0].toLanguageTag())
    return viewModel(
        owner,
        factory = viewModelFactory {
            initializer {
                val session = context.session
                FeedsViewModel(
                    FeedApi(context.client),
                    ChatApi(context.client),
                    AgentApi(context.client),
                    { session.lastWorkspace },
                    { session.lastWorkspace = it },
                    session.feedAnswerer,
                    session.feedDepth,
                    { session.feedAnswerer = it },
                    { session.feedDepth = it },
                    language,
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedListScreen(model: FeedsViewModel, base: String, onOpen: (String) -> Unit, onSources: () -> Unit, onPerspective: (Perspective) -> Unit) {
    val state by model.state.collectAsState()
    var digestOpen by rememberSaveable { mutableStateOf(false) }
    var confirmAllRead by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose { }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PerspectiveMenu(GRAPH, state.workspace, state.workspaces, model::chooseWorkspace, onPerspective, Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            val listed = state.items.orEmpty()
            OrkIconButton(OrkIcons.ListChecks, "Mark all as read", { confirmAllRead = true }, enabled = listed.any { !it.read })
            OrkIconButton(OrkIcons.Sparkles, "Summarize the list", { digestOpen = true }, enabled = listed.isNotEmpty())
            OrkIconButton(OrkIcons.Rss, "Feed sources", onSources, enabled = state.workspace != null)
        }
        HorizontalDivider(color = Ork.border)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OrkField(state.query, model::search, "Search feeds…", leading = OrkIcons.Search)
            state.error?.let { Banner(it) }
        }
        val sources = state.sources.orEmpty()
        if (sources.isNotEmpty()) {
            val chips = rememberLazyListState()
            // A source chosen from elsewhere - one just added - is brought into view.
            LaunchedEffect(state.selected, sources.size) {
                val at = state.selected?.let { id -> sources.indexOfFirst { it.id == id } + 1 } ?: 0
                if (at >= 0) chips.animateScrollToItem(at)
            }
            LazyRow(
                state = chips,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "all") { SourceChip("All", state.unread, false, state.selected == null) { model.choose(null) } }
                items(sources, key = { it.id }) { source ->
                    SourceChip(source.name, source.unreadCount, source.lastError != null, state.selected == source.id) { model.choose(source.id) }
                }
            }
        } else {
            Spacer(Modifier.height(10.dp))
        }
        HorizontalDivider(color = Ork.border)
        PullToRefreshBox(state.refreshing, model::refreshSources, Modifier.weight(1f)) {
            val items = state.items
            val list = rememberLazyListState()
            val nearEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 5 } == true } }
            LaunchedEffect(nearEnd, items?.size) { if (nearEnd) model.more() }
            when {
                items == null -> Centred(if (state.error == null) "Loading…" else "")
                state.sources?.isEmpty() == true -> Centred("This workspace follows no feeds yet. Add one with the feed button above.")
                items.isEmpty() && state.query.isNotBlank() -> Centred("Nothing listed holds those words.")
                items.isEmpty() -> Centred("Nothing here yet. Pull down to read the feeds now.")
                else -> {
                    LazyColumn(Modifier.fillMaxSize(), state = list) {
                        items(items, key = { it.id }) { item ->
                            FeedRow(item, onOpen = { onOpen(item.id) }, onBookmark = { model.toggleBookmark(item) })
                            HorizontalDivider(color = Ork.border)
                        }
                        if (state.loadingMore) item(key = "more") { Centred("Loading…", Modifier.padding(16.dp)) }
                    }
                    val scope = rememberCoroutineScope()
                    val down by remember { derivedStateOf { list.firstVisibleItemIndex >= TO_TOP_ROWS } }
                    ToTop(down) { scope.launch { list.animateScrollToItem(0) } }
                }
            }
        }
    }

    if (confirmAllRead) {
        val what = state.source?.name?.let { "every entry of $it" } ?: "every entry of every source"
        ConfirmDialog("Mark all as read?", "This marks $what as read, for you only.", "Mark as read", danger = false,
            onConfirm = { confirmAllRead = false; model.markAllRead() }, onDismiss = { confirmAllRead = false })
    }
    if (digestOpen) {
        ModalBottomSheet({ digestOpen = false }, containerColor = Ork.surface) {
            DigestSheet(state, model, base)
        }
    }
}

@Composable
private fun DigestSheet(state: FeedsState, model: FeedsViewModel, base: String) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionLabel("Digest")
        val what = state.source?.name ?: "all sources"
        val count = state.items.orEmpty().size
        Text(
            "What the $count ${if (count == 1) "entry" else "entries"} listed from $what are about.",
            style = MaterialTheme.typography.bodySmall,
            color = Ork.textSecondary,
        )
        SummarizeControls(state, state.digest.writing, state.digest.text != null, model::writeDigest, model)
        state.digest.error?.let { Banner(it) }
        state.digest.text?.let { MarkdownText(it, base) }
    }
}

/**
 * Summarize, who writes it and how long: the one row an entry's summary and the list's digest are both asked with. With
 * [folding], Summarize stands alone and a chevron beside it opens the two pickers under it; what is picked is kept
 * either way, so every summary is written as last chosen.
 */
@Composable
internal fun SummarizeControls(state: FeedsState, writing: Boolean, shown: Boolean, onSummarize: () -> Unit, model: FeedsViewModel, folding: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(false) }
    val pickers = @Composable {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val answerer = state.answerers.firstOrNull { it.key == state.answeredBy }
            Choice(answerer?.name ?: "No model", Modifier.weight(1f), state.answerers.map { it.key to (if (it.agent) "${it.name} · agent" else it.name) }, fill = true, onChoose = model::chooseAnswerer)
            Choice(state.depth.label, Modifier, FeedSummaryDepth.entries.map { it.name to it.label }) { model.chooseDepth(FeedSummaryDepth.valueOf(it)) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!folding) pickers()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Drawn as the pickers are, so they all line up: same border, corners and padding.
            val enabled = !writing && state.answeredBy != null
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised)
                    .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius6))
                    .clickable(enabled = enabled, role = Role.Button, onClick = onSummarize).padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when {
                        writing -> "Summarizing…"
                        shown -> "Summarize again"
                        else -> "Summarize"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) Ork.textPrimary else Ork.textMuted,
                )
            }
            if (folding) {
                Box(
                    Modifier.clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised)
                        .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius6))
                        .clickable(role = Role.Button, onClickLabel = if (open) "Hide the model and length" else "Choose the model and length") { open = !open }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        OrkIcons.ChevronDown,
                        if (open) "Hide the model and length" else "Choose the model and length",
                        Modifier.size(18.dp).rotate(if (open) 180f else 0f),
                        tint = Ork.textSecondary,
                    )
                }
            }
        }
        if (folding && open) pickers()
    }
}

/** A compact picker: what is chosen, and a menu of the rest. */
@Composable
internal fun Choice(label: String, modifier: Modifier, options: List<Pair<String, String>>, fill: Boolean = false, onChoose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            // [fill]: the picker is drawn across all the room it is given, not only as wide as what it says.
            (if (fill) Modifier.fillMaxWidth() else Modifier).clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised)
                .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius6))
                .clickable(enabled = options.isNotEmpty()) { open = true }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Filling, the words take the room and the arrow keeps to the right edge.
            Text(label, Modifier.weight(1f, fill = fill), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(OrkIcons.ChevronDown, null, Modifier.size(16.dp), tint = Ork.textSecondary)
        }
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            options.forEach { (key, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onChoose(key) }) }
        }
    }
}

@Composable
private fun SourceChip(name: String, unread: Int, failed: Boolean, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) Ork.surfaceHover else Ork.surfaceRaised)
            .border(1.dp, if (selected) Ork.textMuted else Ork.border, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (failed) Box(Modifier.size(6.dp).clip(CircleShape).background(Ork.danger))
        Text(name, style = MaterialTheme.typography.labelLarge, color = if (selected) Ork.textPrimary else Ork.textSecondary, maxLines = 1)
        if (unread > 0) Text(if (unread > 999) "999+" else unread.toString(), style = MonoLabel, color = Ork.textMuted)
    }
}

@Composable
private fun FeedRow(item: FeedItem, onOpen: () -> Unit, onBookmark: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!item.read) Box(Modifier.size(6.dp).clip(CircleShape).background(Ork.accent))
                Text(item.sourceName, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Ork.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Feeds.shortAge(item.publishedAt), style = MonoLabel, color = Ork.textMuted)
            }
            Text(
                item.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (item.read) FontWeight.Normal else FontWeight.SemiBold),
                color = if (item.read) Ork.textSecondary else Ork.textPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            val line = Feeds.plain(item.summary)
            if (line.isNotEmpty()) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (item.points != null || item.commentCount != null) {
                Text(
                    listOfNotNull(item.points?.let { "$it points" }, item.commentCount?.let { "$it comments" }).joinToString(" · "),
                    style = MonoLabel,
                    color = Ork.textMuted,
                )
            }
        }
        OrkIconButton(
            if (item.bookmarked) OrkIcons.BookmarkFilled else OrkIcons.Bookmark,
            if (item.bookmarked) "Remove the bookmark" else "Bookmark",
            onBookmark,
            tint = if (item.bookmarked) Ork.accent else Ork.textMuted,
            iconSize = 18.dp,
        )
    }
}

@Composable
internal fun Centred(text: String, modifier: Modifier = Modifier.fillMaxSize()) {
    Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Ork.textMuted)
    }
}

@Composable
internal fun TopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Column(Modifier.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OrkIconButton(OrkIcons.ArrowLeft, "Back", onBack, tint = Ork.textPrimary, iconSize = 18.dp)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            actions()
        }
        HorizontalDivider(color = Ork.border)
    }
}

// The sources.

@Composable
private fun FeedSourcesScreen(model: FeedsViewModel, onBack: () -> Unit, onAdd: () -> Unit) {
    val state by model.state.collectAsState()
    var editing by remember { mutableStateOf<FeedSource?>(null) }
    var removing by remember { mutableStateOf<FeedSource?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Feed sources", onBack) { OrkIconButton(OrkIcons.Plus, "Add a feed", onAdd, tint = Ork.textPrimary) }
        state.error?.let { Banner(it, modifier = Modifier.padding(16.dp)) }
        val sources = state.sources
        when {
            sources == null -> Centred("Loading…")
            sources.isEmpty() -> Centred("No feeds yet. Add one with + by its address, or a site's.")
            else -> LazyColumn(Modifier.weight(1f)) {
                items(sources, key = { it.id }) { source ->
                    SourceRow(source, onClick = { editing = source })
                    HorizontalDivider(color = Ork.border)
                }
                item(key = "elsewhere") {
                    Text(
                        "Web searches, Mastodon, Lemmy, PeerTube and other fediverse sources, workflows and OPML files are added on the web.",
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = Ork.textMuted,
                    )
                }
            }
        }
    }

    editing?.let { source ->
        EditSourceDialog(
            source,
            onSave = { name, url, every, done -> model.update(source, name, url, every) { problem -> done(problem); if (problem == null) editing = null } },
            onRemove = { editing = null; removing = source },
            onDismiss = { editing = null },
        )
    }
    removing?.let { source ->
        ConfirmDialog(
            "Remove ${source.name}?",
            "Its ${source.itemCount} entries go with it, with what anybody read or bookmarked of them.",
            "Remove",
            onConfirm = { removing = null; model.delete(source) },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun SourceRow(source: FeedSource, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(source.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Tag(kindLabel(source.kind), Ork.textSecondary, Ork.surfaceHover)
            }
            Feeds.reads(source)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(
                "${source.unreadCount} unread of ${source.itemCount} · ${Feeds.cadence(source)}",
                style = MaterialTheme.typography.bodySmall,
                color = Ork.textMuted,
            )
            source.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.danger, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
        Icon(OrkIcons.ChevronDown, null, Modifier.size(16.dp).rotate(-90f), tint = Ork.textMuted)
    }
}

private fun kindLabel(kind: FeedSourceKind) = if (kind == FeedSourceKind.OTHER) "SOURCE" else kind.name

@Composable
private fun EditSourceDialog(
    source: FeedSource,
    onSave: (name: String, url: String, every: FeedUpdateEvery, done: (String?) -> Unit) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(source.name) }
    var url by remember { mutableStateOf(source.url.orEmpty()) }
    var every by remember { mutableStateOf(source.updateEvery) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ork.surface,
        title = { Text(if (source.canEdit) "Edit the source" else source.name, style = MaterialTheme.typography.titleMedium) },
        text = {
            if (!source.canEdit) {
                Text(
                    source.owner?.let { "$it shares this source with the workspace; only they can change it." }
                        ?: "This source is shared with the workspace; only whoever added it can change it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ork.textSecondary,
                )
                return@AlertDialog
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FieldLabel("Name")
                OrkField(name, { name = it }, "Name")
                if (source.kind == FeedSourceKind.RSS) {
                    FieldLabel("Address")
                    OrkField(url, { url = it }, "https://…", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                }
                if (source.kind != FeedSourceKind.WORKFLOW) {
                    FieldLabel("Server reads the feed")
                    val options = FeedUpdateEvery.entries.map { it.name to if (it == FeedUpdateEvery.DEFAULT) Feeds.cadence(source.copy(updateEvery = it)) else it.label }
                    Choice(options.first { it.first == every.name }.second, Modifier.fillMaxWidth(), options) { every = FeedUpdateEvery.valueOf(it) }
                    whenLine(source.lastFetchedAt)?.let { Text("Last read $it", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
                }
                problem?.let { Banner(it) }
                TextButton(onRemove) { Text("Remove the source", color = Ork.danger) }
            }
        },
        confirmButton = {
            if (!source.canEdit) {
                TextButton(onDismiss) { Text("Close", color = Ork.accent) }
                return@AlertDialog
            }
            TextButton(
                {
                    saving = true
                    problem = null
                    onSave(name, url, every) { said -> saving = false; problem = said }
                },
                enabled = !saving && name.isNotBlank(),
            ) { Text(if (saving) "Saving…" else "Save", color = Ork.accent) }
        },
        dismissButton = { if (source.canEdit) TextButton(onDismiss) { Text("Cancel", color = Ork.textSecondary) } },
    )
}

@Composable
private fun AddFeedScreen(model: FeedsViewModel, onBack: () -> Unit, onAdded: () -> Unit) {
    val state by model.state.collectAsState()
    val adding = state.adding
    var name by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        TopBar("Add a feed", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "A feed's address, or a site's that names its feed, as most blogs and news sites do.",
                style = MaterialTheme.typography.bodySmall,
                color = Ork.textSecondary,
            )
            FieldLabel("Address")
            OrkField(adding.url, model::typeAddress, "blog.example.com/feed.xml", leading = OrkIcons.Rss,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            when {
                adding.previewing -> Text("Reading the address…", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                adding.problem != null -> Banner(adding.problem)
                adding.preview != null -> PreviewCard(adding.preview)
            }
            FieldLabel("Name")
            OrkField(name, { name = it }, adding.preview?.title?.let { "$it (the feed's own)" } ?: "The feed's own title")
            PrimaryButton(
                if (adding.saving) "Adding…" else "Add",
                { model.add(name) { name = ""; onAdded() } },
                Modifier.fillMaxWidth(),
                enabled = adding.preview != null && !adding.saving,
            )
            Text(
                "Web searches, Mastodon, Lemmy, PeerTube and other fediverse sources, workflows and OPML files are added on the web.",
                style = MaterialTheme.typography.bodySmall,
                color = Ork.textMuted,
            )
            Recommended(state, model)
        }
    }
}

/** How many recommendations show before More. */
private const val RECOMMENDED_SHOWN = 5

/**
 * Feeds to follow next, under the form: the directory's other feeds of the topics and countries the workspace's own
 * are filed under, each saying which led there, added in a tap. Nothing at all where there is nothing to suggest.
 */
@Composable
private fun Recommended(state: FeedsState, model: FeedsViewModel) {
    val adding = state.adding
    var all by rememberSaveable { mutableStateOf(false) }
    val followed = state.sources.orEmpty().mapNotNull { it.url?.let(Feeds::sameAddress) }.toSet()
    val left = adding.recommended.orEmpty().filter { Feeds.sameAddress(it.url) !in followed }
    if (left.isEmpty()) return
    SectionLabel("Recommended", Modifier.padding(top = 12.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised)
            .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius6)),
    ) {
        val shown = if (all) left else left.take(RECOMMENDED_SHOWN)
        shown.forEachIndexed { index, one ->
            if (index > 0) HorizontalDivider(color = Ork.border)
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(OrkIcons.Rss, null, Modifier.size(14.dp), tint = Ork.textMuted)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(one.title.ifBlank { one.url }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Feeds.becauseSaid(one.because), style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    adding.refused[one.url]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.danger) }
                }
                if (adding.addingRecommended == one.url) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Ork.accent, strokeWidth = 2.dp)
                    }
                } else {
                    OrkIconButton(OrkIcons.Plus, "Add ${one.title}", { model.addRecommended(one) }, Modifier.size(40.dp),
                        enabled = adding.addingRecommended == null, iconSize = 16.dp)
                }
            }
        }
    }
    if (left.size > RECOMMENDED_SHOWN) {
        Text(
            if (all) "Fewer" else "${left.size - RECOMMENDED_SHOWN} more",
            Modifier.clip(RoundedCornerShape(Ork.radius6)).clickable { all = !all }.padding(vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            color = Ork.accent,
        )
    }
}

/** How far down a list is, in rows, before it offers the way back up: about the web's 400 pixels. */
private const val TO_TOP_ROWS = 3

/**
 * Back to the top, at the bottom right of a pane scrolled well down ([lift] above a bigger button already there, centred on it; [gap] above the bottom edge); it fades in and out rather than jumping. The
 * web's, for the list and the open article alike.
 */
@Composable
internal fun BoxScope.ToTop(
    shown: Boolean,
    lift: Dp = 0.dp,
    gap: Dp = 16.dp,
    /** The other way: to the end, for a page whose news is at the bottom. */
    down: Boolean = false,
    /** False where something below it already stands clear of the navigation bar, as a composer does. */
    insets: Boolean = true,
    onClick: () -> Unit,
) {
    val label = if (down) "To the end" else "Back to top"
    AnimatedVisibility(shown, Modifier.align(Alignment.BottomEnd).padding(start = 16.dp, top = 16.dp, end = if (lift > 0.dp) 20.dp else 16.dp, bottom = gap + lift).then(if (insets) Modifier.navigationBarsPadding() else Modifier), enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Ork.surfaceRaised).border(1.dp, Ork.border, CircleShape)
                .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { Icon(if (down) OrkIcons.ArrowDown else OrkIcons.ArrowUp, null, Modifier.size(18.dp), tint = Ork.textSecondary) }
    }
}

@Composable
private fun PreviewCard(preview: FeedPreview) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised)
            .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius6)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(preview.title ?: preview.url, style = MaterialTheme.typography.titleSmall)
        Text(preview.url, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (preview.titles.isEmpty()) {
            Text("It lists nothing yet.", style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary)
        }
        preview.titles.take(5).forEach {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("•", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** For the reader: Ork's colours as CSS. */
internal fun css(color: Color): String = String.format("#%06X", 0xFFFFFF and color.toArgb())
