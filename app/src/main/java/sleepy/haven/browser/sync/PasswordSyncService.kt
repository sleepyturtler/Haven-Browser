package sleepy.haven.browser.sync

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import sleepy.haven.browser.data.AccountStore
import sleepy.haven.browser.data.LoginInput
import sleepy.haven.browser.data.LoginStore
import sleepy.haven.browser.data.loginServerBackup
import java.net.URI

/**
 * How the last password sync went: records that could not be read, changes
 * still waiting to be uploaded, a server Haven will not write to, or why it
 * failed outright.
 */
data class PasswordSyncStatus(
    val skipped: Int = 0,
    val error: String? = null,
    val pendingWrites: Int = 0,
    val writesBlocked: Boolean = false,
)

/**
 * The app's logins. They live on the device whether or not a Mozilla account is
 * signed in; signing in adds a two-way sync with Firefox Sync's `passwords`
 * collection. Page sessions and cookies are not part of that collection.
 */
object PasswordSyncService {
    const val COLLECTION = "passwords"

    private val _status = MutableStateFlow(PasswordSyncStatus())
    val status = _status.asStateFlow()

    private val _savedLogins = MutableStateFlow<List<SyncedLogin>>(emptyList())
    val savedLogins = _savedLogins.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** Loads the device's logins and keeps [savedLogins] in step with the store. Works signed out. */
    suspend fun loadCached(context: Context) = withContext(Dispatchers.IO) {
        val first = synchronized(this@PasswordSyncService) {
            val wasStarted = started
            started = true
            !wasStarted
        }
        if (!first) return@withContext
        val store = LoginStore.shared(context)
        _savedLogins.value = store.logins.value.map { it.toSynced() }
        scope.launch { store.logins.collect { list -> _savedLogins.value = list.map { it.toSynced() } } }
    }

    fun saveLogin(context: Context, input: LoginInput) {
        LoginStore.shared(context).save(input)
    }

    fun updateLogin(context: Context, guid: String, username: String, password: String) {
        LoginStore.shared(context).update(guid, username, password)
    }

    fun deleteLogin(context: Context, guid: String) {
        LoginStore.shared(context).delete(guid)
    }

    suspend fun refresh(context: Context): List<SyncedLogin> = withContext(Dispatchers.IO) {
        try {
            refreshOnce(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The menu shows why, instead of the logins just never turning up.
            val detail = e.message?.takeIf { it.isNotBlank() }?.take(120)
            _status.value = PasswordSyncStatus(error = e.javaClass.simpleName + (detail?.let { ": $it" } ?: ""))
            throw e
        }
    }

    private suspend fun refreshOnce(context: Context): List<SyncedLogin> {
        AccountStore.load(context)?.takeUnless { it.isDemo } ?: throw SyncError.NotSignedIn
        loadCached(context)
        val store = LoginStore.shared(context)
        val backup = loginServerBackup(context)
        val (result, skipped) = AccountStore.withClient(context) { client ->
            val engine = LoginSyncEngine(
                remote = SyncClientLoginRemote(client),
                store = store,
                backup = backup,
                writesEnabled = { SyncSafety.loginWriteBackEnabled },
            )
            val outcome = engine.sync()
            outcome to engine.lastSkipped
        }
        _status.value = PasswordSyncStatus(
            skipped = skipped,
            pendingWrites = result.pendingWrites,
            writesBlocked = result.writesBlockedByServer,
        )
        return _savedLogins.value
    }

    /** Sign-in and sign-out reset what the menu says about the last sync; the logins stay. */
    fun clearMemory() {
        _status.value = PasswordSyncStatus()
    }

    /** Signed out of the account: the logins stay on this device, everything about the server is forgotten. */
    fun onSignedOut(context: Context) {
        runCatching { LoginStore.shared(context).clearSyncState() }
        _status.value = PasswordSyncStatus()
    }

    private fun LoginRecord.toSynced() = SyncedLogin(
        id = guid,
        hostname = origin,
        formSubmitUrl = formSubmitUrl?.takeIf { it.isNotEmpty() },
        httpRealm = httpRealm?.takeIf { it.isNotEmpty() },
        username = username,
        password = password,
        usernameField = usernameField,
        passwordField = passwordField,
    )

    internal fun decodeRecord(recordId: String, cleartext: JSONObject): SyncedLogin? {
        if (cleartext.optBoolean("deleted")) return null
        val id = cleartext.optString("id").ifEmpty { recordId }
        val hostname = cleartext.optString("hostname")
        val uri = runCatching { URI(hostname) }.getOrNull() ?: return null
        if (id.isEmpty() || uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrEmpty()) {
            return null
        }
        val password = cleartext.optString("password")
        if (password.isEmpty()) return null

        fun optionalString(key: String): String? =
            cleartext.optString(key).takeIf { it.isNotEmpty() && it != "null" }

        return SyncedLogin(
            id = id,
            hostname = hostname,
            formSubmitUrl = optionalString("formSubmitURL"),
            httpRealm = optionalString("httpRealm"),
            username = cleartext.optString("username"),
            password = password,
            usernameField = cleartext.optString("usernameField"),
            passwordField = cleartext.optString("passwordField"),
        )
    }
}
