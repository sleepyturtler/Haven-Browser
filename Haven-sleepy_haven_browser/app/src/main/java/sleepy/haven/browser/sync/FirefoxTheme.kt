package sleepy.haven.browser.sync

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.ZipInputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import sleepy.haven.browser.data.AccountStore

/**
 * The background and text colour of the theme Firefox syncs (`extensions.activeThemeID`).
 * Built-in themes are known here; others are read once from their addons.mozilla.org package.
 */
object FirefoxTheme {
    /** ARGB. */
    data class Colors(val background: Int, val ink: Int)

    private const val THEME_PREF = "extensions.activeThemeID"
    private const val MAX_PACKAGE_BYTES = 8 * 1024 * 1024

    private fun prefs(context: Context) = context.getSharedPreferences("firefox_theme", Context.MODE_PRIVATE)

    private fun defaultColors(dark: Boolean) =
        if (dark) Colors(0xFF1C1B22.toInt(), 0xFFFBFBFE.toInt()) else Colors(0xFFF0F0F4.toInt(), 0xFF15141A.toInt())

    internal fun builtIn(id: String?, dark: Boolean): Colors? = when (id) {
        null, "", "default-theme@mozilla.org" -> defaultColors(dark)
        "firefox-compact-light@mozilla.org" -> defaultColors(false)
        "firefox-compact-dark@mozilla.org" -> defaultColors(true)
        "firefox-alpenglow@mozilla.org" ->
            if (dark) Colors(0xFF291D4F.toInt(), 0xFFFBFBFE.toInt()) else Colors(0xFFF3E6FA.toInt(), 0xFF301350.toInt())
        else -> null
    }

    /** The theme as last seen, without any network. */
    fun cached(context: Context, dark: Boolean): Colors {
        val stored = prefs(context)
        val id = stored.getString("id", null)
        builtIn(id, dark)?.let { return it }
        if (!stored.contains("background")) return defaultColors(dark)
        return Colors(stored.getInt("background", 0), stored.getInt("ink", 0))
    }

    /** Looks up which theme the account uses now. Any failure keeps the last one. */
    suspend fun load(context: Context, dark: Boolean): Colors = withContext(Dispatchers.IO) {
        try {
            val account = AccountStore.load(context)
            if (account != null && !account.isDemo) {
                val id = AccountStore.withClient(context) { client ->
                    client.getRecords("prefs")
                        .sortedByDescending { it.optDouble("modified", 0.0) }
                        .firstNotNullOfOrNull { record ->
                            runCatching { client.decryptRecord("prefs", record) }.getOrNull()
                                ?.optJSONObject("value")
                                ?.opt(THEME_PREF) as? String
                        }
                }
                val stored = prefs(context)
                if (id != null && builtIn(id, dark) != null) {
                    stored.edit().clear().putString("id", id).apply()
                } else if (id != null && (id != stored.getString("id", null) || !stored.contains("background"))) {
                    val colors = download(id)
                    stored.edit().clear().putString("id", id).apply {
                        if (colors != null) putInt("background", colors.background).putInt("ink", colors.ink)
                    }.apply()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("FirefoxTheme", "load failed: $e")
        }
        cached(context, dark)
    }

    private fun <T> get(address: String, read: (java.io.InputStream) -> T): T {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        try {
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    private fun download(id: String): Colors? {
        val api = "https://addons.mozilla.org/api/v5/addons/addon/" + URLEncoder.encode(id, "UTF-8") + "/"
        val detail = JSONObject(get(api) { it.readBytes().toString(Charsets.UTF_8) })
        val file = detail.getJSONObject("current_version").getJSONObject("file")
        if (file.optInt("size") > MAX_PACKAGE_BYTES) return null
        return get(file.getString("url")) { input ->
            val zip = ZipInputStream(input)
            generateSequence { zip.nextEntry }
                .firstOrNull { it.name == "manifest.json" }
                ?.let { fromManifest(zip.readBytes().toString(Charsets.UTF_8)) }
        }
    }

    internal fun fromManifest(manifest: String): Colors? {
        val colors = JSONObject(manifest).optJSONObject("theme")?.optJSONObject("colors") ?: return null
        fun first(vararg keys: String): Int? = keys.firstNotNullOfOrNull { parseColor(colors.opt(it)) }
        val background = first("frame", "accentcolor", "toolbar") ?: return null
        val ink = first("tab_background_text", "textcolor", "toolbar_text", "bookmark_text")
        // A text colour too close to the background would hide the tab list.
        val readable = ink?.takeIf { kotlin.math.abs(brightness(it) - brightness(background)) > 90 }
        return Colors(background, readable ?: if (brightness(background) < 128) -1 else 0xFF15141A.toInt())
    }

    private fun brightness(argb: Int): Int =
        ((argb shr 16 and 255) * 299 + (argb shr 8 and 255) * 587 + (argb and 255) * 114) / 1000

    /** `#rgb`, `#rrggbb`, `rgb()`/`rgba()`, `[r, g, b]`, white and black. Alpha is dropped. */
    internal fun parseColor(value: Any?): Int? {
        fun rgb(parts: List<String>): Int? {
            val n = parts.take(3).map { it.trim().toFloatOrNull()?.toInt()?.coerceIn(0, 255) ?: return null }
            if (n.size < 3) return null
            return (0xFF shl 24) or (n[0] shl 16) or (n[1] shl 8) or n[2]
        }
        if (value is JSONArray) return rgb((0 until value.length()).map { value.optString(it) })
        val text = (value as? String)?.trim()?.lowercase() ?: return null
        return when {
            text == "white" -> -1
            text == "black" -> 0xFF shl 24
            text.startsWith("#") -> {
                var hex = text.drop(1)
                if (hex.length == 3 || hex.length == 4) hex = hex.take(3).map { "$it$it" }.joinToString("")
                if (hex.length != 6 && hex.length != 8) return null
                hex.take(6).toIntOrNull(16)?.let { it or (0xFF shl 24) }
            }
            text.startsWith("rgb") -> rgb(text.substringAfter('(').substringBefore(')').split(',', ' ', '/').filter { it.isNotBlank() })
            else -> null
        }
    }
}
