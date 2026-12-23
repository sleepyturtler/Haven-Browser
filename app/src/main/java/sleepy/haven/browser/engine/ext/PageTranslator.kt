package sleepy.haven.browser.engine.ext

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import org.json.JSONArray

/**
 * Translates the text of a page for [HavenCore]. The page script cannot do it
 * itself: it may not call another site, and the app can. The text goes to
 * Google Translate's public endpoint, as the translate widget does on the
 * WebView path, so a translated page's words leave the phone.
 */
internal object PageTranslator {
    private const val BASE = "https://translate.googleapis.com/translate_a"
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36"

    /** A few batches at once: a page is many of them, and the first ones are what the reader sees. */
    private val pool = Executors.newFixedThreadPool(3)

    /** Calls [done] with a translation of each of [texts] in [target], or null if none could be had. */
    fun translate(target: String, texts: List<String>, done: (List<String>?) -> Unit) {
        pool.execute {
            done(runCatching { translateBatch(target, texts) }.getOrNull())
        }
    }

    private fun translateBatch(target: String, texts: List<String>): List<String>? {
        batch(target, texts)?.let { return it }
        // The batch answer did not come back in the shape expected: one request each.
        var any = false
        val out = texts.map { text ->
            runCatching { single(target, text) }.getOrNull()?.also { any = true } ?: text
        }
        return if (any) out else null
    }

    /** Every text in one request. Null if the answer is not one translation per text. */
    private fun batch(target: String, texts: List<String>): List<String>? {
        val body = texts.joinToString("&") { "q=" + URLEncoder.encode(it, "UTF-8") }
        val url = "$BASE/t?client=gtx&sl=auto&dt=t&tl=${URLEncoder.encode(target, "UTF-8")}"
        val response = request(url, body) ?: return null
        val array = runCatching { JSONArray(response) }.getOrNull() ?: return null
        if (array.length() != texts.size) return null
        return List(array.length()) { i ->
            // One answer is the text, or [text, detected language].
            when (val item = array.get(i)) {
                is String -> item
                is JSONArray -> item.optString(0, texts[i])
                else -> texts[i]
            }
        }
    }

    /** One text through the older endpoint, whose answer is a list of translated pieces. */
    private fun single(target: String, text: String): String? {
        val url = "$BASE/single?client=gtx&sl=auto&dt=t&tl=${URLEncoder.encode(target, "UTF-8")}"
        val response = request(url, "q=" + URLEncoder.encode(text, "UTF-8")) ?: return null
        val pieces = JSONArray(response).optJSONArray(0) ?: return null
        val sb = StringBuilder()
        for (i in 0 until pieces.length()) sb.append(pieces.optJSONArray(i)?.optString(0).orEmpty())
        return sb.toString().ifEmpty { null }
    }

    private fun request(url: String, form: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            connection.outputStream.use { it.write(form.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != 200) return null
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
