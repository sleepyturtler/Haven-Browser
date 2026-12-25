package sleepy.haven.browser.ui.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.delay
import sleepy.haven.browser.engine.HavenMedia
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import sleepy.haven.browser.data.SitePermission
import sleepy.haven.browser.ui.browser.isWebDownload
import sleepy.haven.browser.engine.GeckoPage
import sleepy.haven.browser.engine.GeckoPageView
import sleepy.haven.browser.engine.GeckoPrompts
import sleepy.haven.browser.engine.ext.HavenCore
import sleepy.haven.browser.ui.browser.PageSession
import sleepy.haven.browser.ui.components.openURLExternally
import sleepy.haven.browser.ui.theme.LocalZenColors

/**
 * A page on GeckoView.
 */
@Composable
internal fun MiniBrowserGeckoView(
    session: PageSession,
    /** On screen now. A page out of sight is slowed down unless it has sound or video. */
    inView: Boolean = true,
    initialUrl: String?,
    isAddressFocused: Boolean,
    desktopSite: Boolean,
    onPageLoaded: () -> Unit,
    onPageDrawn: () -> Unit,
    /** The reader pulled the page down: reload it as the bar's button does. */
    onPullRefresh: () -> Unit,
    /** False while something over the page owns the gestures. */
    pullToRefreshEnabled: Boolean,
    pageThemeColor: androidx.compose.ui.graphics.Color?,
    /** Long press on a link or an image. */
    onHitLongPress: (BrowserHitMenu) -> Unit,
    /** The page's scroll offset, and whether the reader's own scrolling moved it. */
    onScrollChange: (scrollY: Int, userDriven: Boolean) -> Unit,
    /** A link that asked for a new window becomes a new page. */
    onOpenInNewPage: (String) -> Unit,
    /** Gecko opened a window that keeps its opener: [child] is shown as a page of its own. */
    onOpenPopup: (GeckoPage, String) -> Unit,
    /** A window the page opened asked to close. */
    onCloseRequest: () -> Unit = {},
    /** The page's saved back/forward list, read once when the page is built. */
    savedState: () -> String?,
    onSaveState: (String) -> Unit,
    onSiteThemeColorChange: (androidx.compose.ui.graphics.Color?) -> Unit,
    onBlockedCountChange: (Int) -> Unit,
    pageZoom: Float,
    onFindResult: (current: Int, total: Int) -> Unit,
    onLoadingChange: (Boolean) -> Unit,
    onCurrentUrlChange: (String) -> Unit,
    onCanGoBackChange: (Boolean) -> Unit,
    onCanGoForwardChange: (Boolean) -> Unit,
    onTextInputChange: (TextFieldValue) -> Unit,
    onTitleChange: (String) -> Unit,
    onProgressChange: (Float) -> Unit,
    /** A fresh document started: the chrome comes back and the error panel goes. */
    onPageStarted: () -> Unit,
    onLoadFailed: (BrowserPageError, String) -> Unit,
    onRendererGone: (String?) -> Unit,
    onLinkUnavailable: () -> Unit,
    requests: PageRequests,
) {
    val context = LocalContext.current
    val addressFocused by rememberUpdatedState(isAddressFocused)
    val pageLoaded by rememberUpdatedState(onPageLoaded)
    val pageDrawn by rememberUpdatedState(onPageDrawn)
    val openInNewPage by rememberUpdatedState(onOpenInNewPage)
    val loadingChange by rememberUpdatedState(onLoadingChange)
    val urlChange by rememberUpdatedState(onCurrentUrlChange)
    val backChange by rememberUpdatedState(onCanGoBackChange)
    val forwardChange by rememberUpdatedState(onCanGoForwardChange)
    val textChange by rememberUpdatedState(onTextInputChange)
    val titleChange by rememberUpdatedState(onTitleChange)
    val progressChange by rememberUpdatedState(onProgressChange)
    val pageStarted by rememberUpdatedState(onPageStarted)
    val loadFailed by rememberUpdatedState(onLoadFailed)
    val rendererGone by rememberUpdatedState(onRendererGone)
    val linkUnavailable by rememberUpdatedState(onLinkUnavailable)
    val pageRequests by rememberUpdatedState(requests)
    val popupOpened by rememberUpdatedState(onOpenPopup)
    val closeRequested by rememberUpdatedState(onCloseRequest)
    // An app link a page followed on its own: asked about, not dropped.
    var askAppLink by remember { mutableStateOf<Uri?>(null) }
    askAppLink?.let { link ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { askAppLink = null },
            title = { androidx.compose.material3.Text("Open in another app?") },
            text = { androidx.compose.material3.Text("This page wants to open a ${link.scheme}: link.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    askAppLink = null
                    openURLExternally(context, link)
                }) { androidx.compose.material3.Text("Open") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { askAppLink = null }) {
                    androidx.compose.material3.Text("Cancel")
                }
            },
        )
    }
    val stateSaved by rememberUpdatedState(onSaveState)
    val themeColorChange by rememberUpdatedState(onSiteThemeColorChange)
    val blockedCountChange by rememberUpdatedState(onBlockedCountChange)
    val hitLongPress by rememberUpdatedState(onHitLongPress)
    val scrollChange by rememberUpdatedState(onScrollChange)
    val pullRefresh by rememberUpdatedState(onPullRefresh)
    val zen = LocalZenColors.current

    val prompts = remember { GeckoPrompts { context } }
    prompts.chooseFiles = { mimeTypes, multiple, done -> pageRequests.chooseGeckoFiles(mimeTypes, multiple, done) }
    prompts.chooseFolder = { done -> pageRequests.chooseGeckoFolder(done) }
    prompts.onLoginChoices = { session.loginChoices = it }
    val listener = remember {
        // After a failed load Gecko shows its own error page; this keeps it from
        // clearing the panel Haven put over it, until the next navigation.
        var failed = false
        object : GeckoPage.Listener() {
                override fun onLoadRequest(page: GeckoPage, uri: String, isRedirect: Boolean, hasGesture: Boolean): Boolean {
                    failed = false
                    val parsed = Uri.parse(uri)
                    val action = browserLinkAction(
                        scheme = parsed.scheme,
                        isRedirect = isRedirect,
                        hasGesture = hasGesture,
                        isMainFrame = true,
                        resolvedPackage = appPackageFor(context, uri) ?: resolveHandlerPackage(context, parsed),
                        browserPackages = browserPackages(context),
                        ownPackage = context.packageName,
                    )
                    // Moving about inside a site stays in the browser; only arriving
                    // from somewhere else hands the link to the site's app.
                    val here = Uri.parse(page.url).host?.removePrefix("www.")
                    // A sign-in must come back to the page, not land in the site's app.
                    val signingIn = page.isPopup || here in SIGN_IN_HOSTS
                    val staying = (parsed.scheme == "https" || parsed.scheme == "http") &&
                        (signingIn || here != null && here == parsed.host?.removePrefix("www."))
                    return when (if (staying) BrowserLinkAction.LOAD_IN_WEBVIEW else action) {
                        BrowserLinkAction.OPEN_EXTERNALLY -> {
                            val app = appPackageFor(context, uri)
                            val opened = app != null && openInApp(context, uri, app) ||
                                openURLExternally(context, parsed)
                            if (!opened) linkUnavailable()
                            // A tab opened just for this link would be left blank:
                            // let it load the web page underneath the app.
                            val blank = page.url.isEmpty() || page.url == "about:blank"
                            blank && (parsed.scheme == "https" || parsed.scheme == "http")
                        }
                        BrowserLinkAction.BLOCK -> {
                            if (!isWebScheme(parsed.scheme) && resolveHandlerPackage(context, parsed) != null) {
                                askAppLink = parsed
                            }
                            false
                        }
                        BrowserLinkAction.LOAD_IN_WEBVIEW -> true
                    }
                }

                override fun onLoadingChanged(page: GeckoPage, loading: Boolean) {
                    if (loading) {
                        prompts.dismissLoginChoices()
                        if (failed) return
                        pageStarted()
                        loadingChange(true)
                    } else {
                        loadingChange(false)
                        if (!failed) {
                            pageLoaded()
                            // So a kept page comes back with its Back and Forward, even
                            // after the app was killed rather than closed.
                            page.saveState()?.let(stateSaved)
                        }
                    }
                }

                override fun onLocation(page: GeckoPage, url: String) {
                    if (url.isEmpty() || url == "about:blank" || (failed && url.startsWith("about:"))) return
                    urlChange(url)
                    if (!addressFocused) textChange(TextFieldValue(text = addressDisplay(url)))
                }

                override fun onTitle(page: GeckoPage, title: String) {
                    if (title.isNotEmpty() && !failed) titleChange(title)
                }

                // A window Gecko opens for a script or a target link. It keeps its
                // opener, so sign-in popups can hand their answer back.
                override fun onNewPage(page: GeckoPage, uri: String): GeckoPage? {
                    val child = GeckoPage(
                        isPrivate = session.isPrivate,
                        contextId = session.privateProfile,
                        isPopup = true,
                    )
                    popupOpened(child, uri)
                    return child
                }

                override fun onCloseRequest(page: GeckoPage) = closeRequested()

                override fun onBlockedCount(page: GeckoPage, count: Int) = blockedCountChange(count)

                override fun onScroll(page: GeckoPage, scrollY: Int) = scrollChange(scrollY, true)

                override fun onLongPress(page: GeckoPage, link: String?, image: String?) {
                    // Only addresses a menu action can take; a page-local image is not one.
                    val menu = BrowserHitMenu(
                        link = sameTabUrl(link),
                        image = image?.trim()?.takeIf { isWebDownload(it) },
                    )
                    if (menu.link != null || menu.hasImageActions) hitLongPress(menu)
                }

                override fun onThemeColor(page: GeckoPage, color: Int?) =
                    themeColorChange(color?.let { androidx.compose.ui.graphics.Color(it) })

                override fun onLoadError(page: GeckoPage, uri: String?, error: WebRequestError) {
                    val online = hasValidatedNetwork(context.getSystemService(ConnectivityManager::class.java))
                    val kind = when {
                        error.category == WebRequestError.ERROR_CATEGORY_SECURITY -> BrowserPageError.INSECURE
                        error.code == WebRequestError.ERROR_OFFLINE -> BrowserPageError.OFFLINE
                        error.code == WebRequestError.ERROR_UNKNOWN_HOST ->
                            if (online) BrowserPageError.HOST_NOT_FOUND else BrowserPageError.OFFLINE
                        error.code == WebRequestError.ERROR_NET_TIMEOUT ||
                            error.code == WebRequestError.ERROR_CONNECTION_REFUSED -> BrowserPageError.NOT_RESPONDING
                        else -> null
                    } ?: return
                    failed = true
                    loadingChange(false)
                    loadFailed(kind, uri.orEmpty())
                }

                override fun onCrash(page: GeckoPage) {
                    rendererGone(page.url.ifEmpty { null })
                }

                override fun onDownload(page: GeckoPage, response: WebResponse) {
                    pageRequests.geckoDownload(response)
                }

                override fun onSitePermission(
                    page: GeckoPage,
                    kinds: List<SitePermission>,
                    host: String,
                    answer: (Boolean) -> Unit,
                ) = pageRequests.askPermission(kinds, host, answer)

                override fun onAndroidPermissions(page: GeckoPage, permissions: List<String>, answer: (Boolean) -> Unit) {
                    if (permissions.all { hasSystemPermission(context, it) }) {
                        answer(true)
                        return
                    }
                    val kinds = SitePermission.entries.filter { kind -> kind.systemPermissions.any { it in permissions } }
                    if (kinds.isEmpty()) answer(false) else pageRequests.askPermission(kinds, host = pageHost(page.url).orEmpty(), done = answer)
                }
        }
    }
    val page = remember {
        // A popup page was made, and is already connected to its opener, by the
        // time it is shown; any other page is made here.
        (session.gecko ?: GeckoPage(isPrivate = session.isPrivate, contextId = session.privateProfile)).also {
            it.listener = listener
            it.session.promptDelegate = prompts
            HavenCore.attach(it, context)
            session.gecko = it
        }
    }

    DisposableEffect(page) {
        page.open(context)
        if (!page.isPopup) {
            // Back where it was, with its Back and Forward, or its address.
            val restored = savedState()?.let { page.restoreState(it) } == true
            val target = formatBrowserInput(initialUrl.orEmpty())
            if (!restored && target.isNotEmpty()) {
                if (isWebScheme(Uri.parse(target).scheme)) {
                    page.load(target)
                } else if (!openURLExternally(context, Uri.parse(target))) {
                    linkUnavailable()
                }
            }
        }
        page.setActive(true)
        onDispose {
            session.dismissPrompts()
            prompts.dismissAll()
            page.saveState()?.let(stateSaved)
            HavenCore.detach(page)
            page.close()
            if (session.gecko === page) session.gecko = null
        }
    }

    LaunchedEffect(page) { snapshotFlow { page.canGoBack }.collect { backChange(it) } }
    LaunchedEffect(page) { snapshotFlow { page.canGoForward }.collect { forwardChange(it) } }
    LaunchedEffect(page) { snapshotFlow { page.progress }.collect { progressChange(it / 100f) } }
    LaunchedEffect(page) { snapshotFlow { page.paintCount }.collect { if (it > 0) pageDrawn() } }
    LaunchedEffect(page, pageZoom) {
        page.zoom = pageZoom
        HavenCore.pushZoom(page)
    }
    val findResult by rememberUpdatedState(onFindResult)
    LaunchedEffect(page) { page.onFindResult = { current, total -> findResult(current, total) } }
    LaunchedEffect(page, desktopSite) { if (page.desktopMode != desktopSite) page.setDesktopMode(desktopSite) }

    val media by HavenMedia.state.collectAsState()
    LaunchedEffect(page, inView, media) {
        if (inView || HavenMedia.belongsTo(page)) {
            if (!page.wantsActive) page.setActive(true)
        } else {
            // Late enough for the picture of the page being left to have been taken.
            delay(1500)
            page.setActive(false)
        }
    }

    GeckoPageView(
        page = page,
        modifier = Modifier.fillMaxSize(),
        pullToRefreshEnabled = pullToRefreshEnabled,
        onRefresh = { pullRefresh() },
        circleColor = (pageThemeColor ?: zen.background).toArgb(),
        arrowColor = pullRefreshTint(pageThemeColor).toArgb(),
    )
}

private fun hasSystemPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private val SIGN_IN_HOSTS = setOf("accounts.google.com", "appleid.apple.com", "login.microsoftonline.com", "login.live.com")
