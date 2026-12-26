package io.mszymanski.orknux.mobile.chat

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Makes a model's markdown safe and drawable on a phone.
 *
 * Pictures the server itself holds are drawn. A picture from anywhere else
 * becomes a link: what a model writes is untrusted, and `![](https://x/?q=…)` is
 * fetched the moment it is drawn, which is the road an injected prompt carries
 * data out by. In a browser an installation can close that with its
 * content-security policy; nothing enforces that policy here, so it stays closed.
 */
object MarkdownPrep {
    private val PICTURE = Regex("""!\[([^]]*)]\(\s*([^)\s]+)([^)]*)\)""")
    private val LINK = Regex("""(?<!!)\[([^]]*)]\(\s*(/[^)\s]*)([^)]*)\)""")
    private val FENCE = Regex("""^ {0,3}(`{3,}|~{3,})""")
    // The web's rule: #12 standing as a word of its own, not inside code or a link.
    private val ISSUE = Regex("""(^|[\s(\[{,;:!?])#(\d{1,5})(?=$|[\s)\]},.;:!?])""")
    private val INLINE_CODE = Regex("""`+[^`]*`+""")

    /**
     * [markdown] made drawable; given the [workspace] an issue belongs to, `#12` becomes a link to issue 12 of it,
     * as the web makes it. Without one it stays as written: `#1` in a chat about HTTP is not an issue.
     */
    fun prepare(markdown: String, base: String, workspace: String? = null, mentions: List<String> = emptyList(), mine: String? = null): String {
        val named = mentionPattern(mentions)
        val host = base.toHttpUrl().host
        var fenced = false
        return markdown.lineSequence().joinToString("\n") { line ->
            if (FENCE.containsMatchIn(line)) {
                fenced = !fenced
                line
            } else if (fenced) {
                line
            } else {
                line
                    .replace(PICTURE) { found ->
                        val alt = found.groupValues[1]
                        val url = found.groupValues[2]
                        when {
                            url.startsWith("/") -> "![$alt]($base$url)"
                            url.toHttpUrlOrNull()?.host == host -> found.value
                            else -> "[${alt.ifBlank { "Picture" }}]($url)"
                        }
                    }
                    .replace(LINK) { found -> "[${found.groupValues[1]}]($base${found.groupValues[2]})" }
                    .let { prose -> if (workspace == null && named == null) prose else marked(prose, base, workspace, named, mine) }
            }
        }
    }

    /** A mention's mark: a link nowhere, drawn in the link's colour as the web tints it. */
    const val MENTION = "mention:"

    // The web's rule: the name whole and case-blind, after the start or anything that cannot carry a name on, and
    // followed by nothing that could, the longest name first, so "Code Review" is not read as "Code".
    private fun mentionPattern(names: List<String>): Regex? {
        val usable = names.filter(String::isNotBlank).distinct().sortedByDescending { it.length }
        if (usable.isEmpty()) return null
        return Regex("""(^|[^\w@])@(${usable.joinToString("|") { Regex.escape(it) }})(?![\w-])""", RegexOption.IGNORE_CASE)
    }

    private fun marked(line: String, base: String, workspace: String?, named: Regex?, mine: String?): String {
        if ('#' !in line && '@' !in line) return line
        val out = StringBuilder()
        var at = 0
        // Only between code spans and outside links that are already there.
        for (code in INLINE_CODE.findAll(line)) {
            out.append(linked(line.substring(at, code.range.first), base, workspace, named, mine)).append(code.value)
            at = code.range.last + 1
        }
        return out.append(linked(line.substring(at), base, workspace, named, mine)).toString()
    }

    private fun linked(prose: String, base: String, workspace: String?, named: Regex?, mine: String?): String {
        if ("](" in prose) return prose
        val mentioned = named?.let { pattern ->
            prose.replace(pattern) { found ->
                val name = found.groupValues[2]
                val mark = "[@$name]($MENTION${java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")})"
                // The reader's own name more strongly, as the web sets it apart.
                "${found.groupValues[1]}${if (mine != null && name.equals(mine, ignoreCase = true)) "**$mark**" else mark}"
            }
        } ?: prose
        if (workspace == null) return mentioned
        return mentioned.replace(ISSUE) { found -> "${found.groupValues[1]}[#${found.groupValues[2]}]($base/workspace/$workspace/issues/${found.groupValues[2]})" }
    }
}
