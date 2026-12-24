package sleepy.haven.browser.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Downloads a release APK into the app cache, reporting 0..1 (null when the size is unknown). */
object ApkDownload {
    suspend fun download(
        url: String,
        target: File,
        onProgress: (Float?) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val folder = target.parentFile
        if (folder != null && !folder.isDirectory) folder.mkdirs()
        // Only a complete download is ever renamed to [target], so reuse it.
        if (target.isFile && target.length() > 0L) return@withContext target
        val part = File(target.path + ".part")
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.setRequestProperty("User-Agent", "Haven-Browser-Android")
            check(connection.responseCode == 200) { "Download failed (${connection.responseCode})." }
            val total = connection.contentLengthLong.takeIf { it > 0L }
            var done = 0L
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        onProgress(total?.let { (done.toFloat() / it).coerceIn(0f, 1f) })
                    }
                }
            }
            check(done > 0L) { "The update file is empty." }
            check(total == null || done == total) { "The download was cut short." }
            target.delete()
            check(part.renameTo(target)) { "Could not save the update." }
            target
        } finally {
            connection.disconnect()
            part.delete()
        }
    }
}

enum class InstallOutcome { INSTALLER_OPENED, PERMISSION_REQUESTED, FAILED }

/** Opens the Android installer for a downloaded APK, asking for install permission first when needed. */
object ApkInstaller {
    fun cacheFile(context: Context, version: String): File {
        val folder = File(context.cacheDir, "updates")
        if (!folder.isDirectory) folder.mkdirs()
        // Only the newest update file is kept.
        folder.listFiles()?.forEach { if (it.name != "Haven-$version.apk") it.delete() }
        return File(folder, "Haven-$version.apk")
    }

    fun installOrAskPermission(context: Context, file: File): InstallOutcome {
        val app = context.applicationContext
        if (!file.isFile) return InstallOutcome.FAILED
        if (!app.packageManager.canRequestPackageInstalls()) {
            val opened = runCatching {
                app.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${app.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.isSuccess
            return if (opened) InstallOutcome.PERMISSION_REQUESTED else InstallOutcome.FAILED
        }
        return runCatching {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.copied", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
        }.fold(
            onSuccess = { InstallOutcome.INSTALLER_OPENED },
            onFailure = { InstallOutcome.FAILED },
        )
    }
}
