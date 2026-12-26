package io.mszymanski.orknux.mobile.group

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import io.mszymanski.orknux.mobile.core.ServerFeatures
import io.mszymanski.orknux.mobile.core.SseFrame
import io.mszymanski.orknux.mobile.group.GroupFrames.stringIds
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A person or an agent in a channel. */
@Serializable
data class GroupMember(
    val id: String,
    /** PERSON or AGENT. */
    val kind: String = "PERSON",
    val username: String? = null,
    val agentId: String? = null,
    val name: String = "",
    /** When an agent answers: MENTIONED or JUDGES; null for a person. */
    val replies: String? = null,
    /** What follows @ to name them. */
    val mention: String = "",
    /** An agent's model's kind of provider, its face. From 1.7.0. */
    val providerType: String? = null,
) {
    val agent: Boolean get() = kind == "AGENT"
}

/** A channel, or a direct conversation between two people. */
@Serializable
data class GroupChat(
    val id: String,
    val workspaceId: String = "",
    val title: String = "",
    val createdBy: String = "",
    val createdAt: String = "",
    val lastMessageAt: String? = null,
    val unreadCount: Int = 0,
    val members: List<GroupMember> = emptyList(),
    val mayDelete: Boolean = false,
    /** Between two people rather than a channel; its title is then the other person's name. */
    val direct: Boolean = false,
    /** Whether a person's reply to an agent's message asks it to answer. From 1.8.0; on unless the channel says not. */
    val repliesWakeAgents: Boolean = true,
    /** Whether @all and @online ask the agents too. From 1.8.0; off unless the channel says so. */
    val groupMentionsAskAgents: Boolean = false,
    /** What @all and @online reach now, the reader not counted. From 1.8.0; empty in a direct conversation. */
    val groupMentions: List<GroupMentionReach> = emptyList(),
    /** Whether the tracker posts a line here for a claim, a filing and a status change. From 1.8.0. */
    val trackerLinked: Boolean = false,
)

/** What @all or @online reaches in a channel now. */
@Serializable
data class GroupMentionReach(val mention: String, val people: Int = 0, val agents: Int = 0) {
    /** What follows @: all, online. */
    val word: String get() = mention.lowercase()
}

/** The message a reply quotes, as it was when answered. */
@Serializable
data class GroupQuote(
    val index: Int,
    val username: String? = null,
    val agentId: String? = null,
    val authorName: String = "",
    /** Cut to a few lines; null where the original is deleted. */
    val text: String? = null,
    val at: String? = null,
    val deleted: Boolean = false,
)

/** One member @all or @online reached when it was said. */
@Serializable
data class GroupReached(val kind: String = "PERSON", val username: String? = null, val agentId: String? = null, val name: String = "")

/** One emoji one member put on a message. */
@Serializable
data class GroupReaction(
    val emoji: String,
    val kind: String = "PERSON",
    val username: String? = null,
    val agentId: String? = null,
    val name: String = "",
    val at: String = "",
)

@Serializable
data class GroupMessage(
    /** Its place in the thread, from nought. */
    val index: Int,
    val content: String = "",
    val username: String? = null,
    val agentId: String? = null,
    val authorName: String = "",
    val at: String? = null,
    val reactions: List<GroupReaction> = emptyList(),
    /** The message it answers by quoting it. From 1.8.0. */
    val quote: GroupQuote? = null,
    /** The pictures and files it came with. From 1.8.0. */
    val attachments: List<io.mszymanski.orknux.mobile.chat.Attachment> = emptyList(),
    /** ALL or ONLINE where it said @all or @online. From 1.8.0. */
    val groupMention: String? = null,
    val reached: List<GroupReached> = emptyList(),
    /** In a thread: the index of the message that opened it; null for a message of the channel itself. From 1.8.0. */
    val parentIndex: Int? = null,
    /** How many replies are in the thread it opened. From 1.8.0. */
    val replyCount: Int = 0,
) {
    val inThread: Boolean get() = parentIndex != null
}

/** Something that happened in a channel - somebody added, a rename - drawn before the message of [index]. */
@Serializable
data class GroupNotice(
    val id: String,
    val index: Int = 0,
    /** STARTED, ADDED, REMOVED, LEFT, RENAMED or REPLIES. */
    val kind: String = "",
    val actorUsername: String = "",
    val actorName: String = "",
    val people: List<String> = emptyList(),
    val agents: List<String> = emptyList(),
    val detail: String? = null,
    val at: String = "",
    val text: String = "",
)

