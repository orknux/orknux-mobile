package io.mszymanski.orknux.mobile.chat

import io.mszymanski.orknux.mobile.core.OrknuxJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The skill catalog the server brings itself, which every agent holds. */
const val BUILT_IN_SKILLS = "orknux_skills"

/**
 * One thing that can be typed instead of said, after a slash at the start of the box.
 *
 * The catalogue is the server's, as in the web client: `/workflow` really runs the workflow.
 */
@Serializable
data class ChatCommand(
    val name: String,
    val summary: String = "",
    /** What to type after it, in words; null where it takes nothing. */
    val argument: String? = null,
    /** What is worth knowing before pressing it. */
    val warning: String? = null,
)

/** One skill a word starting with the workspace's marker can name. */
data class SkillOffer(
    val key: String,
    val name: String,
    val catalog: String,
    /** Null for the workspace's own. */
    val plugin: String?,
    val description: String?,
)

/** A word that sets how much the agent says while it works, for the turn its message starts. */
@Serializable
data class ProgressCommand(val key: String, val level: String)

/** A command typed in full, ready to run. */
data class TypedCommand(val name: String, val argument: String?)

/** The skill command under the caret: where its word is, and what follows the marker so far. */
data class SkillWord(val start: Int, val end: Int, val prefix: String)

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
private val PRETTY = kotlinx.serialization.json.Json { prettyPrint = true; prettyPrintIndent = "  " }

object Commands {
    /** The commands the draft is asking for: only at the very start, before any space. Mid-sentence a slash is a slash. */
    fun offered(draft: String, commands: List<ChatCommand>): List<ChatCommand> {
        if (!draft.startsWith("/") || ' ' in draft) return emptyList()
        val typed = draft.substring(1).lowercase()
        val matches = commands.filter { it.name.lowercase().startsWith(typed) }
        // Written out in full and taking nothing more: there is nothing left to choose, only Send.
        return if (matches.singleOrNull()?.let { it.name.lowercase() == typed && it.argument == null } == true) emptyList() else matches
    }

    /** What choosing one writes: the command, and a space where it takes an argument. Run by the next Send, never by the choice. */
    fun completed(command: ChatCommand): String = "/${command.name}" + if (command.argument == null) "" else " "

    /** The line as a command, if it names one the server offers; anything else is a message. */
    fun parse(line: String, commands: List<ChatCommand>): TypedCommand? {
        val said = line.trim()
        if (!said.startsWith("/")) return null
        val head = said.substring(1).substringBefore(' ')
        val command = commands.firstOrNull { it.name.equals(head, ignoreCase = true) } ?: return null
        val argument = said.substring(1).substringAfter(' ', "").trim().ifEmpty { null }
        return TypedCommand(command.name, argument)
    }

    /**
     * The skill command being typed at [caret], or null.
     *
     * Any word of the message may be one, since the server reads every word that starts with the marker, but the
     * marker must start the word: `a!b` is not a command.
     */
    fun skillWord(draft: String, caret: Int, marker: String?): SkillWord? {
        if (marker.isNullOrEmpty()) return null
        val at = caret.coerceIn(0, draft.length)
        var start = at
        while (start > 0 && !draft[start - 1].isWhitespace()) start--
        var end = at
        while (end < draft.length && !draft[end].isWhitespace()) end++
        val typed = draft.substring(start, at)
        if (!typed.startsWith(marker)) return null
        val prefix = typed.substring(marker.length)
        if (!prefix.all { it.isLetter() || it == '_' || it == '-' }) return null
        return SkillWord(start, end, prefix.lowercase())
    }

    /** The draft with [word] replaced by the skill's command and a space; and where the caret goes, after it. */
    fun completeSkill(draft: String, word: SkillWord, marker: String, key: String): Pair<String, Int> {
        val written = "$marker$key "
        val after = draft.substring(word.end).removePrefix(" ").removePrefix("\t")
        return draft.substring(0, word.start) + written + after to word.start + written.length
    }

