package sleepy.haven.browser.data

import android.content.Context
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * A website the address bar can search directly. Typing its [keyword] and
 * pressing space twice turns the bar into a search of that site: what is typed
 * next goes into [template] in place of `{query}`.
 */
data class SiteShortcut(
    val id: String,
    /** What the user types to pick the site. Stored lowercase, never holds a space. */
    val keyword: String,
    /** The site's name, as the bar shows it while the shortcut is on. */
    val name: String,
    /** A search address with `{query}` where the search term goes. */
    val template: String,
) {
    /** The site's search for [query]: the term is URL-encoded into the template. */
    fun searchUrl(query: String): String =
        template.replace(SearchEngines.PLACEHOLDER, URLEncoder.encode(query, StandardCharsets.UTF_8.name()))

    /** The site's front page, for a shortcut submitted with nothing typed. */
    val homeUrl: String
        get() {
            val uri = runCatching { URI(template.replace(SearchEngines.PLACEHOLDER, "")) }.getOrNull()
            val host = uri?.host
            val scheme = uri?.scheme
            return if (host != null && scheme != null) "$scheme://$host/" else template.substringBefore('?')
        }
}

/** Why a shortcut draft cannot be saved yet. */
enum class SiteShortcutValidation {
    EMPTY_KEYWORD,
    KEYWORD_HAS_SPACE,
    KEYWORD_TAKEN,
    EMPTY_NAME,
    INVALID_URL,
    MISSING_PLACEHOLDER,
}

/**
 * The user's site shortcuts, kept on this phone only. The matching and the
 * validation are pure functions over a list, so they run on the JVM.
 */
object SiteShortcuts {
    const val PREFS_NAME = "zen_prefs"
    const val PREFS_KEY = "zen_site_shortcuts"

    private val _shortcuts = MutableStateFlow<List<SiteShortcut>>(emptyList())

    @Volatile
    private var loaded = false

    /** Every shortcut, in the order they were added. */
    val shortcuts: StateFlow<List<SiteShortcut>>
        get() {
            ensureLoaded()
            return _shortcuts
        }

    /** Reads the stored shortcuts once; later calls do nothing. Needs a context the first time. */
    fun ensureLoaded(context: Context? = null) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val ctx = context?.applicationContext
                ?: runCatching { AppContextHolder.appContext }.getOrNull()
                ?: return
            val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(PREFS_KEY, null)
            _shortcuts.value = decode(raw)
            loaded = true
        }
    }

    /** Adds a shortcut, or replaces the one with the same id. */
    fun save(context: Context, shortcut: SiteShortcut) {
        ensureLoaded(context)
        val normalised = shortcut.copy(keyword = normaliseKeyword(shortcut.keyword), name = shortcut.name.trim())
        val current = _shortcuts.value
        val next = if (current.any { it.id == normalised.id }) {
            current.map { if (it.id == normalised.id) normalised else it }
        } else {
            current + normalised
        }
        persist(context, next)
    }

    fun remove(context: Context, id: String) {
        ensureLoaded(context)
        persist(context, _shortcuts.value.filterNot { it.id == id })
    }

    fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

    private fun persist(context: Context, next: List<SiteShortcut>) {
        _shortcuts.value = next
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREFS_KEY, encode(next))
            .apply()
    }

    fun normaliseKeyword(keyword: String): String = keyword.trim().lowercase()

    /**
     * The shortcut a bar's text turns on, or null. It is a keyword and then
     * a double space: the second space is the one that switches the bar over,
     * so a single space, or a space after anything but a keyword, types as usual.
     *
     * Keyboards answer a double space in their own ways: two plain spaces, two
     * non-breaking spaces, or a full stop and one space ("yt. "). All of them
     * count as the double space.
     */
    fun activation(text: String, shortcuts: List<SiteShortcut>): SiteShortcut? {
        if (shortcuts.isEmpty()) return null
        val body = text.trimEnd()
        val trailing = text.length - body.length
        val word = when {
            trailing >= 2 -> body
            trailing == 1 && body.endsWith(".") -> body.removeSuffix(".")
            else -> return null
        }.trim()
        if (word.isEmpty() || word.any { it.isWhitespace() }) return null
        return shortcuts.firstOrNull { it.keyword.equals(word, ignoreCase = true) }
            // A keyword that itself ends in a full stop is not a keyboard's period.
            ?: shortcuts.firstOrNull { trailing == 1 && it.keyword.equals("$word.", ignoreCase = true) }
    }

    /**
     * null when the draft is ready to save, otherwise the first problem.
     * [editingId] is the shortcut being edited, which may keep its own keyword.
     */
    fun validate(
        keyword: String,
        name: String,
        template: String,
        existing: List<SiteShortcut>,
        editingId: String? = null,
    ): SiteShortcutValidation? {
        val word = normaliseKeyword(keyword)
        if (word.isEmpty()) return SiteShortcutValidation.EMPTY_KEYWORD
        if (word.any { it.isWhitespace() }) return SiteShortcutValidation.KEYWORD_HAS_SPACE
        if (existing.any { it.id != editingId && it.keyword == word }) return SiteShortcutValidation.KEYWORD_TAKEN
        return when (SearchEngineTemplate.validate(name, template)) {
            SearchEngineValidation.EMPTY_NAME -> SiteShortcutValidation.EMPTY_NAME
            SearchEngineValidation.INVALID_URL -> SiteShortcutValidation.INVALID_URL
            SearchEngineValidation.MISSING_PLACEHOLDER -> SiteShortcutValidation.MISSING_PLACEHOLDER
            null -> null
        }
    }

    internal fun encode(shortcuts: List<SiteShortcut>): String {
        val array = JSONArray()
        shortcuts.forEach {
            array.put(
                JSONObject()
                    .put("id", it.id)
                    .put("keyword", it.keyword)
                    .put("name", it.name)
                    .put("template", it.template),
            )
        }
        return array.toString()
    }

    internal fun decode(raw: String?): List<SiteShortcut> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val keyword = item.optString("keyword").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val template = item.optString("template").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                SiteShortcut(
                    id = item.optString("id").ifBlank { newId() },
                    keyword = normaliseKeyword(keyword),
                    name = item.optString("name").ifBlank { keyword },
                    template = template,
                )
            }
        }.getOrDefault(emptyList())
    }
}
