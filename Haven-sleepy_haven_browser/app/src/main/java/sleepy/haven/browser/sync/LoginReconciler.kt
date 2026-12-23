package sleepy.haven.browser.sync

import org.json.JSONObject

/** One server record of the `passwords` collection after decryption. */
class RemoteLogin(
    val id: String,
    /** Null for a tombstone or a record this app cannot read. */
    val login: LoginRecord?,
    val deleted: Boolean = false,
    /** Exists on the server but could not be decoded: never overwrite or delete it. */
    val unreadable: Boolean = false,
)

class RemoteLogins(
    val items: List<RemoteLogin>,
    /** The collection's `X-Last-Modified` for the read. */
    val lastModified: String,
    /** The records as the server sent them, still encrypted. */
    val rawRecords: List<JSONObject>,
)

/**
 * Pure three-way reconcile between what the device holds and what the server
 * sent. It never decides to touch a record it could not read.
 */
internal object LoginReconciler {
    class Upload(val guid: String, val wire: JSONObject, /** Null for a tombstone. */ val canonical: String?)

    class Outcome(val items: Map<String, StoredLogin>, val uploads: List<Upload>, val pulled: Int)

    fun reconcile(local: Map<String, StoredLogin>, remote: RemoteLogins): Outcome {
        val remoteById = remote.items.mapNotNull { r -> r.login?.let { r.id to it } }.toMap()
        val protectedIds = remote.items.filter { it.unreadable }.map { it.id }.toSet()
        val adjusted = rekey(local, remoteById)
        val out = LinkedHashMap<String, StoredLogin>()
        val uploads = mutableListOf<Upload>()
        var pulled = 0

        fun adopt(id: String, r: LoginRecord) {
            out[id] = StoredLogin(r, LoginSyncStatus.SYNCED, r)
            pulled++
        }

        for (id in (adjusted.keys + remoteById.keys).distinct()) {
            val l = adjusted[id]
            val r = remoteById[id]
            if (r == null && l != null && id in protectedIds) {
                out[id] = l
                continue
            }
            if (r != null && l == null) {
                adopt(id, r)
            } else if (r != null && l != null) {
                when (l.status) {
                    LoginSyncStatus.SYNCED ->
                        if (l.mirror == null || r.canonical() != l.mirror.canonical()) adopt(id, r) else out[id] = l
                    LoginSyncStatus.NEW, LoginSyncStatus.CHANGED -> {
                        val merged = if (l.status == LoginSyncStatus.NEW && l.record.password == r.password) r
                        else LoginMerge.merge(l.record, r)
                        if (merged.canonical() == r.canonical()) {
                            adopt(id, r)
                        } else {
                            out[id] = StoredLogin(merged, LoginSyncStatus.CHANGED, r)
                            uploads += Upload(id, merged.raw, merged.canonical())
                        }
                    }
                    LoginSyncStatus.DELETED ->
                        if (l.mirror != null && l.mirror.canonical() == r.canonical()) {
                            out[id] = l
                            uploads += Upload(id, JSONObject().put("id", id).put("deleted", true), null)
                        } else {
                            // The server copy changed after the delete: keep it, never lose an edit.
                            adopt(id, r)
                        }
                }
            } else if (l != null) {
                when (l.status) {
                    // Gone from the server: another device deleted it.
                    LoginSyncStatus.SYNCED, LoginSyncStatus.DELETED -> Unit
                    LoginSyncStatus.NEW, LoginSyncStatus.CHANGED -> {
                        out[id] = StoredLogin(l.record, LoginSyncStatus.NEW, null)
                        uploads += Upload(id, l.record.raw, l.record.canonical())
                    }
                }
            }
        }
        return Outcome(out, uploads, pulled)
    }

    /** A new login equal to a server login under another guid becomes that login. */
    private fun rekey(local: Map<String, StoredLogin>, remoteById: Map<String, LoginRecord>): Map<String, StoredLogin> {
        val byIdentity = remoteById.values.groupBy { it.identity() }
        val result = LinkedHashMap<String, StoredLogin>()
        for ((guid, item) in local) {
            if (item.status == LoginSyncStatus.NEW && guid !in remoteById) {
                val match = byIdentity[item.record.identity()]
                    ?.singleOrNull { it.guid !in local && it.guid !in result }
                if (match != null) {
                    val raw = item.record.copyRaw().put("id", match.guid)
                    result[match.guid] = StoredLogin(LoginRecord(raw), LoginSyncStatus.NEW, null)
                    continue
                }
            }
            result[guid] = item
        }
        return result
    }
}
