package io.mszymanski.orknux.mobile.group

import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.ServerFeatures
import io.mszymanski.orknux.mobile.core.SseFrame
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

class GroupsTest {
    @After
    fun forget() = ServerFeatures.forget()

    private fun said(index: Int, who: String?, agent: String? = null, vararg reactions: GroupReaction) =
        GroupMessage(index, "line $index", username = who, agentId = agent, authorName = who ?: "Agent $agent", reactions = reactions.toList())

    private fun notice(id: String, index: Int, kind: String = "ADDED") = GroupNotice(id, index, kind, "maya", "Maya", listOf("Ben"), listOf("Helper"))

    @Test
    fun `notices are said as the web says them`() {
        assertEquals("Maya started the channel", Groups.sentence(notice("1", 0, "STARTED")))
        assertEquals("Maya added Ben and the agent Helper", Groups.sentence(notice("1", 0)))
        assertEquals("Maya renamed the channel to ops", Groups.sentence(notice("1", 0, "RENAMED").copy(detail = "ops")))
        assertEquals("Maya set the agent Helper to reply when it judges it should", Groups.sentence(notice("1", 0, "REPLIES").copy(detail = "JUDGES")))
        assertEquals("Maya set the agent Helper to reply only when named", Groups.sentence(notice("1", 0, "REPLIES").copy(detail = "MENTIONED")))
    }

    @Test
    fun `notices fall before the message of their index, notes after the one they followed`() {
        val messages = listOf(said(0, "ben"), said(1, "maya"))
        val lines = Groups.timeline(
            messages,
            listOf(notice("2", 1), notice("1", 0, "STARTED"), notice("3", 2)),
            listOf(GroupLine.Noted(1, 0, "Helper had nothing to add"), GroupLine.Noted(2, 5, "later")),
        )
        assertEquals(listOf("n1", "m0", "x1", "n2", "m1", "n3", "x2"), lines.map { it.key })
    }

    @Test
    fun `reactions gather by emoji and say which are the reader's, and a frame puts one on or takes it back`() {
        val ben = GroupReaction("👍", "PERSON", "ben", name = "Ben")
        val mine = GroupReaction("👍", "PERSON", "alice", name = "alice")
        val bot = GroupReaction("🎉", "AGENT", agentId = "2", name = "Helper")
        val chips = Groups.chips(listOf(ben, bot, mine), "alice")
        assertEquals(listOf("👍", "🎉"), chips.map { it.emoji })
        assertEquals(2, chips[0].count)
        assertTrue(chips[0].mine)
        assertFalse(chips[1].mine)

        val messages = listOf(said(0, "ben", null, ben))
        val on = Groups.reacted(messages, 0, mine, true)
        assertEquals(2, on[0].reactions.size)
        // Twice is still once: one per member per emoji.
        assertEquals(2, Groups.reacted(on, 0, mine, true)[0].reactions.size)
        assertEquals(listOf(ben), Groups.reacted(on, 0, mine, false)[0].reactions)
    }

    @Test
    fun `read receipts only move forward, and sit under the newest message by somebody else`() {
        val ben = GroupRead("2", "PERSON", "ben", name = "Ben", index = 3)
        val reads = Groups.withRead(listOf(ben), ben.copy(index = 1))
        assertEquals(3, reads.single().index)

        val messages = listOf(said(0, "alice"), said(1, "ben"), said(2, "alice"), said(3, "ben"))
        val me = GroupRead("3", "PERSON", "alice", name = "alice", index = 3)
        val bot = GroupRead("4", "AGENT", agentId = "9", name = "Helper", index = 2)
        val placed = Groups.seenAt(listOf(me, ben, bot), messages, "alice")
        // Ben's newest read is his own line: he is drawn under alice's before it, beside the agent that read to there.
        assertEquals(listOf("Ben", "Helper"), placed[2]?.map { it.name })
        // The reader is drawn under the newest line by somebody else.
        assertEquals(listOf("alice"), placed[3]?.map { it.name })
    }

