package io.mszymanski.orknux.mobile.issue

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.mszymanski.orknux.mobile.chat.MarkdownPrep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MentionsTest {
    private fun at(text: String, caret: Int = text.length) = TextFieldValue(text, TextRange(caret))

    @Test
    fun `an at sign starting a word opens the list, with what follows it`() {
        assertEquals(Mentions.Typing(0, ""), Mentions.typing(at("@")))
        assertEquals(Mentions.Typing(7, "sup"), Mentions.typing(at("thanks @sup")))
        assertEquals(Mentions.Typing(3, "al"), Mentions.typing(at("hi\n@al")))
    }

    @Test
    fun `an email address, a finished word or a selection opens nothing`() {
        assertNull(Mentions.typing(at("ben@example")))
        assertNull(Mentions.typing(at("@alice done")))
        assertNull(Mentions.typing(TextFieldValue("@al", TextRange(1, 3))))
        assertNull(Mentions.typing(at("plain")))
    }

    @Test
    fun `the caret's word is what counts, not the end of the text`() {
        assertEquals(Mentions.Typing(3, "su"), Mentions.typing(at("as @su later", caret = 6)))
    }

    @Test
    fun `picking writes the whole name and a space, and puts the caret after it`() {
        val field = at("thanks @sup and more", caret = 11)
        val typing = Mentions.typing(field)!!
        val done = Mentions.insert(field, typing, "Support responder")
        assertEquals("thanks @Support responder  and more", done.text)
        assertEquals(TextRange(26), done.selection)
    }

    @Test
    fun `#12 links to the workspace's issue, outside code and existing links`() {
        val base = "https://ork.example"
        val issue = "[#12](https://ork.example/workspace/w1/issues/12)"
        assertEquals("see $issue.", MarkdownPrep.prepare("see #12.", base, "w1"))
        assertEquals("($issue)", MarkdownPrep.prepare("(#12)", base, "w1"))
        assertEquals("`#12` and $issue", MarkdownPrep.prepare("`#12` and #12", base, "w1"))
        assertEquals("```\n#12\n```", MarkdownPrep.prepare("```\n#12\n```", base, "w1"))
        assertEquals("a#12 #12a ##12", MarkdownPrep.prepare("a#12 #12a ##12", base, "w1"))
        assertEquals("[x](https://y.example/#12)", MarkdownPrep.prepare("[x](https://y.example/#12)", base, "w1"))
    }

    @Test
    fun `without a workspace #12 stays as written`() {
        assertEquals("HTTP #1 again", MarkdownPrep.prepare("HTTP #1 again", "https://ork.example"))
    }

    @Test
    fun `a name the workspace knows is marked after @, whole, longest first, never in code`() {
        val base = "https://ork.example"
        val names = listOf("Code", "Code Review", "Ben Okafor")
        assertEquals("Thanks [@Ben Okafor](mention:Ben%20Okafor).", MarkdownPrep.prepare("Thanks @Ben Okafor.", base, mentions = names))
        assertEquals("[@code review](mention:code%20review) please", MarkdownPrep.prepare("@code review please", base, mentions = names))
        assertEquals("@Codex and ben@Code and `@Code`", MarkdownPrep.prepare("@Codex and ben@Code and `@Code`", base, mentions = names))
        // The reader's own name, more strongly.
        assertEquals("Thanks **[@Ben Okafor](mention:Ben%20Okafor)**.", MarkdownPrep.prepare("Thanks @Ben Okafor.", base, mentions = names, mine = "ben okafor"))
        // Both on one line: the mention, then the issue.
        assertEquals(
            "[@Code](mention:Code) see [#4](https://ork.example/workspace/w/issues/4)",
            MarkdownPrep.prepare("@Code see #4", base, "w", names),
        )
    }

    @Test
    fun `a person is named by name or username, an agent by its name`() {
        val everyone = listOf(Assignee("USER", "2", "Ben Okafor", "ben"), Assignee("AGENT", "1", "Support responder", "Flash"))
        assertEquals(listOf("Ben Okafor", "ben", "Support responder"), Mentions.names(everyone))
    }
}
