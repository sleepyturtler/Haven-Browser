package sleepy.haven.browser.data

import android.content.Context
import sleepy.haven.browser.sync.SyncClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class BookmarkItem(
    val id: String,
    val title: String,
    val url: String,
    val addedAt: Long = System.currentTimeMillis(),
)

object Bookmarks {
    private val _bookmarks = MutableStateFlow<List<BookmarkItem>>(emptyList())
    val bookmarks: StateFlow<List<BookmarkItem>> = _bookmarks.asStateFlow()

    private const val PREFS_NAME = "zen_bookmarks"
    private const val KEY_BOOKMARKS_JSON = "bookmarks_json"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun loadLocal(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_BOOKMARKS_JSON, null) ?: return
        val list = mutableListOf<BookmarkItem>()
        runCatching {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    BookmarkItem(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        title = obj.optString("title", ""),
                        url = obj.optString("url", ""),
                        addedAt = obj.optLong("addedAt", System.currentTimeMillis()),
                    ),
                )
            }
        }
        _bookmarks.value = list
    }

    private fun saveLocal(context: Context, list: List<BookmarkItem>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val array = JSONArray()
        for (item in list) {
            val obj = JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("url", item.url)
                .put("addedAt", item.addedAt)
            array.put(obj)
        }
        prefs.edit().putString(KEY_BOOKMARKS_JSON, array.toString()).apply()
    }

    fun isBookmarked(url: String): Boolean {
        if (url.isBlank() || url == "about:blank") return false
        val target = normalizeUrl(url)
        return _bookmarks.value.any { normalizeUrl(it.url) == target }
    }

    fun toggleBookmark(context: Context, url: String, title: String) {
        if (url.isBlank() || url == "about:blank") return
        val target = normalizeUrl(url)
        val existing = _bookmarks.value.firstOrNull { normalizeUrl(it.url) == target }
        if (existing != null) {
            removeBookmark(context, existing.id)
        } else {
            addBookmark(context, url, title)
        }
    }

    fun addBookmark(context: Context, url: String, title: String) {
        if (url.isBlank() || url == "about:blank") return
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        val item = BookmarkItem(id = id, title = title.ifBlank { url }, url = url)
        val updated = _bookmarks.value + item
        _bookmarks.value = updated
        saveLocal(context, updated)

        if (AccountStore.isSignedIn(context)) {
            scope.launch {
                runCatching {
                    AccountStore.withClient(context) { client ->
                        uploadBookmark(client, item)
                    }
                }
            }
        }
    }

    fun removeBookmark(context: Context, id: String) {
        val existing = _bookmarks.value.firstOrNull { it.id == id }
        val updated = _bookmarks.value.filterNot { it.id == id }
        _bookmarks.value = updated
        saveLocal(context, updated)

        if (existing != null && AccountStore.isSignedIn(context)) {
            scope.launch {
                runCatching {
                    AccountStore.withClient(context) { client ->
                        deleteBookmark(client, existing.id)
                    }
                }
            }
        }
    }

    suspend fun syncWithDesktop(context: Context) = withContext(Dispatchers.IO) {
        if (!AccountStore.isSignedIn(context)) return@withContext
        runCatching {
            AccountStore.withClient(context) { client ->
                val records = client.getRecords("bookmarks")
                val syncedList = mutableListOf<BookmarkItem>()
                for (record in records) {
                    val cleartext = try {
                        client.decryptRecord("bookmarks", record)
                    } catch (_: Exception) {
                        continue
                    }
                    if (cleartext.optBoolean("deleted", false)) continue
                    val type = cleartext.optString("type")
                    if (type == "bookmark") {
                        val bmkUri = cleartext.optString("bmkUri")
                        val bmkTitle = cleartext.optString("title")
                        val bmkId = cleartext.optString("id")
                        if (bmkUri.isNotEmpty()) {
                            syncedList.add(BookmarkItem(id = bmkId, title = bmkTitle, url = bmkUri))
                        }
                    }
                }
                if (syncedList.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        val currentUrls = _bookmarks.value.map { normalizeUrl(it.url) }.toSet()
                        val newFromSync = syncedList.filterNot { normalizeUrl(it.url) in currentUrls }
                        val merged = _bookmarks.value + newFromSync
                        _bookmarks.value = merged
                        saveLocal(context, merged)
                    }
                }
            }
        }
    }

    private fun uploadBookmark(client: SyncClient, item: BookmarkItem) {
        val payload = JSONObject()
            .put("id", item.id)
            .put("type", "bookmark")
            .put("title", item.title)
            .put("bmkUri", item.url)
            .put("parentid", "mobile")
        client.putRecord("bookmarks", item.id, payload)
    }

    private fun deleteBookmark(client: SyncClient, id: String) {
        val payload = JSONObject()
            .put("id", id)
            .put("deleted", true)
        client.putRecord("bookmarks", id, payload)
    }

    private fun normalizeUrl(url: String): String =
        url.trim().trimEnd('/')
}
