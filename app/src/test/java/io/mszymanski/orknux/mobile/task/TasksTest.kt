package io.mszymanski.orknux.mobile.task

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.ServerFeatures
import org.junit.After
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TasksTest {
    @After
    fun forget() = ServerFeatures.forget()

    private val older170 = """{"errors":[{"message":"Validation error (FieldUndefined@[chatsAnswering]) : Field 'chatsAnswering' in type 'Query' is undefined"}]}"""

    @Test
    fun aTaskSaysHowFarItGot() {
        assertEquals("0s", Tasks.duration(0))
        assertEquals("12m", Tasks.duration(720))
        assertEquals("2h", Tasks.duration(7200))
        assertEquals("1h 30m", Tasks.duration(5400))
        val task = OrkTask(agentName = "Handover summariser", turnsSpent = 40, turnsAllowed = 40, workedSeconds = 0, secondsAllowed = 7200, startedAt = "2026-12-20T11:56:00Z")
        assertEquals("Handover summariser · 40/40 turns · 0s of 2h · started 4min ago", Tasks.summary(task, Instant.parse("2026-12-20T12:00:00Z")))
    }

    @Test
    fun onlyAWaitingTaskHasSomethingOpen() {
        val asked = TaskRequest(id = "r2", kind = "QUESTION", asks = "Weekly or daily?")
        val waiting = OrkTask(status = TaskStatus.WAITING, requests = listOf(TaskRequest(id = "r1", decision = "GRANTED"), asked))
        assertEquals("r2", waiting.open?.id)
        assertTrue(waiting.live)
        val done = waiting.copy(status = TaskStatus.DONE)
        assertNull(done.open)
        assertFalse(done.live)
    }

    @Test
    fun aRequestReadsAsSomebodyDecidingWouldReadIt() {
        assertEquals("a tool: send_mail", Tasks.capability(TaskRequest(capability = "TOOL", subject = "send_mail")))
        assertEquals("Orknux access", Tasks.capability(TaskRequest(capability = "ORKNUX")))
        assertEquals("Answered by alice: weekly", Tasks.decided(TaskRequest(decision = "ANSWERED", decidedBy = "alice", answer = "weekly")))
        assertEquals("Refused by bob", Tasks.decided(TaskRequest(decision = "REFUSED", decidedBy = "bob")))
    }

    @Test
    fun aStateFromANewerServerIsNotMistakenForOneItKnows() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body(older170).build())
            server.enqueue(
                MockResponse.Builder().body(
                    """{"data":{"workspaceTasks":{"totalElements":2,"content":[{"id":"1","workspaceId":"3","title":"A","status":"PAUSED"},{"id":"2","workspaceId":"3","title":"B","status":"WAITING"}]}}}""",
                ).build(),
            )
            val page = TaskApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES)).tasks("3", TaskStatus.WAITING, null, 0, 30)
            assertEquals(listOf(TaskStatus.OTHER, TaskStatus.WAITING), page.content.map { it.status })
            server.takeRequest()
            val asked = server.takeRequest().body!!.utf8()
            assertTrue(asked.contains("\"s\":\"WAITING\""))
            // A 1.7 server is not asked for what it does not know, nor narrowed by agent.
            assertFalse(asked.contains("paused"))
            assertFalse(asked.contains("agentId"))
        }
    }

    @Test
    fun aNewerServerIsAskedOneAgentsTasksAndSaysWhyOneIsHeld() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().body("""{"data":{"chatsAnswering":[]}}""").build())
            server.enqueue(
                MockResponse.Builder().body(
                    """{"data":{"workspaceTasks":{"totalElements":1,"content":[{"id":"1","title":"A","status":"RUNNING","progressPercent":40,""" +
                        """"paused":{"kind":"AGENT_OFF","reason":"Worker is switched off."}}]}}}""",
                ).build(),
            )
            val api = TaskApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))
            val task = api.tasks("3", null, null, 0, 30, agentId = "7").content.single()
            assertEquals("Worker is switched off.", task.paused?.reason)
            assertEquals(40, task.progressPercent)
            assertTrue(task.live)
            server.takeRequest()
            val asked = server.takeRequest().body!!.utf8()
            assertTrue(asked.contains("agentId: \$a"))
            assertTrue(asked.contains("\"a\":\"7\""))
        }
    }

    @Test
    fun aTaskSaysWhatItIsDoingWhereItStandsAndWhenItExpectsToFinish() {
        val now = Instant.parse("2026-12-20T12:00:00Z")
        val running = OrkTask(status = TaskStatus.RUNNING, progressPercent = 60)
        assertNull(Tasks.left(running, now))
        assertEquals("about 12 min left", Tasks.left(running.copy(expectedFinishAt = "2026-12-20T12:11:30Z"), now))
        assertEquals("about 2 hr left", Tasks.left(running.copy(expectedFinishAt = "2026-12-20T13:30:00Z"), now))
        assertEquals("overdue", Tasks.left(running.copy(expectedFinishAt = "2026-12-20T11:00:00Z"), now))
        assertNull(Tasks.left(running.copy(status = TaskStatus.DONE, expectedFinishAt = "2026-12-20T13:30:00Z"), now))

        val queued = OrkTask(status = TaskStatus.QUEUED, queuePosition = 2, queuedBecause = "Every agent turn is taken.")
        assertEquals("2nd in line - Every agent turn is taken.", Tasks.queued(queued))
        assertEquals("11th in line", Tasks.queued(queued.copy(queuePosition = 11, queuedBecause = null)))
        assertNull(Tasks.queued(running))

        assertEquals("Worker: Reading the logs\u2026", Tasks.doing(OrkTask(lastActivity = TaskActivity(kind = "AGENT", actor = "Worker", text = "\nReading the logs\u2026\nmore"))))
        assertEquals("Calling web_search: rust async", Tasks.doing(OrkTask(lastActivity = TaskActivity(kind = "TOOL", actor = "web_search", text = "rust async"))))
        assertNull(Tasks.doing(OrkTask()))
    }

    @Test
    fun `what a task spent reads as the web's line`() {
        assertEquals(null, Tasks.spent(TaskSpend()))
        assertEquals("1,200 tokens", Tasks.spent(TaskSpend(inputTokens = 1000.0, outputTokens = 200.0)))
        assertEquals(
            "19,383,678 tokens (16,299,530 cached) · $0.8300",
            Tasks.spent(TaskSpend(inputTokens = 19_000_000.0, outputTokens = 383_678.0, cachedInputTokens = 16_299_530.0, cost = "0.83")),
        )
        assertEquals("500 tokens · $1,234.50+", Tasks.spent(TaskSpend(inputTokens = 500.0, cost = "1234.5", partlyUnpriced = true)))
        // An unpriced run says its tokens and no $0.
        assertEquals("500 tokens", Tasks.spent(TaskSpend(inputTokens = 500.0, cost = "0")))
        assertEquals("$0.0021", Tasks.money(0.00214))
        assertEquals("under $0.0001", Tasks.money(0.00004))
    }
}