    @Test
    fun `a mention is a whole name after @, case-blind`() {
        assertTrue(Groups.names("thanks @Alice!", "alice"))
        assertTrue(Groups.names("@Release notes writer draft it", "Release notes writer"))
        assertFalse(Groups.names("mail alice@example.com", "alice"))
        assertFalse(Groups.names("@alice-bot", "alice"))
    }

    @Test
    fun `the stream's frames are read, numeric ids and all`() {
        val message = GroupFrames.read(SseFrame("message", """{"index":4,"content":"hi","agentId":7,"authorName":"Helper"}"""))
        assertEquals("7", (message as GroupEvent.Message).message.agentId)
        val reaction = GroupFrames.read(SseFrame("reaction", """{"index":2,"on":false,"emoji":"👍","kind":"PERSON","username":"ben","name":"Ben","at":"x"}"""))
        assertEquals(GroupEvent.Reaction(2, GroupReaction("👍", "PERSON", "ben", null, "Ben", "x"), false), reaction)
        val state = GroupFrames.read(SseFrame("state", """{"working":[{"agentId":"3","name":"Helper","frames":[]}],"reading":[],"queued":[{"agentId":5,"name":"Other"}]}"""))
        assertEquals(GroupEvent.State(listOf(AgentRef("3", "Helper")), null, listOf(AgentRef("5", "Other"))), state)
        val notice = GroupFrames.read(SseFrame("notice", """{"id":12,"index":3,"kind":"LEFT","actorUsername":"ben","actorName":"Ben","at":"x","text":"Ben left"}"""))
        assertEquals("12", (notice as GroupEvent.Notice).notice.id)
        assertEquals(GroupEvent.Note("held", "3", "Helper", null, "Other", 4), GroupFrames.read(SseFrame("held", """{"agentId":"3","name":"Helper","by":"Other","allowance":4}""")))
        assertEquals(GroupEvent.Gone, GroupFrames.read(SseFrame("removed", "{}")))
        assertNull(GroupFrames.read(SseFrame("work", """{"agentId":"3","n":0}""")))
    }

    @Test
    fun `an older server is not asked for reactions, receipts or marks`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body("""{"errors":[{"message":"Validation error (FieldUndefined@[chatFailure]) : Field 'chatFailure' in type 'Query' is undefined"}]}""").build())
            server.enqueue(MockResponse.Builder().body("""{"data":{"groupChatMessages":[{"index":0,"content":"hi","username":"ben","authorName":"Ben"}]}}""").build())
            server.start()
            val api = GroupApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))

            assertEquals("hi", api.messages("1").single().content)
            assertEquals(emptyList<GroupRead>(), api.reads("1"))

            server.takeRequest()
            val asked = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["query"]!!.jsonPrimitive.content
            assertFalse(asked.contains("reactions"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun `a channel is made with its people and agents`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body("""{"data":{"chatFailure":null}}""").build())
            server.enqueue(MockResponse.Builder().body("""{"data":{"createGroupChat":{"id":"5","title":"ops","members":[{"id":"1","kind":"AGENT","agentId":"2","name":"Helper","replies":"JUDGES","mention":"Helper","providerType":"OPENAI"}]}}}""").build())
            server.start()
            val api = GroupApi(OrknuxClient(server.url("/").toString().trimEnd('/'), null, okhttp3.CookieJar.NO_COOKIES))

            val made = api.create("w", "ops", listOf("ben"), mapOf("2" to "JUDGES"))
            assertEquals("OPENAI", made.members.single().providerType)

            server.takeRequest()
            val sent = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject
            val input = sent["variables"]!!.jsonObject["i"]!!.jsonObject
            assertEquals("[\"ben\"]", input["people"].toString())
            assertEquals("""[{"agentId":"2","replies":"JUDGES"}]""", input["agents"].toString())
            assertTrue(sent["query"]!!.jsonPrimitive.content.contains("providerType"))
        }
    }
}
