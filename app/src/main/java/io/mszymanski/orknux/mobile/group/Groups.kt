package io.mszymanski.orknux.mobile.group

/** One line of a channel's conversation: something said, or something that happened. */
sealed interface GroupLine {
    val key: String

    data class Said(val message: GroupMessage) : GroupLine {
        override val key: String get() = "m${message.index}"
    }

    data class Happened(val notice: GroupNotice) : GroupLine {
        override val key: String get() = "n${notice.id}"
    }

    /** Above the first of the messages that arrived since the reader last looked, for the visit. */
    data class Unread(val count: Int) : GroupLine {
        override val key: String get() = "unread"
    }

    /** Said about an agent and not a message - passed, stopped, failed, held - drawn after the message it followed. */
    data class Noted(val id: Long, val after: Int, val text: String) : GroupLine {
        override val key: String get() = "x$id"
    }
}

/** One emoji on a message, with everybody who put it there. */
data class ReactionChip(val emoji: String, val count: Int, val mine: Boolean, val names: List<String>)

/** How a channel is drawn and said, as the web's `GroupChatView` draws and says it. */
object Groups {
    /** The reactions a picker offers: what most acknowledgements are. */
    val QUICK_REACTIONS = listOf("👍", "❤️", "😂", "🎉", "👀", "✅", "🙏", "🔥")

    private fun listed(names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }

    /** A notice as a sentence, built from its parts. */
    fun sentence(notice: GroupNotice): String {
        val actor = notice.actorName
        val who = listed(notice.people + notice.agents.map { "the agent $it" })
        return when (notice.kind) {
            "STARTED" -> "$actor started the channel"
            "ADDED" -> "$actor added $who"
            "REMOVED" -> "$actor removed $who"
            "LEFT" -> "$actor left"
            "RENAMED" -> "$actor renamed the channel to ${notice.detail.orEmpty()}"
            "REPLIES" -> if (notice.detail == "JUDGES") {
                "$actor set the agent ${notice.agents.firstOrNull().orEmpty()} to reply when it judges it should"
            } else {
                "$actor set the agent ${notice.agents.firstOrNull().orEmpty()} to reply only when named"
            }
            else -> notice.text
        }
    }

    /** Messages with the notices before the message of their index and the notes after the one they followed; the rest at the end. */
    /** [lines] with the new-messages line above the message at [from], the first unread; as they were without one. */
    fun withUnread(lines: List<GroupLine>, from: Int?, count: Int): List<GroupLine> {
        if (from == null || count <= 0) return lines
        val at = lines.indexOfFirst { it is GroupLine.Said && it.message.index == from }
        if (at < 0) return lines
        return lines.subList(0, at) + GroupLine.Unread(count) + lines.subList(at, lines.size)
    }

    /**
     * [messages] with [said] among them, its thread's opener counting one more reply where [said] is a reply new
     * here: the server counts a thread's replies only when asked, and leaves a page to count what arrives.
     */
    fun counted(before: List<GroupMessage>, messages: List<GroupMessage>, said: GroupMessage): List<GroupMessage> {
        val root = said.parentIndex
        val fresh = before.none { it.index == said.index }
        return messages.sortedBy { it.index }.map { if (fresh && root != null && it.index == root) it.copy(replyCount = it.replyCount + 1) else it }
    }

