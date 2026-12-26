package io.mszymanski.orknux.mobile.chat

import io.mszymanski.orknux.mobile.design.ProviderMark
import io.mszymanski.orknux.mobile.group.GroupListViewModel
import io.mszymanski.orknux.mobile.group.GroupChat
import io.mszymanski.orknux.mobile.group.ChannelsTab
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.InitialsTile
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.shell.Perspective
import io.mszymanski.orknux.mobile.shell.PerspectiveMenu
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SecondaryButton
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.design.TextDialog
import io.mszymanski.orknux.mobile.design.UserAvatar
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun ChatListScreen(
    model: ChatListViewModel,
    userName: String?,
    onOpen: (workspaceId: String, chatId: String) -> Unit,
    onNew: (workspaceId: String) -> Unit,
    onOptions: () -> Unit,
    onSignOut: () -> Unit,
    onPerspective: (Perspective) -> Unit,
    /** The channels beside the chats; null where the server has them switched off. */
    groups: GroupListViewModel? = null,
    me: String? = null,
    onOpenGroup: (GroupChat) -> Unit = {},
    /** Where a notification's link goes: a chat, a channel, a task or an issue; false where the app has no such screen. */
    onRoute: (String) -> Boolean = { false },
) {
    val state by model.state.collectAsState()
    val groupState = groups?.state?.collectAsState()?.value
    val channelsOffered = groups != null && groupState?.off != true
    val tabs = listOfNotNull("Chats", "Channels".takeIf { channelsOffered }, "Notifications".takeIf { state.since180 })
    var chosenTab by rememberSaveable { mutableStateOf("Chats") }
    val tab = chosenTab.takeIf { it in tabs } ?: "Chats"
    val onChannels = tab == "Channels"
    val onNotes = tab == "Notifications"
    LaunchedEffect(onNotes) { if (onNotes) model.loadNotes() }
    LaunchedEffect(state.workspace?.id) { groups?.show(state.workspace?.id) }
    var query by rememberSaveable { mutableStateOf("") }
    var acting by remember { mutableStateOf<ChatSession?>(null) }
    var renaming by remember { mutableStateOf<ChatSession?>(null) }
    var deleting by remember { mutableStateOf<ChatSession?>(null) }
    var signingOut by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        model.refresh()
        groups?.refresh()
        val looking = scope.launch { model.keepFresh() }
        onPauseOrDispose { looking.cancel() }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PerspectiveMenu("chat", state.workspace, state.workspaces, model::chooseWorkspace, onPerspective)
            Spacer(Modifier.weight(1f))
            UserMenu(userName, onOptions) { signingOut = true }
        }
        HorizontalDivider(color = Ork.border)

        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (tabs.size > 1) {
                Tabs(tabs, tabs.indexOf(tab)) { chosenTab = tabs[it] }
            }
            if (onNotes) {
                NoteFilter(state, model)
            } else if (!onChannels) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("User chats", Modifier.weight(1f))
                    PrimaryButton("+ New", { state.workspace?.let { onNew(it.id) } }, enabled = state.workspace != null, compact = true)
                }
            }
            if (!onNotes) OrkField(query, { query = it }, if (onChannels) "Search channels…" else "Search chats…", leading = OrkIcons.Search)
            state.error?.let { Banner(it) }
        }

        if (onNotes) {
            PullToRefreshBox(false, model::loadNotes, Modifier.weight(1f)) {
                Notes(state) { note ->
                    model.readNote(note)
                    note.link?.let { link -> io.mszymanski.orknux.mobile.notify.Bell.linkRoute(note.workspaceId, link) }?.let(onRoute)
                }
            }
        } else if (onChannels && groups != null) {
            ChannelsTab(groups, query, me, onOpenGroup, Modifier.weight(1f))
        } else PullToRefreshBox(state.refreshing, model::refresh, Modifier.weight(1f)) {
            val chats = state.chats
            val found = chats?.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }.orEmpty()
            when {
                chats == null && state.error == null -> Centred("Loading…")
                state.noWorkspaces -> Centred("You are not in a workspace yet.")
                chats != null && chats.isEmpty() -> Centred("No chats yet. Start one with + New.")
                chats != null && found.isEmpty() -> Centred("No chat is called that.")
                else -> ChatRows(found, state.answering, onOpen = { onOpen(it.workspaceId, it.id) }, onAct = { acting = it })
            }
        }
    }

    acting?.let { chat ->
        ChatActions(
            chat,
            onDismiss = { acting = null },
            onPin = { model.setPinned(chat, !chat.pinned); acting = null },
            onRename = { renaming = chat; acting = null },
            onDelete = { deleting = chat; acting = null },
        )
    }
    renaming?.let { chat ->
        TextDialog("Rename chat", chat.title, "Rename", { model.rename(chat, it); renaming = null }, { renaming = null })
    }
    deleting?.let { chat ->
        ConfirmDialog(
            "Delete this chat?",
            "\"${chat.title}\" and everything said in it goes for good.",
            "Delete",
            onConfirm = { model.delete(chat); deleting = null },
            onDismiss = { deleting = null },
        )
    }
    if (signingOut) {
        ConfirmDialog(
            "Sign out?",
            "Your chats stay on the server.",
            "Sign out",
            danger = false,
            onConfirm = { signingOut = false; onSignOut() },
            onDismiss = { signingOut = false },
        )
    }
}

