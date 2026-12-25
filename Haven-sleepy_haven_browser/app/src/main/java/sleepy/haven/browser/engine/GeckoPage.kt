package sleepy.haven.browser.engine

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.graphics.Bitmap
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import sleepy.haven.browser.data.SitePermission
import java.net.URI

/**
 * One open page on GeckoView: the session, what the screens read about it, and
 * the events the app reacts to. This replaces the `WebView` a `PageSession`
 * holds today. A page is created unopened; [open] starts it. A page handed to
 * Gecko for a popup must stay unopened: Gecko opens it itself.
 */
class GeckoPage(
    val isPrivate: Boolean = false,
    /** Isolates cookies and storage from other pages; used for private pages. */
    val contextId: String? = null,
    /** Who hears the page's events. Replaceable: a popup page is made before the screen that shows it. */
    var listener: Listener = Listener(),
    /** Gecko made this page for a popup and opens it itself: it must not be opened or loaded here. */
    val isPopup: Boolean = false,
) {
    open class Listener {
        open fun onLocation(page: GeckoPage, url: String) {}
        open fun onTitle(page: GeckoPage, title: String) {}
        open fun onLoadingChanged(page: GeckoPage, loading: Boolean) {}
        open fun onVisited(page: GeckoPage, url: String) {}
        /** The document's scroll offset changed; [scrollY] is 0 at the very top. */
        open fun onScroll(page: GeckoPage, scrollY: Int) {}
        /** A long press on a link or an image: [link] and [image] are the addresses under the finger. */
        open fun onLongPress(page: GeckoPage, link: String?, image: String?) {}
        open fun onDownload(page: GeckoPage, response: WebResponse) {}
        /** The page called window.close(). */
        open fun onCloseRequest(page: GeckoPage) {}
        /** A popup or `target=_blank` link. Return the page for it, or null to refuse. */
        open fun onNewPage(page: GeckoPage, uri: String): GeckoPage? = null
        open fun onFullScreen(page: GeckoPage, fullScreen: Boolean) {}
        open fun onCrash(page: GeckoPage) {}
        /** Trackers blocked on this page so far, counting from the page's start. */
        open fun onBlockedCount(page: GeckoPage, count: Int) {}
        /** The page's own colour from its `theme-color`, as an ARGB int, or null when it has none. */
        open fun onThemeColor(page: GeckoPage, color: Int?) {}
        /** A navigation is about to start. False refuses it (the listener may have sent it elsewhere). */
        open fun onLoadRequest(page: GeckoPage, uri: String, isRedirect: Boolean, hasGesture: Boolean): Boolean = true
        open fun onLoadError(page: GeckoPage, uri: String?, error: WebRequestError) {}
        /** A site asks for location, camera or microphone. [answer] with whether it may. */
        open fun onSitePermission(page: GeckoPage, kinds: List<SitePermission>, host: String, answer: (Boolean) -> Unit) =
            answer(false)
        /** Gecko needs Android runtime permissions before a site's request can work. */
        open fun onAndroidPermissions(page: GeckoPage, permissions: List<String>, answer: (Boolean) -> Unit) =
            answer(false)
    }

    val session: GeckoSession = GeckoSession(
        GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            // Off by default in GeckoView: without it the blocking categories do nothing.
            .useTrackingProtection(true)
            .contextId(contextId)
            .build(),
    )

    /** The view showing this page, set while attached to a screen. */
    var geckoView: GeckoView? = null

    var url by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set
    /** 0 to 100. */
    var progress by mutableIntStateOf(0)
        private set
    var loading by mutableStateOf(false)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set
    /** The document's vertical scroll offset; 0 means the very top. */
    var scrollY by mutableIntStateOf(0)
        private set

    /** Bumps on every first paint: the signal the deck uses to swap a snapshot for the live page. */
    var paintCount by mutableIntStateOf(0)
        private set

    private var sessionState: GeckoSession.SessionState? = null

    /** Trackers and ads blocked since this page started loading. */
    var blockedCount by mutableIntStateOf(0)
        private set

    /** The page's `theme-color`, or null. */
    var themeColor by mutableStateOf<Int?>(null)
        private set

    /** Called by the built-in extension when the page reports its colour. */
    fun reportThemeColor(color: Int?) {
        themeColor = color
        listener.onThemeColor(this, color)
    }

    init {
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                this@GeckoPage.url = url.orEmpty()
                listener.onLocation(this@GeckoPage, url.orEmpty())
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                this@GeckoPage.canGoBack = canGoBack
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                this@GeckoPage.canGoForward = canGoForward
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                session.settings.useTrackingProtection = blockingWanted(request.uri)
                val allowed = listener.onLoadRequest(
                    this@GeckoPage, request.uri, request.isRedirect, request.hasUserGesture,
                )
                return GeckoResult.fromValue(if (allowed) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val child = listener.onNewPage(this@GeckoPage, uri) ?: return GeckoResult.fromValue<GeckoSession>(null)
                return GeckoResult.fromValue(child.session)
            }

            // Haven shows its own panel; null leaves Gecko's page under it, so Reload retries the address.
            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                listener.onLoadError(this@GeckoPage, uri, error)
                return null
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                loading = true
                progress = 0
                blockedCount = 0
                listener.onBlockedCount(this@GeckoPage, 0)
                listener.onLoadingChanged(this@GeckoPage, true)
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                loading = false
                progress = 100
                listener.onLoadingChanged(this@GeckoPage, false)
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                this@GeckoPage.progress = progress
            }

            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
                this@GeckoPage.sessionState = sessionState
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                this@GeckoPage.title = title.orEmpty()
                listener.onTitle(this@GeckoPage, title.orEmpty())
            }

            override fun onCloseRequest(session: GeckoSession) {
                listener.onCloseRequest(this@GeckoPage)
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                listener.onDownload(this@GeckoPage, response)
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                HavenMedia.pageFullscreen = fullScreen
                listener.onFullScreen(this@GeckoPage, fullScreen)
            }

            override fun onFirstContentfulPaint(session: GeckoSession) {
                paintCount++
            }

            override fun onCrash(session: GeckoSession) {
                listener.onCrash(this@GeckoPage)
            }

            override fun onKill(session: GeckoSession) {
                listener.onCrash(this@GeckoPage)
            }

            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement,
            ) {
                // A swipe held for long, or a back gesture, is not a long press.
                if ((geckoView as? TouchReportingGeckoView)?.stillHold == false) return
                val image = element.srcUri?.takeIf {
                    element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE
                }
                val link = element.linkUri
                if (link != null || image != null) listener.onLongPress(this@GeckoPage, link, image)
            }
        }

        // What the page plays, for the controls in the tabs list and the notification.
        session.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) =
                HavenMedia.activated(this@GeckoPage, mediaSession)

            override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) =
                HavenMedia.deactivated(this@GeckoPage)

            override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) =
                HavenMedia.metadata(this@GeckoPage, meta)

            override fun onFeatures(session: GeckoSession, mediaSession: MediaSession, features: Long) =
                HavenMedia.features(this@GeckoPage, features)

            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) =
                HavenMedia.playing(this@GeckoPage, true)

            override fun onPause(session: GeckoSession, mediaSession: MediaSession) =
                HavenMedia.playing(this@GeckoPage, false)

            override fun onStop(session: GeckoSession, mediaSession: MediaSession) =
                HavenMedia.deactivated(this@GeckoPage)
        }

        session.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                this@GeckoPage.scrollY = scrollY
                listener.onScroll(this@GeckoPage, scrollY)
            }
        }

        session.contentBlockingDelegate = object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
                blockedCount++
                listener.onBlockedCount(this@GeckoPage, blockedCount)
            }
        }

        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission,
            ): GeckoResult<Int>? {
                val allow = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                val deny = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY

                /** Asks the reader, as for location and camera. */
                fun ask(kind: SitePermission): GeckoResult<Int> {
                    val result = GeckoResult<Int>()
                    listener.onSitePermission(this@GeckoPage, listOf(kind), hostOf(perm.uri)) { granted ->
                        result.complete(if (granted) allow else deny)
                    }
                    return result
                }

                return GeckoResult.fromValue(
                    when (perm.permission) {
                        GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> return ask(SitePermission.LOCATION)
                        // A private page never shows notifications: they would outlast it.
                        GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION ->
                            if (isPrivate) deny else return ask(SitePermission.NOTIFICATIONS)
                        // Protected video (Netflix, Spotify, Disney+) and sites keeping their data. Neither is
                        // offered to private pages, which keep nothing and where the player's licence would persist.
                        GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                        GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
                        -> if (isPrivate) deny else allow
                        // Autoplay follows the choice in the privacy settings.
                        GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                        GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                        -> if (sleepy.haven.browser.data.PrivacySettings.state.value.autoplay ==
                            sleepy.haven.browser.data.AutoplayMode.ALLOW
                        ) allow else deny
                        else -> deny
                    },
                )
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback,
            ) {
                val kinds = buildList {
                    if (!video.isNullOrEmpty()) add(SitePermission.CAMERA)
                    if (!audio.isNullOrEmpty()) add(SitePermission.MICROPHONE)
                }
                if (kinds.isEmpty()) {
                    callback.reject()
                    return
                }
                listener.onSitePermission(this@GeckoPage, kinds, hostOf(uri)) { granted ->
                    if (granted) callback.grant(video?.firstOrNull(), audio?.firstOrNull()) else callback.reject()
                }
            }

            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<String>?,
                callback: GeckoSession.PermissionDelegate.Callback,
            ) {
                listener.onAndroidPermissions(this@GeckoPage, permissions.orEmpty().toList()) { granted ->
                    if (granted) callback.grant() else callback.reject()
                }
            }
        }

        // Private pages leave no history, and Gecko must not record visits for them.
        if (!isPrivate) {
            session.historyDelegate = object : GeckoSession.HistoryDelegate {
                override fun onVisited(
                    session: GeckoSession,
                    url: String,
                    lastVisitedURL: String?,
                    flags: Int,
                ): GeckoResult<Boolean>? {
                    listener.onVisited(this@GeckoPage, url)
                    return GeckoResult.fromValue(true)
                }
            }
        }
    }

    val isOpen: Boolean get() = session.isOpen

    fun open(context: Context) {
        // A popup is opened by Gecko, with its opener's connection to it intact.
        if (isPopup) return
        if (!session.isOpen) session.open(HavenGecko.runtime(context))
    }

    /** The page zoom the app wants, re-applied by the built-in extension whenever a document starts. */
    @Volatile
    var zoom: Float = 1f

    /** Find in page: "n/total" goes here. */
    var onFindResult: ((current: Int, total: Int) -> Unit)? = null

    /** Searches the page for [text] and highlights the first match. */
    fun find(text: String) {
        runCatching {
            session.finder.find(text, 0).then<Void>(
                { result ->
                    onFindResult?.invoke(result?.current ?: 0, result?.total ?: 0)
                    null
                },
                { null },
            )
        }
    }

    /** The next or previous match of the last search. */
    fun findNext(forward: Boolean) {
        runCatching {
            session.finder.find(null, if (forward) 0 else GeckoSession.FINDER_FIND_BACKWARDS).then<Void>(
                { result ->
                    onFindResult?.invoke(result?.current ?: 0, result?.total ?: 0)
                    null
                },
                { null },
            )
        }
    }

    fun clearFind() {
        runCatching { session.finder.clear() }
    }

    /** A picture of what is on screen, for the page deck. [done] gets null when Gecko cannot make one. */
    fun capture(done: (Bitmap?) -> Unit) {
        if (!session.isOpen) {
            done(null)
            return
        }
        val view = geckoView
        if (view == null) {
            done(null)
            return
        }
        runCatching {
            view.capturePixels().accept(
                { bitmap -> done(bitmap) },
                { done(null) },
            )
        }.onFailure { done(null) }
    }

    fun load(uri: String) = session.loadUri(uri)
    fun reload() = session.reload()
    fun stop() = session.stop()
    fun goBack() = session.goBack()
    fun goForward() = session.goForward()
    /** Whether this page should be running at full speed; a kept page out of sight should not. */
    var wantsActive = true
        private set

    fun setActive(active: Boolean) {
        wantsActive = active
        session.setActive(active)
    }

    /** Whether the page asks sites for their desktop layout. */
    private var _desktopMode by mutableStateOf(false)
    val desktopMode: Boolean get() = _desktopMode

    private fun hostOf(uri: String): String = runCatching { URI(uri).host }.getOrNull().orEmpty()

    fun setDesktopMode(desktop: Boolean) {
        _desktopMode = desktop
        session.settings.userAgentMode =
            if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        session.settings.viewportMode =
            if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        session.reload()
    }

    /** The page's back/forward history and scroll positions as text, for the kept-pages file. Null before any state. */
    fun saveState(): String? = sessionState?.toString()

    /** Restores what [saveState] wrote. Call after [open]. False when the text is not a session state. */
    fun restoreState(text: String): Boolean {
        val state = GeckoSession.SessionState.fromString(text) ?: return false
        session.restoreState(state)
        return true
    }

    /** Closes the session. The page cannot be reopened; make a new one and [restoreState]. */
    fun close() {
        if (session.isOpen) session.close()
    }
}

/** False on a site where the reader switched ad or tracker blocking off. */
private fun blockingWanted(url: String): Boolean {
    val host = android.net.Uri.parse(url).host ?: return true
    val off = sleepy.haven.browser.data.ContentBlocking.settings.value.offForSites
    val site = sleepy.haven.browser.data.blockingSiteKey(host)
    return listOf(sleepy.haven.browser.data.BlockCategory.ADS, sleepy.haven.browser.data.BlockCategory.TRACKERS)
        .none { site in off[it].orEmpty() }
}
