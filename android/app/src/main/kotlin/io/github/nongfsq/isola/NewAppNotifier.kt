package io.github.nongfsq.isola

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.nongfsq.isola.data.OpenRequest

/** "New app: <name>" with **Isolate** (addendum G10, F4). */
object NewAppNotifier {
    const val CHANNEL: String = "new_apps"
    private const val ID = 1
    private val PACKAGE = Regex("[A-Za-z0-9._]+")

    /** Posts it for [pkg]; false when Isola may not notify (the watcher then posts as the shell). */
    fun post(
        context: Context,
        pkg: String,
    ): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!PACKAGE.matches(pkg) || !mayNotify(context, manager) || !channelOpen(context, manager)) return false
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.new_app_title, label(context, pkg)))
                .setContentIntent(pending(context, OpenRequest(pkg, isolate = false)))
                .addAction(
                    0,
                    context.getString(R.string.new_app_isolate),
                    pending(context, OpenRequest(pkg, isolate = true)),
                ).setAutoCancel(true)
                .build()
        return try {
            manager.notify(pkg, ID, notification)
            true
        } catch (_: SecurityException) {
            // The permission was revoked between the check and the post.
            false
        }
    }

    /** Removes [pkg]'s notification once its page opened. */
    fun cancel(
        context: Context,
        pkg: String,
    ) {
        NotificationManagerCompat.from(context).cancel(pkg, ID)
    }

    /** Creates the channel on first use; false when the user turned it off. */
    private fun channelOpen(
        context: Context,
        manager: NotificationManagerCompat,
    ): Boolean {
        manager.createNotificationChannel(
            NotificationChannelCompat
                .Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.new_app_channel))
                .build(),
        )
        return manager.getNotificationChannelCompat(CHANNEL)?.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    private fun mayNotify(
        context: Context,
        manager: NotificationManagerCompat,
    ): Boolean {
        val granted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        return granted && manager.areNotificationsEnabled()
    }

    private fun label(
        context: Context,
        pkg: String,
    ): String =
        try {
            context.packageManager
                .getApplicationInfo(pkg, 0)
                .loadLabel(context.packageManager)
                .toString()
        } catch (_: PackageManager.NameNotFoundException) {
            pkg
        }

    private fun pending(
        context: Context,
        request: OpenRequest,
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            request.intent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
