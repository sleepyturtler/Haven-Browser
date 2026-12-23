package sleepy.haven.browser.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.mozilla.geckoview.ContentBlocking.CookieBehavior
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import sleepy.haven.browser.data.AutoplayMode
import sleepy.haven.browser.data.CookieMode
import sleepy.haven.browser.data.PrivacySettings
import sleepy.haven.browser.data.PrivacyState

/**
 * The privacy and security choices, applied to Gecko. They take effect at once
 * for new loads; no restart.
 *
 * Connection: HTTPS-only mode and DNS over HTTPS are settings of the runtime.
 * Cookies come from the content-blocking settings. Autoplay and the WebRTC
 * address have no setting of their own, so they are Gecko preferences.
 */
object GeckoPrivacy {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Applies the current choices now and again whenever they change. */
    fun bind(runtime: GeckoRuntime) {
        scope.launch {
            PrivacySettings.state.collect { apply(runtime, it) }
        }
    }

    private fun apply(runtime: GeckoRuntime, state: PrivacyState) {
        val settings = runtime.settings

        settings.setAllowInsecureConnections(
            if (state.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL,
        )

        val resolver = state.dns.resolverUri
        if (resolver == null) {
            settings.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_OFF)
        } else {
            settings.setTrustedRecursiveResolverUri(resolver)
            // First: if the provider cannot be reached, the phone's DNS answers instead of the page failing.
            settings.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_FIRST)
        }

        val cookies = when (state.cookies) {
            CookieMode.STANDARD -> CookieBehavior.ACCEPT_NON_TRACKERS
            CookieMode.ISOLATED -> CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
            CookieMode.BLOCK_ALL -> CookieBehavior.ACCEPT_FIRST_PARTY
        }
        settings.contentBlocking.setCookieBehavior(cookies)
        settings.contentBlocking.setCookieBehaviorPrivateMode(cookies)

        val branch = GeckoPreferenceController.PREF_BRANCH_USER
        // 0 allows, 1 blocks sound, 5 blocks everything (Firefox's media.autoplay.default).
        val autoplay = when (state.autoplay) {
            AutoplayMode.ALLOW -> 0
            AutoplayMode.BLOCK_AUDIBLE -> 1
            AutoplayMode.BLOCK_ALL -> 5
        }
        GeckoPreferenceController.setGeckoPref("media.autoplay.default", autoplay, branch)

        // Without host candidates a page learns the address the internet sees, not the one on your Wi-Fi.
        GeckoPreferenceController.setGeckoPref("media.peerconnection.ice.default_address_only", state.hideWebRtcAddress, branch)
        GeckoPreferenceController.setGeckoPref("media.peerconnection.ice.no_host", state.hideWebRtcAddress, branch)
    }
}
