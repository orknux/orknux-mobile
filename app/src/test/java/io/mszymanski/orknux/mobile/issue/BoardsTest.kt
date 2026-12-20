package io.mszymanski.orknux.mobile.issue

import io.mszymanski.orknux.mobile.core.OrknuxClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardsTest {
    private val open = BoardColumn("OPEN", "Open", null, false, 2, listOf(IssueCard("1", 1, "One", "OPEN"), IssueCard("2", 2, "Two", "OPEN")))
    private val doing = BoardColumn("IN_PROGRESS", "In progress", "#f59e0b", false, 1, listOf(IssueCard("3", 3, "Three", "IN_PROGRESS")))
    private val drawn = BoardDrawn(IssueBoard("b", "w", "Mine", ""), listOf(open, doing), total = 3)

    @Test
    fun `a moved card leaves its column and leads the other, counts with it`() {
        val moved = Boards.moved(drawn, open.issues[1], "IN_PROGRESS")
        assertEquals(listOf("1"), moved.columns[0].issues.map { it.id })
        assertEquals(1, moved.columns[0].total)
        assertEquals(listOf("2", "3"), moved.columns[1].issues.map { it.id })
        assertEquals("IN_PROGRESS", moved.columns[1].issues[0].status)
        assertEquals(2, moved.columns[1].total)
    }

    @Test
    fun `the check says what the server found, or where it stopped reading`() {
        assertEquals(null, Boards.said(null))
        assertEquals("Finds 1 issue.", Boards.said(QueryCheck(valid = true, count = 1)))
        assertEquals("Finds 12 issues.", Boards.said(QueryCheck(valid = true, count = 12)))
        assertEquals("At character 8: Expected a value", Boards.said(QueryCheck(valid = false, message = "Expected a value", position = 8)))
    }

    @Test
    fun `the total says when the board is cut short`() {
        assertEquals("3 issues", Boards.total(drawn))
        assertEquals("1 issue", Boards.total(drawn.copy(total = 1)))
        assertEquals("Showing the first 3 of 900 - narrow the query.", Boards.total(drawn.copy(total = 900, cut = true)))
    }

    @Test
    fun `the web address chooses the board`() {
        assertEquals("https://ork.example/workspace/w/issues/boards?board=b", Boards.webAddress("https://ork.example/", drawn.board))
    }

    @Test
    fun `a board is drawn from the server's columns, and a new issue can go straight into one`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse.Builder().body(
                    """{"data":{"issueBoard":{"board":{"id":"b","workspaceId":"w","name":"Mine","query":"assignee = currentUser()","createdBy":"alice"},
                    "total":1,"cut":false,"columns":[{"status":"OPEN","label":"Open","color":null,"closed":false,"total":1,
                    "issues":[{"id":"9","number":4,"title":"Four","status":"OPEN","type":"Bug","labels":["p1"],"assignee":"alice","assigneeKind":"USER","updatedAt":"2026-12-20T10:00:00Z"}]}]}}}""",
                ).build(),
            )
            server.enqueue(MockResponse.Builder().body("""{"data":{"createIssue":{"id":"10","number":5,"title":"Five","status":"REVIEW"}}}""").build())
            server.start()
            val client = OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES)
            val board = BoardApi(client).board("b")
            assertEquals("Mine", board.board.name)
            assertEquals(listOf("p1"), board.columns.single().issues.single().labels)
            server.takeRequest()

            IssueApi(client).create("w", "Five", null, "REVIEW")
            val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            val input = (sent["variables"] as JsonObject)["i"]!!.jsonObject
            assertEquals("REVIEW", input["status"]!!.jsonPrimitive.content)
            assertTrue(input["workspaceId"]!!.jsonPrimitive.content == "w")
        }
    }
}
