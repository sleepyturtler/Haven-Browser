package sleepy.haven.browser.ui.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import sleepy.haven.browser.R
import sleepy.haven.browser.engine.HavenGecko

/** Puts the picture itself on the clipboard, so it pastes into a chat as an image. */
internal fun copyImage(context: Context, address: String, referer: String?, isPrivate: Boolean) {
    val app = context.applicationContext
    val main = Handler(Looper.getMainLooper())
    fun failed() {
        main.post { Toast.makeText(app, R.string.browser_image_copy_failed, Toast.LENGTH_SHORT).show() }
    }
    val request = WebRequest.Builder(address).apply { referer?.let { referrer(it) } }.build()
    val flags = if (isPrivate) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
    GeckoWebExecutor(HavenGecko.runtime(app)).fetch(request, flags).accept({ response ->
        val body = response?.body
        if (body == null) {
            failed()
            return@accept
        }
        val type = response.headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value?.substringBefore(';')?.trim()?.lowercase()
        Thread {
            runCatching {
                body.use { input ->
                    require(response.statusCode in 200..299 && type?.startsWith("image/") == true)
                    val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "png"
                    // Only the last copy is kept: the clipboard holds one.
                    val folder = File(app.cacheDir, "copied").apply {
                        deleteRecursively()
                        mkdirs()
                    }
                    val file = File(folder, "image.$extension")
                    file.outputStream().use { input.copyTo(it) }
                    val uri = FileProvider.getUriForFile(app, "${app.packageName}.copied", file)
                    main.post {
                        app.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newUri(app.contentResolver, "Image", uri))
                    }
                }
            }.onFailure { failed() }
        }.start()
    }, { failed() })
}
