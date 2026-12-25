package sleepy.haven.browser.engine

import android.content.Context
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import sleepy.haven.browser.BuildConfig
import sleepy.haven.browser.engine.ext.HavenCore
import sleepy.haven.browser.engine.ext.HavenExtensions

/**
 * The one GeckoRuntime for the app. Creating it starts Gecko, which costs
 * startup time, so nothing calls [runtime] before a page needs it.
 */
object HavenGecko {
    @Volatile
    private var instance: GeckoRuntime? = null

    fun runtime(context: Context): GeckoRuntime =
        instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

    /** True once the runtime exists; lets callers avoid starting it just to ask. */
    val isStarted: Boolean get() = instance != null

    private fun create(app: Context): GeckoRuntime {
        val settings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .aboutConfigEnabled(false)
            .remoteDebuggingEnabled(BuildConfig.DEBUG)
            // Page console messages flood the log on busy pages and slow them; debugging attaches remotely.
            .consoleOutput(false)
            .loginAutofillEnabled(true)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM)
            .build()
        val runtime = GeckoRuntime.create(app, settings)
        // Haven's own login store backs Gecko's login manager, signed in or not.
        runtime.setAutocompleteStorageDelegate(HavenAutocompleteStorage(app))
        // Haven's own extension, and the delegates that let the user add others.
        HavenCore.install(runtime)
        HavenExtensions.bind(runtime, app)
        sleepy.haven.browser.engine.ext.UBlock.install(runtime)
        // The content-blocking switches in Settings drive Gecko's own blocking.
        GeckoBlocking.bind(runtime)
        // HTTPS-only, DNS over HTTPS, cookies, autoplay and WebRTC, from the privacy settings.
        GeckoPrivacy.bind(runtime)
        // Notifications a site was allowed to show.
        WebNotifications.install(runtime, app)
        return runtime
    }
}
