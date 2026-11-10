package io.mszymanski.orknux.mobile.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandsTest {
    private val commands = listOf(
        ChatCommand("workflow", "Start a workflow", "the workflow's name", "This really runs it."),
        ChatCommand("runs", "The most recent runs"),
    )

    @Test
    fun aSlashOffersOnlyAtTheStartAndBeforeASpace() {
        assertEquals(listOf("workflow"), Commands.offered("/WO", commands).map { it.name })
        assertEquals(2, Commands.offered("/", commands).size)
        assertTrue(Commands.offered("and/or", commands).isEmpty())
        assertTrue(Commands.offered("/workflow deploy", commands).isEmpty())
        assertTrue(Commands.offered("/runs", commands).isEmpty())
        assertEquals(1, Commands.offered("/workflow", commands).size)
    }

    @Test
    fun choosingWritesTheCommandAndASpaceOnlyWhereItTakesSomething() {
        assertEquals("/workflow ", Commands.completed(commands[0]))
        assertEquals("/runs", Commands.completed(commands[1]))
    }

    @Test
    fun onlyAKnownCommandIsRunAndTheRestIsItsArgument() {
        assertEquals(TypedCommand("workflow", "nightly deploy"), Commands.parse(" /Workflow  nightly deploy ", commands))
        assertEquals(TypedCommand("runs", null), Commands.parse("/runs", commands))
        assertNull(Commands.parse("/etc/hosts is broken", commands))
        assertNull(Commands.parse("see /runs", commands))
    }

    @Test
    fun aSkillWordIsAnyWordStartingWithTheMarker() {
        val draft = "please !ang now"
        val word = Commands.skillWord(draft, 11, "!")!!
        assertEquals(SkillWord(7, 11, "ang"), word)
        assertEquals("please !angryman now" to 17, Commands.completeSkill(draft, word, "!", "angryman"))
        assertNull(Commands.skillWord("a!b", 3, "!"))
        assertNull(Commands.skillWord("wow!", 4, "!"))
        assertNull(Commands.skillWord("!ang", 4, null))
    }

    @Test
    fun anAgentReachesItsCatalogsAndTheServersLessWhatItHides() {
        val offers = listOf(
            SkillOffer("angryman", "Angryman", BUILT_IN_SKILLS, "Orknux", null),
            SkillOffer("pr", "PRs", "github_plugin", "GitHub", null),
            SkillOffer("notes", "Notes", "mine", null, null),
            SkillOffer("Notes", "Notes again", "mine", null, null),
        )
        assertEquals(listOf("angryman", "notes"), Commands.reachable(offers, null).map { it.key })
        val agent = Agent("1", skillCatalogs = listOf("github_plugin"), hiddenSkills = listOf("angryman"))
        assertEquals(listOf("pr"), Commands.reachable(offers, agent).map { it.key })
    }

    @Test
    fun commandLinesGoBackWhereTheyWereSaid() {
        val server = listOf(
            ChatMessage("user", "a", at = "2026-11-10T00:24:01+01:00"),
            ChatMessage("assistant", "b", at = "2026-11-09T23:30:00Z"),
        )
        val mine = listOf(ChatMessage("user", "/runs", at = "2026-11-09T23:25:00Z"))
        assertEquals(listOf("a", "/runs", "b"), Commands.merged(server, mine).map { it.content })
    }

    @Test
    fun aJsonAnswerIsFenced() {
        assertTrue(Commands.answerText("""{"ok":true}""").startsWith("```json"))
        assertEquals("Not found", Commands.answerText("Not found"))
    }
}
