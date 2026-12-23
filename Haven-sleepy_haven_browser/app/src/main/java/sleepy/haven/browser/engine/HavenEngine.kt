package sleepy.haven.browser.engine

import android.content.Context
import sleepy.haven.browser.BuildConfig

/**
 * Which engine runs pages: Gecko or the system WebView.
 *
 * Read once when the app starts and then fixed for the whole run, because
 * every open page was built for one engine. Changing it in Settings takes
 * effect the next time the app starts. The build's `useGecko` property only
 * sets what a fresh install begins with; the setting is the way back to
 * WebView if Gecko misbehaves on a phone.
 */
object HavenEngine {
    private const val PREFS_NAME = "zen_prefs"
    private const val KEY = "engine"

    /** True when pages run on Gecko in this run of the app. */
    @Volatile
    var useGecko: Boolean = BuildConfig.USE_GECKO
        private set

    /** Called once from the Application, before any page. */
    fun start(context: Context) {
        useGecko = chosen(context)
    }

    /** What the setting says now: what the next start will use. */
    fun chosen(context: Context): Boolean {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY, null)
        return when (stored) {
            "gecko" -> true
            "webview" -> false
            else -> BuildConfig.USE_GECKO
        }
    }

    fun choose(context: Context, gecko: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, if (gecko) "gecko" else "webview")
            .apply()
    }

    /** The setting differs from what is running: the change waits for a restart. */
    fun restartNeeded(context: Context): Boolean = chosen(context) != useGecko
}
