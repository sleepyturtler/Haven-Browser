package sleepy.haven.browser.ui.browser

import java.util.UUID

/**
 * Website data for private pages: every private page gets a profile id of its
 * own, and GeckoView keeps that page's cookies and storage apart from every
 * other page. A popup a page opens shares its opener's id, or a sign-in in the
 * popup would never reach the page that asked for it. The id stays with the
 * page through a restart and is deleted with the page.
 */
object PrivateBrowsing {
    private const val PREFIX = "private-"

    /** Private pages are always supported on GeckoView. */
    val isSupported: Boolean = true

    /** A profile for a new private page, used by no other. */
    fun newProfile(): String = PREFIX + UUID.randomUUID()
}
