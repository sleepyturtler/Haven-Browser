package sleepy.haven.browser.sync

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID
import kotlin.math.abs

/** Where a stored login stands against the Sync server. */
enum class LoginSyncStatus { SYNCED, NEW, CHANGED, DELETED }

/**
 * One Firefox Sync `passwords` cleartext, kept whole. Fields this app does not
 * know about stay in [raw], so a login that goes to the server and back keeps
 * everything the desktop wrote.
 */
class LoginRecord(val raw: JSONObject) {
    val guid: String get() = raw.optString("id")
    val origin: String get() = text("hostname")
    val formSubmitUrl: String? get() = nullable("formSubmitURL")
    val httpRealm: String? get() = nullable("httpRealm")
    val username: String get() = text("username")
    val password: String get() = text("password")
    val usernameField: String get() = text("usernameField")
    val passwordField: String get() = text("passwordField")
    val timeCreated: Long get() = raw.optLong("timeCreated", 0L)
    val timePasswordChanged: Long get() = raw.optLong("timePasswordChanged", 0L)
    val timeLastUsed: Long get() = raw.optLong("timeLastUsed", 0L)
    val timesUsed: Long get() = raw.optLong("timesUsed", 0L)

    private fun text(key: String): String = if (raw.isNull(key)) "" else raw.optString(key)
    private fun nullable(key: String): String? = if (raw.isNull(key)) null else raw.optString(key)

    /** What makes two logins "the same login" even under different guids. */
    fun identity(): String =
        listOf(origin, formSubmitUrl.orEmpty(), httpRealm.orEmpty(), username).joinToString("\u0000")

    /** Key order and number formatting do not matter when comparing two records. */
    fun canonical(): String = canonicalJson(raw)

    fun copyRaw(): JSONObject = JSONObject(raw.toString())

    companion object {
        fun newGuid(): String = "{" + UUID.randomUUID().toString() + "}"

        /**
         * A decoded record, or null for tombstones and records this app cannot
         * represent (no password, not an http(s) origin). Callers must leave
         * the server's copy of a null one alone.
         */
        fun fromWire(recordId: String, cleartext: JSONObject): LoginRecord? {
            if (cleartext.optBoolean("deleted")) return null
            val id = (if (cleartext.isNull("id")) "" else cleartext.optString("id")).ifEmpty { recordId }
            val hostname = if (cleartext.isNull("hostname")) "" else cleartext.optString("hostname")
            val uri = runCatching { URI(hostname) }.getOrNull() ?: return null
            if (id.isEmpty() || uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrEmpty()) {
                return null
            }
            if (cleartext.isNull("password") || cleartext.optString("password").isEmpty()) return null
            val raw = JSONObject(cleartext.toString())
            raw.put("id", id)
            return LoginRecord(raw)
        }

        fun create(
            origin: String,
            formSubmitUrl: String?,
            httpRealm: String?,
            username: String,
            password: String,
            usernameField: String,
            passwordField: String,
            now: Long,
            guid: String = newGuid(),
        ): LoginRecord {
            val raw = JSONObject()
            raw.put("id", guid)
            raw.put("hostname", origin)
            raw.put("formSubmitURL", formSubmitUrl ?: JSONObject.NULL)
            raw.put("httpRealm", httpRealm ?: JSONObject.NULL)
            raw.put("username", username)
            raw.put("password", password)
            raw.put("usernameField", usernameField)
            raw.put("passwordField", passwordField)
            raw.put("timeCreated", now)
            raw.put("timePasswordChanged", now)
            raw.put("timeLastUsed", now)
            raw.put("timesUsed", 1)
            return LoginRecord(raw)
        }
    }
}

/** A login as the device keeps it: the record, its sync state, and the server's copy it was last based on. */
class StoredLogin(
    val record: LoginRecord,
    val status: LoginSyncStatus,
    val mirror: LoginRecord?,
)

internal fun canonicalJson(value: Any?): String = when {
    value == null || value == JSONObject.NULL -> "null"
    value is JSONObject -> value.keys().asSequence().sorted().joinToString(",", "{", "}") {
        JSONObject.quote(it) + ":" + canonicalJson(value.opt(it))
    }
    value is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonicalJson(value.opt(it)) }
    value is String -> JSONObject.quote(value)
    value is Number -> {
        val d = value.toDouble()
        if (d == Math.floor(d) && abs(d) < 1e15) d.toLong().toString() else d.toString()
    }
    else -> value.toString()
}