    /**
     * The skills a chat can name, once each by key: with an agent, what its catalogs hold less what it hides;
     * without one, the workspace's own and the server's.
     */
    fun reachable(offers: List<SkillOffer>, agent: Agent?): List<SkillOffer> {
        val seen = HashSet<String>()
        return offers.filter { offer ->
            val reached = if (agent == null) {
                offer.plugin == null || offer.catalog == BUILT_IN_SKILLS
            } else {
                (offer.catalog == BUILT_IN_SKILLS || offer.catalog in agent.skillCatalogs) && offer.key !in agent.hiddenSkills
            }
            reached && seen.add(offer.key.lowercase())
        }
    }

    /** The progress commands, offered first and named as what they do; only where the chat has an agent to say anything. */
    fun progressOffers(commands: List<ProgressCommand>): List<SkillOffer> = commands.map {
        SkillOffer(it.key, "Progress messages for this message: ${it.level.lowercase().replaceFirstChar(Char::uppercase)}", "", null, null)
    }

    /**
     * The server's lines with [local] ones put back where they were said: each before the first server line dated
     * after it. A line whose time cannot be read goes at the end.
     */
    fun merged(lines: List<ChatMessage>, local: List<ChatMessage>): List<ChatMessage> {
        if (local.isEmpty()) return lines
        val out = lines.toMutableList()
        local.forEach { line ->
            val at = instant(line.at)
            val before = if (at == null) -1 else out.indexOfFirst { other -> other !in local && instant(other.at)?.isAfter(at) == true }
            if (before < 0) out += line else out.add(before, line)
        }
        return out
    }

    private fun instant(text: String?): java.time.Instant? =
        text?.let { runCatching { java.time.OffsetDateTime.parse(it).toInstant() }.getOrNull() ?: runCatching { java.time.Instant.parse(it) }.getOrNull() }

    /** What a command answered, which is the tool's JSON: fenced so it reads as data rather than a paragraph. */
    fun answerText(answer: String): String {
        val parsed = runCatching { OrknuxJson.parseToJsonElement(answer) }.getOrNull()
        if (parsed !is JsonObject && parsed !is JsonArray) return answer
        val pretty = PRETTY.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), parsed)
        return "```json\n$pretty\n```"
    }
}

/** The command that sets, shows and stops a chat's goal; the chat's own rather than the server's catalogue. */
const val GOAL = "goal"

private val GOAL_KEYWORDS = listOf("until", "max", "reviewer")

/** `/goal` as the slash menu lists it, beside the server's commands. */
val GoalCommand = ChatCommand(
    GOAL,
    "Work towards a goal until a condition is met, with a reviewer judging each turn",
    "what to achieve until when it is met [max turns] [reviewer model] - or stop",
)

@Serializable
data class ChatGoal(
    val id: String,
    val goal: String = "",
    val condition: String = "",
    val iteration: Int = 0,
    val maxIterations: Int = 0,
    /** RUNNING, MET, STOPPED or EXHAUSTED. */
    val status: String = "RUNNING",
    val lastFeedback: String? = null,
    val reviewerModelId: String? = null,
) {
    val running: Boolean get() = status == "RUNNING"
}

/** A goal as typed: what to achieve, when it is met, and the optional turns and reviewer. */
data class GoalRequest(val goal: String, val condition: String, val max: Int?, val reviewer: String?)

object Goals {
    /** One line saying where a goal stands, as the web's conversation shows it. */
    fun line(goal: ChatGoal): String {
        val feedback = goal.lastFeedback.orEmpty()
        val i = goal.iteration
        val n = goal.maxIterations
        return when (goal.status) {
            "RUNNING" -> if (feedback.isEmpty()) "Goal · iteration $i of $n · working: ${goal.goal}" else "Goal · iteration $i of $n · not met yet: $feedback"
            "MET" -> "Goal met after $i of $n turns: $feedback"
            "EXHAUSTED" -> "Goal not met after $n turns: $feedback"
            else -> if (feedback.isEmpty()) "Goal stopped at iteration $i of $n." else "Goal stopped at iteration $i of $n: $feedback"
        }
    }

