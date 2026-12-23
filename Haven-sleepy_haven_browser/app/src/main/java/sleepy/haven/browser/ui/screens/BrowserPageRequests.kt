package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.data.BrowserSettings
import sleepy.haven.browser.util.ScreenOrientation
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import java.io.File
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import sleepy.haven.browser.R
import sleepy.haven.browser.data.SitePermission
import sleepy.haven.browser.data.SitePermissionChoice
import sleepy.haven.browser.data.SitePermissionDecision
import sleepy.haven.browser.data.SitePermissions
import sleepy.haven.browser.data.foldedSiteHost
import sleepy.haven.browser.ui.browser.BrowserDownload
import sleepy.haven.browser.ui.browser.BrowserDownloadCentre
import sleepy.haven.browser.ui.browser.BrowserPages
import sleepy.haven.browser.ui.browser.BrowserPrompt
import sleepy.haven.browser.ui.browser.CreateDownloadDocument
import sleepy.haven.browser.ui.browser.DownloadFailure
import sleepy.haven.browser.ui.browser.DownloadTarget
import sleepy.haven.browser.ui.browser.PAGE_FILE_BRIDGE
import sleepy.haven.browser.ui.browser.PageFileBridge
import sleepy.haven.browser.ui.browser.PageSession
import sleepy.haven.browser.ui.browser.announcedDownloadName
import sleepy.haven.browser.ui.browser.downloadMimeType
import sleepy.haven.browser.ui.browser.isPageLocalDownload
import sleepy.haven.browser.ui.browser.isWebDownload
import sleepy.haven.browser.ui.browser.pageAlreadyAsks
import sleepy.haven.browser.ui.browser.pageFileScript
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a page's WebView needs from the screen around it. */
internal interface PageRequests {
    /** A file Gecko is streaming: asks where to keep it, then copies it there. */
    fun geckoDownload(response: org.mozilla.geckoview.WebResponse)

    /** Fetches a web image through Gecko, with the page's own cookies, and hands it to [geckoDownload]. */
    fun saveGeckoImage(address: String, referer: String?)

