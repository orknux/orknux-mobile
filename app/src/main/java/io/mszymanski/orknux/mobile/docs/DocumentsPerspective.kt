package io.mszymanski.orknux.mobile.docs

import androidx.compose.foundation.background

import androidx.compose.foundation.border

import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.Arrangement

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

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.material3.ExperimentalMaterial3Api

import androidx.compose.material3.HorizontalDivider

import androidx.compose.material3.Icon

import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.Text

import androidx.compose.material3.pulltorefresh.PullToRefreshBox

import androidx.compose.runtime.Composable

import androidx.compose.runtime.collectAsState

import androidx.compose.runtime.derivedStateOf

import androidx.compose.runtime.getValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.remember

import androidx.compose.runtime.rememberCoroutineScope

import androidx.compose.runtime.setValue

import androidx.compose.ui.Alignment

import androidx.compose.ui.Modifier

import androidx.compose.ui.draw.clip

import androidx.compose.ui.semantics.Role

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

import io.mszymanski.orknux.mobile.design.OrkIcons

import io.mszymanski.orknux.mobile.design.ABOVE_NEW_BUTTON

import io.mszymanski.orknux.mobile.design.NewButton

import io.mszymanski.orknux.mobile.design.NewItemSheet

import androidx.compose.runtime.saveable.rememberSaveable

import io.mszymanski.orknux.mobile.feed.Centred

import io.mszymanski.orknux.mobile.feed.Feeds

import io.mszymanski.orknux.mobile.feed.ToTop

import io.mszymanski.orknux.mobile.shell.Perspective

import io.mszymanski.orknux.mobile.shell.PerspectiveContext

import io.mszymanski.orknux.mobile.shell.PerspectiveMenu

import kotlinx.coroutines.launch


private const val GRAPH = "documents"
private const val LIST = "documents/list"
private fun readRoute(id: String) = "documents/read/$id"

/** Design -> Documents on the web, to read: what the workspace has written, by folder, and a search through all of it. */
val DocumentsPerspective = Perspective(
    route = GRAPH,
    label = "Documents",
    icon = OrkIcons.File,
    module = "design.documents",
    barLabel = "Docs",
) { context ->
    navigation(startDestination = LIST, route = GRAPH) {
        composable(LIST) { entry ->
            DocumentListScreen(
                documentsModel(context, entry),
                onOpen = { context.navController.navigate(readRoute(it)) },
                onPerspective = context.switchTo,
            )
        }
        composable("documents/read/{id}", listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            DocumentEditorScreen(
                context.client,
                entry.arguments?.getString("id").orEmpty(),
                onOpen = { context.navController.navigate(readRoute(it)) },
                onBack = { context.navController.popBackStack() },
            )
        }
    }
}

