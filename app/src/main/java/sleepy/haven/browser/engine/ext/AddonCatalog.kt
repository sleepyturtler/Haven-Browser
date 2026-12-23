package sleepy.haven.browser.engine.ext

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** An add-on from addons.mozilla.org that works on Firefox for Android. */
data class CatalogAddon(
    val slug: String,
    val name: String,
    val summary: String,
    /** The signed `.xpi` to install. */
    val fileUrl: String,
    val users: Long,
)

/**
 * The add-ons catalogue on addons.mozilla.org (its public API). Used to browse
 * add-ons for Android and to turn an add-on's page address into the `.xpi`
 * that Gecko installs. Needs a network; every call fails soft with null/empty.
 */
object AddonCatalog {
    private const val API = "https://addons.mozilla.org/api/v5/addons"

    /** The most used add-ons for Android, or those matching [query]. */
    suspend fun search(query: String = ""): List<CatalogAddon> = withContext(Dispatchers.IO) {
        val q = if (query.isBlank()) "" else "&q=" + URLEncoder.encode(query.trim(), "UTF-8")
        val body = get("$API/search/?app=android&type=extension&sort=users&lang=en-US&page_size=24$q")
            ?: return@withContext emptyList()
        runCatching {
            val results = JSONObject(body).optJSONArray("results") ?: JSONArray()
            (0 until results.length()).mapNotNull { parse(results.optJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    /**
     * What to install for something the user pasted: a `.xpi` address as it
     * is, or an add-on page on addons.mozilla.org resolved to its latest file.
     * Null when it is neither.
     */
    suspend fun resolve(input: String): String? = withContext(Dispatchers.IO) {
        val text = input.trim()
        if (text.isEmpty()) return@withContext null
        if (text.startsWith("https://") && (text.substringBefore('?').endsWith(".xpi") || "/downloads/" in text)) {
            return@withContext text
        }
        val slug = Regex("""addons\.mozilla\.org/(?:[\w-]+/)*addon/([^/?#]+)""").find(text)?.groupValues?.get(1)
            ?: return@withContext null
        val body = get("$API/addon/$slug/?lang=en-US") ?: return@withContext null
        runCatching { parse(JSONObject(body))?.fileUrl }.getOrNull()
    }

    private fun parse(item: JSONObject?): CatalogAddon? {
        item ?: return null
        val version = item.optJSONObject("current_version") ?: return null
        val file = version.optJSONObject("file") ?: version.optJSONArray("files")?.optJSONObject(0) ?: return null
        val url = file.optString("url").takeIf { it.startsWith("https://") } ?: return null
        val slug = item.optString("slug").takeIf { it.isNotBlank() } ?: return null
        return CatalogAddon(
            slug = slug,
            name = localized(item.opt("name")).ifBlank { slug },
            summary = localized(item.opt("summary")),
            fileUrl = url,
            users = item.optLong("average_daily_users"),
        )
    }

    /** With a language in the request the API sends a string; without, a map of them. */
    private fun localized(value: Any?): String = when (value) {
        is String -> value
        is JSONObject -> value.keys().asSequence().firstOrNull()?.let { value.optString(it) }.orEmpty()
        else -> ""
    }

    private fun get(address: String): String? = runCatching {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Accept", "application/json")
        try {
            if (connection.responseCode != 200) null else connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
