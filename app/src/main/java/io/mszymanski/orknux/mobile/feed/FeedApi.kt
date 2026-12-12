package io.mszymanski.orknux.mobile.feed

import java.io.IOException
import io.mszymanski.orknux.mobile.core.ApiException
import io.mszymanski.orknux.mobile.core.OrknuxClient
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Duration
import java.time.Instant

private const val SOURCE_FIELDS =
    "id workspaceId kind name url siteUrl workflowId workflowName lastFetchedAt lastError itemCount unreadCount " +
        "updateEvery defaultUpdateMinutes query news"
private const val ITEM_FIELDS =
    "id sourceId sourceName title link summary author imageUrl publishedAt read bookmarked discussionUrl points commentCount"

/** Rows asked for at a time, as the web page asks; the next page comes as the last row scrolls into view. */
const val FEED_PAGE = 50

/** Where a source's entries come from; the web adds every kind, the phone adds RSS by its address. */
enum class FeedSourceKind { RSS, WORKFLOW, SEARCH, REDDIT }

/** How often the server reads a source again; DEFAULT is the installation's own. */
enum class FeedUpdateEvery(val label: String) {
    DEFAULT("Default"), MINUTES_15("Every 15 minutes"), MINUTES_30("Every 30 minutes"), HOUR("Hourly"),
    HOURS_6("Every 6 hours"), DAY("Daily"), OFF("Off - only on Refresh"),
}

/** How long a summary is; one is kept per length. */
enum class FeedSummaryDepth(val label: String) { GIST("Gist"), BRIEF("Brief"), DETAILED("Detailed") }

@Serializable
data class FeedSource(
    val id: String,
    val workspaceId: String = "",
    val kind: FeedSourceKind = FeedSourceKind.RSS,
    val name: String = "",
    val url: String? = null,
    val siteUrl: String? = null,
    val workflowId: String? = null,
    val workflowName: String? = null,
    val lastFetchedAt: String? = null,
    val lastError: String? = null,
    val itemCount: Int = 0,
    val unreadCount: Int = 0,
    val updateEvery: FeedUpdateEvery = FeedUpdateEvery.DEFAULT,
    val defaultUpdateMinutes: Int = 30,
    val query: String? = null,
    val news: Boolean = false,
)

@Serializable
data class FeedItem(
    val id: String,
    val sourceId: String = "",
    val sourceName: String = "",
    val title: String = "",
    val link: String? = null,
    val summary: String? = null,
    val author: String? = null,
    val imageUrl: String? = null,
    val publishedAt: String = "",
    val read: Boolean = false,
    val bookmarked: Boolean = false,
    /** Where it is discussed, where that is not [link]: a Reddit post's thread, which Open original goes to. */
    val discussionUrl: String? = null,
    val points: Int? = null,
    val commentCount: Int? = null,
) {
    /** Where Open original goes. */
    val original: String? get() = discussionUrl ?: link
}

@Serializable
data class FeedItemPage(val items: List<FeedItem> = emptyList(), val page: Int = 0, val size: Int = 0, val hasMore: Boolean = false)

/** What the reader draws: HTML the server has cleaned, and whether it came from the feed or the page. */
@Serializable
data class FeedArticle(val html: String = "", val text: String = "", val fromFeed: Boolean = true, val problem: String? = null)

@Serializable
data class FeedPreview(val url: String = "", val title: String? = null, val siteUrl: String? = null, val titles: List<String> = emptyList())

/** A directory feed sharing a topic or country with the workspace's own; [because] names the sources that led to it. */
@Serializable
data class FeedRecommendation(
    val title: String = "",
    val url: String = "",
    val description: String? = null,
    val language: String? = null,
    val category: String = "",
    val because: List<String> = emptyList(),
)

/** Who writes a summary: one of the workspace's agents that has a model, or one of its chat models. */
data class Answerer(val key: String, val name: String, val agent: Boolean)

