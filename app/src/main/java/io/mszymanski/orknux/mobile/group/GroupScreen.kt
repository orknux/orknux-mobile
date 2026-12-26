package io.mszymanski.orknux.mobile.group

import io.mszymanski.orknux.mobile.design.UnreadDivider
import io.mszymanski.orknux.mobile.design.showUnreadFromTop
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.mszymanski.orknux.mobile.chat.MarkdownText
import io.mszymanski.orknux.mobile.chat.whenLine
import io.mszymanski.orknux.mobile.design.AgentFace
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.ConfirmDialog
import io.mszymanski.orknux.mobile.design.IconPath
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.SectionLabel
import io.mszymanski.orknux.mobile.design.TextDialog
import io.mszymanski.orknux.mobile.design.UserAvatar
import io.mszymanski.orknux.mobile.design.orkIcon
import io.mszymanski.orknux.mobile.issue.MentionField

/** The few icons channels draw that the web's asset set gives the app no file for (Lucide, ISC). */
internal object GroupIcons {
    val Users: ImageVector by lazy {
        orkIcon(
            "Users", 24f,
            IconPath("M16 21v-2a4 4 0 0 0 -4 -4H6a4 4 0 0 0 -4 4v2", true, 2f, false),
            IconPath("M5 7a4 4 0 1 0 8 0a4 4 0 1 0 -8 0", true, 2f, false),
            IconPath("M22 21v-2a4 4 0 0 0 -3 -3.87", true, 2f, false),
            IconPath("M16 3.13a4 4 0 0 1 0 7.75", true, 2f, false),
        )
    }
    val Smile: ImageVector by lazy {
        orkIcon(
            "Smile", 24f,
            IconPath("M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0", true, 2f, false),
            IconPath("M8 14s1.5 2 4 2 4 -2 4 -2", true, 2f, false),
            IconPath("M9 9h0.01", true, 2.5f, false),
            IconPath("M15 9h0.01", true, 2.5f, false),
        )
    }
    val Reply: ImageVector by lazy {
        orkIcon("Reply", 24f, IconPath("M9 17l-5-5 5-5", true, 2f, false), IconPath("M20 18v-2a4 4 0 0 0-4-4H4", true, 2f, false))
    }
    val Thread: ImageVector by lazy {
        orkIcon("MessagesSquare", 24f, IconPath("M14 9a2 2 0 0 1-2 2H6l-4 4V4a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2z", true, 2f, false), IconPath("M18 9h2a2 2 0 0 1 2 2v11l-4-4h-6a2 2 0 0 1-2-2v-1", true, 2f, false))
    }
    val Hash: ImageVector by lazy {
        orkIcon("Hash", 24f, IconPath("M4 9h16M4 15h16M10 3 8 21M16 3l-2 18", true, 2f, false))
    }
}