/** How far one member has read: the newest message's [index]. From 1.7.0. */
@Serializable
data class GroupRead(
    val memberId: String,
    val kind: String = "PERSON",
    val username: String? = null,
    val agentId: String? = null,
    val name: String = "",
    val index: Int = -1,
    val at: String? = null,
)

@Serializable
data class GroupPerson(val username: String, val displayName: String = "") {
    val name: String get() = displayName.ifBlank { username }
}

@Serializable
data class GroupAgentCandidate(val id: String, val name: String = "", val usable: Boolean = true)

@Serializable
data class GroupCandidates(val people: List<GroupPerson> = emptyList(), val agents: List<GroupAgentCandidate> = emptyList())

/** An agent by id and name: one reading a message, one working, one waiting to answer. */
data class AgentRef(val agentId: String, val name: String)

/** What the channel's live stream says, as the web's `followGroupChat` reads it. */
sealed interface GroupEvent {
    data class State(val working: List<AgentRef>, val reading: AgentRef?, val queued: List<AgentRef>) : GroupEvent
    data class Message(val message: GroupMessage) : GroupEvent
    data class Notice(val notice: GroupNotice) : GroupEvent
    data class Reading(val agent: AgentRef) : GroupEvent
    data class Queued(val agents: List<AgentRef>) : GroupEvent
    data class Read(val read: GroupRead) : GroupEvent
    data class Reaction(val index: Int, val reaction: GroupReaction, val on: Boolean) : GroupEvent
    data class Working(val agent: AgentRef) : GroupEvent
    data class Idle(val agentId: String) : GroupEvent
    /** passed, stopped, failed or held: said about an agent, not a message. */
    data class Note(val kind: String, val agentId: String, val name: String?, val reason: String?, val by: String? = null, val allowance: Int? = null) : GroupEvent
    /** Who is in it, or what it is called, changed: read it again. */
    data object Members : GroupEvent
    /** Deleted, or the reader was taken out. */
    data object Gone : GroupEvent
}

private const val MEMBER_BASE = "id kind username agentId name replies mention"
private const val GROUP_BASE = "id workspaceId title createdBy createdAt lastMessageAt unreadCount mayDelete direct"
private const val GROUP_180 = "repliesWakeAgents groupMentionsAskAgents groupMentions { mention people agents } trackerLinked"
private const val MESSAGE_180 = "quote { index username agentId authorName text at deleted } attachments { id filename contentType sizeBytes } " +
    "groupMention reached { kind username agentId name } parentIndex replyCount"
private const val MESSAGE_BASE = "index content username agentId authorName at"
private const val REACTION_FIELDS = "emoji kind username agentId name at"
private const val NOTICE_FIELDS = "id index kind actorUsername actorName people agents detail at text"

/** The channels and direct conversations of a workspace, and everything done in one, as the web's `groupChats.ts`. */
class GroupApi(private val client: OrknuxClient) {
    /** Reactions, read receipts and agents' marks: a server from 1.7.0. */
    suspend fun since170(): Boolean = ServerFeatures.v170(client)

    /** Threads, quotes, files, @all and @online, search and the channel's own settings: a server from 1.8.0. */
    suspend fun since180(): Boolean = since170() && ServerFeatures.v180(client)

    private suspend fun groupFields() =
        "$GROUP_BASE${if (since180()) " $GROUP_180" else ""} members { $MEMBER_BASE${if (since170()) " providerType" else ""} }"

    private suspend fun messageFields() = buildString {
        append(MESSAGE_BASE)
        if (since170()) append(" reactions { $REACTION_FIELDS }")
        if (since180()) append(" $MESSAGE_180")
    }

    private suspend fun <T> ask(serializer: KSerializer<T>, field: String, query: String, vars: JsonObject = JsonObject(emptyMap())): T =
        client.graphql(serializer, field, query, vars)

    private val groups = ListSerializer(GroupChat.serializer())

    suspend fun channels(workspaceId: String): List<GroupChat> =
        ask(groups, "groupChats", "query (\$w: ID!) { groupChats(workspaceId: \$w) { ${groupFields()} } }", buildJsonObject { put("w", workspaceId) })

    suspend fun directs(workspaceId: String): List<GroupChat> =
        ask(groups, "directChats", "query (\$w: ID!) { directChats(workspaceId: \$w) { ${groupFields()} } }", buildJsonObject { put("w", workspaceId) })

