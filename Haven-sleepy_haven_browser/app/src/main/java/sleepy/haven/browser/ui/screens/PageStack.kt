package sleepy.haven.browser.ui.screens

import androidx.compose.runtime.derivedStateOf
import sleepy.haven.browser.engine.HavenEngine
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.BuildConfig
import sleepy.haven.browser.R
import sleepy.haven.browser.ui.browser.BrowserPages
import sleepy.haven.browser.ui.browser.PageSession
import sleepy.haven.browser.ui.browser.SyncedLoginAutofill
import sleepy.haven.browser.sync.PasswordSyncService
import sleepy.haven.browser.data.ContentBlockingSettings
import sleepy.haven.browser.data.OpenPage
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.liftBorder
import kotlinx.coroutines.flow.first

// MARK: - Pages

/**
 * Pages settle on this. It ends once they stop visibly moving: the spring's
 * own threshold keeps it going for half a second after that, with the bar
 * waiting on it.
 */
internal val PageSpring = spring<Float>(stiffness = 500f, visibilityThreshold = 3f)

/** The plate color a page brings with it. */
private fun peekColor(session: PageSession, surface: Color): Color {
    val state = session.viewModel.state.value
    return (state.siteThemeColor.takeIf { state.pageError == null } ?: surface).nudgedForBar()
}

/** The same color with no nudge, for the background the page sits on. */
internal fun peekPageColor(session: PageSession, surface: Color): Color {
    val state = session.viewModel.state.value
    return state.siteThemeColor.takeIf { state.pageError == null } ?: surface
}

internal fun peekBar(pages: BrowserPages, page: OpenPage): PeekBar {
    val state = pages.session(page.id)?.viewModel?.state?.value
    return PeekBar(
        url = page.url,
        title = "",
        canGoBack = state?.canGoBack == true || page.openerId != null,
        canGoForward = state?.canGoForward == true,
    )
}

/**
 * Every live page's WebView, one above the other. The page on screen sits in
 * place and its neighbours right beside it, so a swipe moves real pages. They
 * all stay in the same composition: finishing a swipe only changes who sits
 * where, so a page never reloads and nothing flashes.
 */
