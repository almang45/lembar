package org.coepoe.app.lembar.source.scan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.core.content.getSystemService
import org.coepoe.app.lembar.R

private const val CHANNEL = "scan"
private const val NOTIFICATION_ID = 1

// Android drops updates that come faster than about five a second.
private const val MIN_INTERVAL_MS = 500L

/** Progress of a scan. Android hides it silently when the user did not allow notifications. */
internal class ScanNotification(
    private val context: Context,
) {
    private val manager = checkNotNull(context.getSystemService<NotificationManager>())
    private var shownAt: Long? = null

    fun show(
        done: Int,
        total: Int,
    ) {
        val now = SystemClock.elapsedRealtime()
        if (shownAt?.let { now - it < MIN_INTERVAL_MS } == true) return
        shownAt = now
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.scan_channel), NotificationManager.IMPORTANCE_LOW),
        )
        manager.notify(
            NOTIFICATION_ID,
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(context.getString(R.string.scan_running))
                .setProgress(total, done, false)
                .setOngoing(true)
                .build(),
        )
    }

    fun cancel() = manager.cancel(NOTIFICATION_ID)
}
