package sleepy.haven.browser.sync

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import sleepy.haven.browser.data.AccountStore
import sleepy.haven.browser.data.DeviceNames

/** Firefox's Send Tab: opens a page on one computer of the account. */
object SendTabService {
    private const val OPEN_URI = "https://identity.mozilla.com/cmd/open-uri"

    private const val CLOSE_URI = "https://identity.mozilla.com/cmd/close-uri/v1"

    /** The computer's key for Firefox's "close tab" command, or null when it doesn't take it. */
    suspend fun closeKeys(context: Context, deviceId: String): String? = withContext(Dispatchers.IO) {
        val account = AccountStore.load(context)
        if (account == null || account.isDemo) return@withContext null
        val devices = FxAClient(transport = AccountStore.authTransport).devices(account.sessionTokenHex)
        (0 until devices.length()).mapNotNull { devices.optJSONObject(it) }
            .firstOrNull { it.optString("id") == deviceId }
            ?.optJSONObject("availableCommands")?.optString(CLOSE_URI)?.takeIf { it.isNotEmpty() }
    }

    /** Asks the computer to close every tab at [url]. */
    suspend fun close(context: Context, deviceId: String, keys: String, url: String) =
        invoke(context, deviceId, CLOSE_URI, keys, JSONObject().put("urls", JSONArray().put(url)))

    /** [keys] is the computer's public key bundle, itself encrypted with the account's sync key. */
    data class Target(val id: String, val name: String, val originalName: String, val keys: String)

    /** The desktop Firefox installs that can receive a tab. Zen gets tabs through its spaces instead. */
    suspend fun targets(context: Context): List<Target> = withContext(Dispatchers.IO) {
        val account = AccountStore.load(context)
        if (account == null || account.isDemo) return@withContext emptyList<Target>()
        val zenIds = AccountStore.withClient(context) { client ->
            client.getRecentRecords("clients", 100).mapNotNull { record ->
                runCatching { client.decryptRecord("clients", record) }.getOrNull()
                    ?.takeIf { "zen" in it.optString("application").lowercase() }
                    ?.optString("fxaDeviceId")
            }.toSet()
        }
        val devices = FxAClient(transport = AccountStore.authTransport).devices(account.sessionTokenHex)
        (0 until devices.length()).mapNotNull { devices.optJSONObject(it) }.mapNotNull { device ->
            val id = device.optString("id")
            val keys = device.optJSONObject("availableCommands")?.optString(OPEN_URI).orEmpty()
            if (device.optString("type") != "desktop" || keys.isEmpty() || id in zenIds) return@mapNotNull null
            if (DeviceNames.isHidden(context, id)) return@mapNotNull null
            val name = device.optString("name").ifEmpty { "Computer" }
            Target(id, DeviceNames.get(context, id) ?: name, name, keys)
        }
    }

    suspend fun send(context: Context, target: Target, title: String, url: String) {
        val entry = JSONObject().put("title", title).put("url", url)
        invoke(context, target.id, OPEN_URI, target.keys, JSONObject().put("entries", JSONArray().put(entry)))
    }

    private suspend fun invoke(
        context: Context,
        deviceId: String,
        command: String,
        deviceKeys: String,
        message: JSONObject,
    ) = withContext(Dispatchers.IO) {
        val account = AccountStore.load(context) ?: error("Signed out")
        val syncKey = SyncCrypto.syncKeyBundle(FxACrypto.unhex(account.kBHex))
        val keys = JSONObject(String(SyncCrypto.decryptBSO(deviceKeys, syncKey), Charsets.UTF_8))
        val flags = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        val sealed = WebPushCrypto.encrypt(
            Base64.decode(keys.getString("publicKey"), flags),
            Base64.decode(keys.getString("authSecret"), flags),
            message.toString().toByteArray(Charsets.UTF_8),
        )
        FxAClient(transport = AccountStore.authTransport).invokeCommand(
            account.sessionTokenHex,
            deviceId,
            command,
            JSONObject().put("encrypted", Base64.encodeToString(sealed, flags)),
        )
    }
}
