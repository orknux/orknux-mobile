package io.mszymanski.orknux.mobile.shell

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.staticCompositionLocalOf
import io.mszymanski.orknux.mobile.MainActivity
import io.mszymanski.orknux.mobile.chat.groupRoute
import io.mszymanski.orknux.mobile.issue.issueRoute
import io.mszymanski.orknux.mobile.task.taskRoute
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A screen to open from outside the app - a notification pressed - waiting for the shell to go there: at once when
 * it is drawn, or after signing in.
 */
object Opening {
    private const val ROUTE = "io.mszymanski.orknux.mobile.ROUTE"

    /** Only the screens a notification opens: the activity is exported, and anything may send it an intent. */
    private val ALLOWED = Regex("""(issues/read/[\w-]+/\d+|tasks/read/[\w-]+|group/[\w-]+|chat/[\w-]+/[\w-]+)""")

    private val _route = MutableStateFlow<String?>(null)
    val route: StateFlow<String?> = _route.asStateFlow()

    /** What a notification sends: this app's own activity, brought forward rather than started again. */
    fun intent(context: Context, route: String): Intent = Intent(context, MainActivity::class.java)
        .putExtra(ROUTE, route)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Takes the route an intent carries, if it is one of [ALLOWED]. */
    fun take(intent: Intent?) {
        val route = intent?.getStringExtra(ROUTE) ?: return
        intent.removeExtra(ROUTE)
        if (allowed(route)) _route.value = route
    }

    fun allowed(route: String): Boolean = ALLOWED.matches(route)

    private val ISSUE = Regex("""workspace/([\w-]+)/issues/(\d{1,9})/?""")
    private val TASK = Regex("""workspace/[\w-]+/tasks/([\w-]+)/?""")
    private val GROUP = Regex("""chat/group/([\w-]+)/?""")

    /**
     * The screen of this app that draws [uri], when it is the web's address of one on this server: an issue, a task
     * or a channel. Null for anything else, which the browser opens.
     */
    fun routeOf(base: String, uri: String): String? {
        val server = base.toHttpUrlOrNull() ?: return null
        val link = uri.toHttpUrlOrNull() ?: return null
        if (link.host != server.host || link.port != server.port) return null
        val root = server.encodedPath.trimEnd('/') + "/"
        if (!link.encodedPath.startsWith(root)) return null
        val path = link.encodedPath.removePrefix(root)
        ISSUE.matchEntire(path)?.let { return issueRoute(it.groupValues[1], it.groupValues[2].toInt()) }
        if (path.endsWith("/tasks/new")) return null
        TASK.matchEntire(path)?.let { return taskRoute(it.groupValues[1]) }
        GROUP.matchEntire(path)?.let { return groupRoute(it.groupValues[1]) }
        return null
    }

    /** Gone there: not again on the next composition. */
    fun done() {
        _route.value = null
    }
}

/** Opens a link of this server in the app if it is a screen the app has, answering whether it did; the shell provides it. */
val LocalInApp = staticCompositionLocalOf<(String) -> Boolean> { { false } }
