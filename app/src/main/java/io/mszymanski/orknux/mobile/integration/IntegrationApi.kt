package io.mszymanski.orknux.mobile.integration

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import io.mszymanski.orknux.mobile.core.ServerFeatures
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A service a workspace's agents and workflows reach: Slack, a mail server, an HTTP endpoint and so on. */
@Serializable
data class Connection(
    val id: String = "",
    val workspaceId: String = "",
    val name: String = "",
    val description: String? = null,
    /** SLACK, SMTP, IMAP, SMPP, REDDIT, TEAMS (from 1.7.0) or HTTP. */
    val type: String = "HTTP",
    /** "pluginKey/name" of a plugin's kind; null for a core one. */
    val pluginType: String? = null,
    /** "pluginKey/name" of a preset, such as Gmail's SMTP. */
    val preset: String? = null,
    val url: String = "",
    val urlOverride: String? = null,
    val effectiveUrl: String = "",
    val grantNewAgents: Boolean = false,
    val agentHttpPaths: Boolean = false,
    /** NONE, API_KEY, BEARER_TOKEN, BASIC or GITHUB_APP (from 1.8.0). */
    val authType: String = "NONE",
    /** It follows an administrator's default: its name, type and address are that default's. */
    val inherited: Boolean = false,
    val secretSet: Boolean = false,
    val secretVariableName: String? = null,
    val secretVariableMissing: Boolean = false,
    val appTokenSet: Boolean = false,
    val appTokenVariableName: String? = null,
    val userTokenSet: Boolean = false,
    val userTokenVariableName: String? = null,
    val smtpPort: Int? = null,
    val smtpUsername: String? = null,
    val smtpFrom: String? = null,
    /** NONE, STARTTLS or TLS. */
    val smtpSecurity: String = "NONE",
    val mailFolder: String? = null,
    val clientId: String? = null,
    val tenantId: String? = null,
    val installationId: String? = null,
    /** NOT_CONFIGURED, NOT_CHECKED, CONNECTED or FAILED. */
    val status: String = "NOT_CHECKED",
    val lastCheckMessage: String? = null,
    val lastCheckedAt: String? = null,
)

/** What a check that stores nothing found. */
@Serializable
data class DraftCheck(val status: String = "", val message: String = "") {
    val ok: Boolean get() = status == "CONNECTED"
}

/** An MCP server the workspace's agents may be granted, by its name. */
@Serializable
data class McpServer(
    val id: String = "",
    val workspaceId: String = "",
    val name: String = "",
    val address: String = "",
    val description: String? = null,
    val authType: String = "NONE",
    val secretSet: Boolean = false,
    val secretVariableName: String? = null,
    val secretVariableMissing: Boolean = false,
    /** Null before it was first checked. */
    val reachable: Boolean? = null,
    val lastCheckedAt: String? = null,
    val checkDetail: String? = null,
    val toolCount: Int? = null,
)

@Serializable
data class McpCheck(val reachable: Boolean = false, val detail: String = "", val tools: Int? = null)

@Serializable
data class BoxHealth(val status: String = "", val detail: String? = null)

@Serializable
data class BoxCapacity(val active: Int = 0, val busy: Int = 0, val idle: Int = 0, val max: Int = 0, val free: Int = 0)

/** A sandbox an agent opens a session in. The installation's: only an administrator sets them up. */
@Serializable
data class Box(
    val id: String = "",
    val name: String = "",
    /** LOCAL, inside the server, or REMOTE, an Orkbox reached by its address. */
    val kind: String = "REMOTE",
    val label: String? = null,
    val address: String? = null,
    val hasToken: Boolean = false,
    val health: BoxHealth? = null,
    val activeSessions: Int? = null,
    val capacity: BoxCapacity? = null,
    val createdAt: String? = null,
) {
    val local: Boolean get() = kind == "LOCAL"
}

@Serializable
data class BoxTest(val ok: Boolean = false, val message: String = "", val version: String? = null)

/** A box as a workspace sees it, without being able to change it. From 1.7.0. */
@Serializable
data class WorkspaceBox(
    val id: String = "",
    val name: String = "",
    val kind: String = "REMOTE",
    val label: String? = null,
    val recipesOverridden: Boolean = false,
    val shownRecipes: Int = 0,
    val ownRecipes: Int = 0,
    val agents: Int = 0,
)

@Serializable
private data class Admin(val admin: Boolean = false)

private const val CONNECTION_BASE = "id workspaceId name description type pluginType preset url urlOverride effectiveUrl grantNewAgents agentHttpPaths authType " +
    "inherited secretSet secretVariableName secretVariableMissing appTokenSet appTokenVariableName userTokenSet userTokenVariableName " +
    "smtpPort smtpUsername smtpFrom smtpSecurity mailFolder clientId status lastCheckMessage lastCheckedAt"
private const val MCP_FIELDS = "id workspaceId name address description authType secretSet secretVariableName secretVariableMissing " +
    "reachable lastCheckedAt checkDetail toolCount"
