package io.mszymanski.orknux.mobile.prefs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.mszymanski.orknux.mobile.chat.whenLine
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.design.UserAvatar
import kotlinx.coroutines.delay

private val Card = RoundedCornerShape(Ork.radius8)

/** What was saved, in the green a finished task is drawn in. */
private val Saved = androidx.compose.ui.graphics.Color(0xFF34D399)

/** A card as the phone's own options are drawn: a surface with a border. */
@Composable
internal fun PrefCard(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(Card).background(Ork.surface).border(1.dp, Ork.border, Card)) { content() }
}

/**
 * Who is signed in, to which server, and what the account keeps: the web's User Preferences, saved as each is
 * changed rather than with a Save bar.
 */
@Composable
fun AccountSections(server: String?, model: PreferencesViewModel?) {
    val state = model?.state?.collectAsState()?.value
    val me = state?.me

    SectionLabel("Signed in")
    PrefCard {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            UserAvatar(me?.name ?: "?", 40.dp)
            Column(Modifier.weight(1f)) {
                Text(me?.name ?: "…", style = MaterialTheme.typography.titleMedium)
                me?.let { Text("@${it.username}" + if (it.admin) " · Administrator" else "", style = MonoLabel, color = Ork.textMuted) }
            }
        }
        if (server != null) {
            HorizontalDivider(color = Ork.border)
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Server", style = MaterialTheme.typography.titleSmall)
                // Selectable, so the address can be copied to sign in on another phone.
                SelectionContainer { Text(server, style = MaterialTheme.typography.bodyLarge, color = Ork.textBody) }
            }
        }
    }
    if (model == null || state == null) return
    state.error?.let { Banner(it, modifier = Modifier.clickable { model.dismiss() }) }
    if (me == null) return

    SectionLabel("Profile", Modifier.padding(top = 10.dp))
    PrefCard {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Email address", style = MaterialTheme.typography.titleSmall)
            var email by rememberSaveable(me.email) { mutableStateOf(me.email.orEmpty()) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OrkField(
                    email, { email = it }, "nobody@example.com", Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                PrimaryButton("Save", { model.setEmail(email) }, enabled = email.trim() != me.email.orEmpty() && "email" !in state.saving, compact = true)
            }
            Text(
                state.said ?: "Taken from your directory entry to begin with, and refreshed from it each time you sign in until you set one here. Emptying it hands it back.",
                style = MaterialTheme.typography.bodySmall,
                color = if (state.said != null) Saved else Ork.textMuted,
            )
        }
    }

    if (me.passwordChangeable) PasswordCard(state, model)

    SectionLabel("Mail", Modifier.padding(top = 10.dp))
    PrefCard {
        Toggle(
            "Issue email",
            "An issue you filed, hold or observe being opened, assigned, commented on or closed, and any comment with your name in it, sent to the address above",
            me.emailNotifications, "issueEmail" in state.saving, model::setIssueEmail,
        )
    }

    SectionLabel("Chat", Modifier.padding(top = 10.dp))
    PrefCard {
        Toggle("Answer cost", "What an answer cost beside how long it took, on the answer just given", me.chatCostShown, "cost" in state.saving, model::setCostShown)
        HorizontalDivider(color = Ork.border)
        Toggle("Avatar in chat", "Your avatar beside what you said, as the agent's is drawn beside its answers", me.chatAvatarShown, "avatar" in state.saving, model::setAvatarShown)
        HorizontalDivider(color = Ork.border)
        Toggle("Speed in chat", "How fast the model reads the prompt and writes, in tokens a second, beside the tokens under a chat", me.chatSpeedShown, "speed" in state.saving, model::setSpeedShown)
        HorizontalDivider(color = Ork.border)
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Channels listed", style = MaterialTheme.typography.titleSmall)
                Text("How many channels the Chat page lists above Chats before Show all", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
            }
            val n = me.groupChatsShown
            val busy = "channels" in state.saving
            OrkIconButton(Minus, "Fewer", { model.setChannelsListed(n - 1) }, enabled = !busy && n > Preferences.CHANNELS_LISTED.first)
            Text("$n", style = MaterialTheme.typography.titleMedium)
            OrkIconButton(OrkIcons.Plus, "More", { model.setChannelsListed(n + 1) }, enabled = !busy && n < Preferences.CHANNELS_LISTED.last)
        }
    }

    SectionLabel("Language and time", Modifier.padding(top = 10.dp))
    PrefCard {
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            Text("Language", Modifier.padding(start = 14.dp, top = 12.dp), style = MaterialTheme.typography.titleSmall)
            Text("What the web is in, kept with your account", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
            (listOf<Pair<String?, String>>(null to "The browser's") + Preferences.LANGUAGES).forEach { (code, label) ->
                Choice(label, me.language == code, enabled = "language" !in state.saving) { model.setLanguage(code) }
            }
        }
        HorizontalDivider(color = Ork.border)
        var picking by remember { mutableStateOf(false) }
        val device = remember { java.time.ZoneId.systemDefault().id }
        Row(
            Modifier.fillMaxWidth().clickable(enabled = "timeZone" !in state.saving) { picking = true }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Time zone", style = MaterialTheme.typography.titleSmall)
                Text("Every date and time on the web is shown in it", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
            }
            Text(me.timeZone ?: "The device's", style = MaterialTheme.typography.bodyMedium, color = Ork.accent)
        }
        if (picking) ZonePicker(me.timeZone, device, onDismiss = { picking = false }) { zone -> picking = false; model.setTimeZone(zone) }
    }

    state.tokens?.let { tokens ->
        var revoking by remember { mutableStateOf<UserToken?>(null) }
        SectionLabel("Access tokens", Modifier.padding(top = 10.dp))
        PrefCard {
            if (tokens.isEmpty()) Empty("No tokens yet. A token is made on the web, where its secret can be copied.")
            tokens.forEachIndexed { i, token ->
                if (i > 0) HorizontalDivider(color = Ork.border)
                Listed(
                    token.name,
                    listOfNotNull(Preferences.access(token), token.lastUsedAt?.let { "used ${whenLine(it) ?: it}" } ?: "never used").joinToString(" · "),
                    "Revoke",
                ) { revoking = token }
            }
        }
        revoking?.let { token ->
            ConfirmDialog("Revoke ${token.name}?", "Whatever signs in with it is refused from now on.", "Revoke", onConfirm = { model.revokeToken(token); revoking = null }, onDismiss = { revoking = null })
        }
    }

    state.clients?.let { clients ->
        var leaving by remember { mutableStateOf<ClientCredential?>(null) }
        SectionLabel("Connected clients", Modifier.padding(top = 10.dp))
        PrefCard {
            if (clients.isEmpty()) Empty("No clients connected with a code yet. The Chrome extension, Orknux for Windows and the Claude Code plugin connect from the web.")
            clients.forEachIndexed { i, one ->
                if (i > 0) HorizontalDivider(color = Ork.border)
                Listed(one.name, listOfNotNull(clientKind(one.client), one.lastUsedAt?.let { "used ${whenLine(it) ?: it}" } ?: "never used").joinToString(" · "), "Disconnect") { leaving = one }
            }
        }
        leaving?.let { one ->
            ConfirmDialog("Disconnect ${one.name}?", "It has to be connected with a new code to work again.", "Disconnect", onConfirm = { model.disconnect(one); leaving = null }, onDismiss = { leaving = null })
        }
    }

    state.slack?.let { links -> SlackCard(links, state.slackCode, model) }
}

