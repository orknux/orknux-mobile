package io.mszymanski.orknux.mobile.integration

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.ServerFeatures
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrationsTest {
    @After
    fun forget() = ServerFeatures.forget()

    private fun keys(o: JsonObject) = o.keys.sorted()

    @Test
    fun `each kind asks for what the web's dialog asks for`() {
        fun asked(type: String, auth: String = "BEARER_TOKEN") = Integrations.connectionFields(type, auth, since180 = true).map { it.key }
        assertEquals(listOf("secret", "appToken", "userToken"), asked("SLACK"))
        assertEquals(listOf("url", "smtpSecurity", "smtpPort", "smtpFrom", "smtpUsername", "secret"), asked("SMTP"))
        assertEquals(listOf("url", "smtpSecurity", "smtpPort", "smtpUsername", "secret", "mailFolder"), asked("IMAP"))
        assertEquals(listOf("url", "authType", "secret"), asked("HTTP"))
        assertEquals(listOf("url", "authType"), asked("HTTP", "NONE"))
        assertEquals(listOf("url", "authType", "clientId", "installationId", "secret"), asked("HTTP", "GITHUB_APP"))
        assertEquals(listOf("clientId", "tenantId", "secret"), asked("TEAMS"))
        // GitHub App only from 1.8.0, Teams only from 1.7.0.
        assertFalse(Integrations.authTypes(since180 = false).any { it.first == "GITHUB_APP" })
        assertFalse(Integrations.connectionTypes(since170 = false).any { it.first == "TEAMS" })
    }

    @Test
    fun `a credential already stored is not asked for again, and an inherited one keeps its address`() {
        val stored = Connection(type = "IMAP", url = "imap.x", secretSet = true)
        val fields = Integrations.connectionFields("IMAP", "NONE", true, stored)
        assertFalse(fields.first { it.key == "secret" }.required)
        assertEquals("Stored; type to replace", fields.first { it.key == "secret" }.placeholder)

        val inherited = Connection(type = "HTTP", url = "https://default", inherited = true)
        val keys = Integrations.connectionFields("HTTP", "BEARER_TOKEN", true, inherited).map { it.key }
        assertFalse("url" in keys)
        assertTrue("urlOverride" in keys)
    }

    @Test
    fun `what is missing is said, and a security choice sets its port`() {
        val draft = Integrations.newDraft("IMAP")
        assertEquals("993", draft["smtpPort"])
        val fields = Integrations.connectionFields("IMAP", "NONE", true)
        assertEquals("a name, IMAP host, Username, Password", Integrations.missing(draft, fields))
        assertEquals("143", Integrations.secured(draft, "STARTTLS")["smtpPort"])
        assertEquals("587", Integrations.retyped(draft, "SMTP")["smtpPort"])
    }

    @Test
    fun `adding sends what is filled in, and saving only what changed`() {
        val fields = Integrations.connectionFields("SMTP", "NONE", true)
        val draft = Integrations.newDraft("SMTP") + mapOf("name" to " Mail ", "url" to "smtp.x", "smtpFrom" to "a@x")
        val input = Integrations.connectionInput("w1", draft, fields)
        assertEquals(listOf("grantNewAgents", "name", "smtpFrom", "smtpPort", "smtpSecurity", "type", "url", "workspaceId"), keys(input))
        assertEquals("Mail", input["name"]!!.jsonPrimitive.content)
        assertEquals("587", input["smtpPort"].toString())

        val saved = Connection(id = "3", name = "Mail", type = "SMTP", url = "smtp.x", smtpFrom = "a@x", smtpPort = 587, smtpSecurity = "STARTTLS", secretSet = true)
        val edit = Integrations.connectionFields("SMTP", "NONE", true, saved)
        assertEquals(emptyList<String>(), keys(Integrations.connectionChanges(saved, Integrations.draftOf(saved), edit)))
        val changed = Integrations.draftOf(saved) + mapOf("secret" to "pw", "smtpFrom" to "b@x", "grantNewAgents" to "true")
        assertEquals(listOf("grantNewAgents", "secret", "smtpFrom"), keys(Integrations.connectionChanges(saved, changed, edit)))
    }

    @Test
    fun `an MCP server's address gets its scheme, and a stored token is kept unless typed`() {
        assertEquals("http://mcp.x/mcp", Integrations.withScheme(" mcp.x/mcp "))
        assertEquals("https://mcp.x", Integrations.withScheme("https://mcp.x"))
        val input = Integrations.mcpInput("w", mapOf("name" to "docs", "address" to "mcp.x", "authType" to "NONE", "secret" to "ignored"))
        assertNull(input["secret"])
        val saved = McpServer(id = "1", name = "docs", address = "http://mcp.x", authType = "API_KEY", secretSet = true)
        val changes = Integrations.mcpChanges(saved, Integrations.mcpDraftOf(saved))
        assertEquals(listOf("address", "name"), keys(changes))
        assertEquals("Reachable · 1 tool", Integrations.mcpStatus(saved.copy(reachable = true, toolCount = 1)))
        assertEquals("Not checked", Integrations.mcpStatus(saved))
    }

    @Test
    fun `a box says how busy it is`() {
        assertEquals("2 working · 1 idle", Integrations.boxSessions(Box(capacity = BoxCapacity(busy = 2, idle = 1))))
        assertEquals("3 sessions", Integrations.boxSessions(Box(activeSessions = 3)))
        assertEquals("Down: refused", Integrations.boxHealth(Box(health = BoxHealth("DOWN", "refused"))))
        val form = BoxForm(name = "a", label = "", address = "")
        assertEquals("Label, Address", form.wanted)
    }

    @Test
    fun `an older server is not asked for a connection's newer fields`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body("""{"errors":[{"message":"Validation error (FieldUndefined@[chatFailure]) : Field 'chatFailure' in type 'Query' is undefined"}]}""").build())
            server.enqueue(MockResponse.Builder().body("""{"data":{"workspaceConnections":[{"id":"1","name":"Billing","type":"HTTP","status":"CONNECTED"}]}}""").build())
            server.start()
            val api = IntegrationApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))
            assertEquals("CONNECTED", api.connections("w").single().status)
            server.takeRequest()
            val asked = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["query"]!!.jsonPrimitive.content
            assertFalse(asked.contains("tenantId"))
            assertFalse(asked.contains("installationId"))
        }
    }
}
