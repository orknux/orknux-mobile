package io.mszymanski.orknux.mobile.agent

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SecondaryButton
import io.mszymanski.orknux.mobile.design.SectionLabel
import java.util.Locale
import kotlin.math.roundToInt

/** The server's ceiling on a session's share of the window; the track's end, not a second copy of the rule. */
private const val MAX_SHARE = 50

/**
 * Everything about one agent, as the web's Agent Settings page has it: what it is called and told, the model
 * it answers on and how much it remembers, how long it works, and every grant of what it may read, run and
 * reach. Each grant list opens a page of its own, and Save on this one saves them all together.
 */
@Composable
fun AgentSettingsScreen(model: AgentSettingsViewModel, onSaved: () -> Unit, onDeleted: () -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsState()
    var leaving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<GrantKind?>(null) }
    fun back() {
        if (state.changed) leaving = true else onBack()
    }
    BackHandler(state.changed && open == null) { leaving = true }
    BackHandler(open != null) { open = null }
    LaunchedEffect(state.saved) { if (state.saved) onSaved() }
    LaunchedEffect(state.deleted) { if (state.deleted) onDeleted() }

    // Held out here, where opening a grant list does not take it away, so coming back lands where it was left.
    val scroll = rememberScrollState()
    val opened = open
    val catalogues = state.catalogues
    val edit = state.edit
    if (opened != null && edit != null) {
        GrantListPage(
            opened,
            rows = catalogues?.let { Grants.rows(opened, edit, it) }.orEmpty(),
            failure = catalogues?.let { Grants.failure(opened, it) },
            loading = catalogues == null,
            onPress = { model.press(opened, it) },
            onPressAll = { values, grant -> model.pressAll(opened, values, grant) },
            onBack = { open = null },
        )
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().background(Ork.surface).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            OrkIconButton(OrkIcons.ArrowLeft, "Back", ::back)
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text("Agent settings", style = MaterialTheme.typography.titleMedium)
                state.agent?.let {
                    Text(it.name, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (state.changed) {
                SecondaryButton("Discard", model::discard, compact = true, enabled = !state.saving)
                Box(Modifier.width(6.dp))
            }
            PrimaryButton(
                if (state.saving) "Saving…" else "Save",
                model::save,
                compact = true,
                enabled = state.changed && state.blocked == null && !state.saving,
            )
        }
        HorizontalDivider(color = Ork.border)

        state.error?.let { message ->
            Banner(message, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).clickable { model.dismissError() })
        }

        val agent = state.agent
        if (agent == null || edit == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.loading) {
                    CircularProgressIndicator(color = Ork.accent)
                } else {
                    SecondaryButton("Try again", model::load)
                }
            }
            return@Column
        }

        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionLabel("General")
            Card {
                SwitchRow("Enabled", "A disabled agent cannot be chatted with or run.", edit.enabled) { on -> model.change { it.copy(enabled = on) } }
                Label("Agent name")
                OrkField(edit.name, { v -> model.change { it.copy(name = v) } }, "Agent name")
                Label("Description")
                OrkField(
                    edit.description,
                    { v -> model.change { it.copy(description = v) } },
                    "What this agent is for",
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }

            SectionLabel("System prompt", Modifier.padding(top = 10.dp))
            OrkField(
                edit.systemPrompt,
                { v -> model.change { it.copy(systemPrompt = v) } },
                "What the agent is told before every conversation",
                Modifier.heightIn(min = 120.dp),
                singleLine = false,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            SectionLabel("Model", Modifier.padding(top = 10.dp))
            ModelPicker(state.models, edit.modelId, agent) { id -> model.change { it.copy(modelId = id) } }

            SectionLabel("Session memory", Modifier.padding(top = 10.dp))
            Card { MemoryShare(edit, state.budget) { share -> model.change { it.copy(memoryShare = share) } } }

            SectionLabel("Work", Modifier.padding(top = 10.dp))
            Card {
                val rounds = catalogues?.limits?.let { it.chatMaxRounds ?: it.chatMaxRoundsDefault }
                NumberRow(
                    "Tool rounds",
                    "Calls to the model before an unfinished answer is stopped. Empty follows the workspace" + (rounds?.let { ", which allows $it" } ?: "") + ". 2 to 10000.",
                    edit.maxRounds,
                    "Default",
                    "rounds",
                ) { n -> model.change { it.copy(maxRounds = n) } }
                HorizontalDivider(color = Ork.border)
                Text("Progress messages", style = MaterialTheme.typography.titleSmall)
                Text("How much it says beside its tool calls while it works.", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                ChattinessChips(edit.chattiness) { level -> model.change { it.copy(chattiness = level) } }
            }

            state.blocked?.takeIf { state.changed }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.danger) }

            SectionLabel("Knowledge", Modifier.padding(top = 10.dp))
            Card {
                GrantLinks(listOf(GrantKind.MEMORY, GrantKind.SECRETS, GrantKind.VARIABLES), edit, catalogues) { open = it }
            }

            SectionLabel("Skills", Modifier.padding(top = 10.dp))
            Card {
                GrantLinks(listOf(GrantKind.SKILL_CATALOGS, GrantKind.SKILLS), edit, catalogues) { open = it }
            }

            SectionLabel("Tools", Modifier.padding(top = 10.dp))
            Card {
                GrantLinks(listOf(GrantKind.TOOLS), edit, catalogues) { open = it }
                HorizontalDivider(color = Ork.border)
                NumberRow(
                    "Tools carried at once",
                    "Set one and the agent carries the tools marked Always plus a search for the rest. Empty carries all of them, up to what the provider allows. 5 to 1024.",
                    edit.maxTools,
                    "All",
                    "tools",
                ) { n -> model.change { it.copy(maxTools = n) } }
            }

            SectionLabel("Reach", Modifier.padding(top = 10.dp))
            Card {
                GrantLinks(listOf(GrantKind.CONNECTIONS, GrantKind.AGENTS), edit, catalogues) { open = it }
            }

            SectionLabel("Orknux", Modifier.padding(top = 10.dp))
            Card {
                SwitchRow(
                    "Ask Orknux about Orknux",
                    "Its workspace's workflows, runs and agents, and it can start a workflow, which really runs it.",
                    edit.orknuxAccess,
                ) { on -> model.setOrknux(on) }
                HorizontalDivider(color = Ork.border)
                SwitchRow(
                    "May ask for more tools",
                    "It can list the tools it could be given and ask for some. Nothing is granted until a person accepts.",
                    edit.mayAskForTools,
                ) { on -> model.change { it.copy(mayAskForTools = on) } }
                HorizontalDivider(color = Ork.border)
                GrantLinks(listOf(GrantKind.BOXES, GrantKind.MCP), edit, catalogues) { open = it }
            }

            SectionLabel("Danger zone", Modifier.padding(top = 10.dp))
            Card {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Delete agent", style = MaterialTheme.typography.titleSmall)
                        Note("Permanently remove this agent and its configuration.")
                    }
                    SecondaryButton("Delete", { deleting = true }, compact = true, enabled = !state.saving, color = Ork.danger)
                }
            }
            Box(Modifier.navigationBarsPadding())
        }
    }

    if (deleting) {
        ConfirmDialog(
            "Delete ${state.agent?.name ?: "this agent"}?",
            "The agent and its configuration go for good. A workflow that uses it stops working.",
            "Delete",
            onConfirm = { deleting = false; model.delete() },
            onDismiss = { deleting = false },
        )
    }
    if (leaving) {
        ConfirmDialog(
            "Discard changes?",
            "What you changed on this agent has not been saved.",
            "Discard",
            onConfirm = { leaving = false; onBack() },
            onDismiss = { leaving = false },
        )
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(Ork.radius8)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Ork.surface).border(1.dp, Ork.border, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, color = Ork.textSecondary)

