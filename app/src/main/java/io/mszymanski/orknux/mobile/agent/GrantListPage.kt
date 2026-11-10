package io.mszymanski.orknux.mobile.agent

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.SecondaryButton

/** The search box shows from this many rows, as on the web. */
private const val SEARCH_FROM = 8
private const val OWN = "This workspace"

/**
 * One kind of grant, edited: everything the workspace offers of it and which of them the agent holds.
 *
 * The web's rules for a grant list hold here. A row pressed since the page opened stays on screen whatever is
 * typed, so it cannot vanish from under the finger. The origin filter hides grants outright and says how many.
 * A grant nothing is called any more is drawn last, so it can still be taken away.
 */
@Composable
fun GrantListPage(
    kind: GrantKind,
    rows: List<GrantRow>,
    failure: String?,
    loading: Boolean,
    onPress: (String) -> Unit,
    onPressAll: (values: List<String>, grant: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var search by rememberSaveable(kind) { mutableStateOf("") }
    var group by rememberSaveable(kind) { mutableStateOf<String?>(null) }
    var status by rememberSaveable(kind) { mutableStateOf<GrantState?>(null) }
    var touched by remember(kind) { mutableStateOf(emptySet<String>()) }
    fun press(value: String) {
        touched = touched + value
        onPress(value)
    }

    val needle = search.trim().lowercase()
    val known = rows.filter { !it.orphan }
    val orphans = rows.filter { it.orphan }
    val groups = known.map { it.group ?: OWN }.distinct().sortedWith(compareBy({ it != OWN }, { it }))
    val inGroup = { row: GrantRow -> group == null || (row.group ?: OWN) == group }
    val matches = { row: GrantRow -> needle.isEmpty() || row.name.lowercase().contains(needle) }
    val shown = known.filter { inGroup(it) && (matches(it) || (it.on && it.value in touched)) }
        .filter { status == null || it.state == status }
    val picked = Grants.pickable(known.filter { inGroup(it) && matches(it) })
    val allPicked = picked.isNotEmpty() && picked.all { it.on }
    val elsewhere = known.count { it.on && !inGroup(it) }
    val here = rows.count { it.on && it.counted }
    val countable = known.count { it.counted }

    Column(Modifier.fillMaxSize().background(Ork.bg).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().background(Ork.surface).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            OrkIconButton(OrkIcons.ArrowLeft, "Back", onBack)
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(kind.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (known.isEmpty() && orphans.isEmpty()) "None in this workspace" else "$here of $countable granted",
                    style = MaterialTheme.typography.bodySmall,
                    color = Ork.textSecondary,
                )
            }
            if (picked.isNotEmpty()) {
                SecondaryButton(if (allPicked) "Deselect all" else "Select all", { onPressAll(picked.map { it.value }, !allPicked) }, compact = true)
            }
        }
        HorizontalDivider(color = Ork.border)

        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(kind.hint, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                    failure?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.danger) }
                    if (known.size >= SEARCH_FROM) OrkField(search, { search = it }, "Search ${kind.what}…", leading = OrkIcons.Search)
                    if (groups.size > 1) {
                        Chips(listOf<String?>(null) + groups, group, { it ?: "All" }) { group = it }
                    }
                    if (kind.threeState && known.size >= SEARCH_FROM) {
                        Chips(listOf(null, GrantState.ALWAYS, GrantState.OFFER, GrantState.HIDE), status, { it?.label ?: "Any status" }) { status = it }
                    }
                    if (elsewhere > 0) {
                        Text(
                            if (elsewhere == 1) "1 more is granted outside this filter. Show all" else "$elsewhere more are granted outside this filter. Show all",
                            Modifier.clickable { group = null },
                            style = MaterialTheme.typography.bodySmall,
                            color = Ork.accent,
                        )
                    }
                    when {
                        loading -> Text("Loading what the workspace has…", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                        known.isEmpty() && failure == null -> Text(kind.empty, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                        shown.isEmpty() && known.isNotEmpty() -> Text("Nothing by that name.", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                    }
                }
                HorizontalDivider(color = Ork.border)
            }
            items(shown, key = { "row:${it.value}" }) { row ->
                GrantRowView(row, kind.threeState, kept = !matches(row)) { press(row.value) }
                HorizontalDivider(color = Ork.border)
            }
            if (status == null || status != GrantState.HIDE) {
                items(orphans, key = { "orphan:${it.value}" }) { row ->
                    GrantRowView(row, kind.threeState, kept = false) { press(row.value) }
                    HorizontalDivider(color = Ork.border)
                }
            }
        }
    }
}

private val GrantState.label: String get() = when (this) {
    GrantState.HIDE -> "Hide"
    GrantState.OFFER -> "Offer"
    GrantState.ALWAYS -> "Always"
}

@Composable
private fun <T> Chips(options: List<T>, chosen: T, label: (T) -> String, onChoose: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option ->
            val on = option == chosen
            val shape = RoundedCornerShape(Ork.radius6)
            Text(
                label(option),
                Modifier.clip(shape).background(if (on) Ork.accentSoft else Ork.surfaceRaised).border(1.dp, if (on) Ork.accent else Ork.border, shape)
                    .clickable { onChoose(option) }.padding(horizontal = 12.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelMedium,
                color = if (on) Ork.textPrimary else Ork.textSecondary,
            )
        }
    }
}

/** One row: the control, the name and where it is from, what it is, and why it cannot be pressed where it cannot. */
@Composable
private fun GrantRowView(row: GrantRow, threeState: Boolean, kept: Boolean, onPress: () -> Unit) {
    val reason = row.unavailable ?: row.fixed
    val out = !row.pressable && !row.on
    Row(
        Modifier.fillMaxWidth()
            .background(if (kept) Ork.surface else Color.Transparent)
            .clickable(enabled = row.pressable || row.orphan, role = if (threeState) Role.Button else Role.Checkbox, onClick = onPress)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .alpha(if (out) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (threeState && !row.orphan) {
            StatePill(row.state, locked = !row.pressable)
        } else {
            Checkbox(
                row.on,
                null,
                enabled = row.pressable || row.orphan,
                colors = CheckboxDefaults.colors(
                    checkedColor = Ork.accent,
                    uncheckedColor = Ork.textMuted,
                    checkmarkColor = Ork.onAccent,
                    disabledCheckedColor = Ork.textMuted,
                    disabledUncheckedColor = Ork.border,
                ),
            )
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    row.name,
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ork.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                row.meta?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = if (row.orphan) Ork.amber else Ork.textMuted, maxLines = 1)
                }
            }
            row.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (row.unavailable != null) {
                Text("Unavailable: ${row.unavailable}", style = MaterialTheme.typography.bodySmall, color = Ork.amber)
            } else if (reason != null) {
                Text(reason, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary)
            }
        }
    }
}

@Composable
private fun StatePill(state: GrantState, locked: Boolean) {
    val (fill, edge, ink) = when (state) {
        GrantState.HIDE -> Triple(Ork.surfaceRaised, Ork.border, Ork.textMuted)
        GrantState.OFFER -> Triple(Ork.accentSoft, Ork.accent, Ork.textPrimary)
        GrantState.ALWAYS -> Triple(Ork.accent, Ork.accent, Ork.onAccent)
    }
    val shape = RoundedCornerShape(Ork.radius6)
    Text(
        state.label,
        Modifier.width(64.dp).clip(shape).background(fill).border(1.dp, edge, shape).padding(vertical = 6.dp).alpha(if (locked) 0.7f else 1f),
        style = MaterialTheme.typography.labelMedium,
        color = ink,
        textAlign = TextAlign.Center,
    )
}
