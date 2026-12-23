package sleepy.haven.browser.ui.browser

import android.content.Context
import org.mozilla.geckoview.StorageController
import sleepy.haven.browser.data.SitePermissions
import sleepy.haven.browser.engine.HavenGecko

/**
 * Everything websites left behind. Open pages and history are the reader's own
 * and stay. Your Zen sign-in does not live in these stores.
 */
fun clearBrowserWebsiteData(context: Context) {
    // Gecko keeps the cookies, storage and cache of every page.
    runCatching { HavenGecko.runtime(context).storageController.clearData(StorageController.ClearFlags.ALL) }
    SitePermissions.clear()
}
