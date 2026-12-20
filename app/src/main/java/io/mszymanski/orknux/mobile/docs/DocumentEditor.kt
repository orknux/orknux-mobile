package io.mszymanski.orknux.mobile.docs

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.mszymanski.orknux.mobile.core.OrknuxClient
import io.mszymanski.orknux.mobile.core.OrknuxJson
import io.mszymanski.orknux.mobile.design.Banner
import io.mszymanski.orknux.mobile.design.MonoLabel
import io.mszymanski.orknux.mobile.design.Ork
import io.mszymanski.orknux.mobile.design.OrkIconButton
import io.mszymanski.orknux.mobile.design.OrkIcons
import io.mszymanski.orknux.mobile.feed.Centred
import io.mszymanski.orknux.mobile.feed.TopBar
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request

/** Where the editor's page is served from: a name of the app's own, so nothing on it reaches the open web. */
private const val PAGE_HOST = "appassets.androidplatform.net"
private const val PAGE = "https://$PAGE_HOST/assets/editor/index.html"

/**
 * A document, open to write in as in a word processor: the web's own editor on a page of the app's, its toolbar
 * above the keyboard, and saved as it is written.
 */
@Composable
internal fun DocumentEditorScreen(client: OrknuxClient, id: String, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val model: DocumentViewModel = viewModel(key = "document/$id", factory = viewModelFactory { initializer { DocumentViewModel(DocumentApi(client), id) } })
    val state by model.state.collectAsState()
    val context = LocalContext.current
    // Read again on every return, so a save made on the web meanwhile is what is shown.
    LifecycleResumeEffect(id) {
        model.load()
        onPauseOrDispose { }
    }
    // Saved when the app goes to the background, so nothing written waits on a phone that may close it.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP && model.unsaved) model.saveNow() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Leaving saves first; where that fails, a second Back leaves without it.
    var leaving by remember { mutableStateOf(false) }
    val leave: () -> Unit = {
        when {
            !model.unsaved -> onBack()
            leaving -> onBack()
            else -> {
                leaving = true
                model.saveNow { done -> if (done) onBack() }
            }
        }
    }
    BackHandler(onBack = leave)

    val shown = state.document
    Column(Modifier.fillMaxSize().background(Ork.bg)) {
        TopBar(shown?.name.orEmpty(), leave) {
            Text(
                when (state.save) {
                    SaveState.SAVED -> "Saved"
                    SaveState.UNSAVED -> "Edited"
                    SaveState.SAVING -> "Saving…"
                    SaveState.FAILED -> "Not saved"
                },
                Modifier.padding(horizontal = 4.dp),
                style = MonoLabel,
                color = if (state.save == SaveState.FAILED) Ork.danger else Ork.textMuted,
            )
            if (shown != null) {
                OrkIconButton(OrkIcons.ExternalLink, "Open on the web", {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Documents.webAddress(client.base, shown)))) }
                }, iconSize = 18.dp)
            }
        }
        state.saveError?.let { Box(Modifier.padding(12.dp)) { Banner(if (leaving) "$it Back again leaves without it." else it) } }
        when {
            state.error != null -> Column(Modifier.padding(16.dp)) {
                Banner(state.error!!)
                TextButton(model::load) { Text("Try again", color = Ork.accent) }
            }
            shown == null -> Centred("Loading…")
            state.unreadable -> Box(Modifier.padding(16.dp)) { Banner(UNREADABLE) }
            else -> EditorPage(client, shown, model, onOpen)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EditorPage(client: OrknuxClient, document: DesignDocument, model: DocumentViewModel, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }
    var loadedInto by remember { mutableStateOf<WebView?>(null) }

    // The document goes onto the page once both are there, and again into a page made anew.
    LaunchedEffect(web, pageLoaded) {
        val view = web ?: return@LaunchedEffect
        if (!pageLoaded || loadedInto === view) return@LaunchedEffect
        loadedInto = view
        view.evaluateJavascript("orknux.load(${js(document.content)}, ${js(document.workspaceId)})", null)
    }
    DisposableEffect(web) {
        val view = web
        model.page = view?.let { page ->
            object : DocumentPage {
                override suspend fun show(content: String) = page.call("orknux.show(${js(content)})")
                override suspend fun merge(base: String, theirs: String) = page.call("orknux.merge(${js(base)}, ${js(theirs)})")
            }
        }
        onDispose { if (model.page != null && view != null) model.page = null }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.WHITE)
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = PageClient(ctx, client) { href -> openLink(ctx, href) }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface fun loaded() = main.post { pageLoaded = true }
                        @JavascriptInterface fun ready(content: String) = main.post { model.ready(content) }
                        @JavascriptInterface fun changed(content: String) = main.post { model.changed(content) }
                        @JavascriptInterface fun unreadable() = main.post { model.unreadable() }
                        @JavascriptInterface fun openDocument(id: String) = main.post { onOpen(id) }
                        @JavascriptInterface fun openLink(href: String) = main.post { openLink(ctx, href) }
                        @JavascriptInterface fun wantsKeyboard() = main.post { keyboard(this@apply) }
                    },
                    "OrknuxEditor",
                )
                loadUrl(PAGE)
                web = this
            }
        },
        // Above the keyboard when it is up, and above the navigation bar when it is not, so the toolbar is always in reach;
        // the strip under it is the toolbar's colour, so the bar reads as reaching the bottom.
        modifier = Modifier.fillMaxSize().background(Ork.surfaceRaised).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        onRelease = { it.destroy() },
    )
}