@Composable
internal fun PageStack(
    pages: BrowserPages,
    active: PageSession,
    /** The screen's page requests, shared with the long-press menu outside the stack. */
    requests: BrowserPageRequests,
    offset: () -> Float,
    gap: Float,
    offersNewPage: Boolean,
    blockingSettings: ContentBlockingSettings,
    consentBundle: String?,
    forceDarkContent: Boolean,
    onActiveScroll: (scrollY: Int, userDriven: Boolean) -> Unit,
    onActivePageStarted: () -> Unit,
    onHitLongPress: (BrowserHitMenu) -> Unit,
    onPullRefresh: () -> Unit,
) {
    val openPages by pages.store.pages.collectAsState()
    val switchingOrder by pages.store.switchingOrder.collectAsState()
    val savedLogins by PasswordSyncService.savedLogins.collectAsState()
    val savedLoginTitle = stringResource(R.string.browser_saved_login_title)
    val (previous, next) = remember(openPages, switchingOrder, active.id) { pages.store.neighbours() }
    val previousId = previous?.id
    val nextId = next?.id
    val currentActive by rememberUpdatedState(active)
    // The neighbours only need to be awake while a swipe is showing them.
    val swiping by remember(offset) { derivedStateOf { offset() != 0f } }
    BrowserPromptDialogs(active, requests)
    // A video on the whole display takes Back first. Composed here, inside the
    // screen's later part, so it outranks the browser's own back handling.
    BackHandler(enabled = requests.isFullscreen) { requests.exitFullscreen() }
    // A blank page is the bare plate, in the app's paper: the same background
    // the Settings sheet uses, not a darker version of it.
    val surface = MaterialTheme.colorScheme.surface
    val pageCorners = RoundedCornerShape(28.dp)

    // What waits past the last page: not a page yet, so it does not pretend to
    // be one. A blank sheet grows up as the finger pulls it in.
    if (offersNewPage) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val step = size.width + gap
                    val progress = (-offset() / step).coerceIn(0f, 1f)
                    scaleX = 0.9f + 0.1f * progress
                    scaleY = scaleX
                    translationX = (1f - progress) * size.width * 0.3f
                    alpha = if (offset() < 0f) 0.45f + 0.55f * progress else 0f
                    shape = pageCorners
                    clip = true
                }
                .background(surface),
        )
    }

    for (session in pages.live) {
        key(session.id) {
            val viewModel = session.viewModel
            val state by viewModel.state.collectAsState()
            LaunchedEffect(session.id, active.id, session.paintCount, state.currentUrl, savedLogins) {
                if (session.id != active.id || session.paintCount == 0) return@LaunchedEffect
                val view = session.webView ?: return@LaunchedEffect
                val matches = SyncedLoginAutofill.matchingForUrl(savedLogins, view.url)
                if (matches.isNotEmpty()) {
                    view.evaluateJavascript(
                        SyncedLoginAutofill.offerScript(matches, savedLoginTitle),
                        null,
                    )
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val step = size.width + gap
                        translationX = when (session.id) {
                            active.id -> offset()
                            previousId -> offset() - step
                            nextId -> offset() + step
                            // Kept alive, out of sight.
                            else -> size.width * 3
                        }
                        // Rounded like the screen while it slides off towards a new page.
                        val leaving = offersNewPage && session.id == active.id && offset() < 0f
                        shape = if (leaving) pageCorners else RectangleShape
                        clip = leaving
                    },
            ) {
                // A page that has not painted yet is black or blank: its picture
                // stands in for it until the first paint, whether it is a
                // neighbour in a swipe or the page just switched to.
                val unpainted = HavenEngine.useGecko &&
                    (session.gecko?.paintCount ?: 0) == 0 &&
                    (session !== active || state.isLoading)
                if (session !== active || unpainted) {
                    session.shot?.let { shot ->
                        Image(
                            bitmap = shot,
                            contentDescription = null,
                            contentScale = ContentScale.FillWidth,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // Hidden, not removed: it keeps loading, and shows the moment it paints.
                            val waiting = HavenEngine.useGecko &&
                                session.shot != null &&
                                (session.gecko?.paintCount ?: 0) == 0 &&
                                (session !== currentActive || state.isLoading)
                            alpha = if (waiting) 0f else 1f
                        },
                ) {
                key(session.webViewGeneration, forceDarkContent) {
                    if (HavenEngine.useGecko) {
                        MiniBrowserGeckoView(
                            session = session,
                            inView = session.id == active.id ||
                                (swiping && (session.id == previousId || session.id == nextId)),
                            initialUrl = if (state.pageError == BrowserPageError.CRASHED) {
                                null
                            } else {
                                state.currentUrl.ifEmpty { session.startUrl }.ifEmpty { null }
                            },
                            isAddressFocused = state.isAddressFocused,
                            desktopSite = state.requestsDesktopSite,
                            onPageLoaded = { pages.pageLoaded(session) },
                            onPullRefresh = onPullRefresh,
                            // A sheet, the reader, find or an error panel owns the
                            // gestures over the page, and so does a full-screen video.
                            pullToRefreshEnabled = !state.isAddressFocused &&
                                !state.findVisible &&
                                state.readerArticle == null &&
                                state.pageError == null &&
                                !requests.isFullscreen,
                            pageThemeColor = state.siteThemeColor,
                            onHitLongPress = onHitLongPress,
                            onScrollChange = { scrollY, userDriven ->
                                if (session === currentActive) onActiveScroll(scrollY, userDriven)
                            },
                            onPageDrawn = { session.paintCount++ },
                            onOpenInNewPage = { url ->
                                pages.capture(session)
                                pages.open(url, openerId = session.id)
                            },
                            onOpenPopup = { child, url ->
                                pages.capture(session)
                                pages.openPopup(child, url, session.id)
                            },
                            savedState = { pages.takeGeckoState(session) },
                            onSaveState = { pages.saveGeckoState(session, it) },
                            onSiteThemeColorChange = viewModel::onSiteThemeColorChange,
                            onBlockedCountChange = viewModel::onBlockedCountChange,
                            pageZoom = state.pageZoom,
                            onFindResult = { current, total ->
                                viewModel.setFindProgress(if (total > 0) "$current/$total" else null)
                            },
                            onLoadingChange = { loading ->
                                viewModel.onLoadingChange(loading)
                                if (!loading && session === currentActive) pages.capture(session)
                            },
                            onCurrentUrlChange = { url ->
                                viewModel.onCurrentUrlChange(url)
                                pages.pageAddressChanged(session)
                            },
                            onCanGoBackChange = viewModel::onCanGoBackChange,
                            onCanGoForwardChange = viewModel::onCanGoForwardChange,
                            onTextInputChange = viewModel::onAddressTextChange,
                            onTitleChange = { title ->
                                viewModel.onCurrentTitleChange(title)
                                pages.pageTitleChanged(session)
                            },
                            onProgressChange = viewModel::onProgressChange,
                            onPageStarted = {
                                viewModel.clearPageError()
                                if (session === currentActive) onActivePageStarted()
                            },
                            onLoadFailed = viewModel::onPageLoadFailed,
                            onRendererGone = { url ->
                                viewModel.onPageLoadFailed(BrowserPageError.CRASHED, url ?: state.currentUrl)
                                viewModel.onLoadingChange(false)
                                requests.pageLeft(session.id)
                                session.gecko = null
                                session.webViewGeneration++
                            },
                            onLinkUnavailable = viewModel::onLinkUnavailable,
                            requests = remember(session.id) { requests.forSession(session) },
                        )
                    } else MiniBrowserWebView(
                        privateProfile = session.privateProfile,
                        // After a crash it waits for Reload instead.
                        initialUrl = if (state.pageError == BrowserPageError.CRASHED) {
                            null
                        } else {
                            state.currentUrl.ifEmpty { session.startUrl }.ifEmpty { null }
                        },
                        isAddressFocused = state.isAddressFocused,
                        desktopSite = state.requestsDesktopSite,
                        forceDarkContent = forceDarkContent,
                        pageZoom = state.pageZoom,
                        pageThemeColor = state.siteThemeColor,
                        savedHistory = { pages.takeHistory(session) },
                        takePopup = { session.pendingPopup.also { session.pendingPopup = null } },
                        onWebViewCreated = { session.webView = it },
                        onWebViewReleased = { pages.webViewReleased(session, it) },
                        onOpenPopup = { message ->
                            pages.capture(session)
                            pages.open(null, openerId = session.id, popup = message)
                        },
                        onCloseWindow = { pages.close(session.id) },
                        onHitLongPress = onHitLongPress,
                        onPageLoaded = { pages.pageLoaded(session) },
                        onPageDrawn = { session.paintCount++ },
                        onPullRefresh = onPullRefresh,
                        // A sheet, the reader, find or an error panel owns the
                        // gestures over the page, and so does a full-screen video.
                        pullToRefreshEnabled = !state.isAddressFocused &&
                            !state.findVisible &&
                            state.readerArticle == null &&
                            state.pageError == null &&
                            !requests.isFullscreen,
                        onLoadingChange = { loading ->
                            viewModel.onLoadingChange(loading)
                            if (!loading) {
                                session.reloadScroll?.let { position ->
                                    session.reloadScroll = null
                                    // `scrollTo` clamps to the new page height
                                    // itself, so a shorter document is safe.
                                    session.webView?.post { session.webView?.scrollTo(0, position) }
                                }
                                if (session === currentActive) pages.capture(session)
                            }
                        },
                        onSiteThemeColorChange = viewModel::onSiteThemeColorChange,
                        onCurrentUrlChange = { url ->
                            viewModel.onCurrentUrlChange(url)
                            pages.pageAddressChanged(session)
                        },
                        onCanGoBackChange = viewModel::onCanGoBackChange,
                        onCanGoForwardChange = viewModel::onCanGoForwardChange,
                        onTextInputChange = viewModel::onAddressTextChange,
                        onTitleChange = { title ->
                            viewModel.onCurrentTitleChange(title)
                            pages.pageTitleChanged(session)
                        },
                        onProgressChange = viewModel::onProgressChange,
                        onPageStarted = {
                            viewModel.onShowingOriginalChange(session.blocker.showingOriginal)
                            viewModel.clearPageError()
                            if (session === currentActive) onActivePageStarted()
                        },
                        onLoadFailed = viewModel::onPageLoadFailed,
                        onRendererGone = { url ->
                            viewModel.onPageLoadFailed(BrowserPageError.CRASHED, url ?: state.currentUrl)
                            viewModel.onLoadingChange(false)
                            // The page's own files went with its renderer.
                            requests.pageLeft(session.id)
                            session.webView = null
                            session.webViewGeneration++
                        },
                        onLinkUnavailable = viewModel::onLinkUnavailable,
                        requests = remember(session.id) { requests.forSession(session) },
                        onScrollChange = { scrollY, userDriven ->
                            if (session === currentActive) onActiveScroll(scrollY, userDriven)
                        },
                        onFindResult = { current, total ->
                            viewModel.setFindProgress(if (total > 0) "$current/$total" else null)
                        },
                        blocker = session.blocker,
                        consentBundle = consentBundle,
                        blockingSettings = blockingSettings,
                        blockingReload = session.blockingReload,
                    )
                }
                }
            }
        }
    }
}

// MARK: - Page keyboard

/** Above the keys while a page's own field is focused: the way out of the
 *  page keyboard, since Android has no input accessory of its own. */
@Composable
internal fun BoxScope.PageKeyboardDone(
    bottomInset: Dp,
    onClick: () -> Unit,
) {
    val zen = LocalZenColors.current
    Surface(
        onClick = onClick,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 20.dp, bottom = bottomInset)
            .size(44.dp),
        shape = RoundedCornerShape(14.dp),
        color = zen.solidLift,
        contentColor = zen.ink,
        border = liftBorder(),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = stringResource(R.string.common_done),
                tint = zen.ink,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
