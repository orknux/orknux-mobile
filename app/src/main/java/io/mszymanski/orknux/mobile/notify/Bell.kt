package io.mszymanski.orknux.mobile.notify

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.chat.groupRoute
import io.mszymanski.orknux.mobile.issue.issueRoute
import io.mszymanski.orknux.mobile.task.taskRoute
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One thing that happened, as the web's bell shows it: about an issue or about a task, never both. */
@Serializable
data class BellItem(
    val id: String = "",
    val workspaceId: String = "",
    val issueNumber: Int? = null,
    val issueTitle: String? = null,
    val taskId: String? = null,
    val taskTitle: String? = null,
    val kind: String = "",
    val actor: String = "",
    val says: String? = null,
    val at: String = "",
    val unread: Boolean = false,
    /** Where a NOTE opens, as a path of the web: its chat, or its channel. */
    val link: String? = null,
) {
    val number: Long get() = id.toLongOrNull() ?: 0
    val aboutTask: Boolean get() = taskId != null
}

class BellApi(private val client: OrknuxClient) {
    /** What concerns whoever is signed in, newest first, across every workspace they can see. Reading it marks nothing read. */
    suspend fun recent(limit: Int): List<BellItem> = client.graphql(
        ListSerializer(BellItem.serializer()),
        "myNotifications",
        "query (\$n: Int) { myNotifications(limit: \$n) { id workspaceId issueNumber issueTitle taskId taskTitle kind actor says at unread link } }",
        buildJsonObject { put("n", limit) },
    )

    /** One has been opened; the rest stay waiting. From server 1.8.0. */
    suspend fun read(id: String): Boolean = client.graphql(
        Boolean.serializer(), "readMyNotification", "mutation (\$id: ID!) { readMyNotification(id: \$id) }", buildJsonObject { put("id", id) },
    )

    /** All of them seen; answers how many that was. */
    suspend fun readAll(): Int = client.graphql(Int.serializer(), "readMyNotifications", "mutation { readMyNotifications }")
}

/**
 * The server has no way to reach a phone, so the phone asks, as the web's bell does on a timer. What it asks is the
 * same list the bell draws; what it shows is the unread items it has not shown before.
 */
object Bell {
    /** The web's words for each kind, so the phone and the bell say the same thing. */
    private val SAYS = mapOf(
        "OPENED" to "New issue",
        "ASSIGNED" to "Assigned to you",
        "STATUS" to "Changed state",
        "COMMENT" to "New comment",
        "MENTIONED" to "Mentioned you",
        "OBSERVING" to "You are now an observer",
        "LINKED" to "Linked",
        "TASK_WAITING" to "A task needs you",
        "TASK_FINISHED" to "A task finished",
        "NOTE" to "A note for you",
    )

    /** How much of what was said a notification carries, as the bell cuts it. */
    private const val SAID = 90

    /**
     * The unread items newer than [shownTo], oldest first so they arrive in the order they happened. Null [shownTo]
     * is a phone that has never asked: everything so far is history, and only what comes after it is news.
     */
    fun fresh(items: List<BellItem>, shownTo: Long?): List<BellItem> {
        if (shownTo == null) return emptyList()
        return items.filter { it.unread && it.number > shownTo }.sortedBy { it.number }
    }

    /** Where the next ask starts: past everything seen, read or not. */
    fun shownTo(items: List<BellItem>, before: Long?): Long = maxOf(before ?: 0, items.maxOfOrNull { it.number } ?: 0)

    /** What happened and to what: "New comment · #12 Login fails". */
    fun title(item: BellItem): String {
        val what = SAYS[item.kind] ?: item.kind.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)
        val subject = when {
            item.aboutTask -> item.taskTitle.orEmpty()
            item.issueNumber != null -> "#${item.issueNumber} ${item.issueTitle.orEmpty()}".trim()
            else -> ""
        }
        return if (subject.isBlank()) what else "$what · $subject"
    }

    /** Who did it, and the words where the kind has any. */
    fun text(item: BellItem): String {
        val said = item.says?.take(SAID)
        return when {
            said != null && item.kind in setOf("COMMENT", "MENTIONED", "TASK_WAITING") -> "${item.actor}: $said"
            // The status's key, IN_PROGRESS, as somebody would say it.
            item.kind == "STATUS" && said != null -> "${item.actor} moved it to ${said.lowercase().replace('_', ' ')}"
            item.kind == "LINKED" -> "${item.actor}: this ${relation(item.says) ?: "was linked"}"
            item.kind == "TASK_FINISHED" && said != null -> said
            item.kind == "NOTE" && said != null -> "${item.actor}: $said"
            else -> item.actor
        }
    }

    /** "BLOCKS #4" as a sentence, the way the bell reads it. */
    private fun relation(says: String?): String? {
        val (key, issue) = says?.trim()?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return null
        val verb = when (key) {
            "RELATES_TO" -> "relates to"
            "BLOCKS" -> "blocks"
            "BLOCKED_BY" -> "is blocked by"
            "DUPLICATES" -> "duplicates"
            "DUPLICATED_BY" -> "is duplicated by"
            else -> return null
        }
        return "$verb $issue"
    }

    /** Where the app draws it: the issue, or the task. */
    fun route(item: BellItem): String? = when {
        item.link != null -> linkRoute(item.workspaceId, item.link)
        item.aboutTask -> item.taskId?.takeIf { it.isNotBlank() }?.let(::taskRoute)
        item.issueNumber != null && item.workspaceId.isNotBlank() -> issueRoute(item.workspaceId, item.issueNumber)
        else -> null
    }

    /** The app's screen for a link of the web: a chat, a channel, a task or an issue. */
    fun linkRoute(workspaceId: String, link: String): String? {
        val path = link.substringBefore('?').substringBefore('#').trim('/')
        GROUP.matchEntire(path)?.let { return groupRoute(it.groupValues[1]) }
        CHAT.matchEntire(path)?.let { return if (workspaceId.isBlank()) null else "chat/$workspaceId/${it.groupValues[1]}" }
        ISSUE.matchEntire(path)?.let { return issueRoute(it.groupValues[1], it.groupValues[2].toInt()) }
        TASK.matchEntire(path)?.let { return taskRoute(it.groupValues[1]) }
        return null
    }

    private val GROUP = Regex("""chat/group/([\w-]+)""")
    private val CHAT = Regex("""chat/([\w-]+)""")
    private val ISSUE = Regex("""workspace/([\w-]+)/issues/(\d{1,9})""")
    private val TASK = Regex("""workspace/[\w-]+/tasks/([\w-]+)""")

    /** Whether it is news from a chat or a channel, as the web's chat page lists them. */
    fun fromChats(item: BellItem): Boolean = item.link?.startsWith("/chat") == true || item.kind == "NOTE"

    /** The page the web draws it on, with what the phone has not. */
    fun address(base: String, item: BellItem): String {
        val root = base.trimEnd('/')
        if (item.link != null) return root + "/" + item.link.trimStart('/')
        return if (item.aboutTask) "$root/workspace/${item.workspaceId}/tasks/${item.taskId}"
        else "$root/workspace/${item.workspaceId}/issues/${item.issueNumber}"
    }
}
