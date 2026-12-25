package sleepy.haven.browser.data

import android.content.Context
import java.io.File
import kotlin.concurrent.thread

/** What Haven leaves in its cache folder. */
object AppCache {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Where the on-device model's engine writes its compiled files. */
    fun modelDir(context: Context): File = File(context.cacheDir, "litert").apply { mkdirs() }

    /**
     * Run once at startup. Loose files at the top of the cache are what the model
     * engine wrote before it had a folder; uploaded copies are only needed while
     * a page is sending them.
     */
    fun tidy(context: Context) {
        val app = context.applicationContext
        thread(name = "cache-tidy", isDaemon = true) {
            val old = System.currentTimeMillis() - DAY_MS
            app.cacheDir.listFiles()?.filter { it.isFile }?.forEach { it.delete() }
            File(app.cacheDir, "upload_cache").listFiles()
                ?.filter { it.lastModified() < old }?.forEach { it.deleteRecursively() }
        }
    }

    fun size(context: Context): Long = context.cacheDir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
}
