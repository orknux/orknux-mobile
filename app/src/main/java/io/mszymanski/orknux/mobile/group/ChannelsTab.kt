package io.mszymanski.orknux.mobile.group

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.mszymanski.orknux.mobile.chat.whenLine
import io.mszymanski.orknux.mobile.design.AgentFace
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.SecondaryButton
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.design.UserAvatar

/** The chat list's Channels: the workspace's channels, then the reader's direct conversations, as the web's sidebar lists them. */
@Composable
fun ChannelsTab(model: GroupListViewModel, query: String, me: String?, onOpen: (GroupChat) -> Unit, modifier: Modifier = Modifier) {
    val state by model.state.collectAsState()
    var creating by rememberSaveable { mutableStateOf(false) }
    var messaging by rememberSaveable { mutableStateOf(false) }
    val wanted = query.trim()
    fun matches(one: GroupChat) = wanted.isEmpty() || one.title.contains(wanted, ignoreCase = true)

    Column(modifier) {
        state.error?.let { Banner(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).clickable { model.dismissError() }) }
        PullToRefreshBox(state.refreshing, model::refresh, Modifier.weight(1f)) {
            val channels = state.channels
            if (channels == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (state.error == null) Text("Loading…", color = Ork.textSecondary)
                }
                return@PullToRefreshBox
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 32.dp)) {
                item {
                    Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Channels", Modifier.weight(1f))
                        SecondaryButton("+ New channel", { creating = true; model.loadCandidates() }, compact = true)
                    }
                }
                val shown = channels.filter(::matches)
                if (shown.isEmpty()) item { Empty(if (channels.isEmpty()) "No channels yet." else "No channel is called that.") }
                items(shown, key = { "c" + it.id }) { GroupRow(it, me, onOpen) }
                item {
                    Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionLabel("Direct", Modifier.weight(1f))
                        SecondaryButton("+ Message someone", { messaging = true; model.loadCandidates() }, compact = true)
                    }
                }
                val directs = state.directs.filter(::matches)
                if (directs.isEmpty()) item { Empty(if (state.directs.isEmpty()) "No direct conversations yet." else "Nobody is called that.") }
                items(directs, key = { "d" + it.id }) { GroupRow(it, me, onOpen) }
            }
        }
    }

    if (creating) NewChannelSheet(state, me, onCreate = { title, people, agents -> model.create(title, people, agents) { creating = false; onOpen(it) } }, onDismiss = { creating = false })
    if (messaging) PeopleSheet(state, me, onPick = { person -> model.message(person.username) { messaging = false; onOpen(it) } }, onDismiss = { messaging = false })
}

@Composable
private fun Empty(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = Ork.textMuted)
}

