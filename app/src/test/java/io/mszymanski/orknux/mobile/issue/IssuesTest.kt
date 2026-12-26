package io.mszymanski.orknux.mobile.issue

import androidx.compose.ui.graphics.Color
import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.notify.Bell
import io.mszymanski.orknux.mobile.notify.BellItem
import io.mszymanski.orknux.mobile.shell.Opening
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import java.time.Instant

class IssuesTest {
    @After
    fun forget() = io.mszymanski.orknux.mobile.core.ServerFeatures.forget()

    @Test
    fun changesSitAmongTheCommentsInTheWebsWords() {
        val statuses = listOf(IssueStatus(key = "IN_PROGRESS", label = "Doing"))
        val comments = listOf(IssueComment(id = "1", author = "dana", createdAt = "2026-12-20T09:00:00Z"), IssueComment(id = "2", author = "ben", createdAt = "2026-12-20T11:00:00Z"))
        val history = IssueHistory(
            listOf(
                IssueEvent(id = "e1", kind = "OPENED", actor = "alice", at = "2026-12-20T08:00:00Z"),
                IssueEvent(id = "e2", kind = "STATUS", actor = "dana", at = "2026-12-20T09:00:00Z", was = "OPEN", became = "IN_PROGRESS"),
                IssueEvent(id = "e3", kind = "COMMENT", actor = "ben", at = "2026-12-20T11:00:00Z", said = "hi"),
                IssueEvent(id = "e4", kind = "PROJECT", actor = "ben", at = "2026-12-20T09:30:00+01:00", was = "OPS", became = "ORK"),
            ),
        )
        val line = Issues.timeline(comments, history).map { it.comment?.id ?: it.event!!.id }
        // Opening and comments are not drawn twice; a change at a comment's moment comes after what was said.
        assertEquals(listOf("e4", "1", "e2", "2"), line)
        assertEquals("dana changed the status from Open to Doing", Issues.said(history.entries[1], statuses))
        assertEquals("ben moved this from project OPS to ORK", Issues.said(history.entries[3], statuses))
        assertEquals("ann recorded that this is blocked by #4", Issues.said(IssueEvent(kind = "LINK", actor = "ann", became = "BLOCKED_BY #4"), statuses))
        assertEquals("ann removed a comment by bo", Issues.said(IssueEvent(kind = "COMMENT_REMOVED", actor = "ann", was = "bo"), statuses))
        assertEquals("ORK #3", Issue(number = 3, project = IssueProjectRef(key = "ORK")).reference)
    }

    @Test
    fun aStatusIsDrawnInTheColourItsWorkspaceGaveIt() {
        assertEquals(Color(0xFF22C55E), Issues.colour(IssueStatus(key = "FIXED", color = "#22c55e")))
        assertEquals(Color(0xFFFF0000), Issues.colour(IssueStatus(key = "FIXED", color = "#f00")))
        // Without one, the four every workspace starts with keep the web's; any other is open or closed.
        assertEquals(Color(0xFFF59E0B), Issues.colour(IssueStatus(key = "IN_PROGRESS")))
        assertEquals(Color(0xFFF59E0B), Issues.colour(null, "IN_PROGRESS"))
        assertNull(Issues.css("var(--accent)"))
        assertNull(Issues.css("#12345"))
    }

    @Test
    fun anIssueReadsAsTheWebSaysIt() {
        assertEquals("In progress", Issues.spoken("IN_PROGRESS"))
        assertEquals("is blocked by", Issues.relation("BLOCKED_BY"))
        assertEquals("408 B", Issues.size(408.0))
        assertEquals("3.1 MB", Issues.size(3.1 * 1024 * 1024))
        val now = Instant.parse("2026-12-20T12:00:00Z")
        assertEquals("opened by alice 3h ago", Issues.opened(Issue(reporter = "alice", createdAt = "2026-12-20T09:00:00Z"), now))
        assertEquals("Agent · gpt-5", Issues.assigneeHint(Assignee(kind = "AGENT", name = "Triage", hint = "gpt-5")))
        assertEquals("https://o.example/workspace/3/issues/12", Issues.webAddress("https://o.example/", Issue(workspaceId = "3", number = 12)))
    }

    @Test
    fun aChangeSendsOnlyWhatChanged() {
        assertEquals(JsonObject(mapOf("status" to kotlinx.serialization.json.JsonPrimitive("CLOSED"))), IssueChange(status = "CLOSED").input())
        val labels = IssueChange(labels = listOf("p1", "billing")).input()
        assertEquals(listOf("p1", "billing"), labels["labels"]!!.jsonArray.map { it.jsonPrimitive.content })
        // Nobody: an empty id, which the server reads as putting it down.
        val nobody = IssueChange(assignee = Assignee(kind = "USER", id = "")).input()
        assertEquals("", nobody["assigneeId"]!!.jsonPrimitive.content)
        assertEquals("", IssueChange(typeId = "").input()["typeId"]!!.jsonPrimitive.content)
    }