@Composable
private fun documentsModel(context: PerspectiveContext, entry: NavBackStackEntry): DocumentsViewModel {
    val owner = remember(entry) { context.navController.getBackStackEntry(GRAPH) }
    return viewModel(
        owner,
        factory = viewModelFactory {
            initializer {
                val session = context.session
                DocumentsViewModel(DocumentApi(context.client), ChatApi(context.client), { session.lastWorkspace }, { session.lastWorkspace = it })
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentListScreen(model: DocumentsViewModel, onOpen: (String) -> Unit, onPerspective: (Perspective) -> Unit) {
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
            val folder = state.catalogs.orEmpty().firstOrNull { it.id == state.catalog }?.name
            NewItemSheet(
                "New document",
                "Name",
                state.creating,
                state.createError,
                onDismiss = { making = false },
                onCreate = { name -> model.create(name) { id -> making = false; onOpen(id) } },
                note = folder?.let { "In $it" },
            )
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OrkField(state.query, model::search, "Search documents…", leading = OrkIcons.Search)
            state.error?.let { Banner(it) }
        }
        val catalogs = state.catalogs.orEmpty()
        // Folders only while not searching: a search goes through all of them.
        if (catalogs.size > 1 && state.query.isBlank()) {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "all") { FolderChip("All", null, state.catalog == null) { model.chooseCatalog(null) } }
                items(catalogs, key = { it.id }) { catalog ->
                    FolderChip(catalog.name, catalog.documentCount, state.catalog == catalog.id) { model.chooseCatalog(catalog.id) }
                }
            }
        } else {
            Spacer(Modifier.height(10.dp))
        }
        HorizontalDivider(color = Ork.border)
        PullToRefreshBox(state.refreshing, { model.refresh(pulled = true) }, Modifier.weight(1f)) {
            val list = rememberLazyListState()
            val hits = state.hits
            val documents = state.documents
            when {
                state.query.isNotBlank() && hits == null -> Centred("Searching…")
                hits != null && hits.isEmpty() -> Centred("No document holds those words.")
                hits != null -> LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 84.dp)) {
                    items(hits, key = { it.document.id }) { hit ->
                        DocumentRow(hit.document, hit.snippet, showFolder = true) { onOpen(hit.document.id) }
                        HorizontalDivider(color = Ork.border)
                    }
                }
                documents == null -> Centred(if (state.error == null) "Loading…" else "")
                documents.isEmpty() && state.catalog != null -> Centred("Nothing in this folder yet.")
                documents.isEmpty() -> Centred("This workspace has no documents yet. The + below starts one.")
                else -> LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 84.dp)) {
                    items(documents, key = { it.id }) { document ->
                        DocumentRow(document, document.excerpt, showFolder = state.catalog == null && catalogs.size > 1) { onOpen(document.id) }
                        HorizontalDivider(color = Ork.border)
                    }
                }
            }
            val scope = rememberCoroutineScope()
            val down by remember { derivedStateOf { list.firstVisibleItemIndex >= 3 } }
            ToTop(down, lift = ABOVE_NEW_BUTTON) { scope.launch { list.animateScrollToItem(0) } }
            NewButton("New document", state.workspace != null) { model.forgetCreateError(); making = true }
        }
    }
}

@Composable
private fun FolderChip(name: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Ork.radius6)
    Row(
        Modifier.clip(shape).background(if (selected) Ork.accentSoft else Ork.surfaceRaised)
            .border(1.dp, if (selected) Ork.accent else Ork.border, shape)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (count != null) Icon(OrkIcons.Folder, null, Modifier.size(14.dp), tint = if (selected) Ork.accent else Ork.textMuted)
        Text(name, style = MaterialTheme.typography.labelLarge, color = if (selected) Ork.textPrimary else Ork.textSecondary)
        if (count != null) Text("$count", style = MonoLabel, color = Ork.textMuted)
    }
}

@Composable
private fun DocumentRow(document: DesignDocument, line: String, showFolder: Boolean, onOpen: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(document.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(Feeds.shortAge(document.updatedAt), style = MonoLabel, color = Ork.textMuted)
        }
        val plain = Documents.plain(line)
        if (plain.isNotEmpty()) Text(plain, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(document.catalogName.takeIf { showFolder && it.isNotBlank() }, Documents.words(document.words), document.updatedBy.takeIf { it.isNotBlank() })
                .joinToString(" · "),
            style = MonoLabel,
            color = Ork.textMuted,
        )
    }
}

object Documents {
    /** "edited 5min ago by Maya", "edited just now by Maya"; nothing where nobody is named. */
    fun edited(updatedAt: String, by: String, now: java.time.Instant = java.time.Instant.now()): String? {
        if (by.isBlank()) return null
        return when (val age = Feeds.shortAge(updatedAt, now)) {
            "" -> "edited by $by"
            "now" -> "edited just now by $by"
            else -> "edited $age ago by $by"
        }
    }

    /** "1,204 words", or nothing for an empty one. */
    fun words(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> "1 word"
        else -> "%,d words".format(java.util.Locale.ROOT, count)
    }

    /** A search's passage and an excerpt as one line: the server marks the words found, which a row does not draw. */
    fun plain(text: String): String = text.replace(Regex("<[^>]+>"), "").replace(Regex("\\s+"), " ").trim()

    /** Where the web's editor has it, with what the phone's has not: pictures, notes and the document's pages. */
    fun webAddress(base: String, document: DesignDocument): String =
        "${base.trimEnd('/')}/workspace/${document.workspaceId}/design/documents/${document.id}"
}