private const val BOX_FIELDS = "id name kind label address hasToken health { status detail } activeSessions capacity { active busy idle max free } createdAt"

/** Workspace -> Integrations, and Admin -> Boxes, on the web. */
class IntegrationApi(private val client: OrknuxClient) {
    suspend fun since170(): Boolean = ServerFeatures.v170(client)
    suspend fun since180(): Boolean = since170() && ServerFeatures.v180(client)

    /** Boxes are an administrator's to set up; the server refuses anybody else. */
    suspend fun admin(): Boolean =
        client.send(client.request("/api/session").build()) { OrknuxJson.decodeFromString(Admin.serializer(), it.body.string()) }.admin

    private suspend fun connectionFields() = buildString {
        append(CONNECTION_BASE)
        if (since170()) append(" tenantId")
        if (since180()) append(" installationId")
    }

    suspend fun connections(workspaceId: String): List<Connection> = client.graphql(
        ListSerializer(Connection.serializer()), "workspaceConnections",
        "query (\$w: ID!) { workspaceConnections(workspaceId: \$w) { ${connectionFields()} } }", buildJsonObject { put("w", workspaceId) },
    )

    suspend fun connection(id: String): Connection? = client.graphql(
        Connection.serializer().nullable, "workspaceConnection",
        "query (\$id: ID!) { workspaceConnection(id: \$id) { ${connectionFields()} } }", buildJsonObject { put("id", id) },
    )

    suspend fun createConnection(input: JsonObject): Connection = client.graphql(
        Connection.serializer(), "createWorkspaceConnection",
        "mutation (\$i: CreateWorkspaceConnectionInput!) { createWorkspaceConnection(input: \$i) { ${connectionFields()} } }", buildJsonObject { put("i", input) },
    )

    suspend fun updateConnection(id: String, input: JsonObject): Connection = client.graphql(
        Connection.serializer(), "updateWorkspaceConnection",
        "mutation (\$id: ID!, \$i: UpdateWorkspaceConnectionInput!) { updateWorkspaceConnection(id: \$id, input: \$i) { ${connectionFields()} } }",
        buildJsonObject { put("id", id); put("i", input) },
    )

    /** Calls the service, and keeps what it found as the connection's status. */
    suspend fun testConnection(id: String): Connection = client.graphql(
        Connection.serializer(), "testWorkspaceConnection",
        "mutation (\$id: ID!) { testWorkspaceConnection(id: \$id) { ${connectionFields()} } }", buildJsonObject { put("id", id) },
    )

    suspend fun testNewConnection(input: JsonObject): DraftCheck = client.graphql(
        DraftCheck.serializer(), "testNewWorkspaceConnection",
        "mutation (\$i: CreateWorkspaceConnectionInput!) { testNewWorkspaceConnection(input: \$i) { status message } }", buildJsonObject { put("i", input) },
    )

    suspend fun testEditedConnection(id: String, input: JsonObject): DraftCheck = client.graphql(
        DraftCheck.serializer(), "testEditedWorkspaceConnection",
        "mutation (\$id: ID!, \$i: UpdateWorkspaceConnectionInput!) { testEditedWorkspaceConnection(id: \$id, input: \$i) { status message } }",
        buildJsonObject { put("id", id); put("i", input) },
    )

    suspend fun duplicateConnection(id: String): Connection = client.graphql(
        Connection.serializer(), "duplicateWorkspaceConnection",
        "mutation (\$id: ID!) { duplicateWorkspaceConnection(id: \$id) { ${connectionFields()} } }", buildJsonObject { put("id", id) },
    )

    /** One of the workspace's own is removed; one following a default has its credentials cleared and goes back to it. */
    suspend fun disconnect(id: String): Boolean = client.graphql(
        Boolean.serializer(), "disconnectWorkspaceConnection", "mutation (\$id: ID!) { disconnectWorkspaceConnection(id: \$id) }", buildJsonObject { put("id", id) },
    )

    suspend fun mcpServers(workspaceId: String): List<McpServer> = client.graphql(
        ListSerializer(McpServer.serializer()), "mcpServers", "query (\$w: ID!) { mcpServers(workspaceId: \$w) { $MCP_FIELDS } }", buildJsonObject { put("w", workspaceId) },
    )

    suspend fun mcpServer(id: String): McpServer? = client.graphql(
        McpServer.serializer().nullable, "mcpServer", "query (\$id: ID!) { mcpServer(id: \$id) { $MCP_FIELDS } }", buildJsonObject { put("id", id) },
    )

    suspend fun createMcp(input: JsonObject): McpServer = client.graphql(
        McpServer.serializer(), "createMcpServer", "mutation (\$i: CreateMcpServerInput!) { createMcpServer(input: \$i) { $MCP_FIELDS } }", buildJsonObject { put("i", input) },
    )

