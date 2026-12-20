package io.mszymanski.orknux.mobile.task

import io.mszymanski.orknux.mobile.core.OrknuxClient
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
            server.enqueue(
                MockResponse.Builder().body(
                    """{"data":{"workspaceTasks":{"totalElements":2,"content":[{"id":"1","workspaceId":"3","title":"A","status":"PAUSED"},{"id":"2","workspaceId":"3","title":"B","status":"WAITING"}]}}}""",
                ).build(),
            )
            val page = TaskApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES)).tasks("3", TaskStatus.WAITING, null, 0, 30)
            assertEquals(listOf(TaskStatus.OTHER, TaskStatus.WAITING), page.content.map { it.status })
            assertTrue(server.takeRequest().body!!.utf8().contains("\"s\":\"WAITING\""))
        }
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