private fun clientKind(client: String) = when (client) {
    "Chrome" -> "Chrome extension"
    "Windows" -> "Orknux for Windows"
    "ClaudeCode" -> "Claude Code plugin"
    else -> client
}

@Composable
private fun PasswordCard(state: PreferencesState, model: PreferencesViewModel) {
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    SectionLabel("Password", Modifier.padding(top = 10.dp))
    PrefCard {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val hidden = PasswordVisualTransformation()
            val keys = KeyboardOptions(keyboardType = KeyboardType.Password)
            OrkField(current, { current = it }, "Current password", Modifier.fillMaxWidth(), visualTransformation = hidden, keyboardOptions = keys)
            OrkField(new, { new = it }, "New password", Modifier.fillMaxWidth(), visualTransformation = hidden, keyboardOptions = keys)
            OrkField(again, { again = it }, "New password again", Modifier.fillMaxWidth(), visualTransformation = hidden, keyboardOptions = keys)
            state.passwordSaid?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith("Password changed")) Saved else Ork.danger)
            }
            PrimaryButton(
                if (state.changingPassword) "Changing…" else "Change password",
                { model.changePassword(current, new, again) { current = ""; new = ""; again = "" } },
                enabled = !state.changingPassword,
            )
        }
    }
}

@Composable
private fun SlackCard(links: List<SlackLink>, code: SlackLinkCode?, model: PreferencesViewModel) {
    var unlinking by remember { mutableStateOf<SlackLink?>(null) }
    val clipboard = LocalClipboardManager.current
    SectionLabel("Slack", Modifier.padding(top = 10.dp))
    PrefCard {
        Text(
            "A linked Slack account lets an agent you message in a Slack direct message use your Chrome extension, as in Orknux's own chat.",
            Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = Ork.textMuted,
        )
        if (links.isEmpty() && code == null) Empty("No Slack account is linked.")
        links.forEach { link ->
            Listed(link.slackName ?: link.slackUserId, "Slack user ${link.slackUserId} · linked ${whenLine(link.linkedAt) ?: link.linkedAt}", "Unlink") { unlinking = link }
            HorizontalDivider(color = Ork.border)
        }
        if (code == null) {
            TextButton({ model.startSlackLink() }, Modifier.padding(horizontal = 4.dp)) { Text("Link a Slack account", color = Ork.accent) }
        } else {
            // Looked at again every few seconds while the code is good, as the web's link page does.
            LaunchedEffect(code) {
                while (true) {
                    delay(3_000)
                    model.checkSlack()
                }
            }
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Copy this line and paste it to the Orknux bot in your Slack direct message.", style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SelectionContainer(Modifier.weight(1f)) { Text(code.message, style = MonoLabel.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize), color = Ork.textPrimary) }
                    TextButton({ clipboard.setText(AnnotatedString(code.message)) }) { Text("Copy", color = Ork.accent) }
                }
                Text("It works once, for ten minutes.", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                TextButton(model::forgetSlackCode) { Text("Cancel", color = Ork.textSecondary) }
            }
        }
    }
    unlinking?.let { link ->
        ConfirmDialog(
            "Unlink ${link.slackName ?: link.slackUserId}?", "An agent answering it in Slack will no longer use your Chrome.", "Unlink",
            onConfirm = { model.unlink(link); unlinking = null }, onDismiss = { unlinking = null },
        )
    }
}

