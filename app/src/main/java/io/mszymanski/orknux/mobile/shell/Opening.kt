package io.mszymanski.orknux.mobile.shell

import android.content.Context
import android.content.Intent
import io.mszymanski.orknux.mobile.MainActivity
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
    private val ALLOWED = Regex("""(issues/read/[\w-]+/\d+|tasks/read/[\w-]+)""")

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

    /** Gone there: not again on the next composition. */
    fun done() {
        _route.value = null
    }
}