@Composable
private fun GroupRow(group: GroupChat, me: String?, onOpen: (GroupChat) -> Unit) {
    val unread = group.unreadCount > 0
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius8)).clickable { onOpen(group) }.padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (group.direct) {
            UserAvatar(group.title, 30.dp)
        } else {
            Box(Modifier.size(30.dp).clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised), contentAlignment = Alignment.Center) {
                Icon(GroupIcons.Hash, null, Modifier.size(15.dp), tint = Ork.textSecondary)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                group.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal),
                color = if (unread) Ork.textPrimary else Ork.textBody,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val by = listOfNotNull(Groups.subtitle(group), whenLine(group.lastMessageAt ?: group.createdAt)).joinToString(" · ")
            Text(by, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (unread) {
            Box(Modifier.size(22.dp).background(Ork.unreadBg, CircleShape), contentAlignment = Alignment.Center) {
                Text(if (group.unreadCount > 9) "9+" else group.unreadCount.toString(), style = MaterialTheme.typography.labelSmall, color = Ork.unreadFg)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewChannelSheet(state: GroupListState, me: String?, onCreate: (String, List<String>, Map<String, String>) -> Unit, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    val people = remember { mutableStateMapOf<String, Boolean>() }
    val agents = remember { mutableStateMapOf<String, String>() }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text("New channel", style = MaterialTheme.typography.titleMedium)
                Text(
                    "A conversation with several people and agents. Name somebody with @ to have them answer.",
                    Modifier.padding(top = 4.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = Ork.textSecondary,
                )
                OrkField(title, { title = it }, "Release planning", singleLine = true)
                SectionLabel("People", Modifier.padding(top = 16.dp, bottom = 4.dp))
            }
            // The reader is in it by starting it.
            val candidates = state.people?.filter { it.username != me }
            when {
                candidates == null -> item { Empty("Loading…") }
                candidates.isEmpty() -> item { Empty("Nobody else can open this workspace.") }
                else -> items(candidates, key = { "p" + it.username }) { person ->
                    PickRow(person.name, "@${person.username}", people[person.username] == true, { UserAvatar(person.name, 28.dp) }) {
                        people[person.username] = !(people[person.username] ?: false)
                    }
                }
            }
            item { SectionLabel("Agents", Modifier.padding(top = 16.dp, bottom = 4.dp)) }
            if (state.agents.isEmpty() && candidates != null) item { Empty("This workspace has no agent that can answer.") }
            items(state.agents, key = { "a" + it.id }) { agent ->
                val replies = agents[agent.id]
                Column {
                    PickRow(agent.name, null, replies != null, { AgentFace(null, 28.dp) }) {
                        if (replies == null) agents[agent.id] = "MENTIONED" else agents.remove(agent.id)
                    }
                    if (replies != null) RepliesChoice(replies) { agents[agent.id] = it }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    SecondaryButton("Cancel", onDismiss)
                    PrimaryButton(
                        "Create",
                        { onCreate(title, people.filterValues { it }.keys.toList(), agents.toMap()) },
                        enabled = title.isNotBlank(),
                    )
                }
            }
        }
    }
}

@Composable
private fun RepliesChoice(replies: String, onChoose: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(start = 50.dp, bottom = 6.dp)) {
        Text(
            "When it replies: ${if (replies == "JUDGES") "When it judges it should" else "When mentioned"} ▾",
            Modifier.clip(RoundedCornerShape(Ork.radius4)).clickable { open = true }.padding(vertical = 2.dp),
            style = MonoLabel,
            color = Ork.textSecondary,
        )
        DropdownMenu(open, { open = false }, containerColor = Ork.surfaceRaised) {
            DropdownMenuItem(text = { Text("When mentioned") }, onClick = { open = false; onChoose("MENTIONED") })
            DropdownMenuItem(text = { Text("When it judges it should") }, onClick = { open = false; onChoose("JUDGES") })
        }
    }
}

@Composable
private fun PickRow(name: String, hint: String?, checked: Boolean, face: @Composable () -> Unit, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable(onClick = onToggle).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        face()
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            hint?.let { Text(it, style = MonoLabel, color = Ork.textMuted) }
        }
        Checkbox(checked, { onToggle() }, colors = CheckboxDefaults.colors(checkedColor = Ork.accent, uncheckedColor = Ork.textMuted))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeopleSheet(state: GroupListState, me: String?, onPick: (GroupPerson) -> Unit, onDismiss: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Message someone", style = MaterialTheme.typography.titleMedium)
            Text(
                "A conversation only the two of you read; the one already there opens if you have one.",
                Modifier.padding(top = 4.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = Ork.textSecondary,
            )
            OrkField(search, { search = it }, "Find a person…", singleLine = true)
            val people = state.people?.filter { it.username != me }?.filter {
                search.isBlank() || it.name.contains(search.trim(), true) || it.username.contains(search.trim(), true)
            }
            LazyColumn(Modifier.padding(top = 8.dp)) {
                when {
                    people == null -> item { Empty("Loading…") }
                    people.isEmpty() -> item {
                        Text(
                            if (state.people.isNullOrEmpty()) "Nobody else can open this workspace." else "Nobody is called that.",
                            Modifier.fillMaxWidth().padding(16.dp),
                            textAlign = TextAlign.Center,
                            color = Ork.textMuted,
                        )
                    }
                    else -> items(people, key = { it.username }) { person ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable { onPick(person) }.padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            UserAvatar(person.name, 30.dp)
                            Column {
                                Text(person.name, style = MaterialTheme.typography.bodyMedium)
                                Text("@${person.username}", style = MonoLabel, color = Ork.textMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}
