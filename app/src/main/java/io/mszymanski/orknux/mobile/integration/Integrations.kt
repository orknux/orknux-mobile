package io.mszymanski.orknux.mobile.integration

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One field of a form: what it is called in the server's input, and how it is asked for. */
data class Field(
    val key: String,
    val label: String,
    val placeholder: String = "",
    val required: Boolean = false,
    /** Typed and stored, never shown back. */
    val secret: Boolean = false,
    val number: Boolean = false,
    val multiline: Boolean = false,
    /** A choice among these values and their labels, rather than typing. */
    val choices: List<Pair<String, String>> = emptyList(),
    val hint: String? = null,
)

/** A form being filled in: every field's text by its key, true and false included. */
typealias Draft = Map<String, String>

object Integrations {
    const val GRANT_NEW = "grantNewAgents"
    const val AT_PATH = "agentHttpPaths"

    /** The kinds a connection is added as, in the web's order; Teams from 1.7.0. */
    fun connectionTypes(since170: Boolean): List<Pair<String, String>> = listOfNotNull(
        "SLACK" to "Slack",
        ("TEAMS" to "Microsoft Teams bot").takeIf { since170 },
        "SMTP" to "Email (SMTP)",
        "IMAP" to "Email inbox (IMAP)",
        "SMPP" to "Text messages (SMPP)",
        "REDDIT" to "Reddit",
        "HTTP" to "HTTP endpoint",
    )

    fun typeLabel(type: String): String = connectionTypes(true).firstOrNull { it.first == type }?.second ?: type

    /** A plugin's kind or preset names itself; a core kind by its type. */
    fun typeLabel(connection: Connection): String = (connection.preset ?: connection.pluginType)
        ?.substringAfter('/')?.replace('_', ' ')?.replaceFirstChar { it.uppercase() }
        ?: typeLabel(connection.type)

    fun statusLabel(status: String): String = when (status) {
        "CONNECTED" -> "Connected"
        "FAILED" -> "Check failed"
        "NOT_CONFIGURED" -> "Not configured"
        else -> "Not checked"
    }

    fun authTypes(since180: Boolean, mcp: Boolean = false): List<Pair<String, String>> = listOfNotNull(
        "NONE" to "None",
        "API_KEY" to "API Key",
        "BEARER_TOKEN" to "Bearer Token",
        "BASIC" to "Basic",
        ("GITHUB_APP" to "GitHub App").takeIf { since180 && !mcp },
    )

    fun authHint(authType: String): String = when (authType) {
        "NONE" -> "Sends no credentials."
        "API_KEY" -> "Sends the key as the Authorization header, as it is."
        "BASIC" -> "Sends username:password, base64-encoded, as Basic authorization."
        "GITHUB_APP" -> "Signs a JWT with the App's private key and sends a one-hour installation token, minted on the server, as Authorization: Bearer."
        else -> "Sends the token as Authorization: Bearer."
    }

    /** Security for a mail or SMS server, each with the port it implies, the first the default. */
    fun securities(type: String): List<Triple<String, String, Int>> = when (type) {
        "IMAP" -> listOf(Triple("TLS", "TLS", 993), Triple("STARTTLS", "STARTTLS", 143), Triple("NONE", "None", 143))
        "SMPP" -> listOf(Triple("NONE", "None", 2775), Triple("TLS", "TLS", 3550))
        else -> listOf(Triple("STARTTLS", "STARTTLS", 587), Triple("TLS", "TLS (implicit)", 465), Triple("NONE", "None", 25))
    }

    /** Whether agents may be let call it at their own path: everything but mail, SMS, Reddit and Teams. */
    fun callableAtPath(type: String) = type == "HTTP" || type == "SLACK"