    suspend fun group(id: String): GroupChat? =
        ask(GroupChat.serializer().nullable, "groupChat", "query (\$id: ID!) { groupChat(id: \$id) { ${groupFields()} } }", buildJsonObject { put("id", id) })

    suspend fun messages(id: String): List<GroupMessage> = ask(
        ListSerializer(GroupMessage.serializer()), "groupChatMessages",
        "query (\$id: ID!) { groupChatMessages(id: \$id) { ${messageFields()} } }", buildJsonObject { put("id", id) },
    )

    suspend fun notices(id: String): List<GroupNotice> = ask(
        ListSerializer(GroupNotice.serializer()), "groupChatNotices",
        "query (\$id: ID!) { groupChatNotices(id: \$id) { $NOTICE_FIELDS } }", buildJsonObject { put("id", id) },
    )

    /** Where each member has read up to; nothing from a server before 1.7.0, which keeps no receipts. */
    suspend fun reads(id: String): List<GroupRead> {
        if (!since170()) return emptyList()
        return ask(
            ListSerializer(GroupRead.serializer()), "groupChatReads",
            "query (\$id: ID!) { groupChatReads(id: \$id) { memberId kind username agentId name index at } }", buildJsonObject { put("id", id) },
        )
    }

    suspend fun candidates(workspaceId: String): GroupCandidates = ask(
        GroupCandidates.serializer(), "groupChatCandidates",
        "query (\$w: ID!) { groupChatCandidates(workspaceId: \$w) { people { username displayName } agents { id name usable } } }",
        buildJsonObject { put("w", workspaceId) },
    )

    suspend fun create(workspaceId: String, title: String, people: List<String>, agents: Map<String, String>): GroupChat = ask(
        GroupChat.serializer(), "createGroupChat",
        "mutation (\$i: CreateGroupChatInput!) { createGroupChat(input: \$i) { ${groupFields()} } }",
        buildJsonObject {
            putJsonObject("i") {
                put("workspaceId", workspaceId)
                put("title", title)
                putJsonArray("people") { people.forEach { add(JsonPrimitive(it)) } }
                putJsonArray("agents") {
                    agents.forEach { (agent, replies) -> add(buildJsonObject { put("agentId", agent); put("replies", replies) }) }
                }
            }
        },
    )

    /** A direct conversation with [username], or the one already there. */
    suspend fun startDirect(workspaceId: String, username: String): GroupChat = ask(
        GroupChat.serializer(), "startDirectChat",
        "mutation (\$w: ID!, \$u: String!) { startDirectChat(workspaceId: \$w, username: \$u) { ${groupFields()} } }",
        buildJsonObject { put("w", workspaceId); put("u", username) },
    )

    suspend fun rename(id: String, title: String): GroupChat = ask(
        GroupChat.serializer(), "renameGroupChat",
        "mutation (\$id: ID!, \$t: String!) { renameGroupChat(id: \$id, title: \$t) { ${groupFields()} } }",
        buildJsonObject { put("id", id); put("t", title) },
    )

    suspend fun delete(id: String) {
        client.graphqlData("mutation (\$id: ID!) { deleteGroupChat(id: \$id) }", buildJsonObject { put("id", id) })
    }

    /** Leaves a channel; hides a direct conversation until somebody writes in it again. */
    suspend fun leave(id: String) {
        client.graphqlData("mutation (\$id: ID!) { leaveGroupChat(id: \$id) }", buildJsonObject { put("id", id) })
    }

    suspend fun addPerson(id: String, username: String): GroupChat = ask(
        GroupChat.serializer(), "addGroupChatPerson",
        "mutation (\$id: ID!, \$u: String!) { addGroupChatPerson(id: \$id, username: \$u) { ${groupFields()} } }",
        buildJsonObject { put("id", id); put("u", username) },
    )

    /** Puts an agent in, or changes when one already in replies. */
    suspend fun addAgent(id: String, agentId: String, replies: String): GroupChat = ask(
        GroupChat.serializer(), "addGroupChatAgent",
        "mutation (\$id: ID!, \$a: ID!, \$r: GroupChatReplies!) { addGroupChatAgent(id: \$id, agentId: \$a, replies: \$r) { ${groupFields()} } }",
        buildJsonObject { put("id", id); put("a", agentId); put("r", replies) },
    )

    suspend fun remove(id: String, memberId: String): GroupChat = ask(
        GroupChat.serializer(), "removeGroupChatMember",
        "mutation (\$id: ID!, \$m: ID!) { removeGroupChatMember(id: \$id, memberId: \$m) { ${groupFields()} } }",
        buildJsonObject { put("id", id); put("m", memberId) },
    )