@Composable
fun GroupScreen(
    model: GroupViewModel,
    client: io.mszymanski.orknux.mobile.core.OrknuxClient,
    listenOf: () -> io.mszymanski.orknux.mobile.voice.SpeechEngine = { io.mszymanski.orknux.mobile.voice.SpeechEngine.SERVER },
    onBack: () -> Unit,
) {
    val base = client.base
    val state by model.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val opener = remember(client) { io.mszymanski.orknux.mobile.chat.AttachmentOpener(context, client, scope) { problem = it } }
    // Dictation, as in a chat: the workspace's transcription model, or the phone's where it has none or it was chosen.
    val workspaceId = state.group?.workspaceId
    var workspace by remember { mutableStateOf<io.mszymanski.orknux.mobile.chat.Workspace?>(null) }
    LaunchedEffect(client, workspaceId) {
        if (workspaceId != null) runCatching { io.mszymanski.orknux.mobile.chat.ChatApi(client).workspace(workspaceId) }.onSuccess { workspace = it }
    }
    val listen: (suspend (ByteArray) -> String)? = remember(client, workspace, workspaceId) {
        val loaded = workspace ?: return@remember null
        val onPhone = listenOf() == io.mszymanski.orknux.mobile.voice.SpeechEngine.DEVICE ||
            (!loaded.canListen && io.mszymanski.orknux.mobile.voice.DeviceTranscriber.isAvailable(context))
        when {
            onPhone -> { val ears = io.mszymanski.orknux.mobile.voice.DeviceTranscriber(context); { wav: ByteArray -> ears.transcribe(wav) } }
            loaded.canListen -> { val speech = io.mszymanski.orknux.mobile.voice.SpeechApi(client, loaded.id); { wav: ByteArray -> speech.transcribe(wav) } }
            else -> null
        }
    }
    val pickFiles = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach { uri ->
            val resolver = context.contentResolver
            val bytes = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            if (bytes == null) problem = "That file could not be read."
            else model.attach(io.mszymanski.orknux.mobile.chat.displayName(context, uri), resolver.getType(uri) ?: "application/octet-stream", bytes, uri.toString())
        }
    }
    var searching by rememberSaveable { mutableStateOf(false) }
    var jumpTo by remember { mutableStateOf<Int?>(null) }
    androidx.activity.compose.BackHandler(state.thread != null || searching) {
        if (state.thread != null) model.openThread(null) else { searching = false; model.search("") }
    }
    LifecycleResumeEffect(Unit) {
        model.resume()
        onPauseOrDispose { model.pause() }
    }
    LaunchedEffect(state.gone) { if (state.gone) onBack() }

    var members by rememberSaveable { mutableStateOf(false) }
    var reacting by remember { mutableStateOf<GroupMessage?>(null) }
    var seenBy by remember { mutableStateOf<List<GroupRead>?>(null) }
    val group = state.group
    val thread = state.thread

    androidx.compose.runtime.CompositionLocalProvider(io.mszymanski.orknux.mobile.chat.LocalAttachmentOpener provides opener) {
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().background(Ork.surface).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OrkIconButton(OrkIcons.ArrowLeft, "Back", onBack)
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (group?.direct == false) Icon(GroupIcons.Hash, null, Modifier.size(15.dp), tint = Ork.textMuted)
                    Text(group?.title ?: "Channel", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                group?.let { Text(Groups.subtitle(it), style = TextStyle(fontSize = 12.sp), color = Ork.textSecondary) }
            }
            if (group != null && state.since180) OrkIconButton(OrkIcons.Search, "Search in channel", { searching = !searching; if (!searching) model.search("") })
            if (group != null) OrkIconButton(GroupIcons.Users, "Members", { members = true; model.loadCandidates() })
        }
        HorizontalDivider(color = Ork.border)
        if (searching) {
            SearchPanel(state, base, Modifier.weight(1f).background(Ork.readingVeil), model::search) { hit ->
                searching = false
                model.search("")
                if (hit.parentIndex != null) model.openThread(hit.parentIndex) else { model.openThread(null); jumpTo = hit.index }
            }
        } else if (thread != null) {
            Row(Modifier.fillMaxWidth().background(Ork.surface).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Thread", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                OrkIconButton(OrkIcons.Close, "Close thread", { model.openThread(null) })
            }
            HorizontalDivider(color = Ork.border)
            ThreadTranscript(state, base, Modifier.weight(1f).background(Ork.readingVeil), model::react, { reacting = it }, { seenBy = it }, model::attachmentUrl)
        } else {
            Transcript(
                state, base, Modifier.weight(1f).background(Ork.readingVeil), model::react, { reacting = it }, { seenBy = it },
                model::attachmentUrl, onThread = model::openThread, jumpTo = jumpTo, onJumped = { jumpTo = null },
            )
        }

        (state.error ?: problem)?.let { Banner(it, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp).clickable { model.dismissError(); problem = null }) }
        Activity(state, model::stop)
        if (group != null && !searching) {
            Composer(
                group, state, model::mentionable,
                placeholder = if (thread != null) "Reply in thread" else if (group.direct) "Write to ${group.title}" else "Write to the channel - @ names somebody",
                onAttach = if (state.since180) ({ pickFiles.launch("*/*") }) else null,
                onUnattach = model::unattach,
                listen = listen,
                onTrouble = { problem = it },
                onCancelQuote = { model.quote(null) },
                onSend = { text, done -> model.send(text, thread, done) },
            )
        }
    }
    }

    if (members && group != null) {
        MembersSheet(state, group, model, onDismiss = { members = false })
    }
    reacting?.let { message ->
        ReactionSheet(
            message, state.since170,
            onReact = { model.react(message.index, it); reacting = null },
            onQuote = if (state.since180) ({ model.quote(message); reacting = null }) else null,
            onThread = if (state.since180 && group?.direct == false && !message.inThread && thread == null) ({ model.openThread(message.index); reacting = null }) else null,
            onDismiss = { reacting = null },
        )
    }
    seenBy?.let { reads ->
        ConfirmDialog(
            "Seen by",
            reads.joinToString("\n") { if (it.kind == "PERSON" && it.username == state.me) "You" else it.name },
            "Close",
            danger = false,
            onConfirm = { seenBy = null },
            onDismiss = { seenBy = null },
        )
    }
}

