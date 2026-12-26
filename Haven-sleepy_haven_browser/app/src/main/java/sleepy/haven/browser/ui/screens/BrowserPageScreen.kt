package sleepy.haven.browser.ui.screens

import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import sleepy.haven.browser.R
import sleepy.haven.browser.engine.ext.HavenCore
import sleepy.haven.browser.BuildConfig
import sleepy.haven.browser.ui.browser.PrivateGuard
import sleepy.haven.browser.ui.theme.PaperDark
import sleepy.haven.browser.ui.theme.ZenLayout
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.BrowserRepository
import sleepy.haven.browser.ui.browser.BrowserDownloadCentre
import sleepy.haven.browser.ui.browser.BrowserPages
import sleepy.haven.browser.ui.browser.MiniBrowserViewModel
import sleepy.haven.browser.ui.browser.PageSession
import sleepy.haven.browser.ui.browser.BlockingCard
import sleepy.haven.browser.ui.browser.downloadReferrer
import sleepy.haven.browser.data.ContentBlocking
import sleepy.haven.browser.data.PinnedPages
import sleepy.haven.browser.ui.components.openURLExternally
import sleepy.haven.browser.ui.components.rememberIsDefaultBrowser
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenTheme
import sleepy.haven.browser.ui.motion.backSwipeLeave
import sleepy.haven.browser.ui.motion.rememberReducedMotion
import sleepy.haven.browser.util.Haptics
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The floating page's outline: rounded, and short of the strip under the page. */
internal data class PageCardClip(
    private val radius: Float,
    private val topRadius: Float,
    private val topCut: Float,
    private val bottomCut: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(
            RoundRect(
                left = 0f,
                top = topCut,
                right = size.width,
                bottom = size.height - bottomCut,
                topLeftCornerRadius = CornerRadius(topRadius),
                topRightCornerRadius = CornerRadius(topRadius),
                bottomRightCornerRadius = CornerRadius(radius),
                bottomLeftCornerRadius = CornerRadius(radius),
            ),
        )
}

/** The live page between full screen and its card, scaled about the bottom edge. */
internal class PageCardPose(val x: Float, val y: Float, val scale: Float, val corner: Float)

internal const val PullCommitPoint = 0.16f