    /** Says [text]; from 1.8.0 also quoting the message at [replyTo], with [attachmentIds], or in the thread of [parentIndex]. */
    suspend fun send(id: String, text: String, replyTo: Int? = null, attachmentIds: List<String> = emptyList(), parentIndex: Int? = null): GroupMessage = ask(
        GroupMessage.serializer(), "sendGroupChatMessage",
        if (replyTo == null && attachmentIds.isEmpty() && parentIndex == null) {
            "mutation (\$id: ID!, \$t: String!) { sendGroupChatMessage(id: \$id, text: \$t) { ${messageFields()} } }"
        } else {
            "mutation (\$id: ID!, \$t: String!, \$r: Int, \$a: [ID!], \$p: Int) " +
                "{ sendGroupChatMessage(id: \$id, text: \$t, replyTo: \$r, attachmentIds: \$a, parentIndex: \$p) { ${messageFields()} } }"
        },
        buildJsonObject {
            put("id", id); put("t", text)
            if (replyTo != null || attachmentIds.isNotEmpty() || parentIndex != null) {
                put("r", replyTo); put("p", parentIndex)
                putJsonArray("a") { attachmentIds.forEach { add(JsonPrimitive(it)) } }
            }
        },
    )

    /** Puts [emoji] on a message, or with [on] false takes the caller's own back: the message's reactions as they now are. */
    suspend fun react(id: String, index: Int, emoji: String, on: Boolean): List<GroupReaction> = ask(
        ListSerializer(GroupReaction.serializer()), "reactToGroupChatMessage",
        "mutation (\$id: ID!, \$i: Int!, \$e: String!, \$on: Boolean!) { reactToGroupChatMessage(groupChatId: \$id, messageIndex: \$i, emoji: \$e, on: \$on) { $REACTION_FIELDS } }",
        buildJsonObject { put("id", id); put("i", index); put("e", emoji); put("on", on) },
    )

    suspend fun markRead(id: String) {
        client.graphqlData("mutation (\$id: ID!) { markGroupChatRead(id: \$id) { id } }", buildJsonObject { put("id", id) })
    }

    suspend fun stopAgent(id: String, agentId: String): Boolean = ask(
        Boolean.serializer(), "stopGroupChatAgent",
        "mutation (\$id: ID!, \$a: ID!) { stopGroupChatAgent(id: \$id, agentId: \$a) }",
        buildJsonObject { put("id", id); put("a", agentId) },
    )

    /** Messages whose words or author hold [query], newest first. From 1.8.0. */
    suspend fun search(id: String, query: String, limit: Int = 50): List<GroupMessage> = ask(
        ListSerializer(GroupMessage.serializer()), "searchGroupChatMessages",
        "query (\$id: ID!, \$q: String!, \$n: Int) { searchGroupChatMessages(id: \$id, query: \$q, limit: \$n) { ${messageFields()} } }",
        buildJsonObject { put("id", id); put("q", query); put("n", limit) },
    )

    /** Whether a reply to an agent's message asks it to answer. From 1.8.0. */
    suspend fun setRepliesWakeAgents(id: String, on: Boolean): GroupChat = ask(
        GroupChat.serializer(), "setGroupChatRepliesWakeAgents",
        "mutation (\$id: ID!, \$on: Boolean!) { setGroupChatRepliesWakeAgents(id: \$id, on: \$on) { ${groupFields()} } }",
        buildJsonObject { put("id", id); put("on", on) },
    )

    /** Whether @all and @online ask the agents too. From 1.8.0. */
    suspend fun setGroupMentionsAskAgents(id: String, on: Boolean): GroupChat = ask(
        GroupChat.serializer(), "setGroupChatGroupMentionsAskAgents",
        "mutation (\$id: ID!, \$on: Boolean!) { setGroupChatGroupMentionsAskAgents(id: \$id, on: \$on) { ${groupFields()} } }",
        buildJsonObject { put("id", id); put("on", on) },
    )

    /** Whether the tracker posts claims, filings and status changes here. From 1.8.0. */
    suspend fun linkToTracker(id: String, linked: Boolean): GroupChat = ask(
        GroupChat.serializer(), "linkGroupChatToTracker",
        "mutation (\$id: ID!, \$l: Boolean!) { linkGroupChatToTracker(id: \$id, linked: \$l) { ${groupFields()} } }",
        buildJsonObject { put("id", id); put("l", linked) },
    )

