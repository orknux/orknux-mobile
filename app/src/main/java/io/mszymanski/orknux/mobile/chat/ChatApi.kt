package io.mszymanski.orknux.mobile.chat

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import io.mszymanski.orknux.mobile.core.SseFrame
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.nullable
import io.mszymanski.orknux.mobile.core.ServerFeatures
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

private const val SESSION_FIELDS =
    "id workspaceId title pinned modelName createdAt lastMessageAt unreadCount agentId agentName llmSessionId mode"
private const val REQUEST_FIELDS =
    "id kind askedBy question options { id label style description } items { name kind description } chosen multiple allowsText"
private const val WORKSPACE_FIELDS =
    "id name transcriptionModelId speechModelId voicePauseEndsTurnMs voiceSpeechOverRoomPercent " +
        "voiceUnattendedMicrophoneMs voiceBargeInMs voiceBargeInWhileThinking voiceSpeechChunking voiceButtonHidden"

/** The chat's half of the server's API; what the web client's `api/chat.ts` holds. */
class ChatApi(private val client: OrknuxClient) {

    /** A 1.7.0 server also says which model answers and what serves it. */
    private suspend fun sessionFields() = if (ServerFeatures.v170(client)) "$SESSION_FIELDS modelId providerType" else SESSION_FIELDS

    /** Whether the server can put a chat on a model alone, and draw providers' marks: 1.7.0. */
    suspend fun modelsChattable(): Boolean = ServerFeatures.v170(client)

    suspend fun workspaces(): List<Workspace> = client.graphql(
        Page.serializer(Workspace.serializer()),
        "workspaces",
        "query { workspaces(page: 0, size: 100) { content { $WORKSPACE_FIELDS } } }",
    ).content

    suspend fun workspace(id: String): Workspace = client.graphql(
        Workspace.serializer(),
        "workspace",
        "query (\$id: ID!) { workspace(id: \$id) { $WORKSPACE_FIELDS } }",
        buildJsonObject { put("id", id) },
    )

    suspend fun agents(workspaceId: String): List<Agent> = client.graphql(
        Page.serializer(Agent.serializer()),
        "workspaceAgents",
        "query (\$w: ID!) { workspaceAgents(workspaceId: \$w, page: 0, size: 100, order: \"NAME\", ascending: true) { content { id name enabled modelId skillCatalogs hiddenSkills${if (ServerFeatures.v170(client)) " providerType" else ""} } } }",
        buildJsonObject { put("w", workspaceId) },
    ).content

    suspend fun sessions(workspaceId: String): List<ChatSession> = client.graphql(
        ListSerializer(ChatSession.serializer()),
        "chatSessions",
        "query (\$w: ID!) { chatSessions(workspaceId: \$w) { ${sessionFields()} } }",
        buildJsonObject { put("w", workspaceId) },
    )

    /** Whether the server is 1.8 or newer: it says which chats are being answered, and keeps a notification list. */
    suspend fun since180(): Boolean = ServerFeatures.v170(client) && ServerFeatures.v180(client)

    /** The caller's chats in [workspaceId] with a turn being answered now; empty from a server older than 1.8. */
    suspend fun answering(workspaceId: String): Set<String> {
        if (!since180()) return emptySet()
        return client.graphql(
            ListSerializer(String.serializer()), "chatsAnswering", "query (\$w: ID!) { chatsAnswering(workspaceId: \$w) }", buildJsonObject { put("w", workspaceId) },
        ).toSet()
    }

    suspend fun session(id: String): ChatSession? {
        val data = client.graphqlData(
            "query (\$id: ID!) { chatSession(id: \$id) { ${sessionFields()} } }",
            buildJsonObject { put("id", id) },
        )
        val found = data["chatSession"]
        return if (found == null || found is JsonNull) null else OrknuxClient.decoded { OrknuxJson.decodeFromJsonElement(found) }
    }

    suspend fun messages(id: String): List<ChatMessage> = client.graphql(
        ListSerializer(ChatMessage.serializer()),
        "chatMessages",
        "query (\$id: ID!) { chatMessages(id: \$id) { role content actor thinking thinkingMillis at attachments { id filename contentType sizeBytes } } }",
        buildJsonObject { put("id", id) },
    )

    suspend fun suggestions(id: String): List<String> = client.graphql(
        ListSerializer(String.serializer()),
        "chatReplySuggestions",
        "query (\$id: ID!) { chatReplySuggestions(chatId: \$id) }",
        buildJsonObject { put("id", id) },
    )

