package sleepy.haven.browser.ui.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import org.mozilla.geckoview.StorageController
import sleepy.haven.browser.data.SitePermissions
import sleepy.haven.browser.engine.HavenEngine
import sleepy.haven.browser.engine.HavenGecko

/**
 * Everything websites left behind. Open pages and history are the reader's own
 * and stay. Your Zen sign-in does not live in these stores.
 */
fun clearBrowserWebsiteData(context: Context) {
    // Gecko keeps its own cookies, storage and cache, which the WebView calls below never touch.
    if (HavenEngine.useGecko) {
        runCatching { HavenGecko.runtime(context).storageController.clearData(StorageController.ClearFlags.ALL) }
    }
    // Removal finishes later, so the jar is written once it has.
    CookieManager.getInstance().run { removeAllCookies { flush() } }
    WebStorage.getInstance().deleteAllData()
    GeolocationPermissions.getInstance().clearAll()
    WebViewDatabase.getInstance(context).apply {
        clearFormData()
        clearHttpAuthUsernamePassword()
    }
    // The cache is shared by every WebView, so a throwaway one reaches it.
    WebView(context).apply {
        clearCache(true)
        destroy()
    }
    SitePermissions.clear()
}
