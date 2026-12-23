package sleepy.haven.browser.sync

import org.json.JSONObject

/**
 * Field merge of two versions of one login. The side whose credentials were
 * changed last supplies every credential field; usage counters and creation
 * time never go backwards; fields only the other side has are kept.
 */
internal object LoginMerge {
    fun merge(local: LoginRecord, remote: LoginRecord): LoginRecord {
        val localWins = local.timePasswordChanged > remote.timePasswordChanged
        val out = if (localWins) local.copyRaw() else remote.copyRaw()
        val loser = if (localWins) remote.raw else local.raw
        val keys = loser.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!out.has(key)) out.put(key, loser.get(key))
        }
        out.put("id", remote.guid)
        out.put("timeCreated", minNonZero(local.timeCreated, remote.timeCreated))
        out.put("timePasswordChanged", maxOf(local.timePasswordChanged, remote.timePasswordChanged))
        out.put("timeLastUsed", maxOf(local.timeLastUsed, remote.timeLastUsed))
        out.put("timesUsed", maxOf(local.timesUsed, remote.timesUsed))
        return LoginRecord(out)
    }

    private fun minNonZero(a: Long, b: Long): Long = when {
        a == 0L -> b
        b == 0L -> a
        else -> minOf(a, b)
    }
}