    /** Left without an agent, the server opens it on whichever this person last talked to. */
    /**
     * A new chat: on [agentId], or on [modelId] alone (a 1.7.0 server, which ignores the model beside an agent), or on
     * whichever the server picks. Given [llmSessionId], one that carries on that session, as a task's Continue in chat does.
     */
    suspend fun start(workspaceId: String, agentId: String?, title: String? = null, llmSessionId: String? = null, modelId: String? = null): ChatSession = client.graphql(
        ChatSession.serializer(),
        "startChat",
        "mutation (\$input: StartChatInput!) { startChat(input: \$input) { ${sessionFields()} } }",
        buildJsonObject {
            putJsonObject("input") {
                put("workspaceId", workspaceId)
                if (agentId != null) put("agentId", agentId)
                if (title != null) put("title", title)
                if (llmSessionId != null) put("llmSessionId", llmSessionId)
                // Only where one is named: a server older than it refuses the field.
                if (modelId != null && agentId == null) put("modelId", modelId)
            }
        },
    )

    private suspend fun changeSession(mutation: String, arguments: String, declared: String, vars: kotlinx.serialization.json.JsonObject) =
        client.graphql(
            ChatSession.serializer(),
            mutation,
            "mutation ($declared) { $mutation($arguments) { ${sessionFields()} } }",
            vars,
        )

    suspend fun rename(id: String, title: String) = changeSession(
        "renameChat", "id: \$id, title: \$t", "\$id: ID!, \$t: String!",
        buildJsonObject { put("id", id); put("t", title) },
    )

    suspend fun setPinned(id: String, pinned: Boolean) = changeSession(
        "setChatPinned", "id: \$id, pinned: \$p", "\$id: ID!, \$p: Boolean!",
        buildJsonObject { put("id", id); put("p", pinned) },
    )

    suspend fun setMode(id: String, mode: ChatMode) = changeSession(
        "setChatMode", "id: \$id, mode: \$m", "\$id: ID!, \$m: ChatMode!",
        buildJsonObject { put("id", id); put("m", mode.name) },
    )

    suspend fun effort(id: String): ChatEffort? {
        val found = client.graphqlData(
            "query (\$id: ID!) { chatSession(id: \$id) { reasoningEffort reasoningEfforts } }",
            buildJsonObject { put("id", id) },
        )["chatSession"]
        return if (found == null || found is JsonNull) null else OrknuxClient.decoded { OrknuxJson.decodeFromJsonElement(found) }
    }

    /** Null goes back to the model's own setting. */
    suspend fun setEffort(id: String, effort: String?): ChatEffort = client.graphql(
        ChatEffort.serializer(),
        "setChatReasoningEffort",
        "mutation (\$id: ID!, \$e: String) { setChatReasoningEffort(id: \$id, effort: \$e) { reasoningEffort reasoningEfforts } }",
        buildJsonObject { put("id", id); put("e", effort) },
    )

    suspend fun chooseAgent(id: String, agentId: String) = changeSession(
        "chooseChatAgent", "id: \$id, agentId: \$a", "\$id: ID!, \$a: ID!",
        buildJsonObject { put("id", id); put("a", agentId) },
    )

    /** The chat on [modelId] alone: no agent, so no tools, skills, memory or instructions. A 1.7.0 server. */
    suspend fun chooseModel(id: String, modelId: String) = changeSession(
        "chooseChatModel", "id: \$id, modelId: \$m", "\$id: ID!, \$m: ID!",
        buildJsonObject { put("id", id); put("m", modelId) },
    )

    /** Why the last question has no answer, where a turn failed on it; null where nothing did, or the server cannot say (before 1.7.0). */
    suspend fun failure(id: String): ChatFailure? {
        if (!ServerFeatures.v170(client)) return null
        return client.graphql(
            ChatFailure.serializer().nullable,
            "chatFailure",
            "query (\$id: ID!) { chatFailure(id: \$id) { reason at } }",
            buildJsonObject { put("id", id) },
        )
    }

    /** A finished goal put away, so the chat shows none until a new one is set. A 1.7.0 server. */
    suspend fun dismissGoal(chatId: String): Boolean = client.graphql(
        Boolean.serializer(),
        "dismissChatGoal",
        "mutation (\$c: ID!) { dismissChatGoal(chatId: \$c) }",
        buildJsonObject { put("c", chatId) },
    )

    suspend fun markRead(id: String) {
        client.graphqlData("mutation (\$id: ID!) { markChatRead(id: \$id) { id } }", buildJsonObject { put("id", id) })
    }

    suspend fun delete(id: String) {
        client.graphqlData("mutation (\$id: ID!) { deleteChat(id: \$id) }", buildJsonObject { put("id", id) })
    }

