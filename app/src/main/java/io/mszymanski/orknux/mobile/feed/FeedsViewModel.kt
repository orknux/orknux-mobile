package io.mszymanski.orknux.mobile.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.mszymanski.orknux.mobile.agent.AgentApi
import io.mszymanski.orknux.mobile.chat.ChatApi
import io.mszymanski.orknux.mobile.chat.Workspace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** How long the search waits after the last key, and the address field before it is read. */
private const val SEARCH_PAUSE_MS = 300L
private const val PREVIEW_PAUSE_MS = 600L

/** As many recommendations as the web asks for in Discover; the add page shows five until asked for more. */
private const val RECOMMENDATIONS = 50

/** After Refresh on a workflow source, when to look for what its run returned: its entries arrive when the run ends. */
private val WORKFLOW_LOOKS_MS = listOf(3_000L, 10_000L, 30_000L)

data class FeedsState(
    val workspaces: List<Workspace> = emptyList(),
    val workspace: Workspace? = null,
    val sources: List<FeedSource>? = null,
    /** The source listed, or null for all of them. */
    val selected: String? = null,
    val query: String = "",
    val items: List<FeedItem>? = null,
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val answerers: List<Answerer> = emptyList(),
    val answeredBy: String? = null,
    val depth: FeedSummaryDepth = FeedSummaryDepth.BRIEF,
    val reader: Reader = Reader(),
    val digest: Digest = Digest(),
    val adding: Adding = Adding(),
) {
    val source: FeedSource? get() = sources?.firstOrNull { it.id == selected }
    val unread: Int get() = sources.orEmpty().sumOf { it.unreadCount }
    fun item(id: String): FeedItem? = items?.firstOrNull { it.id == id }
}

/** The entry open in the reader. */
data class Reader(
    val itemId: String? = null,
    val article: FeedArticle? = null,
    val articleError: String? = null,
    val summary: String? = null,
    val summarizing: Boolean = false,
    val summaryError: String? = null,
)

/** The list's digest: written for this list, this answerer and this length, and kept while the app is open. */
data class Digest(val text: String? = null, val writing: Boolean = false, val error: String? = null)

/** Add a source: what the address typed leads to, read as it is typed. */
data class Adding(
    val url: String = "",
    val preview: FeedPreview? = null,
    val previewing: Boolean = false,
    val problem: String? = null,
    val saving: Boolean = false,
    /** Feeds to follow next, asked once each time the page opens; null until answered. */
    val recommended: List<FeedRecommendation>? = null,
    /** The address of the recommendation being added, one at a time. */
    val addingRecommended: String? = null,
    /** Why a recommendation could not be added, by its address. */
    val refused: Map<String, String> = emptyMap(),
)