/** Runs [script] on the page and hands back the string it comes to. */
private suspend fun WebView.call(script: String): String? {
    val answer = CompletableDeferred<String?>()
    evaluateJavascript(script) { result ->
        // A string comes back as JSON: quoted and escaped.
        answer.complete(runCatching { OrknuxJson.parseToJsonElement(result).jsonPrimitive.contentOrNull }.getOrNull())
    }
    return answer.await()
}

/** Brings up the keyboard for the page, whose caret is already in its words. */
private fun keyboard(view: WebView) {
    view.requestFocus()
    val input = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
    input.showSoftInput(view, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
}

/** [text] as a JavaScript string. */
private fun js(text: String): String = JsonPrimitive(text).toString()

private fun openLink(context: Context, href: String) {
    val uri = runCatching { Uri.parse(href) }.getOrNull() ?: return
    if (uri.scheme !in setOf("http", "https", "mailto")) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}

/**
 * Serves the editor's page and fonts from the app, and the document's pictures from the server with the app's
 * sign-in. Nothing else is fetched; a link followed from the page opens outside it.
 */
private class PageClient(private val context: Context, private val client: OrknuxClient, private val onLink: (String) -> Unit) : WebViewClient() {
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.host != PAGE_HOST) return refused()
        val path = url.path.orEmpty()
        return runCatching {
            when {
                path.startsWith("/assets/editor/") -> {
                    val name = path.removePrefix("/assets/")
                    WebResourceResponse(mime(name), "utf-8", context.assets.open(name))
                }
                path.startsWith("/res/font/") -> {
                    val name = path.removePrefix("/res/font/").substringBefore('.')
                    val res = context.resources.getIdentifier(name, "font", context.packageName)
                    if (res == 0) refused() else WebResourceResponse("font/ttf", null, context.resources.openRawResource(res))
                }
                // A picture in the document, as the web's editor fetches it.
                path.startsWith("/api/") && request.method == "GET" -> {
                    val response = client.http.newCall(Request.Builder().url(client.url(path + (url.query?.let { "?$it" } ?: ""))).build()).execute()
                    if (!response.isSuccessful) {
                        response.close()
                        refused()
                    } else {
                        WebResourceResponse(response.header("Content-Type")?.substringBefore(';') ?: "image/*", null, response.body.byteStream())
                    }
                }
                else -> refused()
            }
        }.getOrElse { refused() }
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (request.url.host != PAGE_HOST) onLink(request.url.toString())
        return true
    }

    private fun refused() = WebResourceResponse("text/plain", null, 404, "Not here", emptyMap(), null)

    private fun mime(name: String) = when (name.substringAfterLast('.')) {
        "html" -> "text/html"
        "js" -> "text/javascript"
        "css" -> "text/css"
        else -> "application/octet-stream"
    }
}