    /** False where no turn is running any more: the message is then a turn of its own. */
    suspend fun postDuringTurn(id: String, text: String): Boolean = client.graphql(
        Boolean.serializer(),
        "postChatMessageDuringTurn",
        "mutation (\$id: ID!, \$t: String!) { postChatMessageDuringTurn(id: \$id, text: \$t) }",
        buildJsonObject { put("id", id); put("t", text) },
    )

    suspend fun requests(sessionId: String): List<InteractionRequest> = client.graphql(
        ListSerializer(InteractionRequest.serializer()),
        "sessionRequests",
        "query (\$s: ID!) { sessionRequests(sessionId: \$s) { $REQUEST_FIELDS } }",
        buildJsonObject { put("s", sessionId) },
    )

    suspend fun answer(id: String, options: List<String>, text: String?): InteractionRequest = client.graphql(
        InteractionRequest.serializer(),
        "answerRequest",
        "mutation (\$id: ID!, \$o: [String!], \$t: String) { answerRequest(id: \$id, options: \$o, text: \$t) { $REQUEST_FIELDS } }",
        buildJsonObject {
            put("id", id)
            putJsonArray("o") { options.forEach { add(it) } }
            put("t", text)
        },
    )

    suspend fun stream(id: String, text: String, attachmentIds: List<String>, voice: Boolean, onFrame: suspend (SseFrame) -> Unit) {
        val body = client.jsonBody(
            buildJsonObject {
                put("text", text)
                put("voice", voice)
                put("attachmentIds", buildJsonArray { attachmentIds.forEach { add(it.toLong()) } })
            },
        )
        client.stream(client.request("/api/chats/$id/stream").post(body).build(), onFrame)
    }

    suspend fun regenerate(id: String, onFrame: suspend (SseFrame) -> Unit) {
        client.stream(client.request("/api/chats/$id/regenerate").post(ByteArray(0).toRequestBody()).build(), onFrame)
    }

    suspend fun follow(id: String, wait: Boolean = false, onFrame: suspend (SseFrame) -> Unit) {
        client.stream(client.request("/api/chats/$id/follow" + if (wait) "?wait=true" else "").build(), onFrame)
    }

    suspend fun interrupt(id: String) {
        client.send(client.request("/api/chats/$id/interrupt").post(ByteArray(0).toRequestBody()).build()) { }
    }

    suspend fun upload(workspaceId: String, filename: String, contentType: String, bytes: ByteArray): List<Attachment> {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("files", filename, bytes.toRequestBody(contentType.toMediaTypeOrNull()))
            .build()
        val text = client.send(client.request("/api/workspaces/$workspaceId/attachments").post(body).build()) { it.body.string() }
        return OrknuxClient.decoded {
            OrknuxJson.parseToJsonElement(text).jsonObject["attachments"]?.let { OrknuxJson.decodeFromJsonElement<List<Attachment>>(it) }.orEmpty()
        }
    }

    fun attachmentUrl(id: String): String = client.url("/api/attachments/$id")

    suspend fun commands(workspaceId: String): List<ChatCommand> = client.graphql(
        ListSerializer(ChatCommand.serializer()),
        "chatCommands",
        "query (\$w: ID!) { chatCommands(workspaceId: \$w) { name summary argument warning } }",
        buildJsonObject { put("w", workspaceId) },
    )

    /** Really does it, as the person who typed it; what comes back is what the tool behind it said, as JSON. */
    suspend fun runCommand(workspaceId: String, command: TypedCommand): String = client.graphql(
        String.serializer(),
        "runChatCommand",
        "mutation (\$w: ID!, \$n: String!, \$a: String) { runChatCommand(workspaceId: \$w, name: \$n, argument: \$a) }",
        buildJsonObject {
            put("w", workspaceId)
            put("n", command.name)
            put("a", command.argument)
        },
    )

