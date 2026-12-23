package sleepy.haven.browser.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Which DNS-over-HTTPS provider looks up addresses, or none: the phone's own DNS. */
enum class DnsMode(val storageValue: String, val resolverUri: String?) {
    OFF("off", null),
    CLOUDFLARE("cloudflare", "https://mozilla.cloudflare-dns.com/dns-query"),
    QUAD9("quad9", "https://dns.quad9.net/dns-query"),
    MULLVAD("mullvad", "https://dns.mullvad.net/dns-query"),
    ;

    companion object {
        fun fromStorage(value: String?): DnsMode = entries.firstOrNull { it.storageValue == value } ?: OFF
    }
}

/** What third-party cookies may do. */
enum class CookieMode(val storageValue: String) {
    /** Cookies of known trackers are refused; the rest work. */
    STANDARD("standard"),

    /** Third-party cookies work, but each site gets its own jar, so none can follow you across sites. */
    ISOLATED("isolated"),

    /** Every third-party cookie is refused. Some embedded sign-ins stop working. */
    BLOCK_ALL("block_all"),
    ;

    companion object {
        fun fromStorage(value: String?): CookieMode = entries.firstOrNull { it.storageValue == value } ?: STANDARD
    }
}

/** Whether pages may start playing media on their own. */
enum class AutoplayMode(val storageValue: String) {
    ALLOW("allow"),

    /** Video without sound may start; sound waits for a tap. */
    BLOCK_AUDIBLE("block_audible"),
    BLOCK_ALL("block_all"),
    ;

    companion object {
        fun fromStorage(value: String?): AutoplayMode = entries.firstOrNull { it.storageValue == value } ?: BLOCK_AUDIBLE
    }
}

/** Every choice on the privacy and security screen. */
data class PrivacyState(
    /** Pages load over HTTPS only; a site without it shows a warning first. */
    val httpsOnly: Boolean = false,
    val dns: DnsMode = DnsMode.OFF,
    val cookies: CookieMode = CookieMode.STANDARD,
    val autoplay: AutoplayMode = AutoplayMode.BLOCK_AUDIBLE,
    /** Pages cannot read the phone's local network address through WebRTC. */
    val hideWebRtcAddress: Boolean = false,
    /** Private pages are hidden behind the phone's lock after the app has been away. */
    val lockPrivatePages: Boolean = false,
    /** The screen of a private page cannot be captured, and its card in Recents is blank. */
    val blockPrivateScreenshots: Boolean = true,
)

/**
 * The privacy and security choices, kept in the app's preferences. The engine
 * follows [state]: see GeckoPrivacy. Only pages on Gecko can use the choices
 * about the connection, cookies, autoplay and WebRTC.
 */
object PrivacySettings {
    private const val KEY_HTTPS_ONLY = "privacy_https_only"
    private const val KEY_DNS = "privacy_dns"
    private const val KEY_COOKIES = "privacy_cookies"
    private const val KEY_AUTOPLAY = "privacy_autoplay"
    private const val KEY_WEBRTC = "privacy_hide_webrtc_address"
    private const val KEY_LOCK_PRIVATE = "privacy_lock_private"
    private const val KEY_BLOCK_SCREENSHOTS = "privacy_block_private_screenshots"

    private val _state = MutableStateFlow(PrivacyState())
    val state: StateFlow<PrivacyState> = _state.asStateFlow()

    /** Reads what was chosen. Call once as the app starts. */
    fun start(context: Context) {
        val prefs = context.getSharedPreferences(BrowserSettings.PREFS_NAME, Context.MODE_PRIVATE)
        _state.value = PrivacyState(
            httpsOnly = prefs.getBoolean(KEY_HTTPS_ONLY, false),
            dns = DnsMode.fromStorage(prefs.getString(KEY_DNS, null)),
            cookies = CookieMode.fromStorage(prefs.getString(KEY_COOKIES, null)),
            autoplay = AutoplayMode.fromStorage(prefs.getString(KEY_AUTOPLAY, null)),
            hideWebRtcAddress = prefs.getBoolean(KEY_WEBRTC, false),
            lockPrivatePages = prefs.getBoolean(KEY_LOCK_PRIVATE, false),
            blockPrivateScreenshots = prefs.getBoolean(KEY_BLOCK_SCREENSHOTS, true),
        )
    }

    fun setHttpsOnly(context: Context, value: Boolean) =
        change(context) { putBoolean(KEY_HTTPS_ONLY, value) }.also { _state.value = _state.value.copy(httpsOnly = value) }

    fun setDns(context: Context, value: DnsMode) =
        change(context) { putString(KEY_DNS, value.storageValue) }.also { _state.value = _state.value.copy(dns = value) }

    fun setCookies(context: Context, value: CookieMode) =
        change(context) { putString(KEY_COOKIES, value.storageValue) }.also { _state.value = _state.value.copy(cookies = value) }

    fun setAutoplay(context: Context, value: AutoplayMode) =
        change(context) { putString(KEY_AUTOPLAY, value.storageValue) }.also { _state.value = _state.value.copy(autoplay = value) }

    fun setHideWebRtcAddress(context: Context, value: Boolean) =
        change(context) { putBoolean(KEY_WEBRTC, value) }.also { _state.value = _state.value.copy(hideWebRtcAddress = value) }

    fun setLockPrivatePages(context: Context, value: Boolean) =
        change(context) { putBoolean(KEY_LOCK_PRIVATE, value) }.also { _state.value = _state.value.copy(lockPrivatePages = value) }

    fun setBlockPrivateScreenshots(context: Context, value: Boolean) =
        change(context) { putBoolean(KEY_BLOCK_SCREENSHOTS, value) }.also { _state.value = _state.value.copy(blockPrivateScreenshots = value) }

    private fun change(context: Context, edit: android.content.SharedPreferences.Editor.() -> Unit) {
        context.getSharedPreferences(BrowserSettings.PREFS_NAME, Context.MODE_PRIVATE).edit().apply(edit).apply()
    }
}