@Composable
private fun Centred(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        LazyColumn { item { Text(text, style = MaterialTheme.typography.bodyMedium, color = Ork.textSecondary, textAlign = TextAlign.Center) } }
    }
}

@Composable
private fun ChatRows(chats: List<ChatSession>, answering: Set<String>, onOpen: (ChatSession) -> Unit, onAct: (ChatSession) -> Unit) {
    val pinned = chats.filter { it.pinned }
    val recent = chats.filterNot { it.pinned }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 32.dp)) {
        if (pinned.isNotEmpty()) {
            item { SectionLabel("Pinned", Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp)) }
            items(pinned, key = { it.id }) { ChatRow(it, it.id in answering, onOpen, onAct) }
        }
        if (recent.isNotEmpty()) {
            item { SectionLabel("Recent", Modifier.padding(start = 8.dp, top = if (pinned.isEmpty()) 4.dp else 16.dp, bottom = 8.dp)) }
            items(recent, key = { it.id }) { ChatRow(it, it.id in answering, onOpen, onAct) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(chat: ChatSession, answering: Boolean, onOpen: (ChatSession) -> Unit, onAct: (ChatSession) -> Unit) {
    val unread = chat.unreadCount > 0
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius8))
            .combinedClickable(onClick = { onOpen(chat) }, onLongClick = { onAct(chat) })
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                chat.title.ifBlank { "New chat" },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal),
                color = if (unread) Ork.textPrimary else Ork.textBody,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val by = listOfNotNull(chat.answeredBy, if (answering) "Answering…" else whenLine(chat.lastMessageAt ?: chat.createdAt)).joinToString(" · ")
            if (by.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (answering) AnsweringDot() else ProviderMark(chat.providerType, size = 12.dp, tint = Ork.textMuted)
                    Text(by, style = MaterialTheme.typography.bodySmall, color = if (answering) Ork.accent else Ork.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (unread) UnreadPill(chat.unreadCount)
    }
}

@Composable
private fun UnreadPill(count: Int) {
    Box(
        Modifier.size(22.dp).background(Ork.unreadBg, RoundedCornerShape(99.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (count > 9) "9+" else count.toString(), style = MaterialTheme.typography.labelSmall, color = Ork.unreadFg)
    }
}

@Composable
private fun UserMenu(userName: String?, onOptions: () -> Unit, onSignOut: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clip(RoundedCornerShape(Ork.radius8)).clickable { open = true }.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (userName != null) Text(userName, style = MaterialTheme.typography.labelMedium, color = Ork.textSecondary, maxLines = 1)
            UserAvatar(userName)
        }
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            DropdownMenuItem(text = { Text("Preferences") }, onClick = { open = false; onOptions() })
            DropdownMenuItem(
                text = { Text("Sign out") },
                leadingIcon = { Icon(OrkIcons.LogOut, null, Modifier.size(18.dp), tint = Ork.textSecondary) },
                onClick = { open = false; onSignOut() },
            )
        }
    }
}