    /** The word that starts a skill command here: the workspace's own, or the installation's it follows. */
    suspend fun commandMarker(workspaceId: String): String? {
        val found = client.graphqlData(
            "query (\$id: ID!) { workspace(id: \$id) { commandMarker commandMarkerDefault } }",
            buildJsonObject { put("id", workspaceId) },
        )["workspace"] as? kotlinx.serialization.json.JsonObject ?: return null
        fun text(key: String) = (found[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        return text("commandMarker") ?: text("commandMarkerDefault")
    }

    suspend fun progressCommands(): List<ProgressCommand> = client.graphql(
        ListSerializer(ProgressCommand.serializer()),
        "progressCommands",
        "query { progressCommands { key level } }",
    )

    /** The chat's newest goal, or null where it has none. */
    suspend fun goal(chatId: String): ChatGoal? {
        val found = client.graphqlData(
            "query (\$c: ID!) { chatGoal(chatId: \$c) { $GOAL_FIELDS } }",
            buildJsonObject { put("c", chatId) },
        )["chatGoal"]
        return if (found == null || found is kotlinx.serialization.json.JsonNull) null else OrknuxClient.decoded { OrknuxJson.decodeFromJsonElement(ChatGoal.serializer(), found) }
    }

    suspend fun startGoal(chatId: String, goal: GoalRequest, reviewerModelId: String?): ChatGoal = client.graphql(
        ChatGoal.serializer(),
        "startChatGoal",
        "mutation (\$c: ID!, \$i: StartChatGoalInput!) { startChatGoal(chatId: \$c, input: \$i) { $GOAL_FIELDS } }",
        buildJsonObject {
            put("c", chatId)
            put("i", buildJsonObject {
                put("goal", goal.goal)
                put("condition", goal.condition)
                put("maxIterations", goal.max)
                put("reviewerModelId", reviewerModelId)
            })
        },
    )

    suspend fun stopGoal(chatId: String): ChatGoal? {
        val found = client.graphqlData(
            "mutation (\$c: ID!) { stopChatGoal(chatId: \$c) { $GOAL_FIELDS } }",
            buildJsonObject { put("c", chatId) },
        )["stopChatGoal"]
        return if (found == null || found is kotlinx.serialization.json.JsonNull) null else OrknuxClient.decoded { OrknuxJson.decodeFromJsonElement(ChatGoal.serializer(), found) }
    }

    /** The workspace's chat models by name, for `/goal … reviewer <model>`. */
    suspend fun chatModels(workspaceId: String): List<ModelName> = client.graphql(
        kotlinx.serialization.builtins.ListSerializer(ModelName.serializer()),
        "models",
        "query (\$w: ID!) { models(workspaceId: \$w) { id name kind${if (ServerFeatures.v170(client)) " providerType providerName" else ""} } }",
        buildJsonObject { put("w", workspaceId) },
    ).filter { it.kind == "CHAT" }

    /** Enabled workspace skills first, then every skill the plugins and the server bring; as the web's `fetchSkillOffers`. */
    suspend fun skillOffers(workspaceId: String): List<SkillOffer> {
        val data = client.graphqlData(
            "query (\$w: ID!) { workspaceSkills(workspaceId: \$w, page: 0, size: 200) { content { key name description enabled catalogId } } " +
                "skillCatalogs(workspaceId: \$w) { id name } pluginSkillCatalogs { name plugin skills { key name description } } }",
            buildJsonObject { put("w", workspaceId) },
        )
        return OrknuxClient.decoded {
            val catalogs = data["skillCatalogs"]?.let { OrknuxJson.decodeFromJsonElement<List<SkillCatalogRow>>(it) }.orEmpty()
                .associate { it.id to it.name }
            val own = data["workspaceSkills"]?.let { OrknuxJson.decodeFromJsonElement<Page<SkillRow>>(it).content }.orEmpty()
                .filter { it.enabled }
                .map { SkillOffer(it.key, it.name, catalogs[it.catalogId].orEmpty(), null, it.description) }
            val brought = data["pluginSkillCatalogs"]?.let { OrknuxJson.decodeFromJsonElement<List<PluginCatalogRow>>(it) }.orEmpty()
                .flatMap { catalog -> catalog.skills.map { SkillOffer(it.key, it.name, catalog.name, catalog.plugin, it.description) } }
            own + brought
        }
    }
}

@Serializable
private data class SkillCatalogRow(val id: String, val name: String = "")

@Serializable
private data class SkillRow(val key: String, val name: String = "", val description: String? = null, val enabled: Boolean = true, val catalogId: String? = null)

@Serializable
private data class PluginSkillRow(val key: String, val name: String = "", val description: String? = null)

@Serializable
private data class PluginCatalogRow(val name: String = "", val plugin: String? = null, val skills: List<PluginSkillRow> = emptyList())

private const val GOAL_FIELDS = "id goal condition iteration maxIterations status lastFeedback reviewerModelId"

@Serializable
data class ModelName(val id: String, val name: String = "", val kind: String = "CHAT", val providerType: String? = null, val providerName: String? = null)

/** Why a chat's last question has no answer: a provider's rate limit, say. */
@Serializable
data class ChatFailure(val reason: String = "", val at: String = "")
