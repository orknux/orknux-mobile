package io.mszymanski.orknux.mobile.notify

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import io.mszymanski.orknux.mobile.core.AppSession

/** Android's side of notifying: the permission Android 13 added, and the page where it is given after a no. */
object Notifications {
    const val PERMISSION = "android.permission.POST_NOTIFICATIONS"

    /** Asked once, after sign-in; after that the switch in Options is where it is changed. */
    fun mustAsk(context: Context, session: AppSession): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && session.notifications && !session.askedToNotify &&
            !BellWorker.allowed(context)

    fun openSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
