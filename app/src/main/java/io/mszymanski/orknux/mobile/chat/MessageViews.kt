package io.mszymanski.orknux.mobile.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.SpanStyle
import com.mikepenz.markdown.coil3.Coil3ImageTransformerImpl
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCodeFence
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.SyntaxThemes
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownPadding
import io.mszymanski.orknux.mobile.design.AvatarIcon
import io.mszymanski.orknux.mobile.design.GeistSans
import io.mszymanski.orknux.mobile.design.JetBrainsMono
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkField
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.PrimaryButton
import io.mszymanski.orknux.mobile.design.Tag

/** Opens links in the phone's browser, and only web links: what a model writes is untrusted. */
@Composable
internal fun rememberSafeUriHandler(): UriHandler {
    val context = LocalContext.current
    return remember(context) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val scheme = uri.substringBefore(':').lowercase()
                if (scheme != "https" && scheme != "http") return
                runCatching {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)))
                }
            }
        }
    }
}

/** Opens a link of this server's issues, tasks and channels in the app, and anything else as [rememberSafeUriHandler] does. */
@Composable
internal fun rememberAppUriHandler(): UriHandler {
    val web = rememberSafeUriHandler()
    val inApp = io.mszymanski.orknux.mobile.shell.LocalInApp.current
    return remember(web, inApp) {
        object : UriHandler {
            override fun openUri(uri: String) {
                if (!inApp(uri)) web.openUri(uri)
            }
        }
    }
}

/** What a model writes is rendered markdown, not text; see [MarkdownPrep] for what is taken out first. */
@Composable
fun MarkdownText(
    markdown: String,
    base: String,
    modifier: Modifier = Modifier,
    /** The workspace whose issue `#12` means, and where tapping one goes; null leaves `#12` as text. */
    workspace: String? = null,
    onIssue: ((Int) -> Unit)? = null,
    /** Names `@` marks as mentions, as an issue's thread marks them. */
    mentions: List<String> = emptyList(),
    /** The reader's own mention, set apart from the others. */
    mine: String? = null,
) {
    val body = TextStyle(fontFamily = GeistSans, fontSize = 15.sp, lineHeight = 23.sp, color = Ork.textBody)
    val code = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.sp, lineHeight = 19.sp, color = Ork.textBody)
    val prepared = remember(markdown, base, workspace, mentions, mine) { MarkdownPrep.prepare(markdown, base, workspace, mentions, mine) }
    // Code coloured by its language, as the web's highlight.js does; the app is dark only.
    val highlights = remember { Highlights.Builder().theme(SyntaxThemes.atom(darkMode = true)) }
    val web = rememberAppUriHandler()
    val links = remember(web, base, workspace, onIssue) {
        if (workspace == null || onIssue == null) web
        else object : UriHandler {
            private val own = "${base.trimEnd('/')}/workspace/$workspace/issues/"
            override fun openUri(uri: String) {
                // An issue of this workspace opens here, as a tap on it in the list does; anything else goes to the browser.
                val number = uri.removePrefix(own).takeIf { uri.startsWith(own) }?.toIntOrNull()
                if (number != null) onIssue(number) else web.openUri(uri)
            }
        }
    }
    CompositionLocalProvider(LocalUriHandler provides links) {
        // Laid out at its full height at once, not a frame later: a conversation opened at a given line stays at
        // it, rather than being pushed about as each message grows. A message is short; parsing it costs little.
        val parsed = com.mikepenz.markdown.model.rememberMarkdownState(prepared, immediate = true)
        Markdown(
            parsed,
            modifier = modifier,
            colors = markdownColor(
                text = Ork.textBody,
                codeBackground = Ork.surfaceRaised,
                inlineCodeBackground = Ork.surfaceRaised,
                dividerColor = Ork.border,
                tableBackground = Ork.surface,
            ),
            typography = markdownTypography(
                h1 = body.copy(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = Ork.textPrimary),
                h2 = body.copy(fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, color = Ork.textPrimary),
                h3 = body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ork.textPrimary),
                h4 = body.copy(fontWeight = FontWeight.SemiBold, color = Ork.textPrimary),
                h5 = body.copy(fontWeight = FontWeight.SemiBold, color = Ork.textPrimary),
                h6 = body.copy(fontWeight = FontWeight.Medium, color = Ork.textSecondary),
                text = body,
                paragraph = body,
                ordered = body,
                bullet = body,
                list = body,
                code = code,
                inlineCode = code,
                quote = body.copy(color = Ork.textSecondary),
                // The web's links: the accent colour, which is also how an issue's @mentions and #12 are told from prose.
                textLink = TextLinkStyles(style = SpanStyle(color = Ork.accent)),
            ),
            padding = markdownPadding(block = 6.dp, list = 4.dp),
            imageTransformer = Coil3ImageTransformerImpl,
            components = markdownComponents(
                codeBlock = { MarkdownHighlightedCodeBlock(it.content, it.node, it.typography.code, highlights, showHeader = false) },
                codeFence = { MarkdownHighlightedCodeFence(it.content, it.node, it.typography.code, highlights, showHeader = false) },
            ),
        )
    }
}

