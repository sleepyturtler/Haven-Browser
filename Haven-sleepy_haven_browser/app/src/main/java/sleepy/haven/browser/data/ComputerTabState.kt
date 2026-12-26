package sleepy.haven.browser.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * What Haven remembers about a Firefox computer's tabs: the order given here
 * (Firefox Sync has no way to move tabs on the computer) and the tabs asked to
 * close that the computer has not reported gone yet.
 */
object ComputerTabState {
    /** How long Firefox's close command stays deliverable. */
    private const val CLOSE_TTL_MS = 2 * 24 * 60 * 60 * 1000L

    private fun prefs(context: Context) = context.getSharedPreferences("computer_tabs", Context.MODE_PRIVATE)

    fun order(context: Context, computerId: String): List<String> = runCatching {
        val array = JSONArray(prefs(context).getString("order_$computerId", "[]"))
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    fun setOrder(context: Context, computerId: String, urls: List<String>) {
        prefs(context).edit().putString("order_$computerId", JSONArray(urls).toString()).apply()
    }

    /** Addresses still to hide: asked to close, still listed in [open] and not expired. */
    fun closed(context: Context, computerId: String, open: Set<String>): Set<String> {
        val saved = closedMap(context, computerId)
        val now = System.currentTimeMillis()
        return saved.keys().asSequence().filter { it in open && now - saved.optLong(it) < CLOSE_TTL_MS }.toSet()
    }

    fun setClosed(context: Context, computerId: String, url: String, closed: Boolean) {
        val saved = closedMap(context, computerId)
        if (closed) saved.put(url, System.currentTimeMillis()) else saved.remove(url)
        prefs(context).edit().putString("closed_$computerId", saved.toString()).apply()
    }

    private fun closedMap(context: Context, computerId: String): JSONObject =
        runCatching { JSONObject(prefs(context).getString("closed_$computerId", "{}")!!) }.getOrDefault(JSONObject())

    /** [items] in the saved order; anything new keeps its place after them. */
    fun <T> arrange(items: List<T>, order: List<String>, url: (T) -> String): List<T> {
        val rank = HashMap<String, Int>()
        order.forEachIndexed { i, u -> rank.putIfAbsent(u, i) }
        return items.sortedBy { rank[url(it)] ?: Int.MAX_VALUE }
    }
}
