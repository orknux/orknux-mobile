package io.mszymanski.orknux.mobile.feed

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.mszymanski.orknux.mobile.chat.MarkdownText
import io.mszymanski.orknux.mobile.chat.whenLine
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.design.SectionLabel

/** One entry, read: where it is from, its title, a summary on request, and the article the server cleaned. */
@Composable
internal fun FeedReaderScreen(model: FeedsViewModel, base: String, itemId: String, onBack: () -> Unit) {
    val state by model.state.collectAsState()
    val item = state.item(itemId)
    val context = LocalContext.current
    val leave = { model.close(); onBack() }
    BackHandler(onBack = leave)

    // Opened again after the app was put away: the list is read first, and the entry opened from it.
    LaunchedEffect(Unit) { if (state.items == null) model.refresh() }
    LaunchedEffect(itemId, item != null) { if (item != null) model.open(itemId) }

    Column(Modifier.fillMaxSize()) {
        TopBar(item?.sourceName.orEmpty(), leave) {
            if (item != null) {
                OrkIconButton(
                    if (item.bookmarked) OrkIcons.BookmarkFilled else OrkIcons.Bookmark,
                    if (item.bookmarked) "Remove the bookmark" else "Bookmark",
                    { model.toggleBookmark(item) },
                    tint = if (item.bookmarked) Ork.accent else Ork.textSecondary,
                    iconSize = 18.dp,
                )
                item.original?.let { link ->
                    OrkIconButton(OrkIcons.ExternalLink, "Open original", { openLink(context, link) }, iconSize = 18.dp)
                }
                var menu by remember { mutableStateOf(false) }
                Box {
                    OrkIconButton(OrkIcons.ChevronDown, "More", { menu = true }, iconSize = 18.dp)
                    DropdownMenu(menu, { menu = false }, containerColor = Ork.surfaceRaised) {
                        DropdownMenuItem(text = { Text("Mark as unread") }, onClick = { menu = false; model.setRead(item, false); leave() })
                        item.original?.let { link ->
                            DropdownMenuItem(text = { Text("Share") }, onClick = {
                                menu = false
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, item.title).putExtra(Intent.EXTRA_TEXT, link)
                                runCatching { context.startActivity(Intent.createChooser(send, null)) }
                            })
                        }
                    }
                }
            }
        }
        when {
            item == null && state.items == null -> Centred("Loading…")
            item == null -> Centred("This entry is no longer listed.")
            else -> Article(state, item, model, base)
        }
    }
}

@Composable
private fun Article(state: FeedsState, item: FeedItem, model: FeedsViewModel, base: String) {
    val reader = state.reader
    var folded by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val farDown = with(LocalDensity.current) { TO_TOP.roundToPx() }
    Box(Modifier.fillMaxSize()) {
        Column(
            // Room under the last line for the back-to-top button, so at the very end it sits below the words, never on them.
            Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = TO_TOP_GAP + 44.dp + 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                listOfNotNull(item.sourceName, whenLine(item.publishedAt), item.author?.takeIf { it.isNotBlank() }).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = Ork.textMuted,
            )
            Text(item.title, style = MaterialTheme.typography.headlineSmall, color = Ork.textPrimary)

            SummarizeControls(state, reader.summarizing, reader.summary != null, model::summarize, model, folding = true)
            reader.summaryError?.let { Banner(it) }
            reader.summary?.let { summary ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius8)).background(Ork.surfaceRaised)
                        .border(1.dp, Ork.border, RoundedCornerShape(Ork.radius8)),
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { folded = !folded }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(OrkIcons.Sparkles, null, Modifier.size(14.dp), tint = Ork.accent)
                        SectionLabel("Summary")
                        Text(
                            if (folded) summary.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trimStart('#', '-', '*', ' ') else "",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = Ork.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(OrkIcons.ChevronDown, if (folded) "Open the summary" else "Fold the summary", Modifier.size(16.dp).rotate(if (folded) 0f else 180f), tint = Ork.textSecondary)
                    }
                    if (!folded) MarkdownText(summary, base, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
                }
            }

            val article = reader.article
            when {
                reader.articleError != null -> {
                    Banner(reader.articleError, color = Ork.amber, background = Ork.amberSoft, border = Ork.amberSoft)
                    Feeds.plain(item.summary).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Ork.textBody) }
                }
                article == null -> Text("Reading the article…", style = MaterialTheme.typography.bodySmall, color = Ork.textMuted)
                else -> {
                    article.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ork.amber) }
                    // A post its server marks NSFW keeps its pictures hidden, not even fetched, until asked for - as on the web.
                    var pictures by rememberSaveable(item.id) { mutableStateOf(!item.sensitive) }
                    if (!pictures) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(Ork.radius8)).background(Ork.amberSoft)
                                .padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Marked sensitive: its pictures are hidden.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Ork.amber)
                            TextButton({ pictures = true }) { Text("Show them", color = Ork.accent) }
                        }
                    }
                    ArticleView(article.html.ifBlank { "<p>${escape(Feeds.plain(item.summary))}</p>" }, item.link, pictures)
                }
            }
        }
        // Nothing under it but Android's navigation bar: it sits close to it.
        ToTop(scroll.value > farDown, gap = TO_TOP_GAP) { scope.launch { scroll.animateScrollTo(0) } }
    }
}