@SuppressLint("SetJavaScriptEnabled")
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun BrowserPageScreen(
    session: PageSession,
    pages: BrowserPages,
    /** Signed out the bar has no pin control. */
    signedIn: Boolean,
    pageCount: Int,
    onNewPage: () -> Unit,
    showNewTabPage: Boolean,
    /** How far the system back swipe has pulled the new tab page down. */
    newTabBackProgress: () -> Float = { 0f },
    newTabPagePrivate: Boolean,
    onToggleNewTabPrivate: () -> Unit,
    onOpenNewTabTarget: (String) -> Unit,
    onDismissNewTabPage: () -> Unit,
    currentSpace: ZenSpaces.ZenSpace,
    allSpaces: List<ZenSpaces.ZenSpace>,
    browserRepository: BrowserRepository,
    /** The bar's opacity: it goes as the page becomes a card. */
    chromeAlpha: () -> Float,
    /** The page's color is there at once, with no blend from the page before. */
    colorArrives: Boolean,
    onPullStart: () -> Unit,
    onPullChange: (Offset) -> Unit,
    onPullEnd: (PagePullEnd) -> Unit,
    onOpenOverview: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val reducedMotion = rememberReducedMotion()
    val newTabPageVisibility = remember { MutableTransitionState(false) }
    newTabPageVisibility.targetState = showNewTabPage

    val viewModel = session.viewModel
    val blocker = session.blocker
    val scope = rememberCoroutineScope()
    val pageSwipe = remember { Animatable(0f) }
    var swipeCrossed by remember { mutableStateOf(false) }
    // At the end of a swipe the plate already shows the new page's color.
    var colorJumps by remember { mutableStateOf(false) }
    var paneWidth by remember { mutableIntStateOf(0) }
    val pageGapPx = with(LocalDensity.current) { PageGap.toPx() }
    /** The link or image a long press is asking about. */
    var hitMenu by remember { mutableStateOf<BrowserHitMenu?>(null) }
    // One set for the screen: a page's file bridge and its download must match.
    val requests = rememberBrowserPageRequests(pages)
    // Keyed: a collector carried over to another page reads the old page's
    // state for its first frames, and the bar would show that page's colors.
    val state by key(session.id) { viewModel.state.collectAsState() }
    sleepy.haven.browser.ai.AiSheet(viewModel, state.currentUrl, session.isPrivate)
    // The browser's downloads, not this page's: a popup that started a file
    // may be gone while the capsule still reports it here.
    val downloadTasks by BrowserDownloadCentre.tasks.collectAsState()

    // Scroll-driven bar: tucks away on the way down, returns on the way up.
    var barHidden by remember { mutableStateOf(false) }
    var keepBarVisibleForMenuExit by remember { mutableStateOf(false) }
    LaunchedEffect(state.menuExpanded, reducedMotion) {
        if (state.menuExpanded) {
            keepBarVisibleForMenuExit = true
        } else if (keepBarVisibleForMenuExit) {
            delay(if (reducedMotion) 1L else 260L)
            keepBarVisibleForMenuExit = false
        }
    }
    // Written on every scroll packet; a state write would recompose the screen.
    val scroll = remember { ScrollTracker() }
    val onPageScroll: (Int, Boolean) -> Unit = { scrollY, userDriven ->
        val step = barScrollStep(
            delta = scrollY - scroll.lastY,
            scrollY = scrollY,
            downRun = scroll.downRun,
            userDriven = userDriven,
        )
        scroll.lastY = scrollY
        scroll.downRun = step.downRun
        when (step.decision) {
            BarScrollDecision.KEEP -> Unit
            BarScrollDecision.SHOW -> barHidden = false
            BarScrollDecision.HIDE -> barHidden = true
        }
    }

    // Another page came on screen: the chrome starts over for it.
    LaunchedEffect(session.id) {
        barHidden = false
        scroll.downRun = 0
        scroll.lastY = 0
    }

    val blockingSettings by ContentBlocking.settings.collectAsState()
    val focusRequester = remember { FocusRequester() }
    val findFocusRequester = remember { FocusRequester() }
    val loginChoices = session.loginChoices
    // Saved logins wait for a calm bar: not over the address composer, the find bar or the menu.
    val loginVisible = loginChoices != null && !state.isAddressFocused && !state.findVisible && !state.menuExpanded
    var translationLanguage by remember(session.id) {
        mutableStateOf(java.util.Locale.getDefault().language)
    }
    var translationActive by remember(session.id) { mutableStateOf(false) }

    // A new document, a failed load or a notice all mean the chrome must come
    // back: the scroll-driven hide only ever belongs to a page that scrolls.
    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            barHidden = false
            scroll.downRun = 0
        }
    }

    DisposableEffect(session.id) {
        onDispose { viewModel.commitPendingPinSave() }
    }

    // A new page goes straight into the address field.
    LaunchedEffect(session.id) {
        if (session.opensWithSearch) {
            session.opensWithSearch = false
            viewModel.beginAddressEdit()
        }
    }

    // The composer is only composed while the address is being edited, so the
    // focus request has to wait for it: a request made before the field exists
    // is an unattached FocusRequester and leaves the bar dead under the finger.
    LaunchedEffect(state.isAddressFocused) {
        if (state.isAddressFocused) {
            focusRequester.requestFocus()
        }
    }
    LaunchedEffect(state.findVisible) {
        if (state.findVisible) {
            findFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    LaunchedEffect(state.currentUrl) {
        translationActive = false
    }

    /**
     * A new page nothing was typed into ends, and the page before it comes
     * back. The last one closes the browser.
     */
    fun closeIfStillEmpty() {
        if (state.currentUrl.isNotEmpty() || session.startUrl.isNotEmpty()) return
        when {
            // The way back runs the way it came: the page before slides in, live.
            pages.store.neighbours().first != null -> scope.launch {
                val before = pages.store.neighbours().first
                pages.prepareNeighbours()
                pageSwipe.animateTo(paneWidth + pageGapPx, tween(300, easing = FastOutSlowInEasing))
                colorJumps = true
                // The page that slid in stays; closing alone would pick by list.
                before?.let { pages.activate(it.id) }
                pages.close(session.id)
                pageSwipe.snapTo(0f)
                withFrameNanos { }
                withFrameNanos { }
                colorJumps = false
            }
            pageCount > 1 -> pages.close(session.id)
            else -> onDismiss()
        }
    }

    // Back handling
    BackHandler {
        when {
            loginChoices != null -> loginChoices.dismiss()
            state.findVisible -> viewModel.closeFind()
            state.readerArticle != null -> viewModel.closeReader()
            // The site's switches are a page inside the menu: back returns to
            // the menu's own page, not out of the browser.
            state.menuSiteSettings -> viewModel.closeSiteSettings()
            state.menuExpanded -> viewModel.collapseMenu()
            else -> when (viewModel.onBackPressed(session.engineCanGoBack())) {
                MiniBrowserViewModel.BackAction.Handled -> Unit
                MiniBrowserViewModel.BackAction.ClearAddressFocus -> {
                    focusManager.clearFocus()
                    closeIfStillEmpty()
                }
                MiniBrowserViewModel.BackAction.GoBack -> session.engineGoBack()
                MiniBrowserViewModel.BackAction.Dismiss ->
                    // A page a link opened ends, and its opener comes back.
                    if (pages.canReturnToOpener(session.id)) pages.close(session.id) else if (!pages.backToLast()) onDismiss()
            }
        }
    }

    val effectiveUrl = state.failedUrl.takeIf { state.pageError != null && it.isNotEmpty() }
        ?: session.engineUrl()
        ?: state.currentUrl.ifEmpty { session.startUrl }

    /** One path for typed text, a tapped suggestion and a suggestion search. */
    fun openAddressTarget(target: String) {
        if (target.isEmpty()) return
        if (loadsInWebView(target)) {
            session.engineLoad(target)
        } else if (!openURLExternally(context, Uri.parse(target))) {
            // An address that names another app's scheme never reaches the
            // browser.
            viewModel.onLinkUnavailable()
        }
    }


    fun finishAddressEdit() {
        focusManager.clearFocus()
        keyboardController?.hide()
        viewModel.endAddressEdit()
    }

    /**
     * Reload the page. The bar's button and a page pull share this path, and a
     * fresh load takes the error panel away with it.
     */
    fun reloadPage() {
        session.engineReload()
    }

    // A private page is dark, whatever the system says.
    val defaultSurface = if (session.isPrivate) {
        if (LocalZenColors.current.isOled) Color.Black else PaperDark
    } else {
        MaterialTheme.colorScheme.surface
    }
    // The error panel sits on the surface color. The failed load leaves the
    // previous page's color behind, so the bar ignores it while it shows.
    val targetBg = state.siteThemeColor.takeIf { state.pageError == null } ?: defaultSurface
    val animatedBgColor by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (colorJumps || colorArrives) snap() else tween(300),
        label = "browserThemeColor",
    )
    // The animation answers a frame late, and a page switch has no frame to
    // spare: the plate would go back to the old page's color for a moment.
    val shownBgColor = if (colorJumps || colorArrives) targetBg else animatedBgColor

    // The bar stays put while a sheet, a reader, the find bar or a banner is up.
    // While elements are being removed the page's own bar sits at the bottom, so the browser's bar is out of its way.
    val zappingSession by HavenCore.zapping.collectAsState()
    val zapping = zappingSession != null && zappingSession == session.gecko?.session
    // Turned on its side there is no address bar: the layer only comes up for what
    // was asked for (the composer, the menu, find in page, saved logins).
    val barCalledFor = state.isAddressFocused || state.menuExpanded || state.findVisible ||
        loginVisible || keepBarVisibleForMenuExit
    val barVisible = !zapping && if (sideways()) {
        barCalledFor
    } else {
        !barHidden || barCalledFor ||
            state.showPinBanner ||
            state.notice != null ||
            downloadTasks.isNotEmpty() ||
            state.readerArticle != null ||
            state.pageError != null
    }

    // The page's color as-is, so the browser starts on the app's paper; the
    // plates that sit on it are nudged a touch for contrast.
    val appColors = LocalZenColors.current
    val appIsDark = appColors.isDark
    val pageBarColor = shownBgColor.nudgedForBar()
    val barColor = if (appIsDark) {
        // No website header color theme match in dark mode
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        pageBarColor
    }
    val barIsDark = appIsDark || barColor.luminance() < 0.5f

    // The status and navigation bars sit on the same color. Restored on close,
    // so the spaces screen keeps its own.
    val view = LocalView.current
    DisposableEffect(view, barIsDark) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val lightStatusBars = bars?.isAppearanceLightStatusBars
        val lightNavigationBars = bars?.isAppearanceLightNavigationBars
        bars?.isAppearanceLightStatusBars = !barIsDark
        bars?.isAppearanceLightNavigationBars = !barIsDark
        onDispose {
            if (bars != null && lightStatusBars != null && lightNavigationBars != null) {
                bars.isAppearanceLightStatusBars = lightStatusBars
                bars.isAppearanceLightNavigationBars = lightNavigationBars
            }
        }
    }

    val navigationBarInset = dockNavigationInset()
    val sideways = sideways()
    val collapsedBarHeight = CollapsedBarHeightBase + barBottomGap(navigationBarInset)
    // The side dock and whatever the system keeps on that edge (navigation bar, camera).
    val sideInset = WindowInsets.safeDrawing.asPaddingValues().calculateRightPadding(LocalLayoutDirection.current)
    val sideDock = if (sideways) DockSide + DockInset * 2 + sideInset else 0.dp
    val reservedBottom by animateDpAsState(
        targetValue = if (barVisible && !sideways) collapsedBarHeight else 0.dp,
        // The page takes its space in one step, both ways. Animating it resized
        // the web view on every frame of the move — the slowest work on the
        // screen, and what made the bar's comings and goings stutter. The bar
        // still slides on its own layer over the space already made for it.
        animationSpec = snap(),
        label = "barReserve",
    )

    val openPages by pages.store.pages.collectAsState()
    // The same neighbours the deck shows this page between.
    val switchingOrder by pages.store.switchingOrder.collectAsState()
    val (previousPage, nextPage) = remember(openPages, switchingOrder, session.id) { pages.store.neighbours() }

    // Once a page has been on screen a moment, the pages beside it wake in the
    // background, so the next swipe finds them painted instead of black.
    LaunchedEffect(session.id, previousPage?.id, nextPage?.id) {
        kotlinx.coroutines.delay(600)
        if (pageSwipe.value == 0f) pages.prepareNeighbours()
    }
    // Past the last page there is a new one, as in Safari. Not from a page
    // that is itself still empty.
    val offersNewPage = nextPage == null && effectiveUrl.isNotEmpty()
    // The page and the status bar are one plate here, so it blends from this
    // page's own color into the one the swipe is heading for. No nudge: the
    // background is the app's paper, as in Settings, not a beige version of it.
    val previousPageColor = previousPage?.let { pages.session(it.id) }?.let { peekPageColor(it, defaultSurface) }
    val nextPageColor = nextPage?.let { pages.session(it.id) }?.let { peekPageColor(it, defaultSurface) }
        ?: defaultSurface
    val livePageColor = {
        val moved = pageSwipe.value
        val span = paneWidth + pageGapPx
        val heading = if (moved < 0) nextPageColor else previousPageColor
        if (appIsDark) {
            barColor
        } else if (moved == 0f || span <= 0f || heading == null) {
            shownBgColor
        } else {
            lerp(shownBgColor, heading, (abs(moved) / span).coerceIn(0f, 1f))
        }
    }

    val swipe = PageSwipe(
        offset = { pageSwipe.value },
        span = { paneWidth + pageGapPx },
        previous = previousPage?.let { peekBar(pages, it) },
        next = nextPage?.let { peekBar(pages, it) } ?: if (offersNewPage) PeekBar(null, "") else null,
        onStart = {
            swipeCrossed = false
            pages.beginSwitching()
            pages.prepareNeighbours()
        },
        onPullStart = onPullStart,
        onPullChange = onPullChange,
        onPullEnd = onPullEnd,
        onDrag = { amount ->
            scope.launch {
                val next = pageSwipe.value + amount
                val hasTarget = if (next < 0) nextPage != null || offersNewPage else previousPage != null
                // Page and finger move as one. With nothing that way the page
                // gives a little and comes back.
                pageSwipe.snapTo(if (hasTarget) next else pageSwipe.value + amount * 0.2f)
                // A tick as the swipe passes halfway, where letting go would
                // switch pages, and again if it comes back.
                val crossed = hasTarget && abs(pageSwipe.value) > (paneWidth + pageGapPx) * 0.5f
                if (crossed != swipeCrossed) {
                    swipeCrossed = crossed
                    Haptics.perform(view, Haptics.Kind.SELECTION)
                }
            }
        },
        onEnd = { velocity ->
            pages.finishSwitching()
            scope.launch {
                val span = paneWidth + pageGapPx
                val moved = pageSwipe.value
                val thrown = abs(velocity) > 1200f && (velocity < 0) == (moved < 0)
                val leaving = abs(moved) > span * 0.5f || thrown
                val target = if (moved < 0) nextPage else previousPage
                if (leaving && (target != null || (moved < 0 && offersNewPage))) {
                    // Already ticked on the way past halfway: a throw that
                    // never got there gets its tick now.
                    if (!swipeCrossed) Haptics.perform(view, Haptics.Kind.SELECTION)
                    pageSwipe.animateTo(
                        if (moved < 0) -span else span,
                        PageSpring,
                        initialVelocity = velocity,
                    )
                    colorJumps = true
                    if (target != null) {
                        Haptics.perform(view, Haptics.Kind.CONFIRM)
                        pages.activate(target.id)
                        pages.captureAfterSwitch(session)
                    } else {
                        Haptics.perform(view, Haptics.Kind.CONFIRM)
                        onNewPage()
                    }
                    pageSwipe.snapTo(0f)
                    withFrameNanos { }
                    withFrameNanos { }
                    colorJumps = false
                } else {
                    pageSwipe.animateTo(0f, PageSpring, initialVelocity = velocity)
                }
            }
        },
    )

    Surface(
        modifier = modifier
            .fillMaxSize()
            .drawBehind { drawRect(livePageColor()) },
        color = Color.Transparent,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
        ) {
            // A page field keeps the chrome where it is (behind the keys) and
            // gets its own Done control above them, as iOS does.
            val imeVisible = WindowInsets.isImeVisible
            val imeHeight = with(LocalDensity.current) {
                WindowInsets.ime.getBottom(this).toDp()
            }
            // The composer goes back down on the keyboard it came up on.
            val keyboard = WindowInsets.ime
            val density = LocalDensity.current
            var keyboardCarriesBar by remember { mutableStateOf(false) }
            LaunchedEffect(state.isAddressFocused) {
                if (state.isAddressFocused) {
                    keyboardCarriesBar = true
                } else {
                    snapshotFlow { keyboard.getBottom(density) }.first { it == 0 }
                    keyboardCarriesBar = false
                }
            }
            val imeNow = rememberUpdatedState(imeVisible)
            // The offer belongs to the focused field: once the keys have come and gone, so has it.
            LaunchedEffect(loginChoices) {
                val choices = loginChoices ?: return@LaunchedEffect
                snapshotFlow { imeNow.value }.dropWhile { !it }.first { !it }
                choices.dismiss()
            }
            val ridesKeyboard = state.isAddressFocused || state.findVisible || loginVisible || keyboardCarriesBar
            Column(Modifier.fillMaxSize().padding(end = sideDock)) {
            // Page pane: the page ends where the collapsed bar begins. The open
            // menu draws over the page instead of pushing it up.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onSizeChanged { paneWidth = it.width }
                    .clipToBounds(),
            ) {
                PageStack(
                    pages = pages,
                    active = session,
                    requests = requests,
                    offset = { pageSwipe.value },
                    gap = pageGapPx,
                    offersNewPage = offersNewPage,
                    onActiveScroll = onPageScroll,
                    onActivePageStarted = {
                        barHidden = false
                        scroll.downRun = 0
                        scroll.lastY = 0
                    },
                    onHitLongPress = { hitMenu = it },
                    onPullRefresh = ::reloadPage,
                )

                if (state.readerArticle != null) {
                    MiniBrowserReader(
                        article = state.readerArticle!!,
                        onClose = viewModel::closeReader,
                    )
                }

                if (session.isPrivate && session.isBlank(state)) {
                    PrivatePageNote()
                }
                state.pageError?.let { error ->
                    val isDefaultBrowser by rememberIsDefaultBrowser()
                    BrowserErrorPanel(
                        error = error,
                        host = addressDisplay(state.failedUrl),
                        isLoading = state.isLoading,
                        onRetry = {
                            val target = state.failedUrl
                            if (error == BrowserPageError.CRASHED) viewModel.clearPageError()
                            openAddressTarget(target)
                        },
                        onSearch = { openAddressTarget(viewModel.searchForFailedHost()) },
                        onOpenExternally = if (isDefaultBrowser) null else {
                            { openURLExternally(context, state.failedUrl) }
                        },
                        onLeave = {
                            val shownUrl = session.engineUrl()
                            when (browserErrorExit(shownUrl, state.failedUrl, session.engineCanGoBack())) {
                                BrowserErrorExit.REVEAL -> viewModel.revealPage(shownUrl.orEmpty())
                                BrowserErrorExit.GO_BACK -> session.engineGoBack()
                                BrowserErrorExit.DISMISS -> {
                                    viewModel.commitPendingPinSave()
                                    if (pages.canReturnToOpener(session.id)) pages.close(session.id) else if (!pages.backToLast()) onDismiss()
                                }
                            }
                        },
                    )
                }

                // Deferred Space Pinning Banner (floats above the bar). Fully
                // qualified: the ColumnScope overload would shadow this one.
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.showPinBanner,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp, start = 20.dp, end = 20.dp)
                        .widthIn(max = ZenLayout.MaxContentWidth),
                ) {
                    PinBanner(
                        state = state,
                        allSpaces = allSpaces,
                        context = context,
                        viewModel = viewModel,
                    )
                }

                // Normal-save fallback notice (same banner styling, anchored
                // to the top so it never collides with the destination banner).
                // Keep the last notice while it animates out.
                var shownNotice by remember { mutableStateOf<MiniBrowserViewModel.Notice?>(null) }
                LaunchedEffect(state.notice) {
                    state.notice?.let { shownNotice = it }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = state.notice != null,
                    enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp, start = 20.dp, end = 20.dp)
                        .widthIn(max = ZenLayout.MaxContentWidth),
                ) {
                    NoticeBanner(notice = shownNotice)
                }

                // The browser's downloads, above the bar. The capsule rides
                // over the pin banner so the two never cover each other.
                val capsuleLift by animateDpAsState(
                    targetValue = if (state.showPinBanner) 64.dp else 0.dp,
                    label = "downloadCapsuleLift",
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = downloadTasks.isNotEmpty(),
                    enter = slideInVertically(
                        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 320f),
                        initialOffsetY = { it },
                    ) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp + capsuleLift, start = 20.dp, end = 20.dp)
                        .widthIn(max = ZenLayout.MaxContentWidth),
                ) {
                    DownloadPanel(
                        tasks = downloadTasks,
                        onOpenDownloads = {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                }
            }

                Spacer(Modifier.height(reservedBottom))
            }

            // The open menu owns the screen, as on iOS: the page behind it takes
            // no touches, and a touch anywhere outside the bar closes the menu.
            if (state.menuExpanded) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false).consume()
                                viewModel.collapseMenu()
                                // The rest of this touch goes nowhere either.
                                do {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                )
            }

            if (sideways && !state.isAddressFocused) {
                ZenTheme(darkTheme = barIsDark, oledBlack = LocalZenColors.current.isOled, systemInk = session.isPrivate) {
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .zIndex(6f)
                            .fillMaxHeight()
                            .width(sideDock)
                            .background(LocalZenColors.current.background)
                            .padding(end = sideInset)
                            .statusBarsPadding()
                            .navigationBarsPadding(),
                    ) {
                        Dock(
                            menuOpen = state.menuExpanded,
                            ink = LocalZenColors.current.ink,
                            pageCount = pageCount,
                            newTabPageOpen = showNewTabPage,
                            onOpenPages = {
                                if (showNewTabPage) onDismissNewTabPage()
                                onOpenOverview()
                            },
                            onNewPage = onNewPage,
                            onToggleMenu = {
                                if (showNewTabPage) onDismissNewTabPage()
                                if (state.menuExpanded) viewModel.collapseMenu() else viewModel.toggleMenu()
                            },
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = barVisible,
                // Only this layer moves: a short move with no layout behind it.
                enter = if (reducedMotion) {
                    fadeIn(tween(1))
                } else {
                    slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it }
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(1))
                } else {
                    slideOutVertically(tween(140, easing = FastOutSlowInEasing)) { it }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(
                        if (newTabPageVisibility.currentState || newTabPageVisibility.targetState) 6f else 0f,
                    )
                    .graphicsLayer { alpha = chromeAlpha() }
                    // The menu, find and logins stop short of the side dock.
                    // The composer has the dock hidden, so it keeps the full width.
                    .padding(end = if (state.isAddressFocused) 0.dp else sideDock)
                    // Only the address composer rides the keyboard. A page
                    // field must not push the whole bar up into the page.
                    .then(if (ridesKeyboard) Modifier.imePadding() else Modifier),
            ) {
                ZenTheme(
                    darkTheme = barIsDark,
                    oledBlack = LocalZenColors.current.isOled,
                    jumps = colorJumps,
                    systemInk = session.isPrivate,
                ) {
                    MiniBrowserBar(
                        state = state,
                        viewModel = viewModel,
                        signedIn = signedIn,
                        onNewPage = onNewPage,
                        pageCount = pageCount,
                        newTabPageOpen = showNewTabPage,
                        onOpenPages = onOpenOverview,
                        onDismissNewTabPage = {
                            if (showNewTabPage) onDismissNewTabPage()
                        },
                        canReturnToOpener = pages.canReturnToOpener(session.id),
                        onReturnToOpener = { pages.close(session.id) },
                        swipe = swipe,
                        menuBackEnabled = state.menuExpanded,
                        onMenuBack = viewModel::collapseMenu,
                        effectiveUrl = effectiveUrl,
                        addressText = state.addressText,
                        onAddressTextChange = viewModel::onAddressTextChange,
                        focusRequester = focusRequester,
                        ridesKeyboard = ridesKeyboard,
                        onAddressFocusedChange = viewModel::onAddressFocusChange,
                        onBeginAddressEdit = viewModel::beginAddressEdit,
                        onCancelAddressEdit = {
                            viewModel.endAddressEdit()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            closeIfStillEmpty()
                        },
                        onSubmitAddress = { input ->
                            openAddressTarget(viewModel.submitAddress(input))
                            finishAddressEdit()
                        },
                        isPrivate = session.isPrivate.takeIf { session.isBlank(state) },
                        onTogglePrivate = {
                            if (session.isPrivate) {
                                pages.setPrivate(session, false)
                            } else {
                                // Turning a page private asks for the phone's lock first.
                                scope.launch {
                                    if (PrivateGuard.requestUnlock()) pages.setPrivate(session, true)
                                }
                            }
                        },
                        permissions = session.permissions,
                        onPickSuggestion = { suggestion ->
                            openAddressTarget(viewModel.selectSuggestion(suggestion))
                            finishAddressEdit()
                        },
                        onPickVisit = { visit ->
                            finishAddressEdit()
                            openAddressTarget(viewModel.selectVisit(visit))
                        },
                        // A page that failed to load has nothing worth pinning.
                        canPin = !session.isPrivate &&
                            state.pageError == null &&
                            effectiveUrl.isNotBlank() &&
                            effectiveUrl != "about:blank",
                        onBack = { session.engineGoBack() },
                        onForward = { session.engineGoForward() },
                        onReload = ::reloadPage,
                        onStop = { session.engineStop() },
                        onCopyLink = {
                            if (effectiveUrl.isNotEmpty()) {
                                copyLink(context, sleepy.haven.browser.data.cleanUrl(effectiveUrl))
                                viewModel.confirmCopied()
                            }
                        },
                        onCopyOriginalLink = {
                            if (effectiveUrl.isNotEmpty()) {
                                copyLink(context, effectiveUrl)
                                viewModel.confirmCopied()
                            }
                        },
                        onTranslate = {
                            val gecko = session.gecko
                            if (gecko != null) {
                                // The page script swaps in the translated text; a second tap puts the page back.
                                if (translationActive) {
                                    HavenCore.restoreTranslation(gecko)
                                    translationActive = false
                                } else {
                                    HavenCore.translate(gecko, translationLanguage) { translated -> translationActive = translated }
                                }
                            }
                        },
                        translationActive = translationActive,
                        translationLanguage = translationLanguage,
                        onRestoreTranslation = {
                            session.gecko?.let { HavenCore.restoreTranslation(it) }
                            translationActive = false
                        },
                        onTranslationLanguageChange = { language ->
                            translationLanguage = language
                            val gecko = session.gecko
                            if (translationActive && gecko != null) {
                                // A new target starts from the page's own language.
                                HavenCore.restoreTranslation(gecko)
                                HavenCore.translate(gecko, language) { translated -> translationActive = translated }
                            }
                        },
                        loginVisible = loginVisible,
                        loginContent = {
                            loginChoices?.let { choices ->
                                LoginPickerBar(choices = choices, onClose = { choices.dismiss() })
                            }
                        },
                        findContent = {
                            MiniBrowserFindBar(
                                query = state.findQuery,
                                progress = state.findProgress,
                                focusRequester = findFocusRequester,
                                onQueryChange = viewModel::setFindQuery,
                                onNext = { session.gecko?.findNext(true) },
                                onPrevious = { session.gecko?.findNext(false) },
                                onClose = {
                                    session.gecko?.clearFind()
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    viewModel.closeFind()
                                },
                            )
                        },
                        onFind = { viewModel.openFind() },
                        onShare = { shareUrl(context, effectiveUrl, state.currentTitle) },
                        onPin = {
                            Haptics.perform(context, Haptics.Kind.CONFIRM)
                            PinnedPages.toggle(effectiveUrl, state.currentTitle)
                        },
                        blockingCard = BlockingCard.of(
                            settings = blockingSettings,
                            host = pageHost(effectiveUrl),
                            blockedCount = state.blockedCount,
                            showingOriginal = state.showingOriginal,
                        ),
                        onBlockingCard = {
                            when (
                                BlockingCard.of(blockingSettings, pageHost(effectiveUrl), state.blockedCount, state.showingOriginal)
                            ) {
                                is BlockingCard.Blocked -> {
                                    blocker.restoreOriginal(effectiveUrl)
                                    viewModel.onShowingOriginalChange(true)
                                    session.blockingReload++
                                }
                                BlockingCard.ShowingOriginal -> {
                                    blocker.blockAgain()
                                    viewModel.onShowingOriginalChange(false)
                                    viewModel.collapseMenu()
                                    session.blockingReload++
                                }
                                is BlockingCard.OffForSite -> viewModel.openSiteSettings()
                                BlockingCard.Hidden -> Unit
                            }
                        },
                        blockingSettings = blockingSettings,
                        blockingHost = pageHost(effectiveUrl),
                        // Boosts run through the built-in extension.
                        boostHooks = run {
                            val gecko = session.gecko
                            val boostHost = pageHost(effectiveUrl)
                            if (gecko != null && boostHost != null) {
                                BoostHooks(
                                    host = boostHost,
                                    onChanged = { HavenCore.pushBoost(gecko, boostHost) },
                                    onZap = {
                                        viewModel.collapseMenu()
                                        if (!HavenCore.startZap(gecko)) {
                                            android.widget.Toast.makeText(
                                                context,
                                                R.string.boost_zap_not_ready,
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                    onPreview = viewModel::collapseMenu,
                                )
                            } else {
                                null
                            }
                        },
                        onSiteBlockingChange = { category, on ->
                            pageHost(effectiveUrl)?.let { host ->
                                ContentBlocking.update(blockingSettings.withSite(category, host, on))
                                // The page reloads so the new switches apply.
                                session.blockingReload++
                            }
                        },
                        barColor = barColor,
                        liveBarColor = livePageColor,
                    )
                }
            }

            if (imeVisible && !ridesKeyboard) {
                PageKeyboardDone(
                    bottomInset = imeHeight + 12.dp,
                    onClick = {
                        val keyboard = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        session.gecko?.geckoView?.clearFocus()
                        keyboard?.hideSoftInputFromWindow(
                            session.gecko?.geckoView?.windowToken,
                            0,
                        )
                    },
                )
            }

            val newTabSheetEnter = if (reducedMotion) {
                fadeIn(tween(1))
            } else {
                slideInVertically(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                ) { (it * 0.72f).toInt() }
            }
            val newTabSheetExit = if (reducedMotion) {
                fadeOut(tween(1))
            } else {
                slideOutVertically(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                ) { (it * 0.72f).toInt() }
            }
            AnimatedVisibility(
                visibleState = newTabPageVisibility,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(bottom = reservedBottom, end = sideDock)
                    .zIndex(5f)
                    .backSwipeLeave(newTabBackProgress),
                enter = newTabSheetEnter,
                exit = newTabSheetExit,
            ) {
                StartPage(
                    onOpen = onOpenNewTabTarget,
                    onSubmit = { onOpenNewTabTarget(formatBrowserInput(it)) },
                    isPrivate = newTabPagePrivate,
                    onTogglePrivate = onToggleNewTabPrivate,
                    onDismiss = onDismissNewTabPage,
                )
            }
        }
    }

    // A popup an extension opened from its button, over the page.
    hitMenu?.let { menu ->
        LinkMenu(
            menu = menu,
            onOpenInNewPage = {
                hitMenu = null
                menu.link?.let { link ->
                    pages.capture(session)
                    pages.open(link, openerId = session.id)
                }
            },
            onCopy = {
                hitMenu = null
                menu.link?.let { copyLink(context, it) }
            },
            onSuperCopy = {
                hitMenu = null
                menu.link?.let { copyLink(context, sleepy.haven.browser.data.cleanUrl(it)) }
            },
            onShare = {
                hitMenu = null
                menu.link?.let { shareUrl(context, it, "") }
            },
            onSaveImage = {
                hitMenu = null
                val image = menu.image
                if (image != null && session.gecko != null) {
                    requests.forSession(session).saveGeckoImage(image, downloadReferrer(effectiveUrl, image))
                }
            },
            onOpenImageInNewPage = {
                hitMenu = null
                menu.image?.let { image ->
                    pages.capture(session)
                    pages.open(image, openerId = session.id)
                }
            },
            onCopyImageFile = {
                hitMenu = null
                menu.image?.let { image ->
                    sleepy.haven.browser.ui.browser.copyImage(
                        context, image, downloadReferrer(effectiveUrl, image), session.isPrivate,
                    )
                }
            },
            onCopyImage = {
                hitMenu = null
                menu.image?.let { copyLink(context, it) }
            },
            onDismiss = { hitMenu = null },
        )
    }

    // Keep the find bar's matches in sync with the query.
    LaunchedEffect(state.findVisible, state.findQuery) {
        if (!state.findVisible) return@LaunchedEffect
        if (state.findQuery.isEmpty()) {
            session.gecko?.clearFind()
            viewModel.setFindProgress(null)
        } else {
            session.gecko?.find(state.findQuery)
        }
    }
}
