package sleepy.haven.browser.webapp

import android.app.AlertDialog
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File
import org.mozilla.geckoview.WebResponse
import sleepy.haven.browser.data.SitePermission
import sleepy.haven.browser.data.SitePermissionChoice
import sleepy.haven.browser.data.SitePermissionDecision
import sleepy.haven.browser.data.SitePermissions
import sleepy.haven.browser.engine.HavenMedia
import sleepy.haven.browser.ui.browser.BrowserDownload
import sleepy.haven.browser.ui.browser.BrowserDownloadCentre
import sleepy.haven.browser.ui.browser.announcedDownloadName
import sleepy.haven.browser.ui.browser.downloadMimeType
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import sleepy.haven.browser.R
import sleepy.haven.browser.engine.GeckoPage
import sleepy.haven.browser.engine.GeckoPageView
import sleepy.haven.browser.engine.GeckoPrompts
import sleepy.haven.browser.engine.HavenEngine
import sleepy.haven.browser.engine.ext.HavenCore
import sleepy.haven.browser.favicon.FaviconLoader

/** One site as its own app: the page and nothing else. Back goes back, then leaves. */
class WebAppActivity : ComponentActivity() {
    private var page: GeckoPage? = null
    private var webView: WebView? = null
    private var fullscreen by mutableStateOf(false)