/** How far down an article is before it offers the way back up: the web's 400 pixels, as a phone measures them. */
private val TO_TOP = 400.dp

/** How far above the bottom edge the article's back-to-top button sits. */
private val TO_TOP_GAP = 4.dp

/**
 * The article as the server cleaned it: no scripts run, links open in the phone's browser, and pictures load from
 * where the article keeps them without telling that site which page they were opened from.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ArticleView(html: String, base: String?, pictures: Boolean = true) {
    val page = remember(html, pictures) { framed(html, pictures) }
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setBackgroundColor(AndroidColor.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        openLink(view.context, request.url.toString())
                        return true
                    }
                }
            }
        },
        update = { view ->
            if (view.tag != page) {
                view.tag = page
                view.settings.blockNetworkImage = !pictures
                view.loadDataWithBaseURL(base, page, "text/html", "utf-8", null)
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun framed(html: String, pictures: Boolean = true): String = """
    <!doctype html><html><head>
    <meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="referrer" content="no-referrer">
    <style>
      html, body { margin: 0; padding: 0; background: transparent; }
      body { color: ${css(Ork.textBody)}; font: 16px/1.6 sans-serif; overflow-wrap: anywhere; }
      h1, h2, h3, h4 { color: ${css(Ork.textPrimary)}; line-height: 1.3; }
      a { color: ${css(Ork.accent)}; }
      img, video, figure, iframe { max-width: 100%; height: auto; border-radius: 6px; }
      figure { margin: 12px 0; }
      figcaption { color: ${css(Ork.textMuted)}; font-size: 13px; }
      pre { background: ${css(Ork.surfaceRaised)}; padding: 10px; border-radius: 6px; overflow-x: auto; font-size: 13px; }
      code { background: ${css(Ork.surfaceRaised)}; border-radius: 4px; padding: 1px 4px; font-size: 14px; }
      pre code { padding: 0; }
      blockquote { margin: 12px 0; padding-left: 12px; border-left: 3px solid ${css(Ork.border)}; color: ${css(Ork.textSecondary)}; }
      table { display: block; overflow-x: auto; border-collapse: collapse; }
      td, th { border: 1px solid ${css(Ork.border)}; padding: 4px 8px; }
      hr { border: 0; border-top: 1px solid ${css(Ork.border)}; }
      ${if (pictures) "" else "img, picture, video, iframe, svg { display: none !important; }"}
    </style></head><body>$html</body></html>
""".trimIndent()

private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** Only web links leave the app: an article is somebody else's HTML. */
private fun openLink(context: android.content.Context, link: String) {
    val scheme = link.substringBefore(':').lowercase()
    if (scheme != "https" && scheme != "http") return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
}
