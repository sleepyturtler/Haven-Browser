package sleepy.haven.browser.ui.browser

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.app.NotificationCompat
import sleepy.haven.browser.MainActivity
import sleepy.haven.browser.R

/**
 * The notifications for downloads.
 *
 * While a file arrives, one ongoing notification shows its name and progress,
 * with a button to stop it. On Android 16 and later that notification is a
 * Live Update: a progress-styled ongoing notification that the system promotes
 * to the lock screen, the status bar chip and, on Samsung phones running One UI 8,
 * the Now Bar. Earlier versions get the ordinary progress notification. (Samsung's
 * One UI 7 and older Now Bar integrations are not open to apps.)
 */
internal object DownloadNotifications {
    const val CHANNEL = "downloads"
    const val PROGRESS_ID = 4101
    const val ACTION_CANCEL = "sleepy.haven.browser.action.CANCEL_DOWNLOADS"
    const val EXTRA_IDS = "ids"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.download_channel_name), NotificationManager.IMPORTANCE_LOW)
                .apply {
                    description = context.getString(R.string.download_channel_description)
                    setShowBadge(false)
                },
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun cancelIntent(context: Context, ids: List<Long>): PendingIntent = PendingIntent.getService(
        context,
        1,
        Intent(context, DownloadService::class.java)
            .setAction(ACTION_CANCEL)
            .putExtra(EXTRA_IDS, ids.toLongArray()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun title(context: Context, summary: DownloadSummary): String =
        if (summary.count > 1) context.getString(R.string.download_notification_many, summary.count) else summary.name

    /** The ongoing notification for files that are arriving. */
    fun progress(context: Context, summary: DownloadSummary): Notification {
        val percent = summary.fraction?.let { (it * 100).toInt().coerceIn(0, 100) }
        val text = percent?.let { "$it%" } ?: context.getString(R.string.browser_download_panel_starting)
        if (Build.VERSION.SDK_INT >= 36) {
            runCatching { return liveUpdate(context, summary, percent, text) }
        }
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title(context, summary))
            .setContentText(text)
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp(context))
            .addAction(0, context.getString(R.string.common_cancel), cancelIntent(context, summary.ids))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    /** The Android 16 form: progress-styled, and asking the system to promote it. */
    private fun liveUpdate(context: Context, summary: DownloadSummary, percent: Int?, text: String): Notification {
        val style = Notification.ProgressStyle()
            .setProgressIndeterminate(percent == null)
            .setProgress(percent ?: 0)
        val cancel = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
            context.getString(R.string.common_cancel),
            cancelIntent(context, summary.ids),
        ).build()
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title(context, summary))
            .setContentText(text)
            .setStyle(style)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(openApp(context))
            .addAction(cancel)
            // The short text the status bar chip and the Now Bar show.
            .setShortCriticalText(percent?.let { "$it%" } ?: "…")
            .setRequestPromotedOngoing(true)
            .build()
    }

    /** One file finished or failed: a notification that goes away when tapped. */
    fun finished(context: Context, task: DownloadTask): Notification {
        val failed = task.state is DownloadState.Failed
        val open = PendingIntent.getActivity(
            context,
            2,
            Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(if (failed) android.R.drawable.stat_notify_error else android.R.drawable.stat_sys_download_done)
            .setContentTitle(task.name)
            .setContentText(context.getString(if (failed) R.string.download_notification_failed else R.string.download_notification_done))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(if (failed) openApp(context) else open)
            .build()
    }
}
