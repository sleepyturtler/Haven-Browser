package sleepy.haven.browser.data

import android.content.Context
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * A page that was archived because nobody touched it for the chosen time.
 * It keeps what the archive screen draws: the name, the address and a
 * picture of the page as it was.
 */
data class ArchivedPage(
    val id: String,
    val url: String,
    val title: String,
    val archivedAt: Long,
    /** When the page was last in use, before it was archived. */
    val lastUsedAt: Long,
    /** Whether a picture of the page was stored with it. */
    val hasPreview: Boolean,
)

/**
 * Pages archived by the automatic archiving, newest first.
 *
 * They live under [dir] as one JSON file plus one picture per page. They
 * belong to the phone, not to the account, and the app's backup rules leave
 * them out. An archived page is deleted for good after [RETENTION_MILLIS].
 */
class ArchivedPagesStore(
    private val dir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _pages = MutableStateFlow(read())

    /** Newest archived first. */
    val pages: StateFlow<List<ArchivedPage>> = _pages

    init {
        purgeExpired()
    }

    fun previewFile(id: String): File = File(dir, "$id.jpg")

    /**
     * Archives a page. [preview] is the page's picture, copied before the
     * open page lets go of it. Archiving the same address again replaces the
     * older copy, so one address is one card.
     */
    fun archive(url: String, title: String, lastUsedAt: Long, preview: File?): ArchivedPage {
        val id = UUID.randomUUID().toString()
        val copied = preview != null && runCatching {
            dir.mkdirs()
            preview.exists() && preview.copyTo(previewFile(id), overwrite = true).exists()
        }.getOrDefault(false)
        val page = ArchivedPage(
            id = id,
            url = url,
            title = title,
            archivedAt = now(),
            lastUsedAt = lastUsedAt,
            hasPreview = copied,
        )
        synchronized(this) {
            val same = _pages.value.filter { it.url == url }
            same.forEach { previewFile(it.id).delete() }
            write(listOf(page) + _pages.value.filterNot { it.url == url })
        }
        return page
    }

    /** Deletes an archived page for good: the card's own close. */
    fun remove(id: String) {
        synchronized(this) {
            if (_pages.value.none { it.id == id }) return
            previewFile(id).delete()
            write(_pages.value.filterNot { it.id == id })
        }
    }

    /** Takes a page out of the archive so it can open again. Returns it, or null if it is gone. */
    fun unarchive(id: String): ArchivedPage? {
        val page = _pages.value.firstOrNull { it.id == id } ?: return null
        remove(id)
        return page
    }

    /** Archived pages older than the retention period go for good. */
    fun purgeExpired() {
        synchronized(this) {
            val deadline = now() - RETENTION_MILLIS
            val gone = _pages.value.filter { it.archivedAt <= deadline }
            if (gone.isEmpty()) return
            gone.forEach { previewFile(it.id).delete() }
            write(_pages.value - gone.toSet())
        }
    }

    /** Days an archived page has left before it is deleted, at least one while it is still there. */
    fun daysLeft(page: ArchivedPage): Int {
        val left = page.archivedAt + RETENTION_MILLIS - now()
        return ((left + DAY_MILLIS - 1) / DAY_MILLIS).toInt().coerceAtLeast(1)
    }

    private fun write(next: List<ArchivedPage>) {
        _pages.value = next
        dir.mkdirs()
        val temp = File(dir, "$FILE_NAME.tmp")
        // A full disk must not take the app down: the list in memory still
        // holds and the next change tries again.
        val written = runCatching {
            temp.writeText(encode(next))
            temp.renameTo(File(dir, FILE_NAME))
        }.getOrDefault(false)
        if (!written) temp.delete()
    }

    private fun read(): List<ArchivedPage> {
        val file = File(dir, FILE_NAME)
        if (!file.exists()) return emptyList()
        // A damaged file loses the list, not the app.
        return runCatching { decode(file.readText()) }.getOrDefault(emptyList())
    }

    companion object {
        private const val FILE_NAME = "archive.json"
        private const val DAY_MILLIS = 86_400_000L

        /** How long an archived page is kept before it is deleted: 30 days. */
        const val RETENTION_MILLIS = 30 * DAY_MILLIS

        @Volatile private var shared: ArchivedPagesStore? = null

        fun shared(context: Context): ArchivedPagesStore =
            shared ?: synchronized(this) {
                shared ?: ArchivedPagesStore(
                    File(context.applicationContext.noBackupFilesDir, "archived_pages"),
                ).also { shared = it }
            }

        internal fun encode(pages: List<ArchivedPage>): String {
            val array = JSONArray()
            for (page in pages) {
                array.put(
                    JSONObject()
                        .put("id", page.id)
                        .put("url", page.url)
                        .put("title", page.title)
                        .put("archivedAt", page.archivedAt)
                        .put("lastUsedAt", page.lastUsedAt)
                        .put("hasPreview", page.hasPreview),
                )
            }
            return array.toString()
        }

        internal fun decode(raw: String): List<ArchivedPage> {
            val array = JSONArray(raw)
            return (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                ArchivedPage(
                    id = item.getString("id"),
                    url = item.getString("url"),
                    title = item.optString("title"),
                    archivedAt = item.getLong("archivedAt"),
                    lastUsedAt = item.optLong("lastUsedAt", item.getLong("archivedAt")),
                    hasPreview = item.optBoolean("hasPreview", false),
                )
            }.sortedByDescending { it.archivedAt }
        }
    }
}
