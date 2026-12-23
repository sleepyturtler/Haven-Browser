package sleepy.haven.browser.data

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * One entry of the bangs directory: a site, the words that pick it ([triggers], the first is its
 * own) and its search address, already written with `{query}` where the term goes.
 */
data class Bang(
    val name: String,
    val domain: String,
    val triggers: List<String>,
    val template: String,
    val category: String,
) {
    val trigger: String get() = triggers.first()

    internal val nameKey = name.lowercase()

    /** The same site as a [SiteShortcut], which is what the address bar searches with. */
    fun toShortcut() = SiteShortcut(id = "bang:$trigger", keyword = trigger, name = name, template = template)
}

/**
 * The bangs directory: thousands of sites, each searchable from the address bar with `!trigger`
 * and a space ("!yt cats"), or "cats !yt". They are all on until switched off, as a whole or one
 * by one. The list is downloaded once and kept on this phone.
 */
object Bangs {
    /** Kagi's public bangs, which include DuckDuckGo's. */
    private const val SOURCE = "https://raw.githubusercontent.com/kagisearch/bangs/main/data/bangs.json"
    private const val PREFS = "zen_bangs"
    private const val ON = "on"
    private const val DISABLED = "disabled"
    private const val UPDATED = "updated"

    @Volatile private var all: List<Bang> = emptyList()
    @Volatile private var index: Map<String, Bang> = emptyMap()
    @Volatile private var settingsRead = false
    @Volatile private var tried = false

    private val _ready = MutableStateFlow(false)

    /** True once the list is loaded and bangs can be used. */
    val ready: StateFlow<Boolean> = _ready

    private val _on = MutableStateFlow(true)

    /** The master switch. On until switched off. */
    val on: StateFlow<Boolean> = _on

    private val _disabled = MutableStateFlow<Set<String>>(emptySet())

    /** The triggers (first ones) of the bangs switched off one by one. */
    val disabled: StateFlow<Set<String>> = _disabled

    val count: Int get() = all.size

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun file(context: Context) = File(context.applicationContext.filesDir, "bangs.json")

    fun installed(context: Context) = file(context).isFile

    fun updatedAt(context: Context): Long = prefs(context).getLong(UPDATED, 0L)

    private fun readSettings(context: Context) {
        if (settingsRead) return
        val saved = prefs(context)
        _on.value = saved.getBoolean(ON, true)
        _disabled.value = saved.getStringSet(DISABLED, emptySet()).orEmpty().toSet()
        settingsRead = true
    }

    /** Reads the settings and, when the list is on the phone, loads it. Safe to call again. */
    suspend fun load(context: Context) = withContext(Dispatchers.Default) {
        readSettings(context)
        if (_ready.value) return@withContext
        val saved = file(context)
        if (!saved.isFile) return@withContext
        val list = runCatching { parse(saved.readText()) }.getOrDefault(emptyList())
        if (list.isNotEmpty()) publish(list)
    }

    private fun publish(list: List<Bang>) {
        val map = HashMap<String, Bang>(list.size * 2)
        for (bang in list) for (word in bang.triggers) map.putIfAbsent(word, bang)
        all = list
        index = map
        _ready.value = true
    }