@Composable
private fun Transcript(
    state: GroupState,
    base: String,
    modifier: Modifier,
    onReact: (Int, String) -> Unit,
    onHold: (GroupMessage) -> Unit,
    onSeen: (List<GroupRead>) -> Unit,
    attachmentUrl: (String) -> String,
    onThread: (Int) -> Unit,
    jumpTo: Int?,
    onJumped: () -> Unit,
) {
    val group = state.group
    val lines = state.lines
    val list = rememberLazyListState()
    // Opened at the newest line, and kept there while something new comes in to somebody already reading the end.
    // Anchored at the bottom, as a conversation is: lines that grow once their markdown is laid out push upward, not
    // past the end. A new line is followed to where the reader already was at the end.
    //
    // Opened with messages unread: at the first of them, rather than at the end, once a visit.
    val unreadAt = lines.asReversed().indexOfFirst { it is GroupLine.Unread }.takeIf { it >= 0 }
    var unreadShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(lines.lastOrNull()?.key) {
        val mine = (lines.lastOrNull() as? GroupLine.Said)?.message?.let { it.username != null && it.username == state.me } == true
        // To the end for what the reader has just said, wherever they were; for the rest only if they were there.
        if ((unreadAt == null || unreadShown) && (mine || list.firstVisibleItemIndex <= 1)) list.animateScrollToItem(0)
    }
    LaunchedEffect(unreadAt != null) {
        if (unreadAt != null && !unreadShown) {
            unreadShown = true
            list.showUnreadFromTop(unreadAt)
        }
    }
    val byMember = remember(group) {
        group?.members.orEmpty().associateBy { if (it.agent) "a:${it.agentId}" else "p:${it.username}" }
    }
    val mentions = remember(group) { Groups.mentionWords(group) }
    var quoteJump by remember { mutableStateOf<Int?>(null) }
    val jumpToQuote: (Int) -> Unit = { quoteJump = it }
    LaunchedEffect(quoteJump) {
        val wanted = quoteJump ?: return@LaunchedEffect
        val at = lines.asReversed().indexOfFirst { it is GroupLine.Said && it.message.index == wanted }
        if (at >= 0) list.animateScrollToItem(at)
        quoteJump = null
    }
    // A search hit or a quote's original: scrolled to, in a list counted from the bottom.
    LaunchedEffect(jumpTo, lines.size) {
        val wanted = jumpTo ?: return@LaunchedEffect
        val at = lines.asReversed().indexOfFirst { it is GroupLine.Said && it.message.index == wanted }
        if (at >= 0) {
            list.scrollToItem(at)
            onJumped()
        }
    }
    val seen = state.seen
    Box(modifier) {
        when {
            state.loading && lines.isEmpty() -> Centred("Loading…")
            group != null && state.messages.isEmpty() && state.notices.isEmpty() -> Centred(
                if (group.direct) "Nothing has been said yet. Whatever you write here only ${group.title} reads."
                else "Nothing has been said yet. Name an agent with @ to have it answer.",
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(), list,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
            ) {
                items(lines.asReversed(), key = { it.key }) { line ->
                    when (line) {
                        is GroupLine.Happened -> NoticeLine(line.notice)
                        is GroupLine.Unread -> UnreadDivider(line.count)
                        is GroupLine.Noted -> Text(
                            line.text,
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = Ork.textMuted,
                        )
                        is GroupLine.Said -> {
                            val message = line.message
                            val author = byMember[if (message.agentId != null) "a:${message.agentId}" else "p:${message.username}"]
                            MessageRow(
                                message, author, mine = message.username != null && message.username == state.me, me = state.me,
                                base = base, workspace = group?.workspaceId, mentions = mentions, reactable = state.since170,
                                seen = seen[message.index].orEmpty(),
                                onReact = { onReact(message.index, it) }, onHold = { onHold(message) }, onSeen = onSeen,
                                attachmentUrl = attachmentUrl,
                                onThread = if (message.replyCount > 0) ({ onThread(message.index) }) else null,
                                onQuote = { index -> if (state.messages.firstOrNull { it.index == index }?.inThread == false) jumpToQuote(index) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Centred(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Ork.textSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
private fun NoticeLine(notice: GroupNotice) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            listOfNotNull(Groups.sentence(notice), whenLine(notice.at)).joinToString("  ·  "),
            style = MaterialTheme.typography.bodySmall,
            color = Ork.textMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    message: GroupMessage,
    author: GroupMember?,
    mine: Boolean,
    me: String,
    base: String,
    workspace: String?,
    mentions: List<String>,
    reactable: Boolean,
    seen: List<GroupRead>,
    onReact: (String) -> Unit,
    onHold: () -> Unit,
    onSeen: (List<GroupRead>) -> Unit,
    attachmentUrl: (String) -> String,
    onThread: (() -> Unit)? = null,
    onQuote: (Int) -> Unit = {},
) {
    val hold = Modifier.combinedClickable(onClick = {}, onLongClick = onHold)
    if (mine) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            message.quote?.let { QuoteCard(it, Modifier.widthIn(max = 320.dp)) { onQuote(it.index) } }
            if (message.attachments.isNotEmpty()) io.mszymanski.orknux.mobile.chat.AttachmentRow(message.attachments, attachmentUrl)
            if (message.content.isNotBlank()) SelectionContainer {
                Text(
                    message.content,
                    hold.widthIn(max = 320.dp)
                        .background(Ork.accent, RoundedCornerShape(topStart = 12.dp, topEnd = 4.dp, bottomStart = 12.dp, bottomEnd = 12.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                    color = Ork.onAccent,
                )
            }
            Reactions(message, me, reactable, Alignment.End, onReact, onHold)
            onThread?.let { ThreadLink(message.replyCount, it) }
            Seen(seen, me, Alignment.End, onSeen)
        }
        return
    }
    // A message naming the reader is set apart, as the web marks one meant for them; @all and @online that reached them too.
    val forMe = Groups.names(message.content, me) || message.reached.any { it.kind == "PERSON" && it.username == me }
    Row(
        Modifier.fillMaxWidth()
            .then(
                if (forMe) {
                    Modifier.background(Ork.amberSoft, RoundedCornerShape(Ork.radius6))
                        .border(1.dp, Ork.amber.copy(alpha = 0.6f), RoundedCornerShape(Ork.radius6))
                } else Modifier,
            )
            .then(hold)
            .padding(if (forMe) 8.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (author?.agent == true || message.agentId != null) AgentFace(author?.providerType, 28.dp) else UserAvatar(message.authorName, 28.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message.authorName, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = Ork.textPrimary)
                whenLine(message.at)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
            }
            message.quote?.let { QuoteCard(it) { onQuote(it.index) } }
            if (message.content.isNotBlank()) MarkdownText(message.content, base, workspace = workspace, mentions = mentions, mine = me)
            if (message.attachments.isNotEmpty()) io.mszymanski.orknux.mobile.chat.AttachmentRow(message.attachments, attachmentUrl)
            Reactions(message, me, reactable, Alignment.Start, onReact, onHold)
            onThread?.let { ThreadLink(message.replyCount, it) }
            Seen(seen, me, Alignment.Start, onSeen)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Reactions(message: GroupMessage, me: String, reactable: Boolean, alignment: Alignment.Horizontal, onReact: (String) -> Unit, onMore: () -> Unit) {
    val chips = Groups.chips(message.reactions, me)
    if (chips.isEmpty()) return
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, alignment), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        chips.forEach { chip ->
            Row(
                Modifier.clip(RoundedCornerShape(99.dp))
                    .background(if (chip.mine) Ork.accentSoft else Ork.surfaceRaised)
                    .border(1.dp, if (chip.mine) Ork.accent.copy(alpha = 0.5f) else Ork.border, RoundedCornerShape(99.dp))
                    .clickable(enabled = reactable) { onReact(chip.emoji) }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(chip.emoji, fontSize = 14.sp)
                Text(chip.count.toString(), style = MaterialTheme.typography.labelMedium, color = if (chip.mine) Ork.accent else Ork.textSecondary)
            }
        }
        if (reactable) {
            Box(
                Modifier.clip(RoundedCornerShape(99.dp)).border(1.dp, Ork.border, RoundedCornerShape(99.dp)).clickable(onClick = onMore)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) { Icon(GroupIcons.Smile, "Add a reaction", Modifier.size(14.dp), tint = Ork.textMuted) }
        }
    }
}

@Composable
private fun Seen(reads: List<GroupRead>, me: String, alignment: Alignment.Horizontal, onSeen: (List<GroupRead>) -> Unit) {
    if (reads.isEmpty()) return
    Column(Modifier.fillMaxWidth(), horizontalAlignment = alignment) {
        Row(
            Modifier.clip(RoundedCornerShape(Ork.radius4)).clickable { onSeen(reads) }.padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(OrkIcons.Eye, "Seen by ${reads.size}", Modifier.size(13.dp), tint = Ork.textMuted)
            val names = reads.map { if (it.kind == "PERSON" && it.username == me) "You" else it.name }
            Text(
                if (names.size <= 2) names.joinToString(", ") else "${names.take(2).joinToString(", ")} +${names.size - 2}",
                style = MaterialTheme.typography.labelSmall,
                color = Ork.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Who is reading, working or waiting to answer, as the web's line above the composer says it. */
@Composable
private fun Activity(state: GroupState, onStop: (String) -> Unit) {
    val reading = state.reading?.takeUnless { r -> state.working.any { it.agentId == r.agentId } }
    if (reading == null && state.working.isEmpty() && state.queued.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        reading?.let { Text("${it.name} is reading…", style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary) }
        state.working.forEach { one ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${one.name} is working…", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Ork.accent)
                TextButton({ onStop(one.agentId) }) { Text("Stop", color = Ork.danger) }
            }
        }
        state.queued.forEach { Text("${it.name} is waiting to answer", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
    }
}

@Composable
private fun Composer(
    group: GroupChat,
    state: GroupState,
    find: (String) -> List<io.mszymanski.orknux.mobile.issue.Assignee>,
    placeholder: String,
    onAttach: (() -> Unit)?,
    onUnattach: (String) -> Unit,
    onCancelQuote: () -> Unit,
    onSend: (String, () -> Unit) -> Unit,
    listen: (suspend (ByteArray) -> String)? = null,
    onTrouble: (String) -> Unit = {},
) {
    var field by rememberSaveable(group.id, state.thread, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val latestListen by androidx.compose.runtime.rememberUpdatedState(listen)
    val latestTrouble by androidx.compose.runtime.rememberUpdatedState(onTrouble)
    val dictation = remember(group.id, state.thread) {
        io.mszymanski.orknux.mobile.voice.Dictation(
            scope,
            io.mszymanski.orknux.mobile.voice.AndroidMicrophone(),
            io.mszymanski.orknux.mobile.voice.VoiceTuning.of(null),
            { wav -> latestListen?.invoke(wav).orEmpty() },
            onText = { heard ->
                val words = if (field.text.isBlank()) heard else field.text.trimEnd() + " " + heard
                field = TextFieldValue(words, androidx.compose.ui.text.TextRange(words.length))
            },
            onTrouble = { latestTrouble(it) },
        )
    }
    androidx.compose.runtime.DisposableEffect(dictation) { onDispose { dictation.cancel() } }
    val dictating by dictation.state.collectAsState()
    val askForMicrophone = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) dictation.press() else onTrouble("Dictation needs the microphone. Allow it in the phone's settings.")
    }
    val busy = state.sending || state.uploading
    Column(Modifier.background(Ork.surface)) {
        HorizontalDivider(color = Ork.border)
        state.quoting?.let { quoted ->
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Replying to ${quoted.authorName}", style = MaterialTheme.typography.labelMedium, color = Ork.accent)
                    Text(Groups.quoted(quoted.content), style = MaterialTheme.typography.bodySmall, color = Ork.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OrkIconButton(OrkIcons.Close, "Cancel reply", onCancelQuote)
            }
        }
        if (state.pending.isNotEmpty() || state.uploading) {
            androidx.compose.foundation.lazy.LazyRow(
                Modifier.fillMaxWidth().padding(top = 6.dp), contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(state.pending, key = { it.id }) { file ->
                    Row(
                        Modifier.clip(RoundedCornerShape(Ork.radius4)).background(Ork.surfaceRaised).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (file.isPicture) {
                            coil3.compose.AsyncImage(
                                model = state.previews[file.id],
                                contentDescription = file.filename,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.padding(vertical = 4.dp).size(40.dp).clip(RoundedCornerShape(Ork.radius4)),
                            )
                        } else Text(file.filename, Modifier.widthIn(max = 160.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        OrkIconButton(OrkIcons.Close, "Remove ${file.filename}", { onUnattach(file.id) }, Modifier.size(32.dp), iconSize = 13.dp)
                    }
                }
                if (state.uploading) item { Text("Uploading…", Modifier.padding(6.dp), style = MaterialTheme.typography.labelMedium, color = Ork.textMuted) }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = if (onAttach != null) 2.dp else 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).navigationBarsPadding(),
            verticalAlignment = Alignment.Bottom,
        ) {
            onAttach?.let { OrkIconButton(OrkIcons.Plus, "Upload files", it, enabled = !busy) }
            Box(Modifier.weight(1f)) {
                MentionField(field, { field = it }, when (dictating) {
                    io.mszymanski.orknux.mobile.voice.Dictation.State.RECORDING -> "Listening…"
                    io.mszymanski.orknux.mobile.voice.Dictation.State.TRANSCRIBING -> "Transcribing…"
                    else -> placeholder
                }, { search -> find(search) }, Modifier.heightIn(max = 160.dp), enabled = !state.sending)
            }
            if (listen != null) {
                OrkIconButton(
                    OrkIcons.Mic,
                    when (dictating) {
                        io.mszymanski.orknux.mobile.voice.Dictation.State.RECORDING -> "Stop dictating"
                        io.mszymanski.orknux.mobile.voice.Dictation.State.TRANSCRIBING -> "Transcribing"
                        else -> "Dictate"
                    },
                    {
                        if (io.mszymanski.orknux.mobile.chat.hasMicrophone(context)) dictation.press()
                        else askForMicrophone.launch(android.Manifest.permission.RECORD_AUDIO)
                    },
                    enabled = !state.sending,
                    tint = if (dictating == io.mszymanski.orknux.mobile.voice.Dictation.State.IDLE) Ork.textSecondary else Ork.accent,
                )
            }
            OrkIconButton(
                OrkIcons.Send, "Send", { onSend(field.text) { field = TextFieldValue("") } }, tint = Ork.accent,
                enabled = (field.text.isNotBlank() || state.pending.isNotEmpty()) && !busy,
            )
        }
    }
}

/** The message a reply quotes, as a card above it; a tap goes to the original. */
@Composable
private fun QuoteCard(quote: GroupQuote, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised).clickable(onClick = onOpen)
            .height(androidx.compose.foundation.layout.IntrinsicSize.Min),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(Ork.accent))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(quote.authorName, style = MaterialTheme.typography.labelMedium, color = Ork.textPrimary)
            Text(
                if (quote.deleted) "The original message was deleted." else Groups.quoted(quote.text.orEmpty()),
                style = MaterialTheme.typography.bodySmall.copy(fontStyle = if (quote.deleted) FontStyle.Italic else FontStyle.Normal),
                color = Ork.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** "3 replies" under a message that opened a thread; a tap opens it. */
@Composable
private fun ThreadLink(count: Int, onOpen: () -> Unit) {
    Text(
        if (count == 1) "1 reply" else "$count replies",
        Modifier.clip(RoundedCornerShape(Ork.radius4)).clickable(onClick = onOpen).padding(vertical = 4.dp, horizontal = 2.dp),
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = Ork.accent,
    )
}

/** A thread over the channel: the message that opened it, then its replies, newest at the bottom. */
@Composable
private fun ThreadTranscript(
    state: GroupState,
    base: String,
    modifier: Modifier,
    onReact: (Int, String) -> Unit,
    onHold: (GroupMessage) -> Unit,
    onSeen: (List<GroupRead>) -> Unit,
    attachmentUrl: (String) -> String,
) {
    val group = state.group
    val messages = state.threadMessages
    val list = rememberLazyListState()
    LaunchedEffect(messages.lastOrNull()?.index) { if (list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0) }
    val byMember = remember(group) { group?.members.orEmpty().associateBy { if (it.agent) "a:${it.agentId}" else "p:${it.username}" } }
    val mentions = remember(group) { Groups.mentionWords(group) }
    // A quote in a thread goes to what it answers, where that is in the thread too.
    var quoteJump by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(quoteJump) {
        val wanted = quoteJump ?: return@LaunchedEffect
        val at = messages.asReversed().indexOfFirst { it.index == wanted }
        if (at >= 0) list.animateScrollToItem(at)
        quoteJump = null
    }
    LazyColumn(
        modifier.fillMaxSize(), list,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
    ) {
        items(messages.asReversed(), key = { "t${it.index}" }) { message ->
            val author = byMember[if (message.agentId != null) "a:${message.agentId}" else "p:${message.username}"]
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MessageRow(
                    message, author, mine = message.username != null && message.username == state.me, me = state.me,
                    base = base, workspace = group?.workspaceId, mentions = mentions, reactable = state.since170,
                    seen = emptyList(), onReact = { onReact(message.index, it) }, onHold = { onHold(message) }, onSeen = onSeen,
                    attachmentUrl = attachmentUrl,
                    onQuote = { index -> quoteJump = index },
                )
                if (!message.inThread) {
                    val replies = messages.size - 1
                    Text(if (replies == 1) "1 reply" else "$replies replies", style = MonoLabel, color = Ork.textMuted)
                    HorizontalDivider(color = Ork.border)
                }
            }
        }
    }
}

/** Search in the channel: what the words or the author find, newest first; a tap goes to the message. */
@Composable
private fun SearchPanel(state: GroupState, base: String, modifier: Modifier, onSearch: (String) -> Unit, onOpen: (GroupMessage) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(300)
        onSearch(query)
    }
    Column(modifier.fillMaxSize()) {
        io.mszymanski.orknux.mobile.design.OrkField(
            query, { query = it }, "Search messages or author...", Modifier.fillMaxWidth().padding(12.dp),
        )
        val found = state.found
        when {
            state.searching -> Text("Searching...", Modifier.padding(16.dp), color = Ork.textSecondary)
            query.isBlank() -> Unit
            found != null && found.isEmpty() -> Text("Nothing in this channel matches that.", Modifier.padding(16.dp), color = Ork.textSecondary)
            found != null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                items(found, key = { "s${it.index}" }) { hit ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable { onOpen(hit) }.padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(hit.authorName, style = MaterialTheme.typography.labelLarge, color = Ork.textPrimary)
                            whenLine(hit.at)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
                            if (hit.inThread) Text("Thread reply", style = MonoLabel, color = Ork.textMuted)
                        }
                        Text(hit.content, style = MaterialTheme.typography.bodyMedium, color = Ork.textBody, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = Ork.border)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReactionSheet(
    message: GroupMessage,
    reactable: Boolean,
    onReact: (String) -> Unit,
    onQuote: (() -> Unit)?,
    onThread: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (reactable) {
                SectionLabel("Add a reaction")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Groups.QUICK_REACTIONS.forEach { emoji ->
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(Ork.radius8)).background(Ork.surfaceRaised).clickable { onReact(emoji) },
                            contentAlignment = Alignment.Center,
                        ) { Text(emoji, fontSize = 24.sp) }
                    }
                }
            }
            onQuote?.let { SheetAction(GroupIcons.Reply, "Reply", it) }
            onThread?.let { SheetAction(GroupIcons.Thread, "Reply in thread", it) }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable { clipboard.setText(AnnotatedString(message.content)); onDismiss() }
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(OrkIcons.Copy, null, Modifier.size(16.dp), tint = Ork.textSecondary)
                Text("Copy text", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SettingSwitch(label: String, help: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            help?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
        }
        androidx.compose.material3.Switch(on, onChange)
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = Ork.textSecondary)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun repliesSaid(replies: String?) = if (replies == "JUDGES") "When it judges it should" else "When mentioned"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MembersSheet(state: GroupState, group: GroupChat, model: GroupViewModel, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<GroupMember?>(null) }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Ork.surface) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(group.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!group.direct) TextButton({ renaming = true }) { Text("Rename", color = Ork.accent) }
                }
                SectionLabel("Members", Modifier.padding(top = 8.dp, bottom = 4.dp))
            }
            items(group.members, key = { "m" + it.id }) { member ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (member.agent) AgentFace(member.providerType, 30.dp) else UserAvatar(member.name, 30.dp)
                    Column(Modifier.weight(1f)) {
                        Text(member.name + if (!member.agent && member.username == state.me) " (you)" else "", style = MaterialTheme.typography.bodyMedium)
                        if (member.agent) {
                            var choosing by remember { mutableStateOf(false) }
                            Box {
                                Text(
                                    "Replies: ${repliesSaid(member.replies)} ▾",
                                    Modifier.clip(RoundedCornerShape(Ork.radius4)).clickable { choosing = true }.padding(vertical = 2.dp),
                                    style = MonoLabel,
                                    color = Ork.textSecondary,
                                )
                                DropdownMenu(choosing, { choosing = false }, containerColor = Ork.surfaceRaised) {
                                    listOf("MENTIONED", "JUDGES").forEach { replies ->
                                        DropdownMenuItem(
                                            text = { Text(repliesSaid(replies)) },
                                            onClick = { choosing = false; if (replies != member.replies) model.setReplies(member, replies) },
                                        )
                                    }
                                }
                            }
                        } else {
                            member.username?.takeIf { it != member.name }?.let { Text("@$it", style = MonoLabel, color = Ork.textMuted) }
                        }
                    }
                    val self = !member.agent && member.username == state.me
                    if (!self && !(group.direct && !member.agent)) {
                        OrkIconButton(OrkIcons.Close, "Take ${member.name} out", { removing = member }, iconSize = 16.dp)
                    }
                }
            }
            val candidates = state.candidates
            val inIt = group.members.mapNotNull { if (it.agent) "a:${it.agentId}" else "p:${it.username}" }.toSet()
            val people = if (group.direct) emptyList() else candidates?.people.orEmpty().filterNot { "p:${it.username}" in inIt }
            val agents = candidates?.agents.orEmpty().filter { it.usable && "a:${it.id}" !in inIt }
            if (people.isNotEmpty() || agents.isNotEmpty()) {
                item { SectionLabel(if (group.direct) "Add agents" else "Add people or agents", Modifier.padding(top = 16.dp, bottom = 4.dp)) }
                items(people, key = { "p" + it.username }) { person ->
                    AddRow(person.name, "@${person.username}", { UserAvatar(person.name, 30.dp) }) { model.addPerson(person.username) }
                }
                items(agents, key = { "a" + it.id }) { agent ->
                    AddRow(agent.name, "Agent · replies when mentioned", { AgentFace(null, 30.dp) }) { model.addAgent(agent.id) }
                }
            }
            if (state.since180 && !group.direct) {
                item {
                    SectionLabel("Settings", Modifier.padding(top = 16.dp, bottom = 4.dp))
                    SettingSwitch("Replying to an agent's message asks it to answer", "With this off, an agent answers a reply only where the reply names it with @", group.repliesWakeAgents, model::setRepliesWakeAgents)
                    SettingSwitch("@all and @online also ask the agents here to answer", null, group.groupMentionsAskAgents, model::setGroupMentionsAskAgents)
                    SettingSwitch("Post the tracker here: a claim, a filing and a status change", null, group.trackerLinked, model::linkToTracker)
                }
            }
            item {
                Spacer(Modifier.size(16.dp))
                HorizontalDivider(color = Ork.border)
                TextButton({ confirming = "leave" }) { Text(if (group.direct) "Hide conversation" else "Leave channel", color = Ork.danger) }
                if (group.mayDelete) TextButton({ confirming = "delete" }) { Text("Delete channel", color = Ork.danger) }
            }
        }
    }
    if (renaming) {
        TextDialog("Rename channel", group.title, "Rename", { model.rename(it); renaming = false }, { renaming = false })
    }
    removing?.let { member ->
        ConfirmDialog(
            "Take ${member.name} out?",
            if (member.agent) "It stops answering here." else "They can no longer read or write here.",
            "Take out",
            onConfirm = { model.remove(member); removing = null },
            onDismiss = { removing = null },
        )
    }
    when (confirming) {
        "leave" -> ConfirmDialog(
            if (group.direct) "Hide this conversation?" else "Leave this channel?",
            if (group.direct) "It comes back when somebody writes in it again." else "You can no longer read it unless somebody adds you again.",
            if (group.direct) "Hide" else "Leave",
            onConfirm = { confirming = null; onDismiss(); model.leave() },
            onDismiss = { confirming = null },
        )
        "delete" -> ConfirmDialog(
            "Delete this channel?",
            "\"${group.title}\" and everything said in it goes for good, for everybody in it.",
            "Delete",
            onConfirm = { confirming = null; onDismiss(); model.delete() },
            onDismiss = { confirming = null },
        )
    }
}

@Composable
private fun AddRow(name: String, hint: String, face: @Composable () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).clickable(onClick = onAdd).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        face()
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            Text(hint, style = MonoLabel, color = Ork.textMuted)
        }
        Icon(OrkIcons.Plus, "Add $name", Modifier.size(16.dp).width(16.dp), tint = Ork.accent)
    }
}