    /**
     * What a connection of [type] asks for, as the web's dialog does. Editing, a credential already stored is not
     * asked for again, and one following an administrator's default keeps its address, overridden at most.
     */
    fun connectionFields(type: String, authType: String, since180: Boolean, editing: Connection? = null): List<Field> {
        val held = editing?.inherited == true
        fun secret(key: String, label: String, placeholder: String, needed: Boolean, set: Boolean, from: String?, multiline: Boolean = false) = Field(
            key, label,
            when {
                from != null -> "Read from the workspace secret $from"
                set -> "Stored; type to replace"
                else -> placeholder
            },
            required = needed && !set && from == null, secret = true, multiline = multiline,
        )
        val stored = editing?.secretSet == true
        val from = editing?.secretVariableName
        val fields = mutableListOf<Field>()
        fun address(label: String, placeholder: String) {
            if (!held) fields += Field("url", label, placeholder, required = true)
        }
        when (type) {
            "SLACK" -> {
                fields += secret("secret", "Bot token", "xoxb-…", true, stored, from)
                fields += secret("appToken", "App-level token", "xapp-… (optional): without it, it sends and does not listen", false, editing?.appTokenSet == true, editing?.appTokenVariableName)
                fields += secret("userToken", "User token", "xoxp-… (optional): lets it search", false, editing?.userTokenSet == true, editing?.userTokenVariableName)
            }
            "TEAMS" -> {
                fields += Field("clientId", "Bot's app ID", required = true)
                fields += Field("tenantId", "Tenant ID", required = true)
                fields += secret("secret", "Client secret", "Enter secret…", true, stored, from)
            }
            "REDDIT" -> {
                fields += Field("clientId", "Client ID", required = true)
                fields += secret("secret", "Secret", "Enter secret…", true, stored, from)
            }
            "SMTP", "IMAP", "SMPP" -> {
                address(if (type == "SMTP") "SMTP host" else if (type == "IMAP") "IMAP host" else "SMPP host", "mail.example.com")
                fields += Field("smtpSecurity", "Security", choices = securities(type).map { it.first to it.second })
                fields += Field("smtpPort", "Port", number = true)
                when (type) {
                    "SMTP" -> {
                        fields += Field("smtpFrom", "From address", "orknux@example.com", required = true)
                        fields += Field("smtpUsername", "Username", "Leave empty to send without authenticating")
                        fields += secret("secret", "Password", "Enter password…", false, stored, from)
                    }
                    "IMAP" -> {
                        fields += Field("smtpUsername", "Username", required = true)
                        fields += secret("secret", "Password", "Enter password…", true, stored, from)
                        fields += Field("mailFolder", "Folder", "INBOX")
                    }
                    else -> {
                        fields += Field("smtpUsername", "System ID", required = true)
                        fields += secret("secret", "Password", "Enter password…", true, stored, from)
                        fields += Field("smtpFrom", "Sender", "+48600123456", required = true)
                    }
                }
            }
            else -> {
                address("URL", "https://api.example.com")
                fields += Field("authType", "Auth type", choices = authTypes(since180), hint = authHint(authType))
                if (authType == "GITHUB_APP") {
                    fields += Field("clientId", "App ID", required = true)
                    fields += Field("installationId", "Installation ID", required = true)
                    fields += secret("secret", "Private key", "-----BEGIN RSA PRIVATE KEY-----", true, stored, from, multiline = true)
                } else if (authType != "NONE") {
                    fields += secret("secret", "Token / Key", if (authType == "BASIC") "username:password" else "Enter token or key…", false, stored, from)
                }
            }
        }
        if (editing != null && (held || !editing.urlOverride.isNullOrBlank())) {
            fields += Field("urlOverride", "URL override", editing.url, hint = "Where this workspace reaches it instead of the default's address")
        }
        return fields
    }

    /** A connection as its form starts: what it holds, its credentials left empty. */
    fun draftOf(c: Connection): Draft = mapOf(
        "name" to c.name, "description" to c.description.orEmpty(), "type" to c.type, "url" to c.url, "urlOverride" to c.urlOverride.orEmpty(),
        "authType" to c.authType, "smtpSecurity" to c.smtpSecurity, "smtpPort" to (c.smtpPort?.toString() ?: ""),
        "smtpFrom" to c.smtpFrom.orEmpty(), "smtpUsername" to c.smtpUsername.orEmpty(), "mailFolder" to c.mailFolder.orEmpty(),
        "clientId" to c.clientId.orEmpty(), "tenantId" to c.tenantId.orEmpty(), "installationId" to c.installationId.orEmpty(),
        GRANT_NEW to c.grantNewAgents.toString(), AT_PATH to c.agentHttpPaths.toString(),
    )

    /** A new connection's form: HTTP with a bearer token, as the web's dialog starts. */
    fun newDraft(type: String = "HTTP"): Draft = mapOf(
        "type" to type, "authType" to "BEARER_TOKEN", "smtpSecurity" to securities(type).first().first,
        "smtpPort" to securities(type).first().third.toString(), GRANT_NEW to "false", AT_PATH to "false",
    )

    /** Another kind chosen: its security and port begin at that kind's own. */
    fun retyped(draft: Draft, type: String): Draft =
        draft + mapOf("type" to type, "smtpSecurity" to securities(type).first().first, "smtpPort" to securities(type).first().third.toString())

    /** A security chosen: the port it implies, as the web's form sets it. */
    fun secured(draft: Draft, security: String): Draft {
        val port = securities(draft["type"].orEmpty()).firstOrNull { it.first == security }?.third
        return draft + ("smtpSecurity" to security) + (if (port != null) mapOf("smtpPort" to port.toString()) else emptyMap())
    }