@Composable
private fun SwitchRow(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
        }
        Switch(
            on,
            null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Ork.accent,
                checkedThumbColor = Ork.onAccent,
                uncheckedTrackColor = Ork.surfaceHover,
                uncheckedThumbColor = Ork.textSecondary,
                uncheckedBorderColor = Ork.border,
            ),
        )
    }
}

@Composable
private fun ModelPicker(models: List<ModelChoice>, chosen: String?, agent: AgentSettings, onChoose: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = models.firstOrNull { it.id == chosen }
    val shown = when {
        chosen == null -> "No model"
        current != null -> current.name
        chosen == agent.modelId -> agent.modelName ?: "A model that has been removed"
        else -> "…"
    }
    val shape = RoundedCornerShape(Ork.radius6)
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Ork.control).clip(shape).background(Ork.surfaceRaised).border(1.dp, Ork.border, shape)
                .clickable { open = true }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(shown, style = MaterialTheme.typography.bodyLarge, color = if (chosen == null) Ork.textMuted else Ork.textPrimary)
                current?.let { Text(modelDetail(it), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
            }
            Icon(OrkIcons.ChevronDown, null, Modifier.size(16.dp), tint = Ork.textMuted)
        }
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            DropdownMenuItem(text = { Text("No model", color = Ork.textSecondary) }, onClick = { open = false; onChoose(null) })
            models.forEach { one ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(one.name)
                            Text(modelDetail(one), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                        }
                    },
                    trailingIcon = if (one.id == chosen) ({ Icon(OrkIcons.Check, null, Modifier.size(14.dp), tint = Ork.accent) }) else null,
                    onClick = { open = false; onChoose(one.id) },
                )
            }
            if (models.isEmpty()) {
                DropdownMenuItem(text = { Text("This workspace has no chat models", color = Ork.textMuted) }, onClick = { open = false }, enabled = false)
            }
        }
    }
}

