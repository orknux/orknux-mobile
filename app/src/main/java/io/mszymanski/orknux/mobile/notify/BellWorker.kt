package io.mszymanski.orknux.mobile.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.mszymanski.orknux.mobile.OrknuxApp
import io.mszymanski.orknux.mobile.R
import io.mszymanski.orknux.mobile.shell.Opening
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Asks the bell what is new, every quarter of an hour while somebody is signed in: the shortest wait Android allows
 * work in the background, and on a bell, a quarter of an hour late is still news.
 */
class BellWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val session = (applicationContext as OrknuxApp).session
        val client = session.client.value ?: return Result.success()
        if (!session.notifications) return Result.success()
        val items = try {
            BellApi(client).recent(ASKED)
        } catch (failure: IOException) {
            // Offline, or the server asleep: the next round asks again, and nothing was missed, since it asks by number.
            return Result.success()
        }
        val before = session.bellShownTo
        val fresh = Bell.fresh(items, before)
        session.bellShownTo = Bell.shownTo(items, before)
        if (fresh.isNotEmpty() && allowed(applicationContext)) fresh.takeLast(SHOWN).forEach { show(applicationContext, client.base, it) }
        return Result.success()
    }

    companion object {
        private const val WORK = "bell"
        private const val ASKED = 50
        /** More than this at once is a phone that was off; the rest are on the web's bell. */
        private const val SHOWN = 8
        private const val GROUP = "orknux-bell"
        const val TASKS = "tasks"
        const val ISSUES = "issues"

        fun start(context: Context) {
            channels(context)
            val request = PeriodicWorkRequestBuilder<BellWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK)
        }

        /** Whether Android lets the app show them at all, which from Android 13 somebody has to say yes to. */
        fun allowed(context: Context): Boolean =
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
                NotificationManagerCompat.from(context).areNotificationsEnabled()

        /** Two, so a task waiting for somebody can ring while a comment only appears. */
        private fun channels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(TASKS, "Tasks", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "A task is waiting for you, or has finished" },
            )
            manager.createNotificationChannel(
                NotificationChannel(ISSUES, "Issues", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Comments, assignments and changes on issues that concern you" },
            )
        }

        @android.annotation.SuppressLint("MissingPermission") // Checked by allowed() before any is shown.
        private fun show(context: Context, base: String, item: BellItem) {
            val open = PendingIntent.getActivity(
                context,
                item.number.toInt(),
                // Opened in the app where it can draw it, on the web where it cannot.
                Bell.route(item)?.let { route -> Opening.intent(context, route) } ?: Intent(Intent.ACTION_VIEW, Uri.parse(Bell.address(base, item))),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = NotificationCompat.Builder(context, if (item.aboutTask) TASKS else ISSUES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Bell.title(item))
                .setContentText(Bell.text(item))
                .setStyle(NotificationCompat.BigTextStyle().bigText(Bell.text(item)))
                .setContentIntent(open)
                .setAutoCancel(true)
                .setGroup(GROUP)
                .setCategory(if (item.kind == "TASK_WAITING") NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_SOCIAL)
                .setPriority(if (item.aboutTask) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .build()
            NotificationManagerCompat.from(context).notify(item.number.toInt(), notification)
        }
    }
}