class FeedApi(private val client: OrknuxClient) {

    suspend fun sources(workspaceId: String): List<FeedSource> = feeds {
        client.graphql(
            ListSerializer(FeedSource.serializer()),
            "feedSources",
            "query (\$w: ID!) { feedSources(workspaceId: \$w) { $SOURCE_FIELDS } }",
            buildJsonObject { put("w", workspaceId) },
        )
    }

    /** A page of the list, newest first; [query] keeps the entries holding every one of its words. */
    suspend fun items(workspaceId: String, sourceId: String?, page: Int, query: String = ""): FeedItemPage = feeds {
        client.graphql(
            FeedItemPage.serializer(),
            "feedItems",
            "query (\$w: ID!, \$s: ID, \$p: Int, \$n: Int, \$q: String) { " +
                "feedItems(workspaceId: \$w, sourceId: \$s, page: \$p, size: \$n, query: \$q) { items { $ITEM_FIELDS } page size hasMore } }",
            buildJsonObject {
                put("w", workspaceId)
                put("s", sourceId)
                put("p", page)
                put("n", FEED_PAGE)
                put("q", query.trim().ifEmpty { null })
            },
        )
    }

    suspend fun article(itemId: String): FeedArticle = client.graphql(
        FeedArticle.serializer(),
        "feedArticle",
        "query (\$i: ID!) { feedArticle(itemId: \$i) { html text fromFeed problem } }",
        buildJsonObject { put("i", itemId) },
    )

    suspend fun markRead(itemId: String, read: Boolean): FeedItem = client.graphql(
        FeedItem.serializer(),
        "markFeedItemRead",
        "mutation (\$i: ID!, \$r: Boolean!) { markFeedItemRead(id: \$i, read: \$r) { $ITEM_FIELDS } }",
        buildJsonObject { put("i", itemId); put("r", read) },
    )

    /** Every entry listed as read: of all sources, or of one. */
    suspend fun markAllRead(workspaceId: String, sourceId: String?): Int = client.graphql(
        Int.serializer(),
        "markFeedRead",
        "mutation (\$w: ID!, \$s: ID) { markFeedRead(workspaceId: \$w, sourceId: \$s) }",
        buildJsonObject { put("w", workspaceId); put("s", sourceId) },
    )

    suspend fun bookmark(itemId: String, bookmarked: Boolean): FeedItem = client.graphql(
        FeedItem.serializer(),
        "bookmarkFeedItem",
        "mutation (\$i: ID!, \$b: Boolean!) { bookmarkFeedItem(id: \$i, bookmarked: \$b) { $ITEM_FIELDS } }",
        buildJsonObject { put("i", itemId); put("b", bookmarked) },
    )

    /** Reads every source now; a workflow source runs its workflow, and its entries arrive when the run ends. */
    suspend fun refreshAll(workspaceId: String): List<FeedSource> = client.graphql(
        ListSerializer(FeedSource.serializer()),
        "refreshFeeds",
        "mutation (\$w: ID!) { refreshFeeds(workspaceId: \$w) { $SOURCE_FIELDS } }",
        buildJsonObject { put("w", workspaceId) },
    )

    suspend fun refresh(sourceId: String): FeedSource = client.graphql(
        FeedSource.serializer(),
        "refreshFeedSource",
        "mutation (\$i: ID!) { refreshFeedSource(id: \$i) { $SOURCE_FIELDS } }",
        buildJsonObject { put("i", sourceId) },
    )

    /** What an address leads to, before it is added: the feed's title and its first few entries. */
    suspend fun preview(workspaceId: String, url: String): FeedPreview = client.graphql(
        FeedPreview.serializer(),
        "feedPreview",
        "query (\$w: ID!, \$u: String!) { feedPreview(workspaceId: \$w, url: \$u) { url title siteUrl titles } }",
        buildJsonObject { put("w", workspaceId); put("u", url.trim()) },
    )

