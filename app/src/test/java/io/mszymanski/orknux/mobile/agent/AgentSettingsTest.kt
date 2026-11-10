package io.mszymanski.orknux.mobile.agent

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentSettingsTest {
    private val stored = AgentSettings(
        id = "4",
        workspaceId = "1",
        name = "Helper",
        description = "Answers",
        systemPrompt = "Be brief.",
        modelId = "7",
        icon = "robot",
        memoryShare = 20,
        tools = listOf("http_get"),
    )

    @Test
    fun anUntouchedAgentHasNothingToSave() {
        val state = AgentSettingsState(agent = stored, edit = AgentEdit.of(stored))
        assertFalse(state.changed)
        assertTrue(state.copy(edit = state.edit!!.copy(name = "Other")).changed)
    }

    /** The server clears a missing icon, description or prompt; every grant goes as the form holds it. */
    @Test
    fun aSaveSendsWhatTheServerWouldOtherwiseClearAndEveryGrant() {
        val input = AgentEdit.of(stored).copy(description = "  ", maxTools = null).input(stored.icon)
        assertEquals("robot", input["icon"]!!.jsonPrimitive.content)
        assertEquals("Be brief.", input["systemPrompt"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, input["description"])
        assertEquals(JsonNull, input["maxTools"])
        assertEquals("MEDIUM", input["chattiness"]!!.jsonPrimitive.content)
        listOf("tools", "requiredTools", "skillCatalogs", "hiddenSkills", "requiredSkills", "memoryCatalogs", "secretCatalogs",
            "variableCatalogs", "connectionIds", "agentIds", "mcpServers", "boxLabels")
            .forEach { assertTrue(it, it in input) }
        assertEquals("http_get", input["tools"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun noModelAsksForNoShare() {
        val input = AgentEdit.of(stored).copy(modelId = null).input(null)
        assertEquals(JsonNull, input["memoryShare"])
        assertEquals(JsonNull, input["modelId"])
    }

    @Test
    fun enablingGoesAfterTheSave() = runTest {
        MockWebServer().use { server ->
            server.start()
            val body = OrknuxJson.encodeToString(AgentSettings.serializer(), stored.copy(enabled = false))
            server.enqueue(MockResponse.Builder().body("""{"data":{"updateAgent":$body}}""").build())
            server.enqueue(MockResponse.Builder().body("""{"data":{"setAgentEnabled":${OrknuxJson.encodeToString(AgentSettings.serializer(), stored)}}}""").build())
            val api = AgentApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))

            val saved = api.save(stored.copy(enabled = false), AgentEdit.of(stored))
            assertTrue(saved.enabled)
            val update = OrknuxJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertTrue(update["query"]!!.jsonPrimitive.content.contains("updateAgent"))
            assertEquals("4", update["variables"]!!.jsonObject["id"]!!.jsonPrimitive.content)
            val enable = OrknuxJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertTrue(enable["query"]!!.jsonPrimitive.content.contains("setAgentEnabled"))
        }
    }
}
