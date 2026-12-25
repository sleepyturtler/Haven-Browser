package sleepy.haven.browser.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** Nicknames for the account's computers, and the ones removed from Haven. Kept on this phone only. */
object DeviceNames {
    private const val HIDDEN = "hidden:"

    /** Goes up on every change, so screens that show computers can follow. */
    var revision by mutableIntStateOf(0)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("device_names", Context.MODE_PRIVATE)

    fun get(context: Context, id: String): String? = prefs(context).getString(id, null)

    /** A blank name goes back to the computer's own. */
    fun set(context: Context, id: String, name: String) {
        prefs(context).edit().apply { if (name.isBlank()) remove(id) else putString(id, name.trim()) }.apply()
        revision++
    }

    fun isHidden(context: Context, id: String): Boolean = prefs(context).contains(HIDDEN + id)

    /** Removes the computer from Haven only. [name] is kept to list it for restoring. */
    fun hide(context: Context, id: String, name: String) {
        prefs(context).edit().putString(HIDDEN + id, name).apply()
        revision++
    }

    fun restore(context: Context, id: String) {
        prefs(context).edit().remove(HIDDEN + id).apply()
        revision++
    }

    /** Removed computers as id to name. */
    fun hidden(context: Context): List<Pair<String, String>> =
        prefs(context).all.entries
            .filter { it.key.startsWith(HIDDEN) }
            .map { it.key.removePrefix(HIDDEN) to it.value.toString() }
            .sortedBy { it.second.lowercase() }
}
