package sleepy.haven.browser.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.concurrent.ConcurrentHashMap
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate
import sleepy.haven.browser.MainActivity
import sleepy.haven.browser.R

/**
 * Notifications that websites ask to show, as Android notifications. A site
 * only gets here after the reader allowed it (see GeckoPage's permissions).
 * Tapping one goes back to the app and tells the page, which may open its own
 * view of whatever the notification was about.
 */
object WebNotifications : WebNotificationDelegate {
    const val ACTION_TAP = "sleepy.haven.browser.WEB_NOTIFICATION"
    private const val EXTRA_ID = "web_notification_id"
    private const val CHANNEL = "web_notifications"

    private lateinit var app: Context
    private val shown = ConcurrentHashMap<Int, WebNotification>()

    fun install(runtime: GeckoRuntime, context: Context) {
        app = context.applicationContext
        app.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.web_notifications_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
        runtime.setWebNotificationDelegate(this)
    }

    private fun idOf(notification: WebNotification): Int {
        val tag = notification.tag.orEmpty()
        return (if (tag.isNotEmpty()) "${notification.source}|$tag" else "${notification.source}|${notification.title}|${notification.text}").hashCode()
    }

    override fun onShowNotification(notification: WebNotification) {
        val id = idOf(notification)
        shown[id] = notification
        val manager = NotificationManagerCompat.from(app)
        // Without Android's permission the site was never allowed; one revoked since stays quiet.
        if (!manager.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            app,
            id,
            Intent(app, MainActivity::class.java)
                .setAction(ACTION_TAP)
                .putExtra(EXTRA_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val built = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(notification.title.orEmpty())
            .setContentText(notification.text.orEmpty())
            .setSubText(notification.source?.let { runCatching { android.net.Uri.parse(it).host }.getOrNull() })
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(id, built) }
    }

    override fun onCloseNotification(notification: WebNotification) {
        val id = idOf(notification)
        shown.remove(id)
        NotificationManagerCompat.from(app).cancel(id)
    }

    /** A notification was tapped: the page hears the click. Returns whether this intent was one. */
    fun handleTap(intent: Intent?): Boolean {
        if (intent?.action != ACTION_TAP) return false
        val id = intent.getIntExtra(EXTRA_ID, 0)
        shown.remove(id)?.click()
        return true
    }
}
