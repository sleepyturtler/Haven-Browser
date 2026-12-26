package sleepy.haven.browser.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.mozilla.geckoview.ContentBlocking.AntiTracking
import org.mozilla.geckoview.GeckoRuntime
import sleepy.haven.browser.data.ContentBlocking
import sleepy.haven.browser.data.ContentBlockingSettings

/**
 * Settings > Content blocking, applied to Gecko. The WebView path blocks with
 * Haven's own filter lists; Gecko has blocking of its own, so the switches
 * drive that instead:
 *
 *  - Ads: Gecko's ad-tracker category.
 *  - Trackers: analytics, social, cryptominers and fingerprinters.
 *
 * Cookie banners are not set here: Haven Core runs autoconsent in the page.
 *
 * Per site: GeckoPage turns tracking protection off as a page loads, and
 * UBlock hands uBlock the same sites to trust.
 */
object GeckoBlocking {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Applies the current switches now and again whenever they change. */
    fun bind(runtime: GeckoRuntime) {
        scope.launch {
            ContentBlocking.settings.collect { apply(runtime, it) }
        }
    }

    internal fun apply(runtime: GeckoRuntime, settings: ContentBlockingSettings) {
        var categories = AntiTracking.NONE
        if (settings.ads) categories = categories or AntiTracking.AD
        if (settings.trackers) {
            categories = categories or AntiTracking.ANALYTIC or AntiTracking.SOCIAL or
                AntiTracking.CRYPTOMINING or AntiTracking.FINGERPRINTING
        }
        runtime.settings.contentBlocking.setAntiTracking(categories)
    }
}
