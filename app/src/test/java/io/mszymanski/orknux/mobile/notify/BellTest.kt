package io.mszymanski.orknux.mobile.notify

import io.mszymanski.orknux.mobile.core.OrknuxClient
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BellTest {
    private fun item(id: Int, unread: Boolean = true, kind: String = "COMMENT", says: String? = null, task: Boolean = false) = BellItem(
        id = id.toString(),
        workspaceId = "3",
        issueNumber = if (task) null else 12,
        issueTitle = if (task) null else "Login fails",
        taskId = if (task) "77" else null,
        taskTitle = if (task) "Nightly import" else null,
        kind = kind,
        actor = "Bob",
        says = says,
        unread = unread,
    )

    @Test
    fun aFirstAskShowsNothingAndRemembersWhereItGot() {
        val items = listOf(item(9), item(7), item(4, unread = false))
        assertTrue(Bell.fresh(items, null).isEmpty())
        assertEquals(9L, Bell.shownTo(items, null))
    }

    @Test
    fun onlyUnreadNewsIsShownOldestFirst() {
        val items = listOf(item(12), item(11, unread = false), item(10), item(8))
        assertEquals(listOf(10L, 12L), Bell.fresh(items, 9).map { it.number })
        assertEquals(12L, Bell.shownTo(items, 9))
        // Nothing newer: where it got stays put, even if the list came back shorter.
        assertEquals(15L, Bell.shownTo(emptyList(), 15))
    }

    @Test
    fun itSaysWhatTheBellSays() {
        assertEquals("New comment · #12 Login fails", Bell.title(item(1, says = "Can't reproduce")))
        assertEquals("Bob: Can't reproduce", Bell.text(item(1, says = "Can't reproduce")))
        assertEquals("Bob moved it to in progress", Bell.text(item(1, kind = "STATUS", says = "IN_PROGRESS")))
        assertEquals("Bob: this blocks #4", Bell.text(item(1, kind = "LINKED", says = "BLOCKS #4")))
        assertEquals("Bob: this was linked", Bell.text(item(1, kind = "LINKED", says = "SOMETHING")))
        assertEquals("Assigned to you · #12 Login fails", Bell.title(item(1, kind = "ASSIGNED")))
        assertEquals("Bob", Bell.text(item(1, kind = "ASSIGNED")))
        assertEquals("A task needs you · Nightly import", Bell.title(item(1, kind = "TASK_WAITING", task = true)))
        assertEquals("Bob: " + "x".repeat(90), Bell.text(item(1, kind = "TASK_WAITING", says = "x".repeat(200), task = true)))
    }

    @Test
    fun itOpensTheWebsPage() {
        assertEquals("https://o.example/workspace/3/issues/12", Bell.address("https://o.example/", item(1)))
        assertEquals("https://o.example/workspace/3/tasks/77", Bell.address("https://o.example", item(1, task = true)))
    }

    @Test
    fun theBellIsRead() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder().body(
                    """{"data":{"myNotifications":[{"id":"5","workspaceId":"3","issueNumber":12,"issueTitle":"Login fails","taskId":null,"taskTitle":null,"kind":"MENTIONED","actor":"Bob","says":"@alice look","at":"2026-12-12T10:00:00Z","unread":true}]}}""",
                ).build(),
            )
            val found = BellApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES)).recent(50)
            assertEquals(5L, found.single().number)
            assertEquals("Mentioned you · #12 Login fails", Bell.title(found.single()))
            assertTrue(server.takeRequest().body!!.utf8().contains("myNotifications(limit: \$n)"))
        }
    }
}