@Composable
private fun ZonePicker(chosen: String?, device: String, onDismiss: () -> Unit, onChoose: (String?) -> Unit) {
    var search by remember { mutableStateOf("") }
    val zones = remember { Preferences.zones(device).drop(1) }
    val shown = remember(search) { zones.filter { search.isBlank() || it.contains(search.trim().replace(' ', '_'), ignoreCase = true) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ork.surface,
        title = { Text("Time zone", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OrkField(search, { search = it }, "Search zones…", Modifier.fillMaxWidth(), leading = OrkIcons.Search)
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (search.isBlank()) item(key = "device") { Choice("The device's ($device)", chosen == null) { onChoose(null) } }
                    items(shown, key = { it }) { zone -> Choice(zone.replace('_', ' '), chosen == zone) { onChoose(zone) } }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close", color = Ork.textSecondary) } },
    )
}

private val Minus by lazy { io.mszymanski.orknux.mobile.design.orkIcon("Minus", 16f, io.mszymanski.orknux.mobile.design.IconPath("M3.3328 8H12.6672", true, 2f, false)) }

@Composable
private fun Toggle(title: String, detail: String, on: Boolean, saving: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, enabled = !saving, role = Role.Switch, onValueChange = onChange).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
        }
        Switch(
            on, null, enabled = !saving,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Ork.accent, checkedThumbColor = Ork.onAccent,
                uncheckedTrackColor = Ork.surfaceHover, uncheckedThumbColor = Ork.textSecondary, uncheckedBorderColor = Ork.border,
            ),
        )
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, enabled: Boolean = true, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, null, Modifier.padding(8.dp), enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = Ork.accent, unselectedColor = Ork.textMuted))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Listed(title: String, detail: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MonoLabel, color = Ork.textMuted)
        }
        TextButton(onAction) { Text(action, color = Ork.danger) }
    }
}

@Composable
private fun Empty(text: String) {
    Text(text, Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
}
