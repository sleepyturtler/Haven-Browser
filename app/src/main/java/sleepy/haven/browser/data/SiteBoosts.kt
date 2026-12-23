package sleepy.haven.browser.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Whether a Boost forces the page's light or dark look, or leaves it alone. */
enum class BoostMode(val wire: String) {
    AUTO("auto"),
    DARK("dark"),
    LIGHT("light"),
    ;

    companion object {
        fun fromWire(value: String?): BoostMode = entries.firstOrNull { it.wire == value } ?: AUTO
    }
}

/**
 * How one site is changed. The same Boost applies every time the site opens.
 * Colours are `#rrggbb` text, or null to leave the site's own.
 */
data class Boost(
    val enabled: Boolean = true,
    /** Text size as a percentage; 100 leaves the site's own. */
    val textScale: Int = 100,
    val mode: BoostMode = BoostMode.AUTO,
    val background: String? = null,
    val text: String? = null,
    val link: String? = null,
    /** CSS selectors of elements the user removed. */
    val zapped: List<String> = emptyList(),
) {
    /** Nothing here changes the site: a Boost like this need not be kept. */
    val isEmpty: Boolean
        get() = textScale == 100 && mode == BoostMode.AUTO && background == null &&
            text == null && link == null && zapped.isEmpty()

    fun stepped(direction: Int): Boost =
        copy(textScale = (textScale + direction * TEXT_STEP).coerceIn(MIN_TEXT_SCALE, MAX_TEXT_SCALE))

    /** What the page's script receives. */
    fun toWire(): JSONObject = JSONObject()
        .put("enabled", enabled)
        .put("textScale", textScale)
        .put("mode", mode.wire)
        .put("background", background ?: JSONObject.NULL)
        .put("text", text ?: JSONObject.NULL)
        .put("link", link ?: JSONObject.NULL)
        .put("zapped", JSONArray(zapped))

    companion object {
        const val MIN_TEXT_SCALE = 70
        const val MAX_TEXT_SCALE = 250
        const val TEXT_STEP = 10

        private val HEX = Regex("^#[0-9a-fA-F]{6}$")

        fun fromWire(json: JSONObject): Boost = Boost(
            enabled = json.optBoolean("enabled", true),
            textScale = json.optInt("textScale", 100).coerceIn(MIN_TEXT_SCALE, MAX_TEXT_SCALE),
            mode = BoostMode.fromWire(json.optString("mode")),
            background = json.optString("background").takeIf { it.matches(HEX) },
            text = json.optString("text").takeIf { it.matches(HEX) },
            link = json.optString("link").takeIf { it.matches(HEX) },
            zapped = json.optJSONArray("zapped")?.let { array ->
                (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
            }.orEmpty(),
        )
    }
}

/**
 * Boosts by site, kept on this phone. `www.` folds into the bare host, so one
 * Boost covers both, the same rule as the site permissions.
 */
object SiteBoosts {
    private const val PREFS_NAME = "zen_prefs"
    private const val PREFS_KEY = "site_boosts"

    private val _all = MutableStateFlow<Map<String, Boost>>(emptyMap())

    @Volatile
    private var loaded = false

    /** Every site's Boost, by folded host. */
    val all: StateFlow<Map<String, Boost>>
        get() {
            ensureLoaded()
            return _all
        }

    fun ensureLoaded(context: Context? = null) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val ctx = context?.applicationContext
                ?: runCatching { AppContextHolder.appContext }.getOrNull()
                ?: return
            val raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(PREFS_KEY, null)
            _all.value = decode(raw)
            loaded = true
        }
    }

    private val _drafts = MutableStateFlow<Map<String, Boost>>(emptyMap())

    /**
     * Changes the user made on the Boost page and has not saved. They are shown
     * on the open page as a preview, kept in memory only, and gone when saved,
     * discarded or the app is closed.
     */
    val drafts: StateFlow<Map<String, Boost>> get() = _drafts

    fun draftFor(host: String): Boost? = _drafts.value[foldedSiteHost(host)]

    fun setDraft(host: String, boost: Boost) {
        _drafts.value = _drafts.value + (foldedSiteHost(host) to boost)
    }

    fun clearDraft(host: String) {
        _drafts.value = _drafts.value - foldedSiteHost(host)
    }

    /** What the site should look like right now: the preview if there is one, else the saved Boost. */
    fun effectiveFor(host: String): Boost? = draftFor(host) ?: forHost(host)

    /** Saves the preview as the site's Boost. */
    fun commit(context: Context, host: String) {
        val draft = draftFor(host) ?: return
        ensureLoaded(context)
        val key = foldedSiteHost(host)
        val map = _all.value.toMutableMap()
        if (draft.isEmpty) map.remove(key) else map[key] = draft
        persist(context, map)
        clearDraft(host)
    }

    /** The Boost for [host], or null when the site has none. */
    fun forHost(host: String): Boost? {
        ensureLoaded()
        return _all.value[foldedSiteHost(host)]
    }

    /** Changes a site's Boost. A Boost that changes nothing is dropped, so the list holds only real ones. */
    fun update(context: Context, host: String, change: (Boost) -> Boost): Boost {
        ensureLoaded(context)
        val key = foldedSiteHost(host)
        val next = change(_all.value[key] ?: Boost())
        val map = _all.value.toMutableMap()
        if (next.isEmpty) map.remove(key) else map[key] = next
        persist(context, map)
        return next
    }

    /** Adds a zapped selector, once. */
    fun addZapped(context: Context, host: String, selector: String) {
        if (selector.isBlank()) return
        // With a preview open the removal joins it; otherwise it is saved at once.
        val draft = draftFor(host)
        if (draft != null) {
            if (selector !in draft.zapped) setDraft(host, draft.copy(zapped = draft.zapped + selector))
            return
        }
        update(context, host) { b -> if (selector in b.zapped) b else b.copy(zapped = b.zapped + selector) }
    }

    /** Takes a zapped selector back, when a removal is undone. */
    fun removeZapped(context: Context, host: String, selector: String) {
        if (selector.isBlank()) return
        val draft = draftFor(host)
        if (draft != null) {
            if (selector in draft.zapped) setDraft(host, draft.copy(zapped = draft.zapped - selector))
            return
        }
        update(context, host) { b -> if (selector in b.zapped) b.copy(zapped = b.zapped - selector) else b }
    }

    fun remove(context: Context, host: String) {
        ensureLoaded(context)
        clearDraft(host)
        persist(context, _all.value - foldedSiteHost(host))
    }

    private fun persist(context: Context, map: Map<String, Boost>) {
        _all.value = map
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREFS_KEY, encode(map))
            .apply()
    }

    internal fun encode(map: Map<String, Boost>): String {
        val root = JSONObject()
        map.forEach { (host, boost) -> root.put(host, boost.toWire()) }
        return root.toString()
    }

    internal fun decode(raw: String?): Map<String, Boost> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            root.keys().asSequence().mapNotNull { host ->
                root.optJSONObject(host)?.let { host to Boost.fromWire(it) }
            }.toMap()
        }.getOrDefault(emptyMap())
    }
}