    suspend fun updateMcp(id: String, input: JsonObject): McpServer = client.graphql(
        McpServer.serializer(), "updateMcpServer",
        "mutation (\$id: ID!, \$i: UpdateMcpServerInput!) { updateMcpServer(id: \$id, input: \$i) { $MCP_FIELDS } }", buildJsonObject { put("id", id); put("i", input) },
    )

    suspend fun checkMcp(id: String): McpCheck = client.graphql(
        McpCheck.serializer(), "checkMcpServer", "mutation (\$id: ID!) { checkMcpServer(id: \$id) { reachable detail tools } }", buildJsonObject { put("id", id) },
    )

    suspend fun checkMcpDraft(input: JsonObject): McpCheck = client.graphql(
        McpCheck.serializer(), "checkMcpServerDraft",
        "mutation (\$i: CreateMcpServerInput!) { checkMcpServerDraft(input: \$i) { reachable detail tools } }", buildJsonObject { put("i", input) },
    )

    suspend fun checkMcpChanges(id: String, input: JsonObject): McpCheck = client.graphql(
        McpCheck.serializer(), "checkMcpServerChanges",
        "mutation (\$id: ID!, \$i: UpdateMcpServerInput!) { checkMcpServerChanges(id: \$id, input: \$i) { reachable detail tools } }",
        buildJsonObject { put("id", id); put("i", input) },
    )

    suspend fun duplicateMcp(id: String): McpServer = client.graphql(
        McpServer.serializer(), "duplicateMcpServer", "mutation (\$id: ID!) { duplicateMcpServer(id: \$id) { $MCP_FIELDS } }", buildJsonObject { put("id", id) },
    )

    /** The agents that lost it; null where it was not there. */
    suspend fun removeMcp(id: String): List<String>? = client.graphql(
        ListSerializer(String.serializer()).nullable, "removeMcpServer", "mutation (\$id: ID!) { removeMcpServer(id: \$id) }", buildJsonObject { put("id", id) },
    )

    suspend fun boxes(): List<Box> = client.graphql(ListSerializer(Box.serializer()), "boxes", "query { boxes { $BOX_FIELDS } }")

    suspend fun box(id: String): Box? = client.graphql(
        Box.serializer().nullable, "box", "query (\$id: ID!) { box(id: \$id) { $BOX_FIELDS } }", buildJsonObject { put("id", id) },
    )

    suspend fun boxLabels(): List<String> = client.graphql(ListSerializer(String.serializer()), "boxLabels", "query { boxLabels }")

    suspend fun workspaceBoxes(workspaceId: String): List<WorkspaceBox> = client.graphql(
        ListSerializer(WorkspaceBox.serializer()), "workspaceBoxes",
        "query (\$w: ID!) { workspaceBoxes(workspaceId: \$w) { id name kind label recipesOverridden shownRecipes ownRecipes agents } }",
        buildJsonObject { put("w", workspaceId) },
    )

    /** [token]: null keeps the stored one on an update, "" clears it. */
    private fun boxInput(name: String, label: String, address: String, token: String?) = buildJsonObject {
        put("name", name); put("label", label); put("address", address)
        if (token == null) put("token", JsonNull) else put("token", token)
    }

    suspend fun createBox(name: String, label: String, address: String, token: String?): Box = client.graphql(
        Box.serializer(), "createBox", "mutation (\$i: BoxInput!) { createBox(input: \$i) { $BOX_FIELDS } }",
        buildJsonObject { put("i", boxInput(name, label, address, token?.takeIf { it.isNotEmpty() })) },
    )

    suspend fun updateBox(id: String, name: String, label: String, address: String, token: String?): Box = client.graphql(
        Box.serializer(), "updateBox", "mutation (\$id: ID!, \$i: BoxInput!) { updateBox(id: \$id, input: \$i) { $BOX_FIELDS } }",
        buildJsonObject { put("id", id); put("i", boxInput(name, label, address, token)) },
    )

    suspend fun duplicateBox(id: String): Box = client.graphql(
        Box.serializer(), "duplicateBox", "mutation (\$id: ID!) { duplicateBox(id: \$id) { $BOX_FIELDS } }", buildJsonObject { put("id", id) },
    )

    suspend fun deleteBox(id: String): Boolean = client.graphql(
        Boolean.serializer(), "deleteBox", "mutation (\$id: ID!) { deleteBox(id: \$id) }", buildJsonObject { put("id", id) },
    )

    /** With no [token] and an [id], the box's stored token: a changed address can be tried before it is saved. */
    suspend fun testBox(address: String, token: String?, id: String?): BoxTest = client.graphql(
        BoxTest.serializer(), "testBoxConnection",
        "mutation (\$a: String!, \$t: String, \$id: ID) { testBoxConnection(address: \$a, token: \$t, id: \$id) { ok message version } }",
        buildJsonObject {
            put("a", address)
            if (token.isNullOrEmpty()) put("t", JsonNull) else put("t", token)
            if (id == null) put("id", JsonNull) else put("id", id)
        },
    )
}
