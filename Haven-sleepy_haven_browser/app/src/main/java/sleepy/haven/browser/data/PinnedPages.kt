package sleepy.haven.browser.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** A page pinned to the new-tab screen. Kept on this phone only: never synced to Zen. */
data class PinnedPage(val url: String, val title: String)

/** The phone's own pinned pages, shown as the Pinned row of the new-tab screen. */
object PinnedPages {
    private const val FILE = "pinned-pages.json"

    private var file: File? = null
    private var loading: Job? = null
    private val _pins = MutableStateFlow<List<PinnedPage>>(emptyList())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saveMutex = Mutex()

    /** In the order they were pinned. */
    val pins: StateFlow<List<PinnedPage>> = _pins.asStateFlow()

    fun start(context: Context) {
        val stored = File(context.filesDir, FILE)
        synchronized(this) { file = stored }
        loading = ioScope.launch {
            val saved = runCatching { decode(stored.readText()) }.getOrDefault(emptyList())
            synchronized(this@PinnedPages) {
                // Pins made while the file was still loading join the saved ones.
                _pins.value = (saved + _pins.value).distinctBy { it.url }
            }
        }
    }

    fun isPinned(url: String): Boolean = _pins.value.any { it.url == url }

    /** Pins the page, or lets it go when it already is pinned. */
    fun toggle(url: String, title: String) {
        if (url.isEmpty()) return
        synchronized(this) {
            _pins.value = if (isPinned(url)) {
                _pins.value.filterNot { it.url == url }
            } else {
                _pins.value + PinnedPage(url, title)
            }
        }
        save()
    }

    fun remove(url: String) {
        synchronized(this) {
            _pins.value = _pins.value.filterNot { it.url == url }
        }
        save()
    }

    private fun save() {
        val target = synchronized(this) { file } ?: return
        val load = loading
        ioScope.launch {
            // Writing before the load is done would replace the saved pins.
            load?.join()
            saveMutex.withLock {
                val currentPins = synchronized(this@PinnedPages) { _pins.value }
                runCatching { target.writeText(encode(currentPins)) }
            }
        }
    }

    private fun encode(pins: List<PinnedPage>): String {
        val array = JSONArray()
        for (pin in pins) {
            array.put(JSONObject().put("url", pin.url).put("title", pin.title))
        }
        return array.toString()
    }

    private fun decode(text: String): List<PinnedPage> {
        val array = JSONArray(text)
        return (0 until array.length()).mapNotNull { index ->
            val entry = array.optJSONObject(index) ?: return@mapNotNull null
            val url = entry.optString("url")
            if (url.isEmpty()) null else PinnedPage(url, entry.optString("title"))
        }
    }
}