    /**
     * Feeds to follow next, most-led-to first. Empty where there is nothing to go on, the directory cannot be had,
     * or the server predates them: a suggestion is never worth an error.
     */
    suspend fun recommendations(workspaceId: String, limit: Int): List<FeedRecommendation> = try {
        client.graphql(
            ListSerializer(FeedRecommendation.serializer()),
            "feedRecommendations",
            "query (\$w: ID!, \$n: Int) { feedRecommendations(workspaceId: \$w, limit: \$n) { title url description language category because } }",
            buildJsonObject { put("w", workspaceId); put("n", limit) },
        )
    } catch (failure: IOException) {
        emptyList()
    }

    /** An RSS source, by a feed's address or a site's that names one; named after the feed unless [name] says otherwise. */
    suspend fun addRss(workspaceId: String, url: String, name: String): FeedSource = client.graphql(
        FeedSource.serializer(),
        "addFeedSource",
        "mutation (\$input: AddFeedSourceInput!) { addFeedSource(input: \$input) { $SOURCE_FIELDS } }",
        buildJsonObject {
            put(
                "input",
                buildJsonObject {
                    put("workspaceId", workspaceId)
                    put("kind", FeedSourceKind.RSS.name)
                    put("url", url.trim())
                    put("name", name.trim().ifEmpty { null })
                },
            )
        },
    )

    /** Changes what is given and keeps the rest; a new address is read first, and the entries held stay. */
    suspend fun update(sourceId: String, name: String?, url: String?, updateEvery: FeedUpdateEvery?): FeedSource = client.graphql(
        FeedSource.serializer(),
        "updateFeedSource",
        "mutation (\$i: ID!, \$n: String, \$u: String, \$e: FeedUpdateEvery) { " +
            "updateFeedSource(id: \$i, name: \$n, url: \$u, updateEvery: \$e) { $SOURCE_FIELDS } }",
        buildJsonObject {
            put("i", sourceId)
            put("n", name)
            put("u", url)
            put("e", updateEvery?.name)
        },
    )

    /** The source goes, with its entries and everything anybody kept of them. */
    suspend fun delete(sourceId: String) {
        client.graphqlData("mutation (\$i: ID!) { deleteFeedSource(id: \$i) }", buildJsonObject { put("i", sourceId) })
    }