    /** A quoted message as a line of plain words: its markdown's marks dropped, its lines run together. */
    fun quoted(text: String): String = text
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("(?m)^\\s{0,3}(#{1,6}|>|[-*+]|\\d+[.)])\\s+"), "")
        .replace(Regex("[*~`]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    /** The words after @ a channel's messages mark: its members, and @all and @online where it has them. */
    fun mentionWords(group: GroupChat?): List<String> =
        group?.members.orEmpty().map { it.mention }.filter { it.isNotBlank() } + group?.groupMentions.orEmpty().map { it.word }

    /** Who @all or @online reaches now, as the composer says it: "3 people and 2 agents". */
    fun reach(mention: GroupMentionReach): String {
        fun many(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"
        val parts = listOfNotNull(
            many(mention.people, "person").replace("persons", "people").takeIf { mention.people > 0 },
            many(mention.agents, "agent").takeIf { mention.agents > 0 },
        )
        return if (parts.isEmpty()) "nobody now" else parts.joinToString(" and ")
    }

    fun timeline(messages: List<GroupMessage>, notices: List<GroupNotice>, notes: List<GroupLine.Noted> = emptyList()): List<GroupLine> {
        val happened = notices.sortedWith(compareBy<GroupNotice> { it.index }.thenBy { it.id.toLongOrNull() ?: 0L })
        val lines = mutableListOf<GroupLine>()
        var next = 0
        for (message in messages.sortedBy { it.index }) {
            while (next < happened.size && happened[next].index <= message.index) lines += GroupLine.Happened(happened[next++])
            lines += GroupLine.Said(message)
            notes.filter { it.after == message.index }.forEach { lines += it }
        }
        while (next < happened.size) lines += GroupLine.Happened(happened[next++])
        val said = messages.map { it.index }.toSet()
        notes.filter { it.after !in said }.forEach { lines += it }
        return lines
    }

    /** A message's reactions by emoji, in the order each emoji was first put on. */
    fun chips(reactions: List<GroupReaction>, me: String): List<ReactionChip> =
        reactions.groupBy { it.emoji }.map { (emoji, all) ->
            ReactionChip(emoji, all.size, all.any { it.kind == "PERSON" && it.username == me }, all.map { it.name })
        }

    /** [messages] with a reaction put on or taken back, as a frame or this reader's own tap says. */
    fun reacted(messages: List<GroupMessage>, index: Int, reaction: GroupReaction, on: Boolean): List<GroupMessage> =
        messages.map { message ->
            if (message.index != index) return@map message
            val others = message.reactions.filterNot { it.emoji == reaction.emoji && sameMember(it, reaction) }
            message.copy(reactions = if (on) others + reaction else others)
        }

    private fun sameMember(a: GroupReaction, b: GroupReaction) =
        a.kind == b.kind && if (a.kind == "AGENT") a.agentId == b.agentId else a.username == b.username

    /** [reads] with [read] in it; only ever forward, as on the server. */
    fun withRead(reads: List<GroupRead>, read: GroupRead): List<GroupRead> {
        val had = reads.firstOrNull { it.memberId == read.memberId }
        if (had != null && had.index > read.index) return reads
        return reads.filterNot { it.memberId == read.memberId } + read
    }

    /**
     * Each read receipt under the message it is drawn at: the newest one the member has read that somebody else wrote,
     * since nobody has "seen" their own. The reader comes last, as "You".
     */
    fun seenAt(reads: List<GroupRead>, messages: List<GroupMessage>, me: String): Map<Int, List<GroupRead>> {
        fun isMe(one: GroupRead) = one.kind == "PERSON" && one.username == me
        val placed = linkedMapOf<Int, MutableList<GroupRead>>()
        (reads.filterNot(::isMe) + reads.filter(::isMe)).forEach { one ->
            var at: GroupMessage? = null
            for (message in messages.sortedBy { it.index }) {
                if (message.index > one.index) break
                val own = if (one.kind == "PERSON") message.username == one.username else message.agentId == one.agentId
                if (!own) at = message
            }
            at?.let { placed.getOrPut(it.index) { mutableListOf() } += one }
        }
        return placed
    }

    private fun count(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"

    /** Under the title: who is in a channel, or what a direct conversation is. */
    fun subtitle(group: GroupChat): String {
        val agents = group.members.count { it.agent }
        val people = group.members.size - agents
        return when {
            group.direct && agents == 0 -> "Direct conversation"
            group.direct -> "Direct conversation, ${count(agents, "agent", "agents")}"
            else -> "${count(people, "person", "people")}, ${count(agents, "agent", "agents")}"
        }
    }

    /** What is said about an agent that answered nothing. */
    fun note(event: GroupEvent.Note): String {
        val who = event.name?.takeIf { it.isNotBlank() } ?: "An agent"
        return when (event.kind) {
            "passed" -> "$who had nothing to add"
            "stopped" -> "$who was stopped"
            "failed" -> "$who could not answer: ${event.reason ?: "the turn failed"}"
            else -> if (event.by != null && event.allowance != null) {
                "$who was named by ${event.by} but not woken: agents have answered each other ${event.allowance} times since a person last wrote. Write again to let them go on."
            } else {
                "$who was named by an agent and not woken: agents have answered each other enough until somebody writes"
            }
        }
    }

    /** Whether [text] names [mention] with @, whole and case-blind: the server's own reading of a mention. */
    fun names(text: String, mention: String): Boolean =
        mention.isNotBlank() && Regex("(^|[^\\w@])@${Regex.escape(mention)}(?![\\w-])", RegexOption.IGNORE_CASE).containsMatchIn(text)

    /** The web's address of a channel. */
    fun webAddress(base: String, id: String) = "${base.trimEnd('/')}/chat/group/$id"
}
