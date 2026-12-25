package sleepy.haven.browser.engine.ext

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import sleepy.haven.browser.data.ContentBlocking

/** uBlock Origin, shipped unchanged in assets/extensions/ublock. */
object UBlock {
    const val ID = "uBlock0@raymondhill.net"
    private const val LOCATION = "resource://android/assets/extensions/ublock/"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun install(runtime: GeckoRuntime) {
        val controller = runtime.webExtensionController
        controller.ensureBuiltIn(LOCATION, ID).then<Void>(
            { installed: WebExtension? ->
                if (installed != null) {
                    controller.setAllowedInPrivateBrowsing(installed, true).then<Void>(
                        { updated: WebExtension? ->
                            follow(controller, updated ?: installed)
                            null
                        },
                        { follow(controller, installed); null },
                    )
                }
                null
            },
            { failure ->
                android.util.Log.e("UBlock", "install failed: $failure")
                null
            },
        )
    }

    /** Off while both the ad and the tracker switch are off. Switching it off by hand also stays. */
    private fun follow(controller: WebExtensionController, extension: WebExtension) {
        scope.launch {
            ContentBlocking.settings.map { it.ads || it.trackers }.distinctUntilChanged().collect { on ->
                val result = if (on) {
                    controller.enable(extension, WebExtensionController.EnableSource.APP)
                } else {
                    controller.disable(extension, WebExtensionController.EnableSource.APP)
                }
                result.then<Void>({ HavenExtensions.refresh(); null }, { null })
            }
        }
    }
}
