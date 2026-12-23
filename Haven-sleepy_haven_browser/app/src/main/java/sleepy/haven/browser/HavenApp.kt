package sleepy.haven.browser

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import sleepy.haven.browser.ui.browser.BrowserDownloadCentre
import sleepy.haven.browser.ui.browser.DownloadService
import sleepy.haven.browser.ui.browser.DownloadState
import sleepy.haven.browser.data.AndroidWhatsNewRepository
import sleepy.haven.browser.data.AccountStore
import sleepy.haven.browser.data.AppContextHolder
import sleepy.haven.browser.data.Bangs
import sleepy.haven.browser.voice.NaturalVoice
import sleepy.haven.browser.data.BrowserSettings
import sleepy.haven.browser.data.OpenPagesStore
import sleepy.haven.browser.data.SnapshotCache
import sleepy.haven.browser.data.BrowserHistory
import sleepy.haven.browser.data.ContentBlocking
import sleepy.haven.browser.data.PinnedPages
import sleepy.haven.browser.data.SitePermissions
import sleepy.haven.browser.engine.HavenEngine
import sleepy.haven.browser.favicon.FaviconLoader

class HavenApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before anything writes preferences: tells an update from a fresh
        // install, so only returning readers get release notes.
        AndroidWhatsNewRepository(this).recordFirstLaunch(BuildConfig.VERSION_NAME)
        AppContextHolder.initialize(this)
        HavenEngine.start(this)
        FaviconLoader.initialize(this)
        ContentBlocking.start(this)
        sleepy.haven.browser.data.PrivacySettings.start(this)
        SitePermissions.start(this)
        BrowserHistory.start(this)
        PinnedPages.start(this)
        // Did the natural voice take the app down last time? Then it is left alone until tried again.
        NaturalVoice.checkLastRun(this)
        // The bangs directory, if it is already on the phone: read in the background.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { Bangs.load(this@HavenApp) }
        warmUpFirstScreen()
        keepAliveForDownloads()
    }

    /**
     * While a file is arriving, a foreground service keeps the app running and
     * shows the notification (a Live Update on Android 16). Starts when the
     * first file starts arriving; the service ends itself when the last is over.
     */
    private fun keepAliveForDownloads() {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            BrowserDownloadCentre.tasks
                .map { tasks -> tasks.any { it.state == DownloadState.Downloading } }
                .distinctUntilChanged()
                .collect { arriving -> if (arriving) DownloadService.start(this@HavenApp) }
        }
    }

    /**
     * The first screen waits for the account, the cached spaces, the open
     * pages and the preferences. Reading them here, in parallel with the rest
     * of the start, leaves each one ready in memory when the screen asks. The
     * account chain goes first: it is the slow one (the Keystore).
     */
    private fun warmUpFirstScreen() {
        Thread({
            runCatching {
                // Nothing of the account is read without one: the cached spaces only warm when signed in.
                if (AccountStore.load(this) != null) {
                    SnapshotCache.cachedSnapshotShared
                }
                Unit
            }
        }, "warmup-account").start()
        Thread({
            runCatching { OpenPagesStore.shared(this) }
            // The first read of the preferences file is the slow one.
            runCatching { BrowserSettings.getThemeMode(this) }
        }, "warmup-pages").start()
    }
}