    /** "a name, URL" for what is still to be filled in; null with nothing. */
    fun missing(draft: Draft, fields: List<Field>, needName: Boolean = true): String? {
        val wanted = listOfNotNull("a name".takeIf { needName && draft["name"].isNullOrBlank() }) +
            fields.filter { it.required && draft[it.key].isNullOrBlank() }.map { it.label }
        return wanted.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.value(field: Field, text: String) {
        if (field.number) text.trim().toIntOrNull()?.let { put(field.key, it) } else put(field.key, if (field.secret) text else text.trim())
    }

    /** What adding it sends: everything filled in that its kind asks for. */
    fun connectionInput(workspaceId: String, draft: Draft, fields: List<Field>): JsonObject = buildJsonObject {
        val type = draft["type"] ?: "HTTP"
        put("workspaceId", workspaceId)
        put("name", draft["name"].orEmpty().trim())
        draft["description"]?.trim()?.takeIf { it.isNotEmpty() }?.let { put("description", it) }
        put("type", type)
        fields.forEach { field -> draft[field.key]?.takeIf { it.isNotBlank() }?.let { value(field, it) } }
        put(GRANT_NEW, draft[GRANT_NEW] == "true")
        if (callableAtPath(type)) put(AT_PATH, draft[AT_PATH] == "true")
    }

    /**
     * What saving it sends: only what changed, since the server leaves alone what it is not sent. A credential typed is
     * stored; one left empty keeps what is stored. A field emptied is sent empty, which clears it.
     */
    fun connectionChanges(original: Connection, draft: Draft, fields: List<Field>): JsonObject = buildJsonObject {
        val was = draftOf(original)
        if (!original.inherited && draft["name"].orEmpty().trim() != original.name) put("name", draft["name"].orEmpty().trim())
        if (draft["description"].orEmpty().trim() != original.description.orEmpty()) put("description", draft["description"].orEmpty().trim())
        fields.forEach { field ->
            val now = draft[field.key].orEmpty()
            when {
                field.secret -> if (now.isNotEmpty()) put(field.key, now)
                now.trim() != was[field.key].orEmpty() -> if (field.number) now.trim().toIntOrNull()?.let { put(field.key, it) } else put(field.key, now.trim())
            }
        }
        if (draft[GRANT_NEW] != was[GRANT_NEW]) put(GRANT_NEW, draft[GRANT_NEW] == "true")
        if (callableAtPath(original.type) && draft[AT_PATH] != was[AT_PATH]) put(AT_PATH, draft[AT_PATH] == "true")
    }

    /** An address typed without its scheme reaches the server as http, as the web's field does on leaving it. */
    fun withScheme(address: String): String {
        val trimmed = address.trim()
        return if (trimmed.isEmpty() || trimmed.contains("://")) trimmed else "http://$trimmed"
    }

    fun mcpFields(authType: String, editing: McpServer? = null): List<Field> = listOfNotNull(
        Field("name", "Name", "brave-search", required = true),
        Field("address", "Address", "mcp.example.com/mcp", required = true),
        Field("description", "Description", "What it is for, e.g. the team's Confluence, read only"),
        Field("authType", "Auth type", choices = authTypes(since180 = false, mcp = true), hint = authHint(authType)),
        Field(
            "secret", "Token / Key",
            when {
                editing?.secretVariableName != null -> "Read from the workspace secret ${editing.secretVariableName}"
                editing?.secretSet == true -> "Stored; type to replace"
                else -> "Whatever the server expects"
            },
            secret = true,
        ).takeIf { authType != "NONE" },
    )

    fun mcpDraftOf(server: McpServer): Draft =
        mapOf("name" to server.name, "address" to server.address, "description" to server.description.orEmpty(), "authType" to server.authType)

    /** As the web's dialog starts one: an API key. */
    fun newMcpDraft(): Draft = mapOf("authType" to "API_KEY")

    fun mcpInput(workspaceId: String, draft: Draft): JsonObject = buildJsonObject {
        put("workspaceId", workspaceId)
        put("name", draft["name"].orEmpty().trim())
        put("address", withScheme(draft["address"].orEmpty()))
        draft["description"]?.trim()?.takeIf { it.isNotEmpty() }?.let { put("description", it) }
        put("authType", draft["authType"] ?: "NONE")
        draft["secret"]?.takeIf { it.isNotEmpty() && draft["authType"] != "NONE" }?.let { put("secret", it) }
    }

    /** Name and address always; the rest where changed. A credential left empty keeps what is stored. */
    fun mcpChanges(original: McpServer, draft: Draft): JsonObject = buildJsonObject {
        put("name", draft["name"].orEmpty().trim())
        put("address", withScheme(draft["address"].orEmpty()))
        if (draft["description"].orEmpty().trim() != original.description.orEmpty()) put("description", draft["description"].orEmpty().trim())
        if (draft["authType"] != original.authType) put("authType", draft["authType"] ?: "NONE")
        draft["secret"]?.takeIf { it.isNotEmpty() }?.let { put("secret", it) }
    }

    fun mcpStatus(server: McpServer): String = when (server.reachable) {
        true -> "Reachable" + (server.toolCount?.let { " · $it ${if (it == 1) "tool" else "tools"}" } ?: "")
        false -> "Unreachable"
        null -> "Not checked"
    }

    /** "2 working · 1 idle", or the sessions it has where it gave no more. */
    fun boxSessions(box: Box): String? = box.capacity?.let { "${it.busy} working · ${it.idle} idle" } ?: box.activeSessions?.let { "$it sessions" }

    fun boxHealth(box: Box): String = when (box.health?.status) {
        "UP" -> "Up"
        "DOWN" -> "Down" + (box.health.detail?.let { ": $it" } ?: "")
        else -> "Not known"
    }
}