@Composable
private fun ChatActions(chat: ChatSession, onDismiss: () -> Unit, onPin: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ork.surface,
        title = { Text(chat.title.ifBlank { "New chat" }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(if (chat.pinned) "Unpin" else "Pin", onPin, Modifier.fillMaxWidth())
                SecondaryButton("Rename", onRename, Modifier.fillMaxWidth())
                SecondaryButton("Delete", onDelete, Modifier.fillMaxWidth(), color = Ork.danger)
            }
        },
        confirmButton = {},
    )
}

private val TIME = DateTimeFormatter.ofPattern("MMM d, HH:mm")

/** An ISO-8601 instant in this device's zone, or null for one that is not. */
/** A chat an agent is answering now: a dot that breathes, as the web's list marks it. */
@Composable
private fun AnsweringDot() {
    val breath = androidx.compose.animation.core.rememberInfiniteTransition(label = "answering")
    val alpha by breath.animateFloat(
        0.35f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(700), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "answering",
    )
    Box(Modifier.padding(2.dp).size(8.dp).graphicsLayer { this.alpha = alpha }.background(Ork.accent, RoundedCornerShape(99.dp)))
}

/** All or only the unread, and marking them read, over the notifications. */
@Composable
private fun NoteFilter(state: ChatListState, model: ChatListViewModel) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        io.mszymanski.orknux.mobile.issue.FilterChip("All", !state.unreadOnly) { model.showUnreadOnly(false) }
        io.mszymanski.orknux.mobile.issue.FilterChip("Unread", state.unreadOnly) { model.showUnreadOnly(true) }
        Spacer(Modifier.weight(1f))
        if (state.notes?.any { it.unread } == true) {
            androidx.compose.material3.TextButton(model::readAllNotes) { Text("Mark all as read", color = Ork.accent, style = MaterialTheme.typography.labelLarge) }
        }
    }
    state.notesError?.let { Banner(it) }
}

@Composable
private fun Notes(state: ChatListState, onOpen: (io.mszymanski.orknux.mobile.notify.BellItem) -> Unit) {
    val shown = state.notes?.filter { !state.unreadOnly || it.unread }
    when {
        shown == null -> Centred("Loading…")
        shown.isEmpty() -> Centred(if (state.unreadOnly) "No unread notifications." else "No notifications from chats or channels.")
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 32.dp)) {
            items(shown, key = { it.id }) { note ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius8)).clickable { onOpen(note) }.padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.padding(top = 6.dp).size(8.dp).background(if (note.unread) Ork.accent else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(99.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                note.actor, Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (note.unread) FontWeight.SemiBold else FontWeight.Normal),
                                color = if (note.unread) Ork.textPrimary else Ork.textBody, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            whenLine(note.at)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
                        }
                        note.says?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

fun whenLine(iso: String?): String? =
    iso?.let { runCatching { TIME.format(Instant.parse(it).atZone(ZoneId.systemDefault())) }.getOrNull() }

/** Two or more views of one list, as segments under the bar. */
@Composable
private fun Tabs(labels: List<String>, chosen: Int, onChoose: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius8)).background(Ork.surfaceRaised).border(1.dp, Ork.border, RoundedCornerShape(Ork.radius8)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val on = index == chosen
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(Ork.radius6)).background(if (on) Ork.surfaceHover else Ork.surfaceRaised)
                    .clickable { onChoose(index) }.padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) Ork.textPrimary else Ork.textSecondary)
            }
        }
    }
}
