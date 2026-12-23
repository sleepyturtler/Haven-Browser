package sleepy.haven.browser.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import sleepy.haven.browser.MainActivity
import sleepy.haven.browser.R

/**
 * Keeps the app alive while a page plays media, and shows the system's media
 * notification and lock-screen controls for it. The buttons go back to the
 * page through [HavenMedia]. Ends itself when the page stops having media.
 */
class MediaService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.media_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        session = MediaSession(this, "Haven").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = HavenMedia.play()
                override fun onPause() = HavenMedia.pause()
                override fun onSkipToNext() = HavenMedia.next()
                override fun onSkipToPrevious() = HavenMedia.previous()
                override fun onStop() = HavenMedia.stop()
            })
            isActive = true
        }
        scope.launch { HavenMedia.state.collect { render(it) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> HavenMedia.togglePlay()
            ACTION_NEXT -> HavenMedia.next()
            ACTION_PREVIOUS -> HavenMedia.previous()
        }
        // Started with startForegroundService: this must show a notification within seconds.
        render(HavenMedia.state.value)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        session.release()
        super.onDestroy()
    }

    private fun render(state: HavenMedia.State?) {
        if (state == null) {
            if (!foreground) {
                // Started, then nothing to show: still has to promise a notification once.
                ServiceCompat.startForeground(this, ID, placeholder(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foreground = false
            stopSelf()
            return
        }
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, state.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, state.artist)
                .apply { state.artwork?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP,
                )
                .setState(
                    if (state.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                    1f,
                )
                .build(),
        )
        ServiceCompat.startForeground(this, ID, notificationFor(state), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        foreground = true
    }

    private fun placeholder(): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.app_name))
            .build()

    private fun notificationFor(state: HavenMedia.State): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        fun action(icon: Int, label: String, what: String, code: Int) = Notification.Action.Builder(
            Icon.createWithResource(this, icon),
            label,
            PendingIntent.getService(
                this,
                code,
                Intent(this, MediaService::class.java).setAction(what),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        ).build()

        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(state.title.ifBlank { getString(R.string.app_name) })
            .setContentText(state.artist.ifBlank { null })
            .setContentIntent(open)
            .setOngoing(state.playing)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(android.R.drawable.ic_media_previous, getString(R.string.media_previous), ACTION_PREVIOUS, 1))
            .addAction(
                action(
                    if (state.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    getString(if (state.playing) R.string.media_pause else R.string.media_play),
                    ACTION_TOGGLE,
                    2,
                ),
            )
            .addAction(action(android.R.drawable.ic_media_next, getString(R.string.media_next), ACTION_NEXT, 3))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        state.artwork?.let { builder.setLargeIcon(it) }
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "media_playback"
        private const val ID = 7001
        private const val ACTION_TOGGLE = "sleepy.haven.browser.media.TOGGLE"
        private const val ACTION_NEXT = "sleepy.haven.browser.media.NEXT"
        private const val ACTION_PREVIOUS = "sleepy.haven.browser.media.PREVIOUS"

        /** Starts the service; does nothing the system does not allow (the app in the background, say). */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, Intent(context.applicationContext, MediaService::class.java))
            }
        }
    }
}
