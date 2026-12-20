package io.mszymanski.orknux.mobile.agent

import io.mszymanski.orknux.mobile.core.ServerFeatures
import io.mszymanski.orknux.mobile.chat.Page
import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put

private const val AGENT_FIELDS =
    "id workspaceId name description systemPrompt enabled modelId modelName icon orknuxAccess mayAskForTools " +
        "memoryShare maxRounds maxTools chattiness tools requiredTools skillCatalogs hiddenSkills requiredSkills memoryCatalogs " +
        "connectionIds agentIds mcpServers boxLabels secretCatalogs variableCatalogs"
private const val MODEL_FIELDS = "id name kind providerName contextWindow"
private const val BUDGET_FIELDS = "share inherited contextWindow derived totalTokens conversationTokens toolResultTokens turns refusal"

/** The web form's own ceilings: as many tools, skills and agents as one page of each holds. */
private const val TOOL_PAGE = 100
private const val SKILL_PAGE = 200
private const val AGENT_PAGE = 100

/** How much an agent says while it works, beside its tool calls. */
enum class Chattiness(val label: String) { NONE("None"), LOW("Low"), MEDIUM("Medium"), HIGH("High") }

/** One agent as its settings page reads it; what the web client's `api/agents.ts` holds. */
@Serializable
data class AgentSettings(
    val id: String,
    val workspaceId: String,
    val name: String = "",
    val description: String? = null,
    val systemPrompt: String? = null,
    val enabled: Boolean = true,
    val modelId: String? = null,
    val modelName: String? = null,
    val icon: String? = null,
    val orknuxAccess: Boolean = false,
    val mayAskForTools: Boolean = true,
    val memoryShare: Int? = null,
    val maxRounds: Int? = null,
    val maxTools: Int? = null,
    val chattiness: Chattiness = Chattiness.MEDIUM,
    val tools: List<String> = emptyList(),
    val requiredTools: List<String> = emptyList(),
    val skillCatalogs: List<String> = emptyList(),
    val hiddenSkills: List<String> = emptyList(),
    val requiredSkills: List<String> = emptyList(),
    val memoryCatalogs: List<String> = emptyList(),
    val connectionIds: List<String> = emptyList(),
    val agentIds: List<String> = emptyList(),
    val mcpServers: List<String> = emptyList(),
    val boxLabels: List<String> = emptyList(),
    val secretCatalogs: List<String> = emptyList(),
    val variableCatalogs: List<String> = emptyList(),
)

@Serializable
data class ModelChoice(
    val id: String,
    val name: String = "",
    val kind: String = "CHAT",
    val providerName: String = "",
    val contextWindow: Int? = null,
)

/** What a share of the model's window works out to, as the server reckons it; every count in tokens. */
@Serializable
data class MemoryBudget(
    val share: Int? = null,
    val inherited: Boolean = false,
    val contextWindow: Int? = null,
    val derived: Boolean = false,
    val totalTokens: Int = 0,
    val conversationTokens: Int = 0,
    val toolResultTokens: Int = 0,
    val turns: Int = 0,
    /** Why the share cannot be saved, in the server's words; null when it can. */
    val refusal: String? = null,
)

/** One agent of the workspace, as the Agents list draws it. */
@Serializable
data class AgentSummary(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val enabled: Boolean = true,
    val modelName: String? = null,
    /** The kind of provider its model is on, for its face. From 1.7.0. */
    val providerType: String? = null,
)