    /** Downloads the list (about 2 MB), checks it and keeps it. [report] gets 0 to 1. */
    suspend fun download(context: Context, report: (Float) -> Unit) = withContext(Dispatchers.IO) {
        readSettings(context)
        val target = file(context)
        val part = File(target.path + ".part")
        val connection = URL(SOURCE).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            check(connection.responseCode == 200) { "Download failed (${connection.responseCode})." }
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: 2_300_000L
            var done = 0L
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        report((done.toFloat() / total).coerceAtMost(0.99f))
                    }
                }
            }
            val list = parse(part.readText())
            check(list.size > 1_000) { "The list looks wrong. Try again later." }
            target.delete()
            check(part.renameTo(target)) { "Could not save the list." }
            prefs(context).edit().putLong(UPDATED, System.currentTimeMillis()).apply()
            publish(list)
            report(1f)
        } finally {
            connection.disconnect()
            part.delete()
        }
    }

    /**
     * Typing a bang when the list is not on the phone fetches it once, quietly, unless bangs are
     * switched off. Without this a fresh install would have bangs "on" and nothing behind them.
     */
    fun fetchIfMissing(context: Context) {
        if (tried || !_on.value || _ready.value) return
        val app = context.applicationContext
        tried = true
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            readSettings(app)
            if (installed(app)) load(app) else runCatching { download(app) { } }
        }
    }

    fun setOn(context: Context, on: Boolean) {
        _on.value = on
        prefs(context).edit().putBoolean(ON, on).apply()
    }

    fun setBangOn(context: Context, bang: Bang, on: Boolean) {
        _disabled.update { if (on) it - bang.trigger else it + bang.trigger }
        prefs(context).edit().putStringSet(DISABLED, HashSet(_disabled.value)).apply()
    }

    /** The bang a word picks, or null: not in the list, switched off, or bangs off altogether. */
    fun lookup(word: String): Bang? {
        if (!_on.value) return null
        val bang = index[word.lowercase()] ?: return null
        return bang.takeIf { it.trigger !in _disabled.value }
    }

    /**
     * The bang a bar's text turns on: "!", a trigger and a space. The bar then searches that site
     * with what is typed next. Only with the "!" does a word count, so ordinary typing is safe.
     */
    fun activation(text: String): Bang? {
        if (!text.startsWith("!") || text.length < 3 || !text.last().isWhitespace()) return null
        val word = text.substring(1).trimEnd()
        if (word.isEmpty() || word.any { it.isWhitespace() }) return null
        return lookup(word)
    }

    private val START = Regex("^!(\\S+)\\s+(.+)$")
    private val END = Regex("^(.+?)\\s+!(\\S+)$")

    /** "!yt cats", "cats !yt" or just "!yt": the bang and the term (empty for the site itself). */
    fun resolve(input: String): Pair<Bang, String>? {
        val text = input.trim()
        START.matchEntire(text)?.let { m ->
            lookup(m.groupValues[1])?.let { return it to m.groupValues[2].trim() }
        }
        END.matchEntire(text)?.let { m ->
            lookup(m.groupValues[2])?.let { return it to m.groupValues[1].trim() }
        }
        if (text.length > 1 && text.startsWith("!") && text.none { it.isWhitespace() }) {
            lookup(text.substring(1))?.let { return it to "" }
        }
        return null
    }

    /** Bangs matching [query] by trigger, name or domain, the best match first. */
    fun search(query: String): List<Bang> {
        val q = query.trim().lowercase().removePrefix("!")
        if (q.isEmpty()) return emptyList()
        return all.asSequence()
            .map { it to score(it, q) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Bang, Int>> { it.second }.thenBy { it.first.nameKey })
            .take(500)
            .map { it.first }
            .toList()
    }

    private fun score(bang: Bang, q: String): Int {
        var s = 0
        if (bang.triggers.any { it == q }) s = 100 else if (bang.triggers.any { it.startsWith(q) }) s = 80
        val name = bang.nameKey
        s = when {
            name == q -> maxOf(s, 95)
            name.startsWith(q) -> maxOf(s, 75)
            name.split(' ', '-', '.').any { it.startsWith(q) } -> maxOf(s, 60)
            name.contains(q) -> maxOf(s, 40)
            else -> s
        }
        if (s == 0 && bang.domain.lowercase().contains(q)) s = 30
        return s
    }

    /** Reads the directory's JSON. Entries without a search address for a term are left out. */
    internal fun parse(json: String): List<Bang> {
        val array = JSONArray(json)
        val out = ArrayList<Bang>(array.length())
        for (i in 0 until array.length()) {
            val entry = array.optJSONObject(i) ?: continue
            val name = entry.optString("s")
            val first = entry.optString("t").lowercase()
            val url = entry.optString("u")
            if (name.isBlank() || first.isBlank() || first.any { it.isWhitespace() } || "{{{s}}}" !in url) continue
            val triggers = LinkedHashSet<String>()
            triggers += first
            entry.optJSONArray("ts")?.let { extra ->
                for (j in 0 until extra.length()) {
                    val word = extra.optString(j).lowercase()
                    if (word.isNotBlank() && word.none { it.isWhitespace() }) triggers += word
                }
            }
            out += Bang(
                name = name,
                domain = entry.optString("d"),
                triggers = triggers.toList(),
                template = url.replace("{{{s}}}", SearchEngines.PLACEHOLDER),
                category = entry.optString("c"),
            )
        }
        return out
    }
}
