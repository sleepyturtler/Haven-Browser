package sleepy.haven.browser.sync

import org.json.JSONObject

/** A Firefox Sync password record kept only in the encrypted local account store. */
data class SyncedLogin(
    val id: String,
    val hostname: String,
    val formSubmitUrl: String?,
    val httpRealm: String?,
    val username: String,
    val password: String,
    val usernameField: String,
    val passwordField: String,
) {
    internal fun toJSON(): JSONObject = JSONObject()
        .put("id", id)
        .put("hostname", hostname)
        .put("formSubmitUrl", formSubmitUrl)
        .put("httpRealm", httpRealm)
        .put("username", username)
        .put("password", password)
        .put("usernameField", usernameField)
        .put("passwordField", passwordField)

    companion object {
        internal fun fromJSON(json: JSONObject): SyncedLogin = SyncedLogin(
            id = json.getString("id"),
            hostname = json.getString("hostname"),
            formSubmitUrl = json.optString("formSubmitUrl").ifEmpty { null },
            httpRealm = json.optString("httpRealm").ifEmpty { null },
            username = json.optString("username"),
            password = json.getString("password"),
            usernameField = json.optString("usernameField"),
            passwordField = json.optString("passwordField"),
        )
    }
}
