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

    suspend fun send(context: Context, target: Target, title: String, url: String) = withContext(Dispatchers.IO) {
        val account = AccountStore.load(context) ?: error("Signed out")
        val syncKey = SyncCrypto.syncKeyBundle(FxACrypto.unhex(account.kBHex))
        val keys = JSONObject(String(SyncCrypto.decryptBSO(target.keys, syncKey), Charsets.UTF_8))
        val flags = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        val message = JSONObject().put(
            "entries",
            JSONArray().put(JSONObject().put("title", title).put("url", url)),
        )
        val sealed = WebPushCrypto.encrypt(
            Base64.decode(keys.getString("publicKey"), flags),
            Base64.decode(keys.getString("authSecret"), flags),
            message.toString().toByteArray(Charsets.UTF_8),
        )
        FxAClient(transport = AccountStore.authTransport).invokeCommand(
            account.sessionTokenHex,
            target.id,
            OPEN_URI,
            JSONObject().put("encrypted", Base64.encodeToString(sealed, flags)),
        )
    }
}
