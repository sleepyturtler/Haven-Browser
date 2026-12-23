package sleepy.haven.browser.ui.browser

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the app running while a file is arriving, and shows the notification
 * for it. It starts when a download does and stops itself when the last one is
 * over. The downloads themselves still run in the app; this is what stops the
 * system from ending the app in the background, and what the notification
 * hangs on.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null

    /** Files that were arriving while this ran: only those get a "finished" notification. */
    private val seen = HashSet<Long>()
    private val announced = HashSet<Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DownloadNotifications.ensureChannel(this)
        if (intent?.action == DownloadNotifications.ACTION_CANCEL) {
            intent.getLongArrayExtra(DownloadNotifications.EXTRA_IDS)?.forEach(BrowserDownloadCentre::cancel)
        }
        val summary = activeSummary(BrowserDownloadCentre.tasks.value)
        if (summary == null && watching == null) {
            // Started with nothing to report: leave at once, but say so to the system first.
            startInForeground(DownloadNotifications.progress(this, placeholder()))
            stopSelfNow()
            return START_NOT_STICKY
        }
        startInForeground(DownloadNotifications.progress(this, summary ?: placeholder()))
        if (watching == null) {
            watching = scope.launch { BrowserDownloadCentre.tasks.collect(::update) }
        }
        return START_NOT_STICKY
    }

    private fun activeSummary(tasks: List<DownloadTask>): DownloadSummary? {
        val active = tasks.filter { it.state == DownloadState.Downloading }
        return if (active.isEmpty()) null else DownloadSummary(DownloadState.Downloading, active)
    }

    private fun placeholder() = DownloadSummary(
        DownloadState.Downloading,
        listOf(DownloadTask(0, getString(sleepy.haven.browser.R.string.app_name), DownloadState.Downloading)),
    )

    private fun update(tasks: List<DownloadTask>) {
        val manager = getSystemService(NotificationManager::class.java)
        tasks.filter { it.state == DownloadState.Downloading }.forEach { seen += it.id }

        // A file that was arriving and is now saved or failed.
        tasks.filter { (it.state == DownloadState.Saved || it.state is DownloadState.Failed) && it.id in seen && announced.add(it.id) }
            .forEach { manager?.notify(FINISHED_BASE + (it.id % 1000).toInt(), DownloadNotifications.finished(this, it)) }

        val summary = activeSummary(tasks)
        if (summary == null) {
            stopSelfNow()
        } else {
            manager?.notify(DownloadNotifications.PROGRESS_ID, DownloadNotifications.progress(this, summary))
        }
    }

    private fun startInForeground(notification: android.app.Notification) {
        runCatching {
            ServiceCompat.startForeground(
                this,
                DownloadNotifications.PROGRESS_ID,
                notification,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        }
    }

    private fun stopSelfNow() {
        watching?.cancel()
        watching = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val FINISHED_BASE = 5000

        /** Starts the service for the downloads that are arriving. Does nothing the system does not allow. */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, Intent(context.applicationContext, DownloadService::class.java))
            }
        }
    }
}