class FeedsViewModel(
    private val api: FeedApi,
    private val chats: ChatApi,
    private val agents: AgentApi,
    private val rememberedWorkspace: () -> String?,
    private val rememberWorkspace: (String) -> Unit,
    answeredBy: String?,
    depth: String?,
    private val rememberAnswerer: (String) -> Unit,
    private val rememberDepth: (String) -> Unit,
    private val language: String,
) : ViewModel() {
    private val _state = MutableStateFlow(
        FeedsState(answeredBy = answeredBy, depth = FeedSummaryDepth.entries.firstOrNull { it.name == depth } ?: FeedSummaryDepth.BRIEF),
    )
    val state: StateFlow<FeedsState> = _state.asStateFlow()

    private var listJob: Job? = null
    private var searchJob: Job? = null
    private var readerJob: Job? = null
    private var previewJob: Job? = null
    private var looksJob: Job? = null
    private val digests = mutableMapOf<String, String>()

    /** Which list is shown: the one a page or a digest belongs to. */
    private val listKey: String get() = _state.value.let { "${it.workspace?.id}|${it.selected}|${it.query.trim()}" }
    private val digestKey: String get() = _state.value.let { "$listKey|${it.answeredBy}|${it.depth}" }

    /** Workspaces, sources and the first page; what the list's pull and its return to the screen do. */
    fun refresh() {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                val workspaces = chats.workspaces()
                val wanted = rememberedWorkspace()
                val chosen = workspaces.firstOrNull { it.id == wanted } ?: workspaces.firstOrNull()
                if (_state.value.workspace != null && chosen?.id != _state.value.workspace?.id) {
                    digests.clear()
                    _state.update { it.copy(sources = null, items = null, selected = null, answerers = emptyList(), digest = Digest(), reader = Reader()) }
                }
                _state.update { it.copy(workspaces = workspaces, workspace = chosen) }
                if (chosen == null) {
                    _state.update { it.copy(sources = emptyList(), items = emptyList(), error = null) }
                } else {
                    reload(chosen.id)
                    if (_state.value.answerers.isEmpty()) loadAnswerers(chosen.id)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The feeds could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private suspend fun reload(workspaceId: String) {
        val sources = api.sources(workspaceId)
        // A source deleted elsewhere lists all of them again rather than nothing.
        val selected = _state.value.selected?.takeIf { id -> sources.any { it.id == id } }
        _state.update { it.copy(sources = sources, selected = selected) }
        val first = api.items(workspaceId, selected, 0, _state.value.query)
        _state.update { it.copy(items = first.items, page = 0, hasMore = first.hasMore, error = null) }
        showKeptDigest()
    }

    private suspend fun loadAnswerers(workspaceId: String) {
        val agentsFound = runCatching { agents.agents(workspaceId) }.getOrDefault(emptyList())
            .filter { it.enabled && it.modelName != null }
            .map { it.id to it.name }
        val models = runCatching { chats.chatModels(workspaceId) }.getOrDefault(emptyList()).map { it.id to it.name }
        val answerers = Feeds.answerers(agentsFound, models)
        _state.update { state ->
            // A remembered answerer that is gone, or none yet, falls to the first: Summarize then works at once.
            val kept = state.answeredBy?.takeIf { key -> answerers.any { it.key == key } } ?: answerers.firstOrNull()?.key
            state.copy(answerers = answerers, answeredBy = kept)
        }
    }

    fun chooseWorkspace(workspace: Workspace) {
        rememberWorkspace(workspace.id)
        digests.clear()
        _state.update { it.copy(workspace = workspace, sources = null, items = null, selected = null, answerers = emptyList(), digest = Digest()) }
        refresh()
    }

    fun choose(sourceId: String?) {
        if (_state.value.selected == sourceId) return
        _state.update { it.copy(selected = sourceId, items = null, hasMore = false) }
        showKeptDigest()
        relist()
    }

    fun search(text: String) {
        _state.update { it.copy(query = text) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(SEARCH_PAUSE_MS)
            showKeptDigest()
            relist()
        }
    }

    private fun relist() {
        val workspace = _state.value.workspace ?: return
        listJob?.cancel()
        listJob = viewModelScope.launch {
            val key = listKey
            try {
                val first = api.items(workspace.id, _state.value.selected, 0, _state.value.query)
                if (key == listKey) _state.update { it.copy(items = first.items, page = 0, hasMore = first.hasMore, error = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(items = it.items ?: emptyList(), error = failure.message) }
            }
        }
    }

    /** The next page, as the last row scrolls into view. */
    fun more() {
        val state = _state.value
        val workspace = state.workspace ?: return
        if (!state.hasMore || state.loadingMore || state.items == null) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            val key = listKey
            try {
                val next = api.items(workspace.id, state.selected, state.page + 1, state.query)
                if (key == listKey) {
                    _state.update { now ->
                        val seen = now.items.orEmpty().map { it.id }.toSet()
                        now.copy(items = now.items.orEmpty() + next.items.filter { it.id !in seen }, page = state.page + 1, hasMore = next.hasMore)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message) }
            } finally {
                _state.update { it.copy(loadingMore = false) }
            }
        }
    }

    /** Reads the sources listed now: every one, or the one chosen. A workflow's entries come when its run ends. */
    fun refreshSources() {
        val state = _state.value
        val workspace = state.workspace ?: return
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true) }
            try {
                val read = state.selected?.let { listOf(api.refresh(it)) } ?: api.refreshAll(workspace.id)
                reload(workspace.id)
                if (read.any { it.kind == FeedSourceKind.WORKFLOW }) lookForWorkflowItems(workspace.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The feeds could not be read.") }
            } finally {
                _state.update { it.copy(refreshing = false) }
            }
        }
    }

    private fun lookForWorkflowItems(workspaceId: String) {
        looksJob?.cancel()
        looksJob = viewModelScope.launch {
            var waited = 0L
            for (at in WORKFLOW_LOOKS_MS) {
                delay(at - waited)
                waited = at
                runCatching { reload(workspaceId) }
            }
        }
    }

    fun markAllRead() {
        val state = _state.value
        val workspace = state.workspace ?: return
        _state.update { now ->
            now.copy(
                items = now.items?.map { it.copy(read = true) },
                sources = now.sources?.map { if (now.selected == null || it.id == now.selected) it.copy(unreadCount = 0) else it },
            )
        }
        viewModelScope.launch {
            try {
                api.markAllRead(workspace.id, state.selected)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message) }
                runCatching { reload(workspace.id) }
            }
        }
    }

    fun toggleBookmark(item: FeedItem) {
        replace(item.copy(bookmarked = !item.bookmarked))
        viewModelScope.launch {
            try {
                replace(api.bookmark(item.id, !item.bookmarked))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                replace(item)
                _state.update { it.copy(error = failure.message) }
            }
        }
    }

    fun setRead(item: FeedItem, read: Boolean) {
        if (item.read == read) return
        replace(item.copy(read = read))
        _state.update { now ->
            now.copy(sources = now.sources?.map { if (it.id == item.sourceId) it.copy(unreadCount = (it.unreadCount + if (read) -1 else 1).coerceAtLeast(0)) else it })
        }
        viewModelScope.launch {
            try {
                replace(api.markRead(item.id, read))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message) }
            }
        }
    }

    private fun replace(item: FeedItem) {
        _state.update { now -> now.copy(items = now.items?.map { if (it.id == item.id) item else it }) }
    }

    // The reader.

    /** Opens an entry: marks it read, reads its article, and shows the summary kept for the answerer chosen. */
    fun open(itemId: String) {
        if (_state.value.reader.itemId == itemId) return
        val item = _state.value.item(itemId) ?: return
        _state.update { it.copy(reader = Reader(itemId = itemId)) }
        setRead(item, true)
        readerJob?.cancel()
        readerJob = viewModelScope.launch {
            launch {
                try {
                    val article = api.article(itemId)
                    _state.update { if (it.reader.itemId == itemId) it.copy(reader = it.reader.copy(article = article)) else it }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: IOException) {
                    _state.update {
                        if (it.reader.itemId == itemId) it.copy(reader = it.reader.copy(articleError = failure.message ?: "The article could not be read.")) else it
                    }
                }
            }
            showKeptSummary()
        }
    }

    fun close() {
        readerJob?.cancel()
        _state.update { it.copy(reader = Reader()) }
    }

    private suspend fun showKeptSummary() {
        val state = _state.value
        val itemId = state.reader.itemId ?: return
        val by = state.answeredBy ?: return
        val kept = runCatching { api.keptSummary(itemId, by, language, state.depth) }.getOrNull()
        _state.update { now ->
            if (now.reader.itemId == itemId && now.answeredBy == by && now.depth == state.depth) now.copy(reader = now.reader.copy(summary = kept)) else now
        }
    }

    fun chooseAnswerer(key: String) {
        rememberAnswerer(key)
        _state.update { it.copy(answeredBy = key, reader = it.reader.copy(summary = null, summaryError = null)) }
        showKeptDigest()
        viewModelScope.launch { showKeptSummary() }
    }

    fun chooseDepth(depth: FeedSummaryDepth) {
        rememberDepth(depth.name)
        _state.update { it.copy(depth = depth, reader = it.reader.copy(summary = null, summaryError = null)) }
        showKeptDigest()
        viewModelScope.launch { showKeptSummary() }
    }

    fun summarize() {
        val state = _state.value
        val itemId = state.reader.itemId ?: return
        if (state.reader.summarizing) return
        val by = state.answeredBy
        if (by == null) {
            _state.update { it.copy(reader = it.reader.copy(summaryError = "This workspace has no chat model or agent to summarize with.")) }
            return
        }
        val again = state.reader.summary != null
        _state.update { it.copy(reader = it.reader.copy(summarizing = true, summaryError = null)) }
        viewModelScope.launch {
            try {
                val text = api.summarize(itemId, by, language, again, state.depth)
                _state.update { if (it.reader.itemId == itemId) it.copy(reader = it.reader.copy(summary = text)) else it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update {
                    if (it.reader.itemId == itemId) it.copy(reader = it.reader.copy(summaryError = failure.message ?: "The summary could not be written.")) else it
                }
            } finally {
                _state.update { if (it.reader.itemId == itemId) it.copy(reader = it.reader.copy(summarizing = false)) else it }
            }
        }
    }

    // The list's digest.

    private fun showKeptDigest() {
        _state.update { it.copy(digest = Digest(text = digests[digestKey])) }
    }

    fun writeDigest() {
        val state = _state.value
        val workspace = state.workspace ?: return
        val items = state.items.orEmpty()
        if (state.digest.writing || items.isEmpty()) return
        val by = state.answeredBy
        if (by == null) {
            _state.update { it.copy(digest = it.digest.copy(error = "This workspace has no chat model or agent to summarize with.")) }
            return
        }
        val key = digestKey
        _state.update { it.copy(digest = it.digest.copy(writing = true, error = null)) }
        viewModelScope.launch {
            try {
                val text = api.digest(workspace.id, items.map { it.id }, by, language, state.depth)
                digests[key] = text
                if (key == digestKey) _state.update { it.copy(digest = Digest(text = text)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                if (key == digestKey) _state.update { it.copy(digest = it.digest.copy(writing = false, error = failure.message ?: "The digest could not be written.")) }
            }
        }
    }

    // The sources.

    fun startAdding() {
        previewJob?.cancel()
        _state.update { it.copy(adding = Adding()) }
        val workspace = _state.value.workspace ?: return
        viewModelScope.launch {
            val found = api.recommendations(workspace.id, RECOMMENDATIONS)
            _state.update { it.copy(adding = it.adding.copy(recommended = found)) }
        }
    }

    /** Follows a recommended feed in one tap; the page stays open for the next, and the feed drops off the list. */
    fun addRecommended(one: FeedRecommendation) {
        val workspace = _state.value.workspace ?: return
        if (_state.value.adding.addingRecommended != null) return
        _state.update { it.copy(adding = it.adding.copy(addingRecommended = one.url, refused = it.adding.refused - one.url)) }
        viewModelScope.launch {
            try {
                api.addRss(workspace.id, one.url, "")
                reload(workspace.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                val why = failure.message ?: "That did not work."
                _state.update { it.copy(adding = it.adding.copy(refused = it.adding.refused + (one.url to why))) }
            } finally {
                _state.update { it.copy(adding = it.adding.copy(addingRecommended = null)) }
            }
        }
    }

    /** The address as it is typed, read once typing pauses, so what it leads to shows before it is added. */
    fun typeAddress(url: String) {
        _state.update { it.copy(adding = it.adding.copy(url = url, preview = null, problem = null, previewing = url.isNotBlank())) }
        previewJob?.cancel()
        val workspace = _state.value.workspace ?: return
        if (url.isBlank()) return
        previewJob = viewModelScope.launch {
            delay(PREVIEW_PAUSE_MS)
            try {
                val preview = api.preview(workspace.id, url)
                _state.update { if (it.adding.url == url) it.copy(adding = it.adding.copy(preview = preview, previewing = false)) else it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update {
                    if (it.adding.url == url) it.copy(adding = it.adding.copy(problem = failure.message ?: "That is not a feed.", previewing = false)) else it
                }
            }
        }
    }

    fun add(name: String, onAdded: () -> Unit) {
        val state = _state.value
        val workspace = state.workspace ?: return
        val url = state.adding.preview?.url ?: state.adding.url
        if (url.isBlank() || state.adding.saving) return
        _state.update { it.copy(adding = it.adding.copy(saving = true, problem = null)) }
        viewModelScope.launch {
            try {
                val added = api.addRss(workspace.id, url, name)
                _state.update { it.copy(adding = Adding(), selected = added.id, items = null) }
                reload(workspace.id)
                onAdded()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(adding = it.adding.copy(saving = false, problem = failure.message ?: "The source could not be added.")) }
            }
        }
    }

    /** Saves a source's changes; the error comes back to the dialog, which stays open for it. */
    fun update(source: FeedSource, name: String, url: String, every: FeedUpdateEvery, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            try {
                api.update(
                    source.id,
                    name = name.trim().takeIf { it.isNotEmpty() && it != source.name },
                    url = url.trim().takeIf { source.kind == FeedSourceKind.RSS && it.isNotEmpty() && it != source.url },
                    updateEvery = every.takeIf { it != source.updateEvery },
                )
                _state.value.workspace?.let { reload(it.id) }
                onDone(null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                onDone(failure.message ?: "The source could not be saved.")
            }
        }
    }

    fun delete(source: FeedSource) {
        val workspace = _state.value.workspace ?: return
        viewModelScope.launch {
            try {
                api.delete(source.id)
                if (_state.value.selected == source.id) _state.update { it.copy(selected = null) }
                reload(workspace.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IOException) {
                _state.update { it.copy(error = failure.message ?: "The source could not be removed.") }
            }
        }
    }
}