    private var permissionAnswer: ((Boolean) -> Unit)? = null
    private var permissionsWanted: List<String> = emptyList()
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val answer = permissionAnswer
        permissionAnswer = null
        // Either location permission will do, so any grant in a group counts.
        answer?.invoke(it.values.any { granted -> granted } || permissionsWanted.all(::has))
    }

    private var pickerAnswer: ((ActivityResult) -> Unit)? = null
    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val answer = pickerAnswer
        pickerAnswer = null
        answer?.invoke(it)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.dataString
        if (url == null || (!url.startsWith("https://") && !url.startsWith("http://"))) {
            finish()
            return
        }
        if (HavenEngine.useGecko) {
            val gecko = GeckoPage()
            page = gecko
            gecko.listener = object : GeckoPage.Listener() {
                override fun onDownload(page: GeckoPage, response: WebResponse) = saveDownload(response)

                override fun onFullScreen(page: GeckoPage, fullScreen: Boolean) = showFullscreen(fullScreen)

                override fun onSitePermission(
                    page: GeckoPage,
                    kinds: List<SitePermission>,
                    host: String,
                    answer: (Boolean) -> Unit,
                ) = askSite(kinds, host, answer)

                override fun onAndroidPermissions(page: GeckoPage, permissions: List<String>, answer: (Boolean) -> Unit) =
                    askSystem(permissions, answer)

                // No tabs here: a link that wants a new window loads in this one.
                override fun onNewPage(page: GeckoPage, uri: String): GeckoPage? {
                    page.load(uri)
                    return null
                }
            }
            val prompts = GeckoPrompts { this }
            prompts.chooseFiles = ::chooseFiles
            prompts.chooseFolder = ::chooseFolder
            gecko.session.promptDelegate = prompts
            HavenCore.attach(gecko, this)
            gecko.open(this)
            gecko.load(url)
            setContent {
                GeckoPageView(gecko, Modifier.fillMaxSize().then(if (fullscreen) Modifier else Modifier.safeDrawingPadding()))
            }
        } else {
            val view = WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = WebViewClient()
                loadUrl(url)
            }
            webView = view
            setContent { AndroidView({ view }, Modifier.fillMaxSize().safeDrawingPadding()) }
        }
        onBackPressedDispatcher.addCallback(this) {
            val gecko = page
            val view = webView
            when {
                fullscreen -> gecko?.session?.exitFullScreen()
                gecko?.canGoBack == true -> gecko.goBack()
                view?.canGoBack() == true -> view.goBack()
                else -> finish()
            }
        }
    }

    override fun onDestroy() {
        page?.let {
            HavenCore.detach(it)
            it.session.close()
        }
        webView?.destroy()
        HavenMedia.pageFullscreen = false
        super.onDestroy()
    }

    private fun has(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun askSystem(permissions: List<String>, answer: (Boolean) -> Unit) {
        when {
            permissions.all(::has) -> answer(true)
            // One system dialog at a time.
            permissionAnswer != null -> answer(false)
            else -> {
                permissionsWanted = permissions
                permissionAnswer = answer
                permissionRequest.launch(permissions.toTypedArray())
            }
        }
    }

    /** The same remembered answers as in the browser, then Android's own question. */
    private fun askSite(kinds: List<SitePermission>, host: String, answer: (Boolean) -> Unit) {
        fun system() {
            // Camera and microphone are asked together; each kind must end up granted.
            askSystem(kinds.flatMap { it.systemPermissions }) {
                answer(kinds.all { kind -> kind.systemPermissions.any(::has) })
            }
        }
        when (SitePermissions.decision(kinds, host)) {
            SitePermissionDecision.GRANT -> system()
            SitePermissionDecision.DENY -> answer(false)
            SitePermissionDecision.ASK -> {
                val title = when {
                    SitePermission.CAMERA in kinds && SitePermission.MICROPHONE in kinds ->
                        R.string.browser_permission_camera_microphone
                    SitePermission.CAMERA in kinds -> R.string.browser_permission_camera
                    SitePermission.MICROPHONE in kinds -> R.string.browser_permission_microphone
                    SitePermission.NOTIFICATIONS in kinds -> R.string.browser_permission_notifications
                    else -> R.string.browser_permission_location
                }
                fun choose(allowed: Boolean) {
                    SitePermissions.set(
                        if (allowed) SitePermissionChoice.ALLOW else SitePermissionChoice.BLOCK, kinds, host,
                    )
                    if (allowed) system() else answer(false)
                }
                AlertDialog.Builder(this)
                    .setTitle(getString(title, host))
                    .setMessage(R.string.browser_permission_message)
                    .setPositiveButton(R.string.browser_permission_allow) { _, _ -> choose(true) }
                    .setNegativeButton(R.string.browser_permission_deny) { _, _ -> choose(false) }
                    .setOnCancelListener { answer(false) }
                    .show()
            }
        }
    }

    private fun pick(intent: Intent, answer: (ActivityResult) -> Unit): Boolean {
        if (pickerAnswer != null) return false
        pickerAnswer = answer
        val started = runCatching { picker.launch(intent) }.isSuccess
        if (!started) pickerAnswer = null
        return started
    }

    private fun chooseFiles(mimeTypes: List<String>, multiple: Boolean, done: (List<Uri>) -> Unit): Boolean {
        val intent = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mimeTypes.singleOrNull() ?: "*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        if (mimeTypes.size > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
        return pick(intent) { result ->
            val data = result.data.takeIf { result.resultCode == RESULT_OK }
            val clip = data?.clipData
            val picked = if (clip != null) {
                (0 until clip.itemCount).map { clip.getItemAt(it).uri }
            } else {
                listOfNotNull(data?.data)
            }
            done(picked.mapNotNull(::cached))
        }
    }

    private fun chooseFolder(done: (Uri?) -> Unit): Boolean =
        pick(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)) {
            done(if (it.resultCode == RESULT_OK) it.data?.data else null)
        }

    /** Gecko reads uploads as plain files, so the picked one is copied into the cache. */
    private fun cached(uri: Uri): Uri? = runCatching {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "upload"
        val folder = File(cacheDir, "upload_cache/${System.nanoTime()}").apply { mkdirs() }
        val copy = File(folder, File(name).name)
        contentResolver.openInputStream(uri)!!.use { input -> copy.outputStream().use { input.copyTo(it) } }
        Uri.fromFile(copy)
    }.getOrNull()

    private fun saveDownload(response: WebResponse) {
        val body = response.body ?: return
        fun header(name: String) = response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
        val download = BrowserDownload(
            url = response.uri,
            userAgent = null,
            contentDisposition = header("Content-Disposition"),
            mimeType = header("Content-Type")?.substringBefore(';')?.trim(),
            referer = null,
        )
        val name = announcedDownloadName(download)
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(downloadMimeType(download))
            .putExtra(Intent.EXTRA_TITLE, name)
        val asked = pick(intent) { result ->
            val destination = result.data?.data.takeIf { result.resultCode == RESULT_OK }
            if (destination == null) {
                runCatching { body.close() }
            } else {
                val length = header("Content-Length")?.toLongOrNull() ?: -1L
                BrowserDownloadCentre.startStreamDownload(
                    applicationContext, body, length, destination, BrowserDownloadCentre.startChoosing(name),
                )
                Toast.makeText(this, name, Toast.LENGTH_SHORT).show()
            }
        }
        if (!asked) runCatching { body.close() }
    }

    private fun showFullscreen(on: Boolean) {
        fullscreen = on
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        } else {
            bars.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    companion object {
        /** Asks the launcher to put [url] on the home screen as an app. */
        suspend fun addToHomeScreen(context: Context, url: String, title: String) {
            if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return
            val label = title.ifBlank { Uri.parse(url).host ?: url }
            val favicon = FaviconLoader.image(url, null, null)
            val icon = favicon?.let { IconCompat.createWithBitmap(it) }
                ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            val open = Intent(context, WebAppActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(Uri.parse(url))
            ShortcutManagerCompat.requestPinShortcut(
                context,
                ShortcutInfoCompat.Builder(context, "webapp:$url")
                    .setShortLabel(label)
                    .setIcon(icon)
                    .setIntent(open)
                    .build(),
                null,
            )
        }
    }
}
