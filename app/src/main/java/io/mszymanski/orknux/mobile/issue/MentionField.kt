package io.mszymanski.orknux.mobile.issue

import io.mszymanski.orknux.mobile.design.ProviderMark
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import kotlinx.coroutines.delay

/**
 * What the web's markdown editor does with an @: the word typed after it, looked up among the people, agents and
 * models of the workspace, and the one picked written in as `@Name `. A mention is plain text, read by the server.
 */
object Mentions {
    /** The web's pause before it asks, so a list is not fetched for every letter. */
    const val PAUSE_MS = 200L

    /** Where the @ being typed is and what follows it so far; null when nobody is being mentioned. */
    data class Typing(val at: Int, val search: String)

    // The @ has to start a word, or every email address opens a list.
    private val TYPING = Regex("""(^|\s)@([^\s@]*)$""")

    fun typing(field: TextFieldValue): Typing? {
        if (field.selection.start != field.selection.end) return null
        val before = field.text.take(field.selection.start)
        val found = TYPING.find(before) ?: return null
        val search = found.groupValues[2]
        return Typing(before.length - search.length - 1, search)
    }

    /** The names a comment's `@` is read against, as the server reads them: a person by name or username, an agent, a model. */
    fun names(everyone: List<Assignee>): List<String> =
        everyone.flatMap { one -> listOfNotNull(one.name, one.hint.takeIf { one.kind == "USER" }) }.filter(String::isNotBlank).distinct()

    /** [field] with the word at [typing] replaced by the mention, and the caret after it. */
    fun insert(field: TextFieldValue, typing: Typing, name: String): TextFieldValue {
        val caret = field.selection.start
        val mention = "@$name "
        val text = field.text.substring(0, typing.at) + mention + field.text.substring(caret)
        return TextFieldValue(text, TextRange(typing.at + mention.length))
    }
}

/** A markdown field that offers the workspace's people, agents and models after an @. */
@Composable
internal fun MentionField(
    field: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    placeholder: String,
    find: suspend (String) -> List<Assignee>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val typing = Mentions.typing(field)
    var offered by remember { mutableStateOf(emptyList<Assignee>()) }
    LaunchedEffect(typing?.search, typing == null) {
        if (typing == null) {
            offered = emptyList()
            return@LaunchedEffect
        }
        delay(Mentions.PAUSE_MS)
        offered = find(typing.search)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (typing != null && offered.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                items(offered, key = { "${it.kind}:${it.id}" }) { one ->
                    Row(
                        Modifier.clip(RoundedCornerShape(Ork.radius4))
                            .background(Ork.surfaceRaised)
                            .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius4))
                            .clickable { onChange(Mentions.insert(field, typing, one.name)); offered = emptyList() }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (one.kind != "USER" && one.kind != "GROUP") ProviderMark(one.providerType, size = 13.dp)
                        Text("@${one.name}", style = MaterialTheme.typography.labelLarge, color = Ork.textPrimary)
                        Text(Issues.assigneeHint(one), style = MaterialTheme.typography.labelSmall, color = Ork.textMuted)
                    }
                }
            }
        }
        OrkField(field, onChange, placeholder, modifier.fillMaxWidth(), enabled = enabled)
    }
}