/** What the person said: the solid blue bubble of the web client, at the right. */
@Composable
fun UserBubble(
    message: ChatMessage,
    attachmentUrl: (String) -> String,
    modifier: Modifier = Modifier,
    /** True draws the eye, false says it is queued, null says nothing: most lines are long since read. */
    read: Boolean? = null,
) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AttachmentRow(message.attachments, attachmentUrl)
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // First, so the bubble gives way to it on a narrow phone rather than pushing it off.
            when (read) {
                true -> Box(contentAlignment = Alignment.Center) {
                    Icon(OrkIcons.Eye, "Read by the agent", Modifier.size(16.dp), tint = Ork.textMuted)
                    // The web's file is only the outline, which at this size reads as a lens.
                    Box(Modifier.size(5.dp).background(Ork.textMuted, CircleShape))
                }
                false -> Text("Queued", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                null -> Unit
            }
            if (message.content.isNotBlank()) {
                SelectionContainer {
                    Text(
                        message.content,
                        Modifier.widthIn(max = 320.dp)
                            .background(Ork.accent, RoundedCornerShape(topStart = 12.dp, topEnd = 4.dp, bottomStart = 12.dp, bottomEnd = 12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                        color = Ork.onAccent,
                    )
                }
            }
        }
    }
}

@Composable
fun AnswerHeader(name: String?, at: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AvatarIcon(OrkIcons.Cpu)
        Column {
            Text(name ?: "Assistant", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = Ork.textPrimary)
            whenLine(at)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
        }
    }
}

@Composable
fun AttachmentRow(attachments: List<Attachment>, attachmentUrl: (String) -> String) {
    if (attachments.isEmpty()) return
    val opener = LocalAttachmentOpener.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        attachments.forEach { file ->
            if (file.isPicture) {
                var shown by remember { mutableStateOf(false) }
                AsyncImage(
                    model = attachmentUrl(file.id),
                    contentDescription = file.filename,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.widthIn(max = 280.dp).heightIn(max = 280.dp).clip(RoundedCornerShape(Ork.radius8))
                        .clickable(onClickLabel = "Show ${file.filename.ifBlank { "the picture" }}") { shown = true },
                )
                if (shown) PicturePreview(file, attachmentUrl(file.id), onOpen = opener?.let { { it.open(file) } }) { shown = false }
            } else {
                Row(
                    Modifier.clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised)
                        .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius6))
                        .clickable { opener?.open(file) }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (opener?.opening?.value == file.id) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Ork.accent, strokeWidth = 2.dp)
                    } else {
                        Icon(OrkIcons.File, null, Modifier.size(14.dp), tint = Ork.textSecondary)
                    }
                    Text(file.filename.ifBlank { "File" }, style = MaterialTheme.typography.bodySmall, color = Ork.textBody, maxLines = 1)
                }
            }
        }
    }
}

/** A picture of a message on the whole screen: pinched to zoom, dragged when zoomed, closed by a tap or Back. */
@Composable
fun PicturePreview(file: Attachment, url: String, onOpen: (() -> Unit)?, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        var scale by remember { mutableStateOf(1f) }
        var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        Box(
            Modifier.fillMaxWidth().fillMaxHeight().background(Color.Black)
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 6f)
                        offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; offset = androidx.compose.ui.geometry.Offset.Zero },
                        onTap = { onClose() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = file.filename,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().fillMaxHeight()
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            )
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f))
                    .statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClose) { Icon(OrkIcons.Close, "Close", Modifier.size(20.dp), tint = Color.White) }
                Text(
                    file.filename.ifBlank { "Picture" }, Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                onOpen?.let { open -> TextButton(open) { Text("Open", color = Color.White) } }
            }
        }
    }
}

/** A collapsed line with a coloured edge, the way the web transcript draws what is not the answer. */
@Composable
private fun Disclosure(
    edge: Color,
    surface: Color,
    fill: Boolean,
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(Ork.radius6)
    Column(
        (if (fill) Modifier.fillMaxWidth() else Modifier).clip(shape).background(surface).border(1.dp, Ork.border, shape)
            .clickable { open = !open }.animateContentSize(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 3.dp, height = 32.dp).background(edge))
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(if (open) "▾" else "▸", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                header()
            }
        }
        if (open) Box(Modifier.padding(start = 12.dp, end = 10.dp, bottom = 10.dp)) { content() }
    }
}

