package sleepy.haven.browser.voice

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.text.format.DateUtils

/**
 * How the app last stopped, from Android's own record: a crash, a native crash, being killed for
 * memory. It is how a crash can be told apart without a computer. Needs Android 11.
 */
object ExitReasons {
    fun recent(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return runCatching {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 4).map { info ->
                val what = when (info.reason) {
                    1 -> "Closed itself"
                    2 -> "Killed by a signal"
                    3 -> "Killed, low memory"
                    4 -> "App error"
                    5 -> "Native crash"
                    6 -> "Not responding"
                    7 -> "Failed to start"
                    9 -> "Used too many resources"
                    10 -> "Closed by you"
                    11 -> "Stopped from settings"
                    else -> "Other (${info.reason})"
                }
                val ago = DateUtils.getRelativeTimeSpanString(
                    info.timestamp,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS,
                )
                val detail = info.description?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
                "$what, $ago$detail"
            }
        }.getOrDefault(emptyList())
    }
}
