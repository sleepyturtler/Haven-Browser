package sleepy.haven.browser.ui.browser

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A download that has ended, kept so it can be found again later. */
internal data class FinishedDownload(
    val name: String,
    val uri: String,
    val time: Long,
    val failed: Boolean,
)

/** The last downloads, newest first. Private pages' files are listed too: the files stay anyway. */
internal object DownloadHistory {
    private const val PREFS = "download_history"
    private const val KEY = "items"
    private const val MAX = 30

    private val _items = MutableStateFlow<List<FinishedDownload>>(emptyList())
    val items: StateFlow<List<FinishedDownload>> = _items

    /** Where each running download is being written, by task id. */
    private val targets = HashMap<Long, Uri>()
    private var app: Context? = null

    fun load(context: Context) {
        if (app != null) return
        app = context.applicationContext
        val raw = prefs()?.getString(KEY, null) ?: return
        _items.value = runCatching {
            val array = JSONArray(raw)
            List(array.length()) {
                val o = array.getJSONObject(it)
                FinishedDownload(o.getString("name"), o.getString("uri"), o.getLong("time"), o.getBoolean("failed"))
            }
        }.getOrDefault(emptyList())
    }

    fun writingTo(context: Context, id: Long, destination: Uri) {
        load(context)
        synchronized(targets) { targets[id] = destination }
        // So the file can still be opened after the app restarts.
        // Write too, so it can be deleted from the list; some providers only give read.
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(destination, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.onFailure {
            runCatching { context.contentResolver.takePersistableUriPermission(destination, read) }
        }
    }

    fun finished(id: Long, name: String, failed: Boolean) {
        val uri = synchronized(targets) { targets.remove(id) } ?: return
        keep(listOf(FinishedDownload(name, uri.toString(), System.currentTimeMillis(), failed)) + _items.value)
    }

    fun forget(id: Long) {
        synchronized(targets) { targets.remove(id) }
    }

    fun clear() = keep(emptyList())

    private fun prefs() = app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keep(list: List<FinishedDownload>) {
        _items.value = list.take(MAX)
        val array = JSONArray()
        _items.value.forEach {
            array.put(JSONObject().put("name", it.name).put("uri", it.uri).put("time", it.time).put("failed", it.failed))
        }
        prefs()?.edit()?.putString(KEY, array.toString())?.apply()
    }

    fun remove(item: FinishedDownload) = keep(_items.value - item)

    /** The saved file's size in bytes; null when it is gone or its provider does not say. */
    fun size(context: Context, item: FinishedDownload): Long? = runCatching {
        context.contentResolver
            .query(Uri.parse(item.uri), arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    }.getOrNull()

    /** Deletes the file itself and its entry. False when the file could not be deleted. */
    fun delete(context: Context, item: FinishedDownload): Boolean {
        val uri = Uri.parse(item.uri)
        val gone = runCatching {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
        if (gone) remove(item)
        return gone
    }

    /**
     * Shows the folder holding the file in the phone's file app. Only shared storage says which
     * folder that is; anything else opens the file app's Downloads.
     */
    fun showInFiles(context: Context, item: FinishedDownload): Boolean {
        val uri = Uri.parse(item.uri)
        val folder = runCatching {
            val authority = uri.authority
            require(authority == "com.android.externalstorage.documents")
            val id = DocumentsContract.getDocumentId(uri)
            val parent = if ('/' in id) id.substringBeforeLast('/') else id.substringBefore(':') + ":"
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(
                    DocumentsContract.buildDocumentUri(authority, parent),
                    DocumentsContract.Document.MIME_TYPE_DIR,
                )
        }.getOrNull()
        return listOfNotNull(folder, Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)).any {
            runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        }
    }
}