    fun askPermission(kinds: List<SitePermission>, host: String, done: (Boolean) -> Unit)
    fun httpLogin(prompt: BrowserPrompt.HttpLogin)
    /** Asks where it goes, then saves it: the reader picked the file themselves. */
    fun download(view: WebView, download: BrowserDownload)
    /** Asks the reader first, the way a page's own download does. */
    fun askDownload(view: WebView, download: BrowserDownload)
    fun installPageFileBridge(view: WebView)
    /** The page left its document or its WebView: its unfinished files end. */
    fun closePageFiles()
    fun chooseFiles(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean
    /** The system's file screen for a Gecko page's `<input type=file>`. [done] gets nothing if the reader backed out. False when it could not open. */
    fun chooseGeckoFiles(mimeTypes: List<String>, multiple: Boolean, done: (List<Uri>) -> Unit): Boolean
    /** The system's folder screen for a Gecko page's folder input. [done] gets null if the reader backed out. False when it could not open. */
    fun chooseGeckoFolder(done: (Uri?) -> Unit): Boolean
    fun showFullscreen(view: View, callback: WebChromeClient.CustomViewCallback)
    fun hideFullscreen()
}

/** The Activity under a Compose context, for the system's own screens. */
internal fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

private fun Context.has(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Either location permission will do: the approximate one is a valid answer. */
internal fun systemAccessGranted(kind: SitePermission, granted: (String) -> Boolean): Boolean =
    kind.systemPermissions.any(granted)

/**
 * What a request that waited behind an open dialog may be told once the dialog
 * closes, or null when it has to be asked: true when the system granted it all
 * by now, false when the question that closed covered a kind it still misses,
 * and null when none of those kinds was put to the reader.
 */
internal fun waitingAnswer(missing: List<SitePermission>, asked: List<SitePermission>): Boolean? = when {
    missing.isEmpty() -> true
    // The request needs all its kinds, so one of them refused in the question
    // just answered settles it: asking the system again would put the kind the
    // reader just said no to back on screen.
    missing.any { it in asked } -> false
    else -> null
}

/**
 * The screen's side of page requests: the system's permission and file screens,
 * and the video that takes over the display. The system's question is only
 * raised from here, after the browser's own.
 */
internal class BrowserPageRequests(
    private val context: Context,
    private val pages: BrowserPages,
    private val permissions: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>,
    private val files: ManagedActivityResultLauncher<Intent, ActivityResult>,
    /** The system's save screen, one file at a time. */
    private val saveTo: ManagedActivityResultLauncher<DownloadTarget, Uri?>,
) {
    /**
     * Not tied to the screen: a page-local file still waiting to be read must
     * still give up its document after the browser went away.
     */
    private val downloads = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    init {
        // A staged copy can outlive the session that fetched it: clear out what
        // an earlier one left, and never what this one is still using.
        downloads.launch {
            withContext(Dispatchers.IO) { BrowserDownloadCentre.clearStagedLeftovers(context) }
        }
    }

    /** Kinds the system refuses for good, for the dialog that explains it. */
    var systemAccessOff by mutableStateOf<List<SitePermission>?>(null)
    private var fullscreen by mutableStateOf<Fullscreen?>(null)
    val isFullscreen: Boolean get() = fullscreen != null

    private var permissionAnswer: ((Map<String, Boolean>) -> Unit)? = null
    /** The kinds of site permission the open system dialog asks about. */
    private var permissionKinds: List<SitePermission> = emptyList()
    private var fileAnswer: ((ActivityResult) -> Unit)? = null

    /** Save screens waiting their turn, with the file each one names. */
    private class PendingSave(
        val target: DownloadTarget,
        val taskId: Long,
        val download: BrowserDownload,
        /** The screen that asked; a new one stands in after a rebuilt activity. */
        val owner: BrowserPageRequests,
        val done: (Uri?, Long) -> Unit,
    )

    /** Callers waiting while a system request is open, answered when it closes. */
    private val permissionWaiters = mutableListOf<WaitingRequest>()

    /** A request waiting behind an open system dialog, and the site it is for. */
    private class WaitingRequest(
        val kinds: List<SitePermission>,
        val host: String,
        val done: (Boolean) -> Unit,
    )

    fun onPermissionResult(result: Map<String, Boolean>) {
        val answer = permissionAnswer
        val asked = permissionKinds
        permissionAnswer = null
        permissionKinds = emptyList()
        answer?.invoke(result)
        // Everyone who asked while the dialog was open is answered now, but only
        // about what that dialog asked: a kind the reader was not shown goes to
        // the system as its own question instead of being refused unanswered.
        val waiting = permissionWaiters.toList()
        permissionWaiters.clear()
        waiting.forEach { request ->
            val missing = request.kinds.filter { kind -> !systemAccessGranted(kind) { context.has(it) } }
            val allowed = waitingAnswer(missing, asked)
            // A waiter answered again is handed back to the system, which either
            // starts the next dialog or lets it wait behind one: it is never
            // resubmitted a second time for the same closed dialog.
            if (allowed != null) request.done(allowed) else requestSystem(request.kinds, request.host, request.done)
        }
    }

    fun onFileResult(result: ActivityResult) {
        val answer = fileAnswer
        fileAnswer = null
        answer?.invoke(result)
    }

    /** The reader chose a folder, or cancelled the save screen. */
    fun onSaveResult(uri: Uri?) {
        val next = saveQueue.removeFirstOrNull() ?: return
        // A cancel saves nothing and says nothing more.
        if (uri == null) BrowserDownloadCentre.remove(next.taskId)
        finishSave(next, uri)
        launchNextSave()
    }

    /**
     * Hands the reader's choice to the screen that asked. When the activity
     * was rebuilt while the save screen was up (a switch to dark mode, say),
     * that screen and its page view are gone, but the file is not: a web file
     * still downloads from its address. A file the page held itself went with
     * the page, so the empty document it would have filled goes too.
     */
    private fun finishSave(save: PendingSave, uri: Uri?) {
        if (save.owner === this) {
            save.done(uri, save.taskId)
            return
        }
        if (uri == null) return
        if (isWebDownload(save.download.url)) {
            BrowserDownloadCentre.startWebDownload(context, save.download, uri, save.taskId)
        } else {
            BrowserDownloadCentre.abandon(context, save.taskId, uri)
        }
    }

    private fun isImageDownload(download: BrowserDownload): Boolean {
        val mime = downloadMimeType(download)
        if (mime.startsWith("image/", ignoreCase = true)) return true
        val name = announcedDownloadName(download).lowercase()
        val imageExtensions = listOf(".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".bmp", ".heic", ".heif", ".ico", ".avif")
        return imageExtensions.any { name.endsWith(it) }
    }

    private fun createPublicDownloadUri(context: Context, fileName: String, mimeType: String): Uri? {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            context.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } else {
            val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
            dir.mkdirs()
            val file = java.io.File(dir, fileName)
            Uri.fromFile(file)
        }
    }

    private fun saveDirectlyToDownloads(download: BrowserDownload, done: (Uri?, Long) -> Unit) {
        val fileName = announcedDownloadName(download)
        val mimeType = downloadMimeType(download)
        val uri = createPublicDownloadUri(context, fileName, mimeType)
        if (uri != null) {
            done(uri, BrowserDownloadCentre.startChoosing(fileName))
        } else {
            askWhereToSave(download, done)
        }
    }

    private fun saveDownload(download: BrowserDownload, done: (Uri?, Long) -> Unit) {
        if (isImageDownload(download) || !BrowserSettings.getAskDownloadLocation(context)) {
            saveDirectlyToDownloads(download, done)
        } else {
            askWhereToSave(download, done)
        }
    }

    /**
     * One save screen at a time: the file waits in the capsule while the
     * reader names it, and the browser is told where it may write.
     */
    private fun askWhereToSave(download: BrowserDownload, done: (Uri?, Long) -> Unit) {
        val target = DownloadTarget(announcedDownloadName(download), downloadMimeType(download))
        val taskId = BrowserDownloadCentre.startChoosing(target.fileName)
        saveQueue.addLast(PendingSave(target, taskId, download, this, done))
        if (saveQueue.size == 1) launchNextSave()
    }

    private fun launchNextSave() {
        val next = saveQueue.firstOrNull() ?: return
        if (runCatching { saveTo.launch(next.target) }.isSuccess) return
        // No save screen to show: nothing can be saved.
        saveQueue.removeFirst()
        BrowserDownloadCentre.remove(next.taskId)
        finishSave(next, null)
        launchNextSave()
    }

    private fun requestSystem(kinds: List<SitePermission>, host: String, done: (Boolean) -> Unit) {
        val missing = kinds.filter { kind -> !systemAccessGranted(kind) { context.has(it) } }
        if (missing.isEmpty()) {
            done(true)
            return
        }
        if (permissionAnswer != null) {
            // One system dialog at a time: wait for the open one instead of
            // denying a request the reader has already been asked about.
            permissionWaiters += WaitingRequest(kinds, host, done)
            return
        }
        permissionKinds = kinds
        permissionAnswer = { _ ->
            val refused = kinds.filter { kind -> !systemAccessGranted(kind) { context.has(it) } }
            // After a final no the system shows nothing at all, so say where it
            // changes: once per site, since asking again just hears the refusal.
            val activity = context.activity()
            if (refused.isNotEmpty() && activity != null && refused.none { kind ->
                    kind.systemPermissions.any { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
                } &&
                SitePermissions.shouldExplainSystemAccess(host)
            ) {
                systemAccessOff = refused
            }
            done(refused.isEmpty())
        }
        permissions.launch(missing.flatMap { it.systemPermissions }.toTypedArray())
    }

    /**
     * One page's requests. Kept per page: the page-local file bridge installed
     * on its WebView must be the one that later hands out the file's token.
     */
    private val sessionRequests = HashMap<String, PageRequests>()

    fun forSession(session: PageSession): PageRequests {
        // A closed page takes its requests with it, and its file bridge too, so
        // this stays as small as the pages that are open.
        val open = pages.store.pages.value.mapTo(HashSet()) { it.id }
        sessionRequests.keys.retainAll(open)
        return sessionRequests.getOrPut(session.id) { requestsFor(session) }
    }

    /** A page's WebView went: the files it was still reading end with it. */
    fun pageLeft(id: String) {
        sessionRequests[id]?.closePageFiles()
    }

    private fun requestsFor(session: PageSession): PageRequests = object : PageRequests {
        override fun geckoDownload(response: org.mozilla.geckoview.WebResponse) {
            val body = response.body ?: return
            fun header(name: String): String? =
                response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
            val download = BrowserDownload(
                url = response.uri,
                userAgent = null,
                contentDisposition = header("Content-Disposition"),
                mimeType = header("Content-Type")?.substringBefore(';')?.trim(),
                referer = null,
            )
            val length = header("Content-Length")?.toLongOrNull() ?: -1L
            saveDownload(download) { destination, taskId ->
                if (destination != null) {
                    BrowserDownloadCentre.startStreamDownload(context, body, length, destination, taskId)
                } else {
                    runCatching { body.close() }
                }
            }
        }

        override fun saveGeckoImage(address: String, referer: String?) {
            val request = org.mozilla.geckoview.WebRequest.Builder(address)
                .apply { referer?.let { referrer(it) } }
                .build()
            val flags = if (session.isPrivate) {
                org.mozilla.geckoview.GeckoWebExecutor.FETCH_FLAGS_PRIVATE
            } else {
                org.mozilla.geckoview.GeckoWebExecutor.FETCH_FLAGS_NONE
            }
            org.mozilla.geckoview.GeckoWebExecutor(sleepy.haven.browser.engine.HavenGecko.runtime(context))
                .fetch(request, flags)
                .accept({ response -> if (response != null) geckoDownload(response) }, { })
        }

        private val pageFiles = PageFileBridge(context, downloads) { taskId, saved, reason ->
            if (saved) {
                BrowserDownloadCentre.pageFileSaved(taskId)
            } else {
                BrowserDownloadCentre.pageFileFailed(taskId, reason ?: DownloadFailure.SAVE)
            }
        }

        override fun askPermission(kinds: List<SitePermission>, host: String, done: (Boolean) -> Unit) {
            when (session.permissions.decision(kinds, host)) {
                SitePermissionDecision.GRANT -> requestSystem(kinds, host, done)
                SitePermissionDecision.DENY -> done(false)
                SitePermissionDecision.ASK -> session.prompts += BrowserPrompt.Permission(
                    host,
                    kinds,
                    onDismiss = {
                        // Nobody answered: the site hears no for the rest of this run.
                        session.permissions.markUnanswered(kinds, host)
                        done(false)
                    },
                ) { allowed ->
                    session.permissions.set(
                        if (allowed) SitePermissionChoice.ALLOW else SitePermissionChoice.BLOCK,
                        kinds,
                        host,
                    )
                    if (allowed) requestSystem(kinds, host, done) else done(false)
                    // The page may have asked again before this answer. Those
                    // questions have their answer now too, instead of showing
                    // the same dialog once more. Only for kinds just answered:
                    // nothing is remembered that the reader was not asked.
                    val repeats = session.prompts
                        .filterIsInstance<BrowserPrompt.Permission>()
                        .filter {
                            foldedSiteHost(it.host).equals(foldedSiteHost(host), ignoreCase = true) &&
                                kinds.containsAll(it.kinds)
                        }
                    // Taken out first: each answer looks for the next question
                    // itself, and a list still holding them would nest one call
                    // per duplicate.
                    session.prompts.removeAll(repeats)
                    repeats.forEach { it.send(allowed) }
                }
            }
        }

        override fun httpLogin(prompt: BrowserPrompt.HttpLogin) {
            session.prompts += prompt
        }

        override fun installPageFileBridge(view: WebView) {
            view.addJavascriptInterface(pageFiles, PAGE_FILE_BRIDGE)
        }

        override fun closePageFiles() = pageFiles.closeAll()

        override fun download(view: WebView, download: BrowserDownload) {
            if (!isWebDownload(download.url) && !isPageLocalDownload(download.url)) return
            saveDownload(download) { uri, taskId ->
                if (uri != null) save(view, download, uri, taskId) else cancelDownload(view, download)
            }
        }

        override fun askDownload(view: WebView, download: BrowserDownload) {
            // The same file twice while the first question is open asks once.
            if (pageAlreadyAsks(session.prompts, download.url)) return
            session.prompts += BrowserPrompt.Download(
                url = download.url,
                fileName = announcedDownloadName(download),
                host = pageHost(view.url.orEmpty()).orEmpty(),
                // The page is going: the file is dropped along with it.
                onDismiss = {},
            ) { confirmed ->
                if (confirmed) download(view, download) else cancelDownload(view, download)
            }
        }

        /** The reader chose where it goes: the file writes straight there. */
        private fun save(view: WebView, download: BrowserDownload, uri: Uri, taskId: Long) {
            when {
                isWebDownload(download.url) ->
                    BrowserDownloadCentre.startWebDownload(context, download, uri, taskId)
                isPageLocalDownload(download.url) -> {
                    sleepy.haven.browser.ui.browser.DownloadHistory.writingTo(context, taskId, uri)
                    BrowserDownloadCentre.markDownloading(taskId)
                    val token = pageFiles.expect(uri, taskId)
                    BrowserDownloadCentre.setCancel(taskId) { pageFiles.cancel(token) }
                    view.evaluateJavascript(pageFileScript(download.url, token), null)
                }
            }
            // A link that opened a window only for its file leaves nothing to
            // show; the capsule is the browser's, so it stays on the page
            // the reader is looking at.
            closeFileWindow(view, download)
        }

        /** The reader said no: nothing is written, and a window opened only for its file still goes. */
        private fun cancelDownload(view: WebView, download: BrowserDownload) {
            closeFileWindow(view, download)
        }

        /** A link that opened a window only for its file leaves nothing to show. */
        private fun closeFileWindow(view: WebView, download: BrowserDownload) {
            val current = view.url
            val blank = current.isNullOrEmpty() || current == "about:blank"
            if (blank && !view.canGoBack() && pages.canReturnToOpener(session.id) && isWebDownload(download.url)) {
                pages.close(session.id)
            }
        }

        private fun cachePickedUri(context: Context, uri: Uri): Uri? {
            return runCatching {
                val cursor = context.contentResolver.query(uri, null, null, null, null)
                val nameIndex = cursor?.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                val fileName = if (cursor != null && cursor.moveToFirst() && nameIndex != null && nameIndex >= 0) {
                    cursor.getString(nameIndex)
                } else {
                    uri.lastPathSegment ?: "upload"
                }
                cursor?.close()

                val cacheDir = File(context.cacheDir, "upload_cache").apply { mkdirs() }
                val destFile = File(cacheDir, "${System.currentTimeMillis()}_$fileName")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                Uri.fromFile(destFile)
            }.getOrNull()
        }

        private fun cachePickedUris(context: Context, uris: Array<Uri>?): Array<Uri>? {
            uris ?: return null
            return uris.mapNotNull { cachePickedUri(context, it) }.toTypedArray()
        }

        private fun cachePickedUrisList(context: Context, uris: List<Uri>): List<Uri> {
            return uris.mapNotNull { cachePickedUri(context, it) }
        }

        override fun chooseFiles(
            callback: ValueCallback<Array<Uri>>,
            params: WebChromeClient.FileChooserParams,
        ): Boolean {
            if (fileAnswer != null) return false
            val intent = runCatching { params.createIntent() }.getOrNull()?.apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } ?: return false
            val started = runCatching { files.launch(intent) }.isSuccess
            if (!started) {
                callback.onReceiveValue(null)
                return false
            }
            fileAnswer = { result ->
                val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
                val cached = cachePickedUris(context, uris)
                callback.onReceiveValue(cached)
            }
            return true
        }

        override fun chooseGeckoFiles(mimeTypes: List<String>, multiple: Boolean, done: (List<Uri>) -> Unit): Boolean {
            if (fileAnswer != null) return false
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mimeTypes.singleOrNull() ?: "*/*"
                if (mimeTypes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val started = runCatching { files.launch(Intent.createChooser(intent, null)) }.isSuccess
            if (!started) {
                done(emptyList())
                return false
            }
            fileAnswer = { result ->
                val data = result.data
                val picked = if (result.resultCode != Activity.RESULT_OK || data == null) {
                    emptyList()
                } else {
                    val clip = data.clipData
                    if (clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else listOfNotNull(data.data)
                }
                val cached = cachePickedUrisList(context, picked)
                done(cached)
            }
            return true
        }

        override fun chooseGeckoFolder(done: (Uri?) -> Unit): Boolean {
            if (fileAnswer != null) return false
            val started = runCatching { files.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)) }.isSuccess
            if (!started) return false
            fileAnswer = { result ->
                done(if (result.resultCode == Activity.RESULT_OK) result.data?.data else null)
            }
            return true
        }

        override fun showFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
            val activity = context.activity()
            if (activity == null || fullscreen != null) {
                callback.onCustomViewHidden()
                return
            }
            fullscreen = Fullscreen(activity, view, callback)
        }

        override fun hideFullscreen() = endFullscreen()
    }

    /** Back on a full-screen video ends the video's full screen, nothing else. */
    fun exitFullscreen() {
        val current = fullscreen ?: return
        current.callback.onCustomViewHidden()
        endFullscreen()
    }

    fun endFullscreen() {
        fullscreen?.close()
        fullscreen = null
    }

    private companion object {
        /**
         * Outlives the screen: the system's save screen answers the activity
         * that comes back, which may be a rebuilt one. Main thread only.
         */
        val saveQueue = ArrayDeque<PendingSave>()
    }
}

/**
 * A video on the whole display. It sits on the window, above Compose, and turns
 * with the phone: the app itself stays upright.
 */
private class Fullscreen(
    private val activity: Activity,
    view: View,
    val callback: WebChromeClient.CustomViewCallback,
) {
    private val decor = activity.window.decorView as ViewGroup
    private val bars = WindowCompat.getInsetsController(activity.window, decor)
    private val frame = FrameLayout(activity).apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    init {
        decor.addView(frame, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    }

    fun close() {
        decor.removeView(frame)
        frame.removeAllViews()
        bars.show(WindowInsetsCompat.Type.systemBars())
        // Back to the screen's own rule rather than what was set before: the
        // device may have been folded or unfolded while the video played.
        activity.requestedOrientation = ScreenOrientation.requestedFor(activity)
    }
}

@Composable
internal fun rememberBrowserPageRequests(pages: BrowserPages): BrowserPageRequests {
    val context = LocalContext.current
    var holder by remember { mutableStateOf<BrowserPageRequests?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        holder?.onPermissionResult(it)
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        holder?.onFileResult(it)
    }
    val saveTo = rememberLauncherForActivityResult(CreateDownloadDocument()) {
        holder?.onSaveResult(it)
    }
    val requests = remember(pages) {
        BrowserPageRequests(context, pages, permissions, files, saveTo).also { holder = it }
    }
    DisposableEffect(requests) {
        // A page's WebView going takes its unfinished files with it.
        pages.onPageLeft = { requests.pageLeft(it) }
        onDispose {
            pages.onPageLeft = null
            requests.endFullscreen()
        }
    }
    return requests
}

/** The active page's open question, then the note about system access. */
@Composable
internal fun BrowserPromptDialogs(session: PageSession?, requests: BrowserPageRequests) {
    val prompt = session?.prompts?.firstOrNull()
    when (prompt) {
        is BrowserPrompt.Permission -> PermissionDialog(prompt) { session.prompts.remove(prompt) }
        is BrowserPrompt.HttpLogin -> HttpLoginDialog(prompt) { session.prompts.remove(prompt) }
        is BrowserPrompt.Download -> DownloadDialog(prompt) { session.prompts.remove(prompt) }
        null -> requests.systemAccessOff?.let { kinds ->
            SystemAccessOffDialog(kinds) { requests.systemAccessOff = null }
        }
    }
}

/** A file a page wants to save: the reader names the file before it starts. */
@Composable
private fun DownloadDialog(prompt: BrowserPrompt.Download, onClose: () -> Unit) {
    val site = prompt.host.ifEmpty { stringResource(R.string.browser_dialog_this_page) }
    AlertDialog(
        // Tapping outside is no answer: the file waits for a real one.
        onDismissRequest = {},
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.browser_download_question, prompt.fileName)) },
        text = { Text(stringResource(R.string.browser_download_from, site)) },
        confirmButton = {
            TextButton(onClick = {
                onClose()
                prompt.send(true)
            }) { Text(stringResource(R.string.browser_download_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = {
                onClose()
                prompt.send(false)
            }) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

@Composable
private fun PermissionDialog(prompt: BrowserPrompt.Permission, onClose: () -> Unit) {
    val site = prompt.host.ifEmpty { stringResource(R.string.browser_dialog_this_page) }
    val title = when {
        SitePermission.CAMERA in prompt.kinds && SitePermission.MICROPHONE in prompt.kinds ->
            stringResource(R.string.browser_permission_camera_microphone, site)
        SitePermission.CAMERA in prompt.kinds -> stringResource(R.string.browser_permission_camera, site)
        SitePermission.MICROPHONE in prompt.kinds -> stringResource(R.string.browser_permission_microphone, site)
        SitePermission.NOTIFICATIONS in prompt.kinds -> stringResource(R.string.browser_permission_notifications, site)
        else -> stringResource(R.string.browser_permission_location, site)
    }
    AlertDialog(
        // Tapping outside is no answer: the page waits for a real one.
        onDismissRequest = {},
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) },
        text = { Text(stringResource(R.string.browser_permission_message)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onClose()
                    prompt.send(true)
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.browser_permission_allow)) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onClose()
                    prompt.send(false)
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.browser_permission_deny)) }
        },
    )
}

@Composable
private fun HttpLoginDialog(prompt: BrowserPrompt.HttpLogin, onClose: () -> Unit) {
    var user by remember(prompt) { mutableStateOf("") }
    var password by remember(prompt) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = {},
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.browser_dialog_login_title, prompt.host)) },
        text = {
            Column {
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text(stringResource(R.string.browser_dialog_user)) },
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.browser_dialog_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onClose()
                    prompt.signIn(user, password)
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.browser_dialog_sign_in)) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onClose()
                    prompt.dismiss()
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

@Composable
private fun SystemAccessOffDialog(kinds: List<SitePermission>, onClose: () -> Unit) {
    val context = LocalContext.current
    val title = when (kinds.firstOrNull()) {
        SitePermission.CAMERA -> R.string.browser_permission_camera_off
        SitePermission.MICROPHONE -> R.string.browser_permission_microphone_off
        SitePermission.NOTIFICATIONS -> R.string.browser_permission_notifications_off
        else -> R.string.browser_permission_location_off
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(R.string.browser_permission_off_message)) },
        confirmButton = {
            TextButton(
                onClick = {
                    onClose()
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text(stringResource(R.string.browser_permission_open_settings)) }
        },
        dismissButton = {
            TextButton(onClick = onClose, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}