@Composable
fun ToolLine(tool: String, arguments: String, result: String? = null, failed: Boolean = false, running: Boolean = false) {
    Disclosure(
        edge = if (failed) Ork.danger else Ork.cyan,
        surface = Ork.surface,
        fill = false,
        header = {
            Tag("TOOL", Ork.cyan, Ork.cyanSoft)
            Text(tool, style = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.sp), color = Ork.textBody, maxLines = 1)
            if (running) CircularProgressIndicator(Modifier.size(12.dp), color = Ork.cyan, strokeWidth = 1.5.dp)
            if (failed) Tag("FAILED", Ork.danger, Ork.dangerSoft)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (arguments.isNotBlank()) Mono(arguments)
            result?.let { Mono(it.take(MOST_SHOWN)) }
        }
    }
}

@Composable
private fun Mono(text: String) {
    SelectionContainer {
        Text(text, style = TextStyle(fontFamily = JetBrainsMono, fontSize = 12.sp, lineHeight = 17.sp), color = Ork.textSecondary)
    }
}

@Composable
fun ThinkingLine(text: String, millis: Long? = null, running: Boolean = false) {
    Disclosure(
        edge = Ork.thinking,
        surface = Ork.thinkingSurface,
        fill = true,
        header = {
            Tag("THINKING", Ork.thinking, Ork.thinkingSoft)
            if (millis != null && millis > 0) Text(thinkingTime(millis), style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
            if (running) CircularProgressIndicator(Modifier.size(12.dp), color = Ork.thinking, strokeWidth = 1.5.dp)
        },
    ) {
        SelectionContainer {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Ork.textSecondary)
        }
    }
}

@Composable
fun NoteLine(text: String) {
    Disclosure(edge = Ork.textMuted, surface = Ork.surface, fill = true, header = { Tag("NOTE", Ork.textSecondary, Ork.surfaceHover) }) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Ork.textSecondary)
    }
}

/** While nothing has come yet: the words are what somebody watching a silence wanted. */
@Composable
fun WaitingLine(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(14.dp), color = Ork.accent, strokeWidth = 2.dp)
        Text(text, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
    }
}

/**
 * A question from the agent, and the turn may be waiting on it. Drawn from its
 * options alone, as the web's card is: the plan's Approve, Keep planning, Reject.
 */
@Composable
fun InteractionCard(request: InteractionRequest, base: String, onAnswer: (List<String>, String?) -> Unit) {
    val chosen = remember(request.id) { mutableStateListOf<String>() }
    var words by rememberSaveable(request.id) { mutableStateOf("") }
    val shape = RoundedCornerShape(Ork.radius8)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Ork.surface).border(1.dp, Ork.accent, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Tag(if (request.isPlan) "PLAN" else (request.askedBy?.uppercase() ?: "QUESTION"), Ork.textSecondary, Ork.surfaceHover)
        MarkdownText(request.question, base)
        request.items.forEach { item ->
            Column {
                Text(item.name, style = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.sp), color = Ork.textBody)
                item.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
            }
        }
        request.options.forEachIndexed { index, option ->
            val on = option.id in chosen
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius6)).background(Ork.surfaceRaised)
                    .border(1.dp, if (on) Ork.accent else Ork.border, RoundedCornerShape(Ork.radius6))
                    .clickable {
                        if (request.multiple) {
                            if (on) chosen.remove(option.id) else chosen.add(option.id)
                        } else {
                            onAnswer(listOf(option.id), null)
                        }
                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (request.multiple) {
                    Checkbox(on, null, Modifier.size(18.dp), colors = CheckboxDefaults.colors(checkedColor = Ork.accent))
                } else {
                    Text("${index + 1}.", style = MaterialTheme.typography.labelMedium, color = Ork.textMuted)
                }
                Column {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (option.style == "danger") Ork.danger else Ork.textPrimary,
                    )
                    option.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.textMuted) }
                }
            }
        }
        if (request.allowsText || request.multiple) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (request.allowsText) {
                    OrkField(words, { words = it }, "Or answer in your own words", Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                PrimaryButton(
                    "Send",
                    { onAnswer(chosen.toList(), words) },
                    enabled = words.isNotBlank() || chosen.isNotEmpty(),
                )
            }
        }
    }
}

private const val MOST_SHOWN = 4_000
