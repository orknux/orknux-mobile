package io.mszymanski.orknux.mobile.chat

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.ServerFeatures
import io.mszymanski.orknux.mobile.design.ProviderMarks
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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

class ModelChatTest {
    @After
    fun forget() = ServerFeatures.forget()

    private fun reply(body: String) = MockResponse.Builder().body(body).build()
    private val undefined = """{"errors":[{"message":"Validation error (FieldUndefined@[chatFailure]) : Field 'chatFailure' in type 'Query' is undefined"}]}"""

    private fun sent(server: MockWebServer) = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject

    @Test
    fun `only a server that does not know the field is taken for an older one`() {
        assertTrue(ServerFeatures.unknownField("Validation error (FieldUndefined@[chatFailure]) : Field 'chatFailure' in type 'Query' is undefined", "chatFailure"))
        assertTrue(ServerFeatures.unknownField("Cannot query field \"chatFailure\" on type \"Query\".", "chatFailure"))
        assertFalse(ServerFeatures.unknownField("Chat not found", "chatFailure"))
        assertFalse(ServerFeatures.unknownField(null, "chatFailure"))
    }

    @Test
    fun `a 1_7_0 server is asked for the model and provider, and a new chat can be put on a model`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"data":{"chatFailure":null}}"""))
            server.enqueue(reply("""{"data":{"startChat":{"id":"9","workspaceId":"w","modelId":"2","modelName":"Quill","providerType":"ANTHROPIC"}}}"""))
            server.start()
            val api = ChatApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))

            val made = api.start("w", null, modelId = "2")

            assertTrue(made.onModel)
            assertEquals("Quill", made.answeredBy)
            assertEquals("ANTHROPIC", made.providerType)
            sent(server)
            val start = sent(server)
            assertTrue(start["query"]!!.jsonPrimitive.content.contains("modelId providerType"))
            assertEquals("2", start["variables"]!!.jsonObject["input"]!!.jsonObject["modelId"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun `an older server is asked nothing it would refuse, and says no failure`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply(undefined))
            server.enqueue(reply("""{"data":{"startChat":{"id":"9","workspaceId":"w","agentId":"1","agentName":"Payouts"}}}"""))
            server.start()
            val api = ChatApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))

            api.start("w", "1", modelId = "2")
            assertNull(api.failure("9"))
            assertFalse(api.modelsChattable())

            sent(server)
            val start = sent(server)
            assertFalse(start["query"]!!.jsonPrimitive.content.contains("providerType"))
            // Beside an agent the model is not sent, as the server would ignore it.
            assertNull(start["variables"]!!.jsonObject["input"]!!.jsonObject["modelId"])
            // Found out once: nothing more was asked.
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun `a failure is read with its reason`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(reply("""{"data":{"chatFailure":null}}"""))
            server.enqueue(reply("""{"data":{"chatFailure":{"reason":"Rate limit reached","at":"2026-10-26T18:13:00Z"}}}"""))
            server.start()
            val api = ChatApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))

            assertEquals("Rate limit reached", api.failure("3")?.reason)
        }
    }

    @Test
    fun `providers with a published mark are drawn with it, the rest by initials`() {
        assertTrue(ProviderMarks.tinted("ANTHROPIC") != null)
        assertTrue(ProviderMarks.tinted("OPENAI") != null)
        assertTrue(ProviderMarks.tinted("OLLAMA") != null)
        assertNull(ProviderMarks.tinted("GEMINI"))
        assertEquals("Az", ProviderMarks.initials("AZURE_OPENAI"))
        assertEquals("S1", ProviderMarks.initials("SYSTEM_ONE"))
        assertNull(ProviderMarks.initials(null))
        assertNull(ProviderMarks.initials("SOMETHING_NEW"))
    }
}