    @Test
    fun aNotificationOpensItsIssueOrTaskInTheApp() {
        assertEquals("issues/read/3/12", Bell.route(BellItem(id = "1", workspaceId = "3", issueNumber = 12)))
        assertEquals("tasks/read/77", Bell.route(BellItem(id = "1", workspaceId = "3", taskId = "77")))
        assertNull(Bell.route(BellItem(id = "1", workspaceId = "3", kind = "NOTE")))
        assertTrue(Opening.allowed("issues/read/3/12"))
        assertTrue(Opening.allowed("tasks/read/0b6f-77"))
        // The activity is exported: nothing else may be opened through it.
        assertFalse(Opening.allowed("options"))
        assertFalse(Opening.allowed("tasks/read/77/../../options"))
    }

    @Test
    fun aLinkToThisServersIssueTaskOrChannelOpensInTheApp() {
        val base = "https://ork.example"
        assertEquals("issues/read/3/12", Opening.routeOf(base, "https://ork.example/workspace/3/issues/12"))
        assertEquals("issues/read/3/12", Opening.routeOf(base, "https://ork.example/workspace/3/issues/12?tab=comments#c4"))
        assertEquals("tasks/read/0b6f-77", Opening.routeOf(base, "https://ork.example/workspace/3/tasks/0b6f-77"))
        assertEquals("group/9", Opening.routeOf(base, "https://ork.example/chat/group/9"))
        // Under a path, as a server behind a proxy is.
        assertEquals("issues/read/3/12", Opening.routeOf("https://ork.example/orknux/", "https://ork.example/orknux/workspace/3/issues/12"))
        // Pages the app has no screen for, and other servers, go to the browser.
        assertNull(Opening.routeOf(base, "https://ork.example/workspace/3/issues/boards"))
        assertNull(Opening.routeOf(base, "https://ork.example/workspace/3/tasks/new"))
        assertNull(Opening.routeOf(base, "https://ork.example/workspace/3/issues/12/../../options"))
        assertNull(Opening.routeOf(base, "https://elsewhere.example/workspace/3/issues/12"))
        assertNull(Opening.routeOf(base, "http://ork.example:8080/workspace/3/issues/12"))
        assertNull(Opening.routeOf(base, "mailto:someone@ork.example"))
    }

    @Test
    fun anIssueIsAskedForByItsNumberAndReadInFull() = runTest {
        MockWebServer().use { server ->
            server.start()
            // A 1.7 server: no projects, so none is asked for.
            server.enqueue(MockResponse.Builder().body("""{"data":{"chatFailure":null}}""").build())
            server.enqueue(MockResponse.Builder().body("""{"errors":[{"message":"Validation error (FieldUndefined@[chatsAnswering]) : Field 'chatsAnswering' in type 'Query' is undefined"}]}""").build())
            server.enqueue(
                MockResponse.Builder().body(
                    """{"data":{"workspaceIssue":{"id":"40","workspaceId":"3","number":12,"title":"Export fails","status":"OPEN","type":null,"reporter":"alice",
                    |"assignee":{"kind":"AGENT","id":"9","name":"Triage","hint":"gpt-5"},"labels":["p1"],"attachments":[],"links":[],
                    |"related":[{"id":"1","kind":"BLOCKS","issueId":"41","number":4,"title":"Ledger","status":"CLOSED"}],
                    |"observers":[{"kind":"USER","id":"2","name":"alice","mine":true}],
                    |"comments":[{"id":"7","author":"dana","content":"Nine bytes","createdAt":"2026-12-20T09:00:00Z","editedAt":null,"attachments":[],"mine":false,"mayRemove":true}],
                    |"createdAt":"2026-12-20T08:00:00Z","lastModifiedAt":"2026-12-20T09:00:00Z","lastModifiedBy":"dana"}}}""".trimMargin(),
                ).build(),
            )
            server.enqueue(MockResponse.Builder().body("""{"data":{"workspaceIssue":null}}""").build())
            val api = IssueApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))
            val issue = api.issue("3", 12)!!
            assertEquals("AGENT", issue.assignee?.kind)
            assertEquals("BLOCKS", issue.related.single().kind)
            assertTrue(issue.observers.single().mine)
            assertTrue(issue.comments.single().mayRemove)
            assertEquals("#12", issue.reference)
            server.takeRequest(); server.takeRequest()
            val body = kotlinx.serialization.json.Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            assertEquals("12", body["variables"]!!.jsonObject["n"]!!.jsonPrimitive.content)
            assertFalse(body["query"]!!.jsonPrimitive.content.contains("project"))
            assertNull(api.issue("3", 99))
        }
    }
}