/** Everything the form changes; what the web form sends, every grant included. */
data class AgentEdit(
    val name: String,
    val description: String,
    val systemPrompt: String,
    val modelId: String?,
    val memoryShare: Int?,
    val maxRounds: Int?,
    val maxTools: Int?,
    val chattiness: Chattiness,
    val orknuxAccess: Boolean,
    val mayAskForTools: Boolean,
    val enabled: Boolean,
    val tools: List<String> = emptyList(),
    val requiredTools: List<String> = emptyList(),
    /** Without the built-in catalog, which the server gives every agent and the form never sends. */
    val skillCatalogs: List<String> = emptyList(),
    val hiddenSkills: List<String> = emptyList(),
    val requiredSkills: List<String> = emptyList(),
    val memoryCatalogs: List<String> = emptyList(),
    val secretCatalogs: List<String> = emptyList(),
    val variableCatalogs: List<String> = emptyList(),
    val connectionIds: List<String> = emptyList(),
    val agentIds: List<String> = emptyList(),
    val boxLabels: List<String> = emptyList(),
    val mcpServers: List<String> = emptyList(),
) {
    /**
     * `UpdateAgentInput` as the web form sends it.
     *
     * The icon goes back as it was: the server reads a missing icon as "no icon", as it does a missing
     * description and prompt, so those three are always sent.
     */
    fun input(icon: String?): JsonObject = buildJsonObject {
        put("name", name.trim())
        put("description", description.trim().ifEmpty { null })
        put("systemPrompt", systemPrompt.trim().ifEmpty { null })
        put("icon", icon)
        put("modelId", modelId)
        // A share with no model to take it from is refused, so none is asked for.
        put("memoryShare", if (modelId == null) null else memoryShare)
        put("maxRounds", maxRounds)
        put("maxTools", maxTools)
        put("chattiness", chattiness.name)
        put("orknuxAccess", orknuxAccess)
        put("mayAskForTools", mayAskForTools)
        list("tools", tools)
        list("requiredTools", requiredTools)
        list("skillCatalogs", skillCatalogs)
        list("hiddenSkills", hiddenSkills)
        list("requiredSkills", requiredSkills)
        list("memoryCatalogs", memoryCatalogs)
        list("secretCatalogs", secretCatalogs)
        list("variableCatalogs", variableCatalogs)
        list("connectionIds", connectionIds)
        list("agentIds", agentIds)
        list("boxLabels", boxLabels)
        list("mcpServers", mcpServers)
    }

    companion object {
        fun of(agent: AgentSettings) = AgentEdit(
            name = agent.name,
            description = agent.description.orEmpty(),
            systemPrompt = agent.systemPrompt.orEmpty(),
            modelId = agent.modelId,
            memoryShare = agent.memoryShare,
            maxRounds = agent.maxRounds,
            maxTools = agent.maxTools,
            chattiness = agent.chattiness,
            orknuxAccess = agent.orknuxAccess,
            mayAskForTools = agent.mayAskForTools,
            enabled = agent.enabled,
            tools = agent.tools,
            requiredTools = agent.requiredTools,
            skillCatalogs = agent.skillCatalogs.filter { it != BUILT_IN_SKILL_CATALOG },
            hiddenSkills = agent.hiddenSkills,
            requiredSkills = agent.requiredSkills,
            memoryCatalogs = agent.memoryCatalogs,
            secretCatalogs = agent.secretCatalogs,
            variableCatalogs = agent.variableCatalogs,
            connectionIds = agent.connectionIds,
            agentIds = agent.agentIds,
            boxLabels = agent.boxLabels,
            mcpServers = agent.mcpServers,
        )
    }
}

private fun kotlinx.serialization.json.JsonObjectBuilder.list(key: String, values: List<String>) =
    put(key, JsonArray(values.map(::JsonPrimitive)))

class AgentApi(private val client: OrknuxClient) {

    suspend fun agent(id: String): AgentSettings? {
        val found = client.graphqlData(
            "query (\$id: ID!) { agent(id: \$id) { $AGENT_FIELDS } }",
            buildJsonObject { put("id", id) },
        )["agent"]
        return if (found == null || found is JsonNull) null else OrknuxClient.decoded { OrknuxJson.decodeFromJsonElement(found) }
    }

