package io.mszymanski.orknux.mobile.docs

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DocumentViewModelTest {
    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun done() = Dispatchers.resetMain()

    /** The client's calls run on real threads: this waits for them in real time. */
    private suspend fun waitFor(check: () -> Boolean) = withContext(Dispatchers.Default) { withTimeout(5_000) { while (!check()) delay(10) } }

    private fun document(revision: Int, content: String) = buildJsonObject {
        put("id", "5"); put("workspaceId", "1"); put("name", "Rota"); put("revision", revision); put("content", content)
    }

    private fun answer(field: String, value: kotlinx.serialization.json.JsonElement) =
        MockResponse.Builder().body(buildJsonObject { put("data", buildJsonObject { put(field, value) }) }.toString()).build()

    @Test
    fun aSaveThatCrossesSomebodyElsesIsMergedAndSavedOverTheirs() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(answer("document", document(3, "base")))
            server.enqueue(
                MockResponse.Builder()
                    .body("""{"errors":[{"message":"Rota has been saved since you opened it.","extensions":{"code":"DocumentChanged"}}]}""")
                    .build(),
            )
            server.enqueue(answer("document", document(4, "theirs")))
            server.enqueue(answer("saveDocument", document(5, "merged")))
            val model = DocumentViewModel(DocumentApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES)), "5")
            val merges = mutableListOf<Pair<String, String>>()
            model.page = object : DocumentPage {
                override suspend fun show(content: String) = content
                override suspend fun merge(base: String, theirs: String): String {
                    merges += base to theirs
                    return "merged"
                }
            }
            model.load()
            waitFor { model.state.value.document != null }
            server.takeRequest()
            model.ready("base")
            model.changed("mine")
            var done: Boolean? = null
            model.saveNow { done = it }
            waitFor { done != null }

            fun sent(): Map<String, JsonPrimitive> =
                OrknuxJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["variables"]!!.jsonObject.mapValues { it.value.jsonPrimitive }
            assertEquals("mine", sent().getValue("b").content)
            server.takeRequest()
            // What was written here, over what it was written from, merged into theirs; and that saved over their revision.
            assertEquals(listOf("base" to "theirs"), merges)
            val second = sent()
            assertEquals("merged", second.getValue("b").content)
            assertEquals(4, second.getValue("r").int)
            assertEquals(true, done)
            assertEquals(SaveState.SAVED, model.state.value.save)
            assertEquals(5, model.state.value.document?.revision)
        }
    }

    @Test
    fun aFailedSaveSaysSoAndKeepsTheWriting() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(answer("document", document(3, "base")))
            server.enqueue(MockResponse.Builder().code(500).build())
            val model = DocumentViewModel(DocumentApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES)), "5")
            model.load()
            waitFor { model.state.value.document != null }
            model.ready("base")
            model.changed("mine")
            var done: Boolean? = null
            model.saveNow { done = it }
            waitFor { done != null }
            assertEquals(false, done)
            assertEquals(SaveState.FAILED, model.state.value.save)
            assertEquals(true, model.unsaved)
        }
    }

    @Test
    fun aDocumentThePageCannotHoldIsNeverSaved() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(answer("document", document(3, "with a newer web's list")))
            val model = DocumentViewModel(DocumentApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES)), "5")
            model.load()
            waitFor { model.state.value.document != null }
            model.unreadable()
            model.changed("an empty page")
            var done: Boolean? = null
            model.saveNow { done = it }
            waitFor { done != null }
            assertEquals(true, model.state.value.unreadable)
            assertEquals(false, model.unsaved)
            assertEquals(SaveState.SAVED, model.state.value.save)
            // Only the read: nothing was sent to be saved.
            assertEquals(1, server.requestCount)
        }
    }
}
