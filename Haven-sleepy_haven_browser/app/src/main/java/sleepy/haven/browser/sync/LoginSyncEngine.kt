package sleepy.haven.browser.sync

import kotlinx.coroutines.CancellationException
import org.json.JSONException
import org.json.JSONObject
import sleepy.haven.browser.data.LoginStore

/** The server side of the `passwords` collection, as the engine needs it. */
interface LoginRemote {
    fun metaGlobalPayload(): String?
    fun readAll(): RemoteLogins
    fun post(records: List<JSONObject>, ifUnmodifiedSince: String): PostOutcome
}

class SyncClientLoginRemote(private val client: SyncClient) : LoginRemote {
    override fun metaGlobalPayload(): String? = client.metaGlobalPayload()

    override fun readAll(): RemoteLogins {
        val read = client.getCollectionWithMetadata(COLLECTION)
        val items = read.records.map { record ->
            val id = record.optString("id")
            if (record.optBoolean("deleted")) return@map RemoteLogin(id, null, deleted = true)
            try {
                val clear = client.decryptRecord(COLLECTION, record)
                if (clear.optBoolean("deleted")) return@map RemoteLogin(id, null, deleted = true)
                val login = LoginRecord.fromWire(id, clear)
                if (login == null || login.guid != id) RemoteLogin(id, null, unreadable = true)
                else RemoteLogin(id, login)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RemoteLogin(id, null, unreadable = true)
            }
        }
        return RemoteLogins(items, read.lastModified ?: "0", read.records)
    }

    override fun post(records: List<JSONObject>, ifUnmodifiedSince: String): PostOutcome =
        client.postRecords(COLLECTION, records, ifUnmodifiedSince)

    private companion object {
        const val COLLECTION = "passwords"
    }
}

data class LoginSyncResult(
    val pulled: Int,
    val uploaded: Int,
    /** Changes waiting for an upload that did not happen. */
    val pendingWrites: Int,
    /** The server's sync version or engine list is not one Haven writes to. */
    val writesBlockedByServer: Boolean,
    val failed: Int,
)

/**
 * Two-way sync of logins. Blocking: call off the main thread. Pulls always
 * happen; pushes need [writesEnabled], a server Haven recognises, and a backup
 * of the server's records taken once before the first push.
 */
class LoginSyncEngine(
    private val remote: LoginRemote,
    private val store: LoginStore,
    private val backup: (List<JSONObject>) -> Unit,
    private val writesEnabled: () -> Boolean,
) {
    /** Server records the last [sync] could not decode (and therefore left alone). */
    @Volatile
    var lastSkipped: Int = 0
        private set

    fun sync(): LoginSyncResult {
        var attempt = 0
        while (true) {
            attempt++
            val serverOk = metaAllowsWrites(remote.metaGlobalPayload())
            val read = remote.readAll()
            lastSkipped = read.items.count { it.unreadable }
            val plan = store.reconcile(read)
            val canWrite = serverOk && writesEnabled()
            if (plan.uploads.isEmpty() || !canWrite) {
                return LoginSyncResult(
                    pulled = plan.pulled,
                    uploaded = 0,
                    pendingWrites = if (canWrite) 0 else plan.uploads.size,
                    writesBlockedByServer = !serverOk,
                    failed = 0,
                )
            }
            if (!store.backupTaken) {
                backup(read.rawRecords)
                store.markBackupTaken()
            }
            var uploaded = 0
            var retry = false
            for (chunk in plan.uploads.chunked(BATCH)) {
                when (val outcome = remote.post(chunk.map { it.wire }, read.lastModified)) {
                    is PostOutcome.Applied -> {
                        store.markUploaded(chunk)
                        uploaded += chunk.size
                    }
                    // The collection moved on (possibly through our own earlier chunk): read again.
                    is PostOutcome.PreconditionFailed -> {
                        retry = true
                        break
                    }
                    is PostOutcome.PartialFailure -> {
                        val bad = outcome.failed.keys + outcome.missingIds
                        val ok = chunk.filter { it.guid !in bad }
                        store.markUploaded(ok)
                        return LoginSyncResult(
                            pulled = plan.pulled,
                            uploaded = uploaded + ok.size,
                            pendingWrites = plan.uploads.size - uploaded - ok.size,
                            writesBlockedByServer = false,
                            failed = chunk.size - ok.size,
                        )
                    }
                }
            }
            if (!retry) {
                return LoginSyncResult(plan.pulled, uploaded, 0, false, 0)
            }
            if (attempt >= MAX_ATTEMPTS) throw SyncError.Conflict("passwords changed while uploading")
        }
    }

    companion object {
        private const val BATCH = 100
        private const val MAX_ATTEMPTS = 3

        /**
         * Writes need the standard sync version, and an engine list that still
         * has passwords at a version Haven knows. A server where the person
         * turned password sync off stays read-only.
         */
        fun metaAllowsWrites(payload: String?): Boolean {
            if (payload == null) return true
            val meta = try {
                JSONObject(payload)
            } catch (_: JSONException) {
                return false
            }
            if (meta.has("storageVersion") && (meta.opt("storageVersion") as? Number)?.toDouble() != 5.0) return false
            val engines = meta.optJSONObject("engines") ?: return false
            val passwords = engines.optJSONObject("passwords") ?: return false
            val version = (passwords.opt("version") as? Number)?.toDouble() ?: return false
            return version <= 1.0
        }
    }
}