    /**
     * `<what> until <condition> [max <n>] [reviewer <model>]`, or a sentence saying what is missing. The two
     * optional parts may come in either order; a reviewer's name runs to the end of the line or to `max`.
     */
    fun parse(argument: String): Any {
        val until = Regex("""\s+until\s+""", RegexOption.IGNORE_CASE).find(argument)
            ?: return "Say when the goal is met: /goal ‹what› until ‹condition›."
        val goal = argument.substring(0, until.range.first).trim()
        var rest = argument.substring(until.range.last + 1)
        var max: Int? = null
        var reviewer: String? = null
        repeat(2) {
            val counted = Regex("""\s+max\s+(\d+)\s*$""", RegexOption.IGNORE_CASE).find(rest)
            if (counted != null && max == null) {
                max = counted.groupValues[1].toIntOrNull()
                rest = rest.substring(0, counted.range.first)
            }
            val named = Regex("""\s+reviewer\s+(.+)$""", RegexOption.IGNORE_CASE).find(rest)
            if (named != null && reviewer == null) {
                reviewer = named.groupValues[1].trim()
                rest = rest.substring(0, named.range.first)
            }
        }
        val condition = rest.trim()
        if (goal.isEmpty()) return "Say what the goal is: /goal ‹what› until ‹condition›."
        if (condition.isEmpty()) return "Say when the goal is met: /goal ‹what› until ‹condition›."
        return GoalRequest(goal, condition, max, reviewer)
    }

    /**
     * What the web's Tab makes of a `/goal` line, offered here as a suggestion: the keyword being typed
     * completed (until first, then max and reviewer), or after `reviewer`, the models whose names fit.
     */
    fun completions(draft: String, models: List<String>): List<String> {
        if (!draft.lowercase().startsWith("/$GOAL ")) return emptyList()
        val afterReviewer = Regex("""\sreviewer\s+([\s\S]*)$""", RegexOption.IGNORE_CASE).find(draft)
        if (afterReviewer != null) {
            val typed = afterReviewer.groupValues[1]
            val head = draft.substring(0, draft.length - typed.length)
            return models.filter { it.lowercase().startsWith(typed.lowercase()) && !it.equals(typed, ignoreCase = true) }.map { head + it }
        }
        val word = Regex("""(\S*)$""").find(draft)?.groupValues?.get(1).orEmpty()
        if (word.isEmpty() || draft.substring(0, draft.length - word.length).trim().equals("/$GOAL", ignoreCase = true)) return emptyList()
        val hasUntil = Regex("""\suntil\s""", RegexOption.IGNORE_CASE).containsMatchIn(draft)
        val allowed = if (hasUntil) GOAL_KEYWORDS - "until" else listOf("until")
        return allowed.filter { it.startsWith(word.lowercase()) && it != word.lowercase() }
            .map { draft.substring(0, draft.length - word.length) + "$it " }
    }

    /**
     * The name after a slash where it names no command, so nothing is sent: "/gaol" reaching the model is a
     * goal nobody set. A path (a second slash in the first word) is a message, and so is a skill command where
     * the workspace's marker is the slash.
     */
    fun unknownSlash(line: String, commands: List<ChatCommand>, marker: String?, skills: List<SkillOffer>): String? {
        val name = Regex("""^/([A-Za-z][\w-]*)(\s|$)""").find(line.trim())?.groupValues?.get(1) ?: return null
        if (commands.any { it.name.equals(name, ignoreCase = true) }) return null
        if (marker == "/" && skills.any { it.key.equals(name, ignoreCase = true) }) return null
        return name
    }
}