    suspend fun agents(workspaceId: String): List<AgentSummary> = client.graphql(
        Page.serializer(AgentSummary.serializer()),
        "workspaceAgents",
        "query (\$w: ID!) { workspaceAgents(workspaceId: \$w, page: 0, size: $AGENT_PAGE) { content { id name description enabled modelName${if (ServerFeatures.v170(client)) " providerType" else ""} } } }",
        buildJsonObject { put("w", workspaceId) },
    ).content

    /** The workspace's chat models, then those other workspaces lend it: an agent may answer on either. */
    suspend fun models(workspaceId: String): List<ModelChoice> {
        val vars = buildJsonObject { put("w", workspaceId) }
        val own = client.graphql(
            ListSerializer(ModelChoice.serializer()),
            "models",
            "query (\$w: ID!) { models(workspaceId: \$w) { $MODEL_FIELDS } }",
            vars,
        )
        val lent = runCatching {
            client.graphql(
                ListSerializer(ModelChoice.serializer()),
                "sharedModels",
                "query (\$w: ID!) { sharedModels(workspaceId: \$w) { $MODEL_FIELDS } }",
                vars,
            )
        }.getOrDefault(emptyList())
        return (own + lent).filter { it.kind == "CHAT" }.distinctBy { it.id }
    }

    /** Asked of the model being chosen rather than the stored one, as the web form does. */
    suspend fun budget(workspaceId: String, modelId: String?, share: Int?): MemoryBudget = client.graphql(
        MemoryBudget.serializer(),
        "memoryBudget",
        "query (\$w: ID!, \$m: ID, \$s: Int) { memoryBudget(workspaceId: \$w, modelId: \$m, share: \$s) { $BUDGET_FIELDS } }",
        buildJsonObject {
            put("w", workspaceId)
            put("m", modelId)
            put("s", share)
        },
    )