private fun modelDetail(model: ModelChoice): String =
    listOfNotNull(model.providerName.ifBlank { null }, model.contextWindow?.let { "${tokens(it)} window" }).joinToString(" · ")

private fun tokens(count: Int): String = when {
    count >= 1_000_000 -> String.format(Locale.ROOT, "%.1fM", count / 1_000_000.0).replace(".0M", "M")
    count >= 10_000 -> "${count / 1000}k"
    else -> String.format(Locale.ROOT, "%,d", count)
}

@Composable
private fun MemoryShare(edit: AgentEdit, budget: MemoryBudget?, onShare: (Int?) -> Unit) {
    val noModel = edit.modelId == null
    val share = if (noModel) null else edit.memoryShare
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Share of the model's window", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(
            when {
                share != null -> "$share%"
                budget?.inherited == true && budget.share != null -> "Default (${budget.share}%)"
                else -> "Default"
            },
            style = MaterialTheme.typography.labelMedium,
            color = Ork.textSecondary,
        )
    }
    Slider(
        (share ?: 0).toFloat(),
        { v -> onShare(v.roundToInt().takeIf { it > 0 }) },
        enabled = !noModel,
        valueRange = 0f..MAX_SHARE.toFloat(),
        steps = MAX_SHARE - 1,
        colors = SliderDefaults.colors(
            thumbColor = Ork.accent,
            activeTrackColor = Ork.accent,
            inactiveTrackColor = Ork.surfaceHover,
            activeTickColor = Ork.accent,
            inactiveTickColor = Ork.surfaceHover,
        ),
    )
    val refusal = budget?.refusal
    when {
        noModel -> Note("Choose a model first: the share is of its window.")
        refusal != null && share != null -> Text(refusal, style = MaterialTheme.typography.bodySmall, color = Ork.danger)
        budget != null -> {
            Note(
                "About ${tokens(budget.totalTokens)} tokens back in front of the model each turn: " +
                    "${tokens(budget.conversationTokens)} of what was said, over at most ${budget.turns} turns, " +
                    "and ${tokens(budget.toolResultTokens)} of what its tools returned.",
            )
            if (refusal != null) Note(refusal)
        }
        else -> Note("How much of the window a session takes back from earlier turns. All the way left follows the workspace.")
    }
}

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)

@Composable
private fun NumberRow(title: String, detail: String, value: Int?, empty: String, unit: String, onValue: (Int?) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
        }
        OrkField(
            value?.toString().orEmpty(),
            { typed -> onValue(typed.filter(Char::isDigit).take(5).toIntOrNull()) },
            empty,
            Modifier.width(88.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        Text(unit, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
    }
}

@Composable
private fun ChattinessChips(chosen: Chattiness, onChoose: (Chattiness) -> Unit) {
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Chattiness.entries.forEach { level ->
            val on = level == chosen
            val chip = RoundedCornerShape(Ork.radius6)
            Text(
                level.label,
                Modifier.weight(1f).clip(chip).background(if (on) Ork.accentSoft else Ork.surfaceRaised)
                    .border(1.dp, if (on) Ork.accent else Ork.border, chip)
                    .selectable(on, role = Role.RadioButton) { onChoose(level) }.padding(vertical = 10.dp),
                style = MaterialTheme.typography.labelMedium,
                color = if (on) Ork.textPrimary else Ork.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** A row per grant list: its name, how much of it is granted, and the way in. */
@Composable
private fun GrantLinks(kinds: List<GrantKind>, edit: AgentEdit, catalogues: Catalogues?, onOpen: (GrantKind) -> Unit) {
    kinds.forEachIndexed { index, kind ->
        if (index > 0) HorizontalDivider(color = Ork.border)
        Row(
            Modifier.fillMaxWidth().clickable { onOpen(kind) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(kind.title, style = MaterialTheme.typography.titleSmall)
                Text(Grants.summary(kind, edit, catalogues), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
            }
            Icon(OrkIcons.ChevronDown, null, Modifier.size(16.dp).rotate(-90f), tint = Ork.textMuted)
        }
    }
}
