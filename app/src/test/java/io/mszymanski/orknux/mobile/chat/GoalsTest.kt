package io.mszymanski.orknux.mobile.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalsTest {
    @Test
    fun aGoalIsWhatThenUntilThenMaxAndReviewerInEitherOrder() {
        assertEquals(GoalRequest("tests pass", "ci is green", null, null), Goals.parse("tests pass until ci is green"))
        assertEquals(GoalRequest("fix it", "it works", 5, "Gemma 31B"), Goals.parse("fix it until it works reviewer Gemma 31B max 5"))
        assertEquals(GoalRequest("fix it", "it works", 5, "Gemma 31B"), Goals.parse("fix it UNTIL it works max 5 reviewer Gemma 31B"))
        assertTrue((Goals.parse("fix it") as String).startsWith("Say when"))
        assertTrue((Goals.parse("until done") as String).startsWith("Say when") || (Goals.parse(" until done") as String).startsWith("Say what"))
    }

    @Test
    fun theKeywordsAreCompletedInOrderAndAReviewerByModel() {
        assertEquals(listOf("/goal fix it until "), Goals.completions("/goal fix it un", emptyList()))
        assertTrue(Goals.completions("/goal fix it ma", emptyList()).isEmpty())
        assertEquals(listOf("/goal a until b max ", "/goal a until b reviewer "), Goals.completions("/goal a until b ", emptyList()).let { Goals.completions("/goal a until b m", emptyList()) + Goals.completions("/goal a until b r", emptyList()) })
        assertEquals(listOf("/goal a until b reviewer Gemma 31B"), Goals.completions("/goal a until b reviewer ge", listOf("Gemma 31B", "Qwen")))
        assertTrue(Goals.completions("/goal un", emptyList()).isEmpty())
    }

    @Test
    fun aSlashNamingNoCommandIsCaughtButAPathIsNot() {
        val commands = listOf(ChatCommand("runs"), GoalCommand)
        assertEquals("gaol", Goals.unknownSlash("/gaol fix it", commands, "!", emptyList()))
        assertNull(Goals.unknownSlash("/goal fix it", commands, "!", emptyList()))
        assertNull(Goals.unknownSlash("/etc/hosts is broken", commands, "!", emptyList()))
        assertNull(Goals.unknownSlash("/angryman", commands, "/", listOf(SkillOffer("angryman", "Angryman", "orknux_skills", "Orknux", null))))
    }

    @Test
    fun theLineSaysWhereTheGoalStands() {
        assertEquals("Goal · iteration 2 of 10 · working: ship", Goals.line(ChatGoal("1", "ship", "done", 2, 10, "RUNNING")))
        assertEquals("Goal met after 3 of 10 turns: all green", Goals.line(ChatGoal("1", "ship", "done", 3, 10, "MET", "all green")))
    }
}