    /**
     * Everything the grant lists choose from, each asked for on its own: a list that cannot be read says so
     * on its own page and leaves the rest working.
     */
    suspend fun catalogues(workspaceId: String, agentId: String): Catalogues = coroutineScope {
        val w = buildJsonObject { put("w", workspaceId) }
        suspend fun <T> part(block: suspend () -> T): Result<T> = runCatching { block() }
        val builtIn = async {
            part {
                client.graphql(
                    ListSerializer(BuiltInTool.serializer()),
                    "builtInTools",
                    "query (\$w: ID) { builtInTools(workspaceId: \$w) { name governance summary unavailable startsHidden startsOffered fixedAlways } }",
                    w,
                )
            }
        }
        val ownTools = async {
            part {
                client.graphql(
                    Page.serializer(WorkspaceTool.serializer()),
                    "workspaceTools",
                    "query (\$w: ID!) { workspaceTools(workspaceId: \$w, page: 0, size: $TOOL_PAGE) { content { id name enabled summary } } }",
                    w,
                ).content
            }
        }
        val pluginTools = async {
            part {
                client.graphql(
                    ListSerializer(PluginTool.serializer()),
                    "pluginTools",
                    "query { pluginTools { name description plugin functionId } }",
                )
            }
        }
        val skills = async {
            part {
                val data = client.graphqlData(
                    "query (\$w: ID!) { workspaceSkills(workspaceId: \$w, page: 0, size: $SKILL_PAGE) { content { id key name description enabled catalogId } } " +
                        "skillCatalogs(workspaceId: \$w) { id name skillCount } " +
                        "pluginSkillCatalogs { name plugin skills { key name description } } }",
                    w,
                )
                OrknuxClient.decoded {
                    SkillData(
                        own = OrknuxJson.decodeFromJsonElement<Page<WorkspaceSkill>>(data["workspaceSkills"]!!).content,
                        catalogs = OrknuxJson.decodeFromJsonElement(data["skillCatalogs"]!!),
                        plugins = OrknuxJson.decodeFromJsonElement(data["pluginSkillCatalogs"]!!),
                    )
                }
            }
        }
        val memory = async {
            part {
                client.graphql(
                    ListSerializer(NamedCount.serializer()),
                    "memoryCatalogs",
                    "query (\$w: ID!) { memoryCatalogs(workspaceId: \$w) { id name count: memoryCount } }",
                    w,
                )
            }
        }
        val variables = async {
            part {
                val own = client.graphql(
                    ListSerializer(NamedCount.serializer()),
                    "variableCatalogs",
                    "query (\$w: ID!) { variableCatalogs(workspaceId: \$w) { id name count: variableCount } }",
                    w,
                ).map { VariableCatalog(it.id, it.name, it.count ?: 0, grant = null, from = null) }
                val lent = runCatching {
                    client.graphql(
                        ListSerializer(ShareReceived.serializer()),
                        "workspaceSharesReceived",
                        "query (\$w: ID!) { workspaceSharesReceived(workspaceId: \$w) { kind componentName grant ownerWorkspaceName } }",
                        w,
                    )
                }.getOrDefault(emptyList())
                    .filter { it.kind == "VARIABLE_CATALOG" && it.componentName != null }
                    .map { VariableCatalog(it.grant, it.componentName.orEmpty(), 0, grant = it.grant, from = it.ownerWorkspaceName) }
                own + lent
            }
        }
        val connections = async {
            part {
                client.graphql(
                    ListSerializer(Connection.serializer()),
                    "workspaceConnections",
                    "query (\$w: ID!) { workspaceConnections(workspaceId: \$w) { id name type } }",
                    w,
                )
            }
        }
        val agents = async { part { agents(workspaceId).filter { it.id != agentId } } }
        val boxes = async { part { client.graphql(ListSerializer(String.serializer()), "boxLabels", "query { boxLabels }") } }
        val servers = async {
            part {
                client.graphql(
                    ListSerializer(NamedCount.serializer()),
                    "mcpServers",
                    "query (\$w: ID!) { mcpServers(workspaceId: \$w) { id name count: toolCount } }",
                    w,
                )
            }
        }
        val workspace = async {
            part {
                client.graphql(
                    WorkspaceLimits.serializer(),
                    "workspace",
                    "query (\$w: ID!) { workspace(id: \$w) { unsafeBuiltInTools chatMaxRounds chatMaxRoundsDefault } }",
                    w,
                )
            }
        }
        Catalogues(
            builtInTools = builtIn.await(),
            workspaceTools = ownTools.await(),
            pluginTools = pluginTools.await(),
            skills = skills.await(),
            memoryCatalogs = memory.await(),
            variableCatalogs = variables.await(),
            connections = connections.await(),
            agents = agents.await(),
            boxLabels = boxes.await(),
            mcpServers = servers.await(),
            limits = workspace.await().getOrNull(),
        )
    }

    suspend fun save(agent: AgentSettings, edit: AgentEdit): AgentSettings {
        val saved = client.graphql(
            AgentSettings.serializer(),
            "updateAgent",
            "mutation (\$id: ID!, \$input: UpdateAgentInput!) { updateAgent(id: \$id, input: \$input) { $AGENT_FIELDS } }",
            buildJsonObject {
                put("id", agent.id)
                put("input", edit.input(agent.icon))
            },
        )
        if (edit.enabled == saved.enabled) return saved
        return client.graphql(
            AgentSettings.serializer(),
            "setAgentEnabled",
            "mutation (\$id: ID!, \$e: Boolean!) { setAgentEnabled(id: \$id, enabled: \$e) { $AGENT_FIELDS } }",
            buildJsonObject {
                put("id", agent.id)
                put("e", edit.enabled)
            },
        )
    }

    suspend fun delete(id: String): Boolean = client.graphql(
        Boolean.serializer(),
        "deleteAgent",
        "mutation (\$id: ID!) { deleteAgent(id: \$id) }",
        buildJsonObject { put("id", id) },
    )
}
