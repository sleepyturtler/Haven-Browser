package sleepy.haven.browser.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import sleepy.haven.browser.sync.LoginReconciler
import sleepy.haven.browser.sync.LoginRecord
import sleepy.haven.browser.sync.LoginSyncStatus
import sleepy.haven.browser.sync.RemoteLogins
import sleepy.haven.browser.sync.StoredLogin
import sleepy.haven.browser.sync.SyncError
import java.io.File
import java.net.URI

/** Where the serialized store lives. Implementations must never fall back to plaintext. */
interface LoginPersistence {
    /** The stored text, null when nothing was stored yet. Throws when storage is unavailable. */
    fun read(): String?
    fun write(value: String): Boolean
}

class LoginInput(
    val origin: String,
    val formSubmitUrl: String?,
    val httpRealm: String?,
    val username: String,
    val password: String,
    val usernameField: String = "",
    val passwordField: String = "",
)

/**
 * The device's own logins. Works signed out; signing in only adds sync state.
 * Records keep their whole Firefox Sync cleartext so a round trip loses nothing.
 */
class LoginStore(
    private val persistence: LoginPersistence,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val items = LinkedHashMap<String, StoredLogin>()
    private var backupDone = false
    private var loadFailed = false
    private val _logins = MutableStateFlow<List<LoginRecord>>(emptyList())

    /** The logins to show and fill: everything not deleted. */
    val logins: StateFlow<List<LoginRecord>> = _logins.asStateFlow()

    init {
        synchronized(this) {
            try {
                persistence.read()?.let { decode(it) }
            } catch (e: Exception) {
                loadFailed = true
            }
            publish()
        }
    }

    val backupTaken: Boolean get() = synchronized(this) { backupDone }

    @Synchronized
    fun markBackupTaken() {
        backupDone = true
        persistOrThrow()
    }

    @Synchronized
    fun forOrigin(origin: String): List<LoginRecord> {
        val key = originKey(origin) ?: return emptyList()
        return items.values.filter { it.status != LoginSyncStatus.DELETED && originKey(it.record.origin) == key }
            .map { it.record }
    }

    /**
     * Logins for a base domain such as `example.com`: that host and its subdomains.
     * This is the lookup GeckoView's autofill makes.
     */
    @Synchronized
    fun forDomain(domain: String): List<LoginRecord> {
        val wanted = domain.trim().lowercase().removePrefix("www.")
        if (wanted.isEmpty()) return emptyList()
        return items.values.filter { it.status != LoginSyncStatus.DELETED }.map { it.record }.filter { record ->
            val host = runCatching { URI(record.origin).host }.getOrNull()?.lowercase()?.removePrefix("www.")
            host != null && (host == wanted || host.endsWith(".$wanted"))
        }
    }

    @Synchronized
    fun find(guid: String): LoginRecord? = items[guid]?.takeIf { it.status != LoginSyncStatus.DELETED }?.record

    /** Saves a login typed or captured on a page. An existing login for the same site and user is updated. */
    @Synchronized
    fun save(input: LoginInput): LoginRecord {
        val now = clock()
        fun build(guid: String = LoginRecord.newGuid()) = LoginRecord.create(
            input.origin, input.formSubmitUrl, input.httpRealm, input.username, input.password,
            input.usernameField, input.passwordField, now, guid,
        )
        val identity = build("probe").identity()
        val existing = items.values.firstOrNull { it.record.identity() == identity }
        val stored = when {
            existing == null -> StoredLogin(build(), LoginSyncStatus.NEW, null)
            existing.status != LoginSyncStatus.DELETED && existing.record.password == input.password ->
                return existing.record
            else -> {
                val raw = existing.record.copyRaw()
                raw.put("password", input.password)
                raw.put("timePasswordChanged", now)
                raw.put("timeLastUsed", now)
                StoredLogin(LoginRecord(raw), editedStatus(existing), existing.mirror)
            }
        }
        items[stored.record.guid] = stored
        persistOrThrow()
        publish()
        return stored.record
    }

    /** Edits the username and password of a login the person sees in the list. */
    @Synchronized
    fun update(guid: String, username: String, password: String): LoginRecord? {
        val existing = items[guid]?.takeIf { it.status != LoginSyncStatus.DELETED } ?: return null
        if (existing.record.username == username && existing.record.password == password) return existing.record
        val raw = existing.record.copyRaw()
        raw.put("username", username)
        raw.put("password", password)
        raw.put("timePasswordChanged", clock())
        val stored = StoredLogin(LoginRecord(raw), editedStatus(existing), existing.mirror)
        items[guid] = stored
        persistOrThrow()
        publish()
        return stored.record
    }

    @Synchronized
    fun delete(guid: String) {
        val existing = items[guid] ?: return
        if (existing.status == LoginSyncStatus.NEW) {
            items.remove(guid)
        } else {
            items[guid] = StoredLogin(existing.record, LoginSyncStatus.DELETED, existing.mirror)
        }
        persistOrThrow()
        publish()
    }

    /**
     * A fill counts as a use. Kept local on purpose: it never makes a login
     * dirty, so autofilling does not cause uploads. The next pull may drop it.
     */
    @Synchronized
    fun markUsed(guid: String) {
        val existing = items[guid]?.takeIf { it.status != LoginSyncStatus.DELETED } ?: return
        val raw = existing.record.copyRaw()
        raw.put("timesUsed", existing.record.timesUsed + 1)
        raw.put("timeLastUsed", clock())
        items[guid] = StoredLogin(LoginRecord(raw), existing.status, existing.mirror)
        persistOrThrow()
        publish()
    }

    /** Applies a server read and returns what must be uploaded. */
    @Synchronized
    internal fun reconcile(remote: RemoteLogins): LoginReconciler.Outcome {
        failIfUnavailable()
        val outcome = LoginReconciler.reconcile(LinkedHashMap(items), remote)
        items.clear()
        items.putAll(outcome.items)
        persistOrThrow()
        publish()
        return outcome
    }

    /** Marks uploads as synced, unless the login was edited again while they were on the wire. */
    @Synchronized
    internal fun markUploaded(uploads: List<LoginReconciler.Upload>) {
        for (upload in uploads) {
            val item = items[upload.guid] ?: continue
            if (upload.canonical == null) {
                if (item.status == LoginSyncStatus.DELETED) items.remove(upload.guid)
            } else if (item.status != LoginSyncStatus.DELETED && item.record.canonical() == upload.canonical) {
                items[upload.guid] = StoredLogin(item.record, LoginSyncStatus.SYNCED, item.record)
            }
        }
        persistOrThrow()
        publish()
    }

    /** Signing out: keep the logins, forget everything about the server. */
    @Synchronized
    fun clearSyncState() {
        val kept = items.values.filter { it.status != LoginSyncStatus.DELETED }
        items.clear()
        for (item in kept) items[item.record.guid] = StoredLogin(item.record, LoginSyncStatus.NEW, null)
        backupDone = false
        persistOrThrow()
        publish()
    }

    @Synchronized
    fun wipe() {
        items.clear()
        backupDone = false
        persistOrThrow()
        publish()
    }

    private fun editedStatus(existing: StoredLogin) =
        if (existing.status == LoginSyncStatus.NEW) LoginSyncStatus.NEW else LoginSyncStatus.CHANGED

    private fun publish() {
        _logins.value = items.values.filter { it.status != LoginSyncStatus.DELETED }.map { it.record }
    }

    private fun failIfUnavailable() {
        if (loadFailed) throw SyncError.StorageUnavailable
    }

    private fun persistOrThrow() {
        failIfUnavailable()
        if (!persistence.write(encode())) throw SyncError.StorageUnavailable
    }

    private fun encode(): String {
        val array = JSONArray()
        for (item in items.values) {
            val entry = JSONObject()
            entry.put("record", item.record.raw)
            entry.put("status", item.status.name)
            if (item.mirror != null) entry.put("mirror", item.mirror.raw)
            array.put(entry)
        }
        return JSONObject().put("version", 1).put("backupDone", backupDone).put("items", array).toString()
    }

    private fun decode(text: String) {
        val root = JSONObject(text)
        backupDone = root.optBoolean("backupDone", false)
        val array = root.getJSONArray("items")
        for (i in 0 until array.length()) {
            val entry = array.getJSONObject(i)
            val record = LoginRecord(entry.getJSONObject("record"))
            val mirror = entry.optJSONObject("mirror")?.let { LoginRecord(it) }
            items[record.guid] = StoredLogin(record, LoginSyncStatus.valueOf(entry.getString("status")), mirror)
        }
    }

    companion object {
        @Volatile
        private var instance: LoginStore? = null

        fun shared(context: Context): LoginStore = instance ?: synchronized(this) {
            instance ?: LoginStore(EncryptedLoginPersistence(context.applicationContext)).also { instance = it }
        }

        /** Scheme, host and port, so https://a.com and https://A.com:443 are one site. */
        internal fun originKey(value: String): String? {
            val uri = runCatching { URI(value) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val default = if (scheme == "https") 443 else 80
            val port = if (uri.port == -1 || uri.port == default) "" else ":${uri.port}"
            return "$scheme://$host$port"
        }
    }
}

/** Encrypted preferences, in a file of their own that backups skip. */
class EncryptedLoginPersistence(private val context: Context) : LoginPersistence {
    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context,
            FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override fun read(): String? = prefs.getString(KEY, null)

    override fun write(value: String): Boolean = runCatching { prefs.edit().putString(KEY, value).commit() }
        .getOrDefault(false)

    private companion object {
        const val FILE = "haven_logins"
        const val KEY = "logins"
    }
}

/** Keeps the server's encrypted passwords as they were before Haven first wrote to them. */
fun loginServerBackup(context: Context): (List<JSONObject>) -> Unit = { records ->
    val dir = context.filesDir
    val tmp = File(dir, "logins-server-backup.json.tmp")
    val target = File(dir, "logins-server-backup.json")
    tmp.writeText(JSONArray(records).toString())
    if (!tmp.renameTo(target)) {
        tmp.delete()
        throw java.io.IOException("could not write the password backup")
    }
}