    /** The summary kept for this entry by this answerer, in this language and length; null where none was asked for. */
    suspend fun keptSummary(itemId: String, answeredBy: String, language: String, depth: FeedSummaryDepth): String? {
        val data = client.graphqlData(
            "query (\$i: ID!, \$a: String!, \$l: String!, \$d: FeedSummaryDepth) { feedSummary(itemId: \$i, answeredBy: \$a, language: \$l, depth: \$d) }",
            buildJsonObject { put("i", itemId); put("a", answeredBy); put("l", language); put("d", depth.name) },
        )
        return (data["feedSummary"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }

    suspend fun summarize(itemId: String, answeredBy: String, language: String, again: Boolean, depth: FeedSummaryDepth): String = client.graphql(
        String.serializer(),
        "summarizeFeedItem",
        "mutation (\$i: ID!, \$a: String!, \$l: String!, \$g: Boolean, \$d: FeedSummaryDepth) { " +
            "summarizeFeedItem(itemId: \$i, answeredBy: \$a, language: \$l, again: \$g, depth: \$d) }",
        buildJsonObject { put("i", itemId); put("a", answeredBy); put("l", language); put("g", again); put("d", depth.name) },
    )

    /** A digest of everything listed: what the web's sparkle over the list writes. */
    suspend fun digest(workspaceId: String, itemIds: List<String>, answeredBy: String, language: String, depth: FeedSummaryDepth): String =
        client.graphql(
            String.serializer(),
            "summarizeFeedItems",
            "mutation (\$w: ID!, \$ids: [ID!]!, \$a: String!, \$l: String!, \$d: FeedSummaryDepth) { " +
                "summarizeFeedItems(workspaceId: \$w, itemIds: \$ids, answeredBy: \$a, language: \$l, depth: \$d) }",
            buildJsonObject {
                put("w", workspaceId)
                put("ids", JsonArray(itemIds.map(::JsonPrimitive)))
                put("a", answeredBy)
                put("l", language)
                put("d", depth.name)
            },
        )

    /** A server from before 1.5 has no feeds at all; said so, rather than in GraphQL's words. */
    private suspend fun <T> feeds(read: suspend () -> T): T = try {
        read()
    } catch (failure: ApiException) {
        if (Feeds.unknownToServer(failure.message)) throw ApiException(Feeds.NOT_ON_SERVER) else throw failure
    }
}

/** The pure parts of the feeds pages, kept apart so tests can read them. */
object Feeds {
    const val NOT_ON_SERVER = "This server has no feeds. They come with Orknux 1.5."

    fun unknownToServer(message: String?): Boolean =
        message != null && message.contains("feed", ignoreCase = true) &&
            (message.contains("undefined", ignoreCase = true) || message.contains("FieldUndefined") || message.contains("unknown type", ignoreCase = true))

    /** An address as the web compares them: no scheme, no `www.`, no trailing slash, the host in lower case. */
    fun sameAddress(url: String): String {
        val trimmed = url.trim().replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^www\\.", RegexOption.IGNORE_CASE), "").trimEnd('/')
        val slash = trimmed.indexOf('/')
        return if (slash < 0) trimmed.lowercase() else trimmed.substring(0, slash).lowercase() + trimmed.substring(slash)
    }

    /** "Because you read A and B", or "A, B and 2 more": the web's words. */
    fun becauseSaid(because: List<String>): String = when (because.size) {
        0 -> ""
        1 -> "Because you read ${because[0]}"
        2 -> "Because you read ${because[0]} and ${because[1]}"
        else -> "Because you read ${because[0]}, ${because[1]} and ${because.size - 2} more"
    }

    /** The age a row shows: "31min", "1h", "3d" - the web's short form. */
    fun shortAge(iso: String, now: Instant = Instant.now()): String {
        val then = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
        val minutes = Duration.between(then, now).toMinutes().coerceAtLeast(0)
        if (minutes < 1) return "now"
        if (minutes < 60) return "${minutes}min"
        val hours = minutes / 60
        if (hours < 24) return "${hours}h"
        val days = hours / 24
        if (days < 30) return "${days}d"
        val months = days / 30
        if (months < 12) return "${months}mo"
        return "${days / 365}y"
    }

    /** A feed's line about an entry, as one line of plain text: some feeds put HTML in it. */
    fun plain(text: String?): String = text.orEmpty()
        .replace(Regex("<[^>]*>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
        .replace(Regex("\\s+"), " ")
        .trim()

    /** How often a source is read, said in words; DEFAULT says what it is on this installation. */
    fun cadence(source: FeedSource): String = when (source.updateEvery) {
        FeedUpdateEvery.DEFAULT -> "Default (every ${minutesSaid(source.defaultUpdateMinutes)})"
        else -> source.updateEvery.label
    }

    fun minutesSaid(minutes: Int): String = when {
        minutes % 1440 == 0 -> "${minutes / 1440} d"
        minutes % 60 == 0 -> "${minutes / 60} h"
        else -> "$minutes min"
    }

    /** The language a summary is written in: Polish on a Polish phone, else English, the two Orknux speaks. */
    fun language(tag: String): String = if (tag.lowercase().startsWith("pl")) "pl" else "en"

    /** Agents first, then models, as the web's picker lists them; the key is what the server takes. */
    fun answerers(agents: List<Pair<String, String>>, models: List<Pair<String, String>>): List<Answerer> =
        agents.map { (id, name) -> Answerer("agent:$id", name, agent = true) } +
            models.map { (id, name) -> Answerer("model:$id", name, agent = false) }
}