    /** Files for a message not yet sent: they are the channel's once it is. From 1.8.0. */
    suspend fun upload(id: String, filename: String, contentType: String, bytes: ByteArray): List<io.mszymanski.orknux.mobile.chat.Attachment> {
        val body = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
            .addFormDataPart("files", filename, bytes.toRequestBody(contentType.toMediaTypeOrNull()))
            .build()
        val text = client.send(client.request("/api/group-chats/$id/attachments").post(body).build()) { it.body.string() }
        return OrknuxClient.decoded {
            OrknuxJson.parseToJsonElement(text).jsonObject["attachments"]
                ?.let { OrknuxJson.decodeFromJsonElement(ListSerializer(io.mszymanski.orknux.mobile.chat.Attachment.serializer()), stringIds(it)) }
                .orEmpty()
        }
    }

    /** Takes back a file uploaded and not sent. */
    suspend fun discard(id: String, attachmentId: String) {
        client.send(client.request("/api/group-chats/$id/attachments/$attachmentId").delete().build()) { }
    }

    fun attachmentUrl(attachmentId: String): String = client.url("/api/attachments/$attachmentId")

    /** Follows the channel until the server ends the stream; the caller follows again. */
    suspend fun follow(id: String, onEvent: suspend (GroupEvent) -> Unit) {
        client.stream(client.request("/api/group-chats/$id/follow").build()) { frame ->
            GroupFrames.read(frame)?.let { onEvent(it) }
        }
    }
}

/** The live stream's frames read into [GroupEvent]s; what this client has no use for is null. */
object GroupFrames {
    /** Ids the stream may send as numbers, as the server's maps hold them; GraphQL sends them as strings. */
    private val IDS = setOf("id", "agentId", "memberId", "sessionId")

    /** [element] with its ids made strings, all the way down. */
    fun stringIds(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(
            element.mapValues { (key, value) ->
                if (key in IDS && value is JsonPrimitive && !value.isString && value.contentOrNull != null) JsonPrimitive(value.content) else stringIds(value)
            },
        )
        is JsonArray -> JsonArray(element.map(::stringIds))
        else -> element
    }

    private fun ref(element: JsonElement?): AgentRef? {
        val one = element as? JsonObject ?: return null
        return AgentRef(one["agentId"]?.jsonPrimitive?.contentOrNull ?: return null, one["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
    }

    private fun refs(element: JsonElement?): List<AgentRef> = (element as? JsonArray)?.mapNotNull(::ref).orEmpty()

    fun read(frame: SseFrame): GroupEvent? {
        val payload = runCatching { stringIds(OrknuxJson.parseToJsonElement(frame.data)) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
        fun text(key: String) = payload[key]?.let { it as? JsonPrimitive }?.contentOrNull
        return runCatching {
            when (frame.event) {
                "state" -> GroupEvent.State(
                    working = refs(payload["working"]),
                    reading = refs(payload["reading"]).firstOrNull(),
                    queued = refs(payload["queued"]),
                )
                "message" -> GroupEvent.Message(OrknuxJson.decodeFromJsonElement(GroupMessage.serializer(), payload))
                "notice" -> GroupEvent.Notice(OrknuxJson.decodeFromJsonElement(GroupNotice.serializer(), payload))
                "reading" -> ref(payload)?.let(GroupEvent::Reading)
                "queued" -> GroupEvent.Queued(refs(payload["agents"]))
                "read" -> GroupEvent.Read(OrknuxJson.decodeFromJsonElement(GroupRead.serializer(), payload))
                "reaction" -> GroupEvent.Reaction(
                    payload["index"]?.jsonPrimitive?.intOrNull ?: return null,
                    OrknuxJson.decodeFromJsonElement(GroupReaction.serializer(), payload),
                    payload["on"]?.jsonPrimitive?.booleanOrNull ?: true,
                )
                "working" -> ref(payload)?.let(GroupEvent::Working)
                "idle" -> GroupEvent.Idle(text("agentId").orEmpty())
                "passed", "stopped", "failed", "held" -> GroupEvent.Note(
                    frame.event, text("agentId").orEmpty(), text("name"), text("reason"), text("by"),
                    payload["allowance"]?.jsonPrimitive?.intOrNull,
                )
                "members" -> GroupEvent.Members
                "deleted", "removed" -> GroupEvent.Gone
                else -> null
            }
        }.getOrNull()
    }
}
