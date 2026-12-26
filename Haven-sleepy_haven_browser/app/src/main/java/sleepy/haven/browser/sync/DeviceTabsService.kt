package sleepy.haven.browser.sync

import sleepy.haven.browser.data.DeviceNames
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import sleepy.haven.browser.data.AccountStore

/**
 * Read-only view of the open tabs on the account's other computers (`clients` and `tabs`
 * collections). Zen computers are left out: their tabs already come through Zen's spaces.
 */
object DeviceTabsService {
    data class Tab(val title: String, val url: String, val groupId: String, val iconURL: String? = null, val pinned: Boolean = false)

    data class Group(val name: String, val color: String, val collapsed: Boolean)

    data class Computer(
        val id: String,
        val name: String,
        val tabs: List<Tab>,
        val groups: Map<String, Group>,
        /** What the computer calls itself, under any nickname given here. */
        val originalName: String = name,
    )

    /** [zenPinned] is every pinned and essential address in the Zen spaces; empty without spaces. */
    suspend fun load(context: Context, zenPinned: Set<String>): List<Computer> = withContext(Dispatchers.IO) {
        if (AccountStore.isDemo(context)) return@withContext emptyList<Computer>()
        AccountStore.withClient(context) { client ->
            fun read(collection: String): List<JSONObject> =
                client.getRecentRecords(collection, 100).mapNotNull { record ->
                    runCatching { client.decryptRecord(collection, record) }.getOrNull()
                        ?.takeUnless { it.optBoolean("deleted") }
                        ?.put("id", record.optString("id"))
                }
            val clients = read("clients")
            read("tabs").mapNotNull { record ->
                val id = record.optString("id")
                val info = clients.firstOrNull { it.optString("id") == id || it.optString("fxaDeviceId") == id }
                // Phones and tablets are not computers.
                val type = info?.optString("type").orEmpty()
                if (type.isNotEmpty() && type != "desktop") return@mapNotNull null
                // Keyed like Send Tab, so one nickname covers both.
                val deviceId = info?.optString("fxaDeviceId").orEmpty().ifEmpty { id }
                if (DeviceNames.isHidden(context, deviceId)) return@mapNotNull null
                parse(record, info?.optString("name").orEmpty())
                    ?.let { it.copy(id = deviceId, name = DeviceNames.get(context, deviceId) ?: it.name) }
                    ?.takeUnless { isZen(info?.optString("application").orEmpty(), it.tabs, zenPinned) }
            }.sortedBy { it.name.lowercase() }
        }
    }

    /** By what it calls itself; otherwise Zen if it has most of the Zen pinned tabs open. */
    fun isZen(application: String, tabs: List<Tab>, zenPinned: Set<String>): Boolean {
        val app = application.lowercase()
        if ("zen" in app) return true
        if ("firefox" in app || zenPinned.isEmpty()) return false
        val open = tabs.mapTo(HashSet()) { it.url }
        return zenPinned.count { it in open } * 2 > zenPinned.size
    }

    private fun parse(record: JSONObject, clientName: String): Computer? {
        val array = record.optJSONArray("tabs") ?: return null
        val tabs = (0 until array.length())
            .mapNotNull { array.optJSONObject(it) }
            .sortedWith(compareBy<JSONObject> { it.optString("windowId") }.thenBy { it.optInt("index") })
            .mapNotNull { tab ->
                val url = tab.optJSONArray("urlHistory")?.optString(0).orEmpty()
                if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null
                val icon = tab.optString("icon").takeIf { it.startsWith("https://") || it.startsWith("http://") }
                Tab(
                    tab.optString("title").ifEmpty { url }, url, tab.optString("tabGroupId"), icon,
                    pinned = tab.optBoolean("pinned"),
                )
            }
        val groups = HashMap<String, Group>()
        record.optJSONObject("tabGroups")?.let { all ->
            for (key in all.keys()) {
                val group = all.optJSONObject(key) ?: continue
                groups[key] = Group(group.optString("name"), group.optString("color"), group.optBoolean("collapsed"))
            }
        }
        val name = clientName.ifEmpty { record.optString("clientName") }.ifEmpty { "Computer" }
        return Computer(record.optString("id"), name, tabs, groups)
    }
}
