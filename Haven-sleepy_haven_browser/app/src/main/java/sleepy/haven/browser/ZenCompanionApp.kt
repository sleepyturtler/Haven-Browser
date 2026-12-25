package sleepy.haven.browser

import android.app.Application
import sleepy.haven.browser.data.AndroidWhatsNewRepository
import sleepy.haven.browser.data.AccountStore
import sleepy.haven.browser.data.AppContextHolder
import sleepy.haven.browser.data.BrowserSettings
import sleepy.haven.browser.data.OpenPagesStore
import sleepy.haven.browser.data.SnapshotCache
import sleepy.haven.browser.data.BrowserHistory
import sleepy.haven.browser.data.ContentBlocking
import sleepy.haven.browser.data.PinnedPages
import sleepy.haven.browser.data.SitePermissions
import sleepy.haven.browser.favicon.FaviconLoader

class ZenCompanionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before anything writes preferences: tells an update from a fresh
        // install, so only returning readers get release notes.
        AndroidWhatsNewRepository(this).recordFirstLaunch(BuildConfig.VERSION_NAME)
        AppContextHolder.initialize(this)
        FaviconLoader.initialize(this)
        ContentBlocking.start(this)
        sleepy.haven.browser.data.AppCache.tidy(this)
        SitePermissions.start(this)
        BrowserHistory.start(this)
        PinnedPages.start(this)
        warmUpFirstScreen()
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
