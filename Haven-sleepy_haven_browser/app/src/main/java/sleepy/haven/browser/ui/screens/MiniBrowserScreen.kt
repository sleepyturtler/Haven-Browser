package sleepy.haven.browser.ui.screens

import androidx.compose.runtime.mutableStateListOf
import sleepy.haven.browser.data.SyncKind
import sleepy.haven.browser.data.BrowserSettings
import sleepy.haven.browser.sync.SendTabService
import sleepy.haven.browser.sync.DeviceTabsService
import sleepy.haven.browser.data.DeviceNames
import sleepy.haven.browser.ui.browser.PrivateGuard
import sleepy.haven.browser.ui.theme.PaperDark
import sleepy.haven.browser.ui.theme.PrivateInk
import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import sleepy.haven.browser.R
import sleepy.haven.browser.util.FriendlyError
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.BrowserRepository
import sleepy.haven.browser.ui.browser.BrowserPages
import sleepy.haven.browser.ui.browser.MiniBrowserViewModel
import sleepy.haven.browser.ui.browser.PageSession
import sleepy.haven.browser.data.BrowserVisit
import sleepy.haven.browser.data.EssentialsColumns
import sleepy.haven.browser.data.OpenPage
import sleepy.haven.browser.data.SaveKind
import sleepy.haven.browser.ui.components.PinDestination
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.ui.theme.zenMenuItemColors
import sleepy.haven.browser.ui.motion.BackSwipeHandler
import sleepy.haven.browser.ui.motion.backSwipeLeave
import sleepy.haven.browser.ui.motion.rememberBackSwipeState
import sleepy.haven.browser.ui.motion.rememberReducedMotion
import sleepy.haven.browser.util.Haptics
import sleepy.haven.browser.util.PageTitle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mutable scroll bookkeeping: read on every packet, never rendered directly. */
internal class ScrollTracker {
    var lastY = 0
    var downRun = 0
}

/** How far the tapped card has grown when it covers the screen to the eye. */
private const val CardFilledScreen = 0.985f

/** Space between two pages while they slide past each other. */
internal val PageGap = 12.dp

/**
 * The browser: the page on screen with its chrome, and the overview of the open pages over it.
 * The pages themselves live in [pages]; closing this screen does not end them.
 */
@Composable
fun MiniBrowserScreen(
    pages: BrowserPages,
    /** Signed out the browser is the same, without the pin path. */
    signedIn: Boolean,
    /** Opened from the count on home: the overview first, no page yet. */
    startsInOverview: Boolean,
    /** Set when the app came back without its pages, after the process died. */
    launchUrl: String?,
    launchTitle: String?,
    currentSpace: ZenSpaces.ZenSpace,
    allSpaces: List<ZenSpaces.ZenSpace>,
    /** The synced snapshot: a space's essentials come from it. */
    snapshot: ZenSpaces.ZenSnapshot,
    essentialsColumns: EssentialsColumns,
    /** Rename, close, move and pin on the desktop's tabs. */
    spaceActions: SpaceTabActions,
    syncing: Boolean = false,
    /** Signed out (or with desktop tabs switched off) there are none: the dock hides their button. */
    desktopTabsAvailable: Boolean = signedIn,
    onOpenSettings: () -> Unit,
    /** Settings asked for the history: it is shown once, then the request is consumed. */
    historyRequested: Boolean,
    onHistoryRequestConsumed: () -> Unit,
    /** Open-into-search asked for the start page: shown once, then consumed. */
    searchRequested: Boolean = false,
    onSearchRequestConsumed: () -> Unit = {},
    browserRepository: BrowserRepository,
    /** The browser goes with nothing left on screen. */
    onDismiss: () -> Unit,
    /**
     * The reader leaves the browser with its pages: the caller takes the
     * screen away first and lets the pages go ([BrowserPages.leaveBrowser])
     * once it is out of sight, so the page leaves with its chrome.
     */
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val reducedMotion = rememberReducedMotion()
    var showOverview by rememberSaveable {
        mutableStateOf(startsInOverview)
    }
    var newTabPageVisible by rememberSaveable { mutableStateOf(false) }
    var newTabPageFromOverview by rememberSaveable { mutableStateOf(false) }
    var newTabPagePrivate by rememberSaveable { mutableStateOf(false) }
    /** The lock was passed for this new-tab sheet, so opening a private page needs no second ask. */
    var newTabPageUnlocked by remember { mutableStateOf(false) }
    val overviewNewTabVisibility = remember { MutableTransitionState(false) }
    overviewNewTabVisibility.targetState =
        showOverview && newTabPageVisible && newTabPageFromOverview
    /** The tabs view shows the incognito pages, or the normal ones: two lists. */
    var incognito by rememberSaveable { mutableStateOf(false) }
    /** The space chips are expanded above the tabs dock. */
    var chipsExpanded by remember { mutableStateOf(false) }
    // Read only when a page is dragged to a chip. Plain storage on purpose: the
    // chips report their place every frame while they spring out, and a state
    // write each time recomposed this whole screen and made them stutter.
    val spaceChipBounds = remember { HashMap<String, Rect>() }
    var dropTargetSpaceId by remember { mutableStateOf<String?>(null) }
    val sendPageToSpace = remember {
        arrayOfNulls<(OpenPage, ZenSpaces.ZenSpace) -> Unit>(1)
    }
    /** A card pulled down, waiting for a chip to say where it goes. */
    var sendingCardId by remember { mutableStateOf<String?>(null) }
    var computersVisible by remember { mutableStateOf(false) }
    // Firefox computers that can be sent a tab; refreshed each time the tabs view opens.
    var targets by remember { mutableStateOf(emptyList<SendTabService.Target>()) }
    LaunchedEffect(showOverview, desktopTabsAvailable, DeviceNames.revision) {
        if (!showOverview) return@LaunchedEffect
        targets = if (!desktopTabsAvailable || !BrowserSettings.getSyncChoice(context, SyncKind.TABS)) {
            emptyList()
        } else {
            try {
                SendTabService.targets(context)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("SendTab", "devices failed: $e")
                targets
            }
        }
    }
    // Names and removals are read here, so a change in settings shows without a new fetch.
    DeviceNames.revision
    val computers = targets
        .filterNot { DeviceNames.isHidden(context, it.id) }
        .map { it.copy(name = DeviceNames.get(context, it.id) ?: it.originalName) }
    val computerChips = computers.map {
        ZenSpaces.ZenSpace(id = "pc:${it.id}", name = it.name, icon = "💻", containerGuid = null, theme = null, pinned = emptyList())
    }
    val soloTarget = computerChips.singleOrNull()?.takeIf { allSpaces.isEmpty() }
    val chips = if (soloTarget != null) emptyList() else allSpaces + computerChips
    val sendScope = rememberCoroutineScope()
    // Hidden while sending, not closed: a failed or interrupted send leaves the tab here.
    val pendingSends = remember { mutableStateListOf<String>() }
    fun sendToComputer(page: OpenPage, chipId: String) {
        val target = computers.firstOrNull { "pc:${it.id}" == chipId } ?: return
        if (page.id in pendingSends) return
        pendingSends.add(page.id)
        val title = page.title.orEmpty()
        val url = page.url
        sendScope.launch {
            val message = try {
                SendTabService.send(context, target, title, url)
                pages.close(page.id)
                "Sent to ${target.name}"
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("SendTab", "send failed: $e")
                "Couldn't send to ${target.name}"
            }
            pendingSends.remove(page.id)
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    // Opening the desktop tabs asks the account for the latest ones, quietly.
    LaunchedEffect(chipsExpanded, desktopTabsAvailable) {
        if (chipsExpanded && desktopTabsAvailable) {
            // After the chips have sprung out: a sync landing mid-animation costs frames.
            delay(900)
            spaceActions.onSyncSilently()
        }
    }
    LaunchedEffect(desktopTabsAvailable) {
        if (!desktopTabsAvailable) {
            chipsExpanded = false
            sendingCardId = null
        }
    }
    LaunchedEffect(Unit) {
        sleepy.haven.browser.data.Bookmarks.loadLocal(context)
        sleepy.haven.browser.data.Bookmarks.syncWithDesktop(context)
    }
    // While the tabs view shows the incognito list, private cards are on screen.
    LaunchedEffect(showOverview, incognito) {
        PrivateGuard.setTabsViewPrivate(showOverview && incognito)
    }
    DisposableEffect(Unit) {
        onDispose { PrivateGuard.setTabsViewPrivate(false) }
    }
    /** The space whose desktop tabs are up. */
    var panelSpaceId by remember { mutableStateOf<String?>(null) }
    /** Set when the panel was opened from a computer's chip. */
    var panelComputer by remember { mutableStateOf<DeviceTabsService.Computer?>(null) }
    /** The browser's own history is up. It belongs to the browser, not to a
     *  page: the overview opened from home has no page behind it. */
    var historyVisible by rememberSaveable { mutableStateOf(false) }
    // Still set after the process died: the page to come back to is then the
    // last one in use, not the one this browser was first opened with.
    var launched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(historyRequested) {
        if (historyRequested) {
            historyVisible = true
            onHistoryRequestConsumed()
        }
    }
    LaunchedEffect(searchRequested) {
        if (searchRequested) {
            newTabPageFromOverview = showOverview
            newTabPagePrivate = if (showOverview) incognito else (pages.active?.isPrivate ?: incognito)
            newTabPageUnlocked = newTabPagePrivate
            newTabPageVisible = true
            onSearchRequestConsumed()
        }
    }
    // Runs once, inside the first composition: everything below reads the page it opens.
    @Suppress("RememberReturnType")
    remember {
        pages.updateSpaces(allSpaces, currentSpace.id)
        val activeUrl = pages.active?.let { it.viewModel.state.value.currentUrl.ifEmpty { it.startUrl } }
        val isBlankActive = pages.active == null || activeUrl.isNullOrBlank() || activeUrl == "about:blank"
        if (isBlankActive && !startsInOverview) {
            val allPages = pages.store.pages.value
            val lastUsed = allPages
                .filter { it.url.isNotBlank() && it.url != "about:blank" }
                .maxByOrNull { it.lastUsedAt }
            when {
                lastUsed != null ->
                    pages.activate(lastUsed.id)
                !launchUrl.isNullOrBlank() -> pages.open(launchUrl, launchTitle)
                // Nothing to come back to: a blank stand-in with the new tab menu up.
                else -> {
                    pages.openPlaceholder()
                    newTabPageVisible = true
                }
            }
        }
        launched = true
    }
    val allOpenPages by pages.store.pages.collectAsState()
    // The blank stand-in is never listed.
    val openPages = allOpenPages.filterNot { it.placeholder }
    val session = pages.active
    val activeSiteColor = session?.viewModel?.state?.collectAsState()?.value?.let { pageState ->
        pageState.siteThemeColor.takeIf { pageState.pageError == null }
    }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val statusBars = WindowInsets.statusBars
    val navigationInset = dockNavigationInset()
    // Sideways there is no bar under the page, so no strip is kept for it.
    val bottomBand = if (sideways()) 0f else with(density) {
        pageBottomBand(navigationInset).toPx()
    }
    /** The status bar's strip above the page: a card leaves it out. */
    val topBand = statusBars.getTop(density).toFloat()
    var screen by remember { mutableStateOf(Size.Zero) }

    /** How far the deck has come in: 0 is only the page, 1 is the whole deck. */
    val overviewReveal = remember { Animatable(if (showOverview) 1f else 0f) }
    /**
     * The whole browser, deck, cards and dock in one. From home there is no
     * page to shrink into its card, so the overview comes and goes as one
     * layer instead of a backdrop fading under cards that stand there.
     */
    // Recreated on a page picked from the deck, the page simply stays.
    val screenFade = remember { Animatable(if (showOverview) 0f else 1f) }
    /** The deck's cards above the page's own, once it has landed. */
    val aheadReveal = remember { Animatable(1f) }
    /** The live page between full screen and its card. */
    val poseX = remember { Animatable(0f) }
    val poseY = remember { Animatable(0f) }
    val poseScale = remember { Animatable(1f) }
    /** How much of the strip under the page has been cut away. */
    val poseBandCut = remember { Animatable(0f) }
    val chromeAlpha = remember { Animatable(if (showOverview) 0f else 1f) }
    /** How far the tapped card has grown back into its page. */
    val cardExpansion = remember { Animatable(0f) }
    var overviewControls by remember { mutableStateOf(showOverview) }
    /** The page is above the deck, moving with the finger or landing on its card. */
    var pageFloats by remember { mutableStateOf(false) }
    /** How far a private page's cover has come over it in the move. */
    val privateCoverFade = remember { Animatable(0f) }
    /** A private card opened from the deck: its cover stays over the page, fading into it. */
    var privateCoverHolds by remember { mutableStateOf(false) }
    LaunchedEffect(pageFloats) { if (!pageFloats && !privateCoverHolds) privateCoverFade.snapTo(0f) }
    /** The pull has let go for the overview; the bar takes no new one. */
    var committingPull by remember { mutableStateOf(false) }
    var pullPassedPoint by remember { mutableStateOf(false) }
    /** Why pinning a page from the overview failed. */
    var pinErrorRes by remember { mutableStateOf<Int?>(null) }
    var confirmCloseAll by remember { mutableStateOf(false) }
    var plusMenuOpen by remember { mutableStateOf(false) }
    /** The card the page stands in for; it shows once the page lands. */
    var hiddenCardId by remember { mutableStateOf<String?>(null) }
    var expandingCardId by remember { mutableStateOf<String?>(null) }
    /** A page that must not join the deck while it goes. */
    var excludedCardId by remember { mutableStateOf<String?>(null) }
    /** A new deck each time the page leaves for it, with the order fresh. */
    var deckGeneration by remember { mutableIntStateOf(0) }
    /** Every move of the overview replaces the one before; only the last one finishes. */
    val move = remember { arrayOfNulls<Job>(1) }

    fun closeNewTabPage() {
        newTabPageVisible = false
        newTabPageFromOverview = false
        newTabPageUnlocked = false
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    // The system back swipe pulls the new tab page down; letting go closes it.
    val newTabBack = rememberBackSwipeState()

    /** Turns the new-tab sheet private or back. Turning it on asks for the phone's lock first. */
    fun toggleNewTabPrivate() {
        if (newTabPagePrivate) {
            newTabPagePrivate = false
            newTabPageUnlocked = false
        } else {
            scope.launch {
                if (PrivateGuard.requestUnlock()) {
                    newTabPagePrivate = true
                    newTabPageUnlocked = true
                }
            }
        }
    }

    fun transition(fadesOut: Boolean = false, block: suspend CoroutineScope.() -> Unit) {
        move[0]?.cancel()
        move[0] = scope.launch {
            // A move that cuts the overview's fade-out short brings it all back.
            if (!fadesOut && screenFade.value < 1f) launch { screenFade.animateTo(1f, tween(150)) }
            block()
        }
    }

    val deckCardCorner = rememberDeckCardCornerPx()
    var floatCorner by remember { mutableStateOf(0f) }
    /** The scale of the card the flying page is heading for, or comes from. */
    var floatCardScale by remember { mutableStateOf(1f) }

    /** The deck's pages in the mode on screen: incognito or normal. */
    fun modeCount(): Int = pages.store.pages.value.count { !it.placeholder && it.isPrivate == incognito }

    fun activeDeckIndex(): Int {
        val ordered = pages.store.deckOrder().filter { it.isPrivate == incognito }
        return ordered.indexOfFirst { it.id == pages.active?.id }.takeIf { it >= 0 }
            ?: (ordered.size - 1).coerceAtLeast(0)
    }

    /** Where the page has to be to lie exactly on its card. */
    fun cardPose(): PageCardPose? {
        if (screen.width <= 0f || screen.height <= 0f) return null
        val deck = PageDeckGeometry(screen, modeCount(), bottomBand, topBand)
        val place = activeDeckIndex().toFloat()
        val card = deck.frame(place, place)
        val scale = card.width / screen.width
        return PageCardPose(
            x = card.center.x - screen.width / 2f,
            // The screen's bottom edge lies a scaled strip below the card's.
            y = card.bottom + bottomBand * scale - screen.height,
            scale = scale,
            corner = deckCardCorner / scale,
        )
    }

    fun settleFloatingPage() {
        scope.launch {
            poseX.snapTo(0f)
            poseY.snapTo(0f)
            poseScale.snapTo(1f)
            poseBandCut.snapTo(0f)
            overviewReveal.snapTo(1f)
            aheadReveal.snapTo(1f)
            chromeAlpha.snapTo(0f)
        }
        hiddenCardId = null
        pageFloats = false
        committingPull = false
    }

    /** The finger took hold of the page: the deck goes in behind it right away. */
    fun beginPagePull() {
        val page = pages.active ?: return
        if (committingPull) return
        // The blank stand-in has no card to shrink into: show the tabs menu and drop it.
        if (pages.store.page(page.id)?.placeholder == true) {
            incognito = false
            overviewControls = true
            showOverview = true
            scope.launch {
                overviewReveal.snapTo(1f)
                chromeAlpha.snapTo(0f)
            }
            pages.close(page.id)
            return
        }
        move[0]?.cancel()
        // The deck that comes in holds the pages of this page's own kind.
        incognito = page.isPrivate
        chipsExpanded = false
        sendingCardId = null
        pullPassedPoint = false
        // A card may still be growing into this page, and that deck has its
        // focus and order from before. A page coming back keeps its deck.
        if (!pageFloats) {
            deckGeneration++
            pages.capture(page)
        }
        expandingCardId = null
        excludedCardId = null
        scope.launch {
            cardExpansion.snapTo(0f)
            aheadReveal.snapTo(if (activeDeckIndex() < modeCount() - 1) 0f else 1f)
        }
        page.viewModel.collapseMenu()
        hiddenCardId = page.id
        cardPose()?.let {
            floatCorner = it.corner
            floatCardScale = it.scale
        }
        pageFloats = true
        // A card's cover cut short on its way out is this flight's now.
        privateCoverHolds = false
        // Faded in as the page lifts off: covered from the start, without a cut.
        if (page.isPrivate) scope.launch { privateCoverFade.animateTo(1f, tween(220)) }
        showOverview = true
    }

    /** The page shrinks under the finger, bottom edge with the finger, the deck coming in around it. */
    fun updatePagePull(translation: Offset) {
        if (!pageFloats || committingPull) return
        val card = cardPose() ?: return
        val travel = max(screen.height * 0.32f, 1f)
        val progress = (-translation.y / travel).coerceIn(0f, 1f)
        val eased = 1f - (1f - progress).pow(1.7f)
        val appearing = ((progress - 0.03f) / 0.52f).coerceIn(0f, 1f)
        scope.launch {
            poseX.snapTo(translation.x * 0.6f)
            poseY.snapTo(min(0f, translation.y))
            poseScale.snapTo(1f - (1f - card.scale) * eased)
            poseBandCut.snapTo(bottomBand * eased)
            overviewReveal.snapTo(appearing * appearing * (3f - 2f * appearing))
            chromeAlpha.snapTo(1f - ((progress - 0.1f) / 0.3f).coerceIn(0f, 1f))
        }
        val passed = progress > PullCommitPoint
        if (passed != pullPassedPoint) {
            pullPassedPoint = passed
            if (passed) Haptics.perform(context, Haptics.Kind.SELECTION)
        }
    }

    /** The page lands on its card at the finger's speed; the card takes over once it is there. */
    fun landOnCard(velocity: Float) {
        val page = pages.active ?: return
        val card = cardPose()
        if (card == null || reducedMotion) {
            settleFloatingPage()
            showOverview = true
            overviewControls = true
            return
        }
        committingPull = true
        transition {
            launch {
                chromeAlpha.animateTo(0f, tween(120))
                overviewControls = true
            }
            val spec = spring<Float>(stiffness = 300f, visibilityThreshold = 0.5f)
            listOf(
                launch { poseX.animateTo(card.x, spec) },
                launch { poseY.animateTo(card.y, spec, initialVelocity = velocity) },
                launch { poseScale.animateTo(card.scale, spring(stiffness = 300f, visibilityThreshold = 0.001f)) },
                launch { poseBandCut.animateTo(bottomBand, spec) },
                launch { overviewReveal.animateTo(1f, spring(stiffness = 300f, visibilityThreshold = 0.002f)) },
            ).joinAll()
            hiddenCardId = null
            pageFloats = false
            committingPull = false
            poseX.snapTo(0f)
            poseY.snapTo(0f)
            poseScale.snapTo(1f)
            poseBandCut.snapTo(0f)
            aheadReveal.animateTo(1f, spring(stiffness = 400f, visibilityThreshold = 0.002f))
            if (showOverview && pages.active?.id == page.id && page.shot == null) {
                pages.capture(page)
            }
        }
    }

    /** The pull was too short, or came back down: the page takes the screen again. */
    fun returnPage() {
        closeNewTabPage()
        committingPull = false
        overviewControls = false
        excludedCardId = null
        if (reducedMotion) {
            transition {
                poseX.snapTo(0f)
                poseY.snapTo(0f)
                poseScale.snapTo(1f)
                poseBandCut.snapTo(0f)
                overviewReveal.snapTo(0f)
                chromeAlpha.snapTo(1f)
                privateCoverFade.snapTo(0f)
                showOverview = false
                pageFloats = false
                hiddenCardId = null
                aheadReveal.snapTo(1f)
            }
            return
        }
        transition {
            val spec = spring<Float>(stiffness = 400f, visibilityThreshold = 0.5f)
            listOf(
                launch { poseX.animateTo(0f, spec) },
                launch { poseY.animateTo(0f, spec) },
                launch { poseScale.animateTo(1f, spring(stiffness = 400f, visibilityThreshold = 0.001f)) },
                launch { poseBandCut.animateTo(0f, spec) },
                launch { overviewReveal.animateTo(0f, spring(stiffness = 400f, visibilityThreshold = 0.002f)) },
                launch { chromeAlpha.animateTo(1f, tween(180)) },
                launch { privateCoverFade.animateTo(0f, tween(250)) },
            ).joinAll()
            showOverview = false
            pageFloats = false
            hiddenCardId = null
            aheadReveal.snapTo(1f)
        }
    }

    fun endPagePull(end: PagePullEnd) {
        if (!pageFloats || committingPull) return
        val travel = max(screen.height * 0.32f, 1f)
        val progress = -end.translation.y / travel
        val opens = !end.cancelled && end.velocity < 750f &&
            (progress > PullCommitPoint || end.velocity < -1050f)
        if (opens) landOnCard(end.velocity) else returnPage()
    }

    /** The dock's button takes the same way the finger does. */
    fun openOverview() {
        closeNewTabPage()
        beginPagePull()
        scope.launch {
            // The deck has to be on screen for its way in to animate.
            withFrameNanos { }
            withFrameNanos { }
            if (pageFloats && !committingPull) landOnCard(0f)
        }
    }

    fun fadeOverviewOut() {
        closeNewTabPage()
        overviewControls = false
        transition(fadesOut = true) {
            // Only ever without a page: nothing stays behind the deck, so all of it goes.
            screenFade.animateTo(0f, tween(200))
            showOverview = false
            chromeAlpha.snapTo(1f)
        }
    }

    /**
     * A page that was asleep has an empty WebView at first, and taking the card
     * away would flash it. The card stays until the page has loaded, briefly.
     */
    suspend fun awaitFirstPaint(page: PageSession, paintsBefore: Int) {
        var sawLoading = false
        repeat(80) {
            val state = page.viewModel.state.value
            if (state.isLoading) sawLoading = true
            // The first drawn frame is enough: the card only has to hide an empty view.
            if (page.paintCount > paintsBefore) return
            if (state.pageError != null || state.progress >= 0.9f || (sawLoading && !state.isLoading)) return
            delay(50)
        }
    }

    /**
     * The tapped card grows to the whole screen inside the deck, so the cards
     * lying on it run off over it. The live page takes over under the finished
     * card: a cut, the card shows this very page.
     */
    fun closeOverview(page: OpenPage) {
        closeNewTabPage()
        if (expandingCardId != null) return
        if (pageFloats) {
            // Tapped while the page was still landing.
            if (page.id == pages.active?.id) {
                returnPage()
                return
            }
            settleFloatingPage()
        }
        val target = pages.session(page.id)
        val wasAsleep = target?.hasLiveEngine != true
        val paintsBefore = target?.paintCount ?: 0
        // Chosen here, it is the current page at once. The deck's order still
        // holds for a moment, so going straight back to the deck — or swiping
        // from the page — finds the tab where it was, not already at the front.
        pages.beginSwitching()
        pages.activate(page.id)
        pages.finishSwitching(afterMs = BrowserPages.CHOSEN_SETTLE_MS)
        overviewControls = false
        if (reducedMotion) {
            transition {
                overviewReveal.snapTo(0f)
                cardExpansion.snapTo(0f)
                showOverview = false
                expandingCardId = null
                privateCoverFade.snapTo(0f)
                privateCoverHolds = false
                chromeAlpha.snapTo(1f)
            }
            return
        }
        expandingCardId = page.id
        if (page.isPrivate) {
            privateCoverHolds = true
            scope.launch { privateCoverFade.snapTo(1f) }
        }
        transition {
            launch { overviewReveal.animateTo(0f, DeckOpenSpring) }
            launch { chromeAlpha.animateTo(1f, tween(180)) }
            // The spring's last stretch is invisible; the page takes over once
            // the card fills the screen to the eye, not when the spring rests.
            val expanding = launch { cardExpansion.animateTo(1f, DeckOpenSpring) }
            snapshotFlow { cardExpansion.value >= CardFilledScreen }.first { it }
            if (wasAsleep && target != null) awaitFirstPaint(target, paintsBefore)
            expanding.cancel()
            showOverview = false
            expandingCardId = null
            cardExpansion.snapTo(0f)
            // The card's cover is the page's now, and fades into the site.
            if (privateCoverHolds) {
                scope.launch {
                    privateCoverFade.animateTo(0f, tween(280))
                    privateCoverHolds = false
                }
            }
            if (chromeAlpha.value < 1f) chromeAlpha.animateTo(1f, tween(120))
        }
    }

    fun toggleOverview() {
        if (showOverview) {
            pages.active?.id?.let { id ->
                pages.store.page(id)?.let(::closeOverview)
            } ?: fadeOverviewOut()
        } else {
            openOverview()
        }
    }

    fun toggleNewTabPage() {
        if (newTabPageVisible) {
            closeNewTabPage()
            return
        }
        focusManager.clearFocus()
        keyboardController?.hide()
        pages.active?.viewModel?.let {
            it.endAddressEdit()
            it.collapseMenu()
        }
        newTabPageFromOverview = showOverview
        // In the tabs view the new tab follows the incognito switch on screen,
        // not the page that happens to be active behind the deck.
        newTabPagePrivate = if (showOverview) incognito else (pages.active?.isPrivate ?: incognito)
        newTabPageUnlocked = newTabPagePrivate
        newTabPageVisible = true
        plusMenuOpen = false
        chipsExpanded = false
        sendingCardId = null
    }

    /**
     * A new tab is created only after the user picks a link or submits a search.
     * The destination page then takes the same spring into the screen as before.
     */
    fun openPageInNewTab(url: String, title: String? = null) {
        if (url.isBlank()) return
        // A private page needs the phone's lock before it opens.
        if (newTabPagePrivate && !newTabPageUnlocked) {
            scope.launch {
                if (PrivateGuard.requestUnlock()) {
                    newTabPageUnlocked = true
                    openPageInNewTab(url, title)
                }
            }
            return
        }
        focusManager.clearFocus()
        keyboardController?.hide()
        newTabPageVisible = false
        newTabPageFromOverview = false
        if (newTabPagePrivate != incognito) {
            incognito = newTabPagePrivate
            deckGeneration++
        }
        pages.releaseSwitchingOrder()
        val activePage = pages.active
        val wasBlank = activePage?.let { it.isBlank(it.viewModel.state.value) } == true
        val arriving = pages.open(url, title)
        if (newTabPagePrivate) pages.setPrivate(arriving, true)
        if (wasBlank) activePage?.let { pages.close(it.id) }
        chipsExpanded = false
        sendingCardId = null
        // The deck stays as it was while it goes: no card joins it on the way out.
        excludedCardId = arriving.id
        overviewControls = false
        val count = modeCount()
        val last = (count - 1).coerceAtLeast(0).toFloat()
        val card = PageDeckGeometry(screen, count, bottomBand, topBand).frame(last, last - 1f)
        val scale = if (screen.width > 0f) card.width / screen.width else 1f
        floatCorner = deckCardCorner / scale
        floatCardScale = scale
        pageFloats = true
        transition {
            poseX.snapTo(card.center.x - screen.width / 2f)
            poseY.snapTo(card.bottom + bottomBand * scale - screen.height)
            poseScale.snapTo(scale)
            poseBandCut.snapTo(bottomBand)
            chromeAlpha.snapTo(0f)
            // Building the WebView holds the main thread; the move starts after it.
            var waited = 0
            while (!arriving.hasLiveEngine && waited++ < 40) withFrameNanos { }
            withFrameNanos { }
            val spec = spring<Float>(stiffness = 300f, visibilityThreshold = 0.5f)
            listOf(
                launch { poseX.animateTo(0f, spec) },
                launch { poseY.animateTo(0f, spec) },
                launch { poseScale.animateTo(1f, spring(stiffness = 300f, visibilityThreshold = 0.001f)) },
                launch { poseBandCut.animateTo(0f, spec) },
                launch { overviewReveal.animateTo(0f, spring(stiffness = 300f, visibilityThreshold = 0.002f)) },
            ).joinAll()
            pageFloats = false
            showOverview = false
            excludedCardId = null
            // The normal bottom bar returns once the page has landed.
            chromeAlpha.animateTo(1f, tween(200))
        }
    }

    /** From home the overview fades in over the spaces; a recreated screen just comes back. */
    LaunchedEffect(Unit) {
        if (showOverview) {
            // The frame that builds the deck and loads its pictures is slow;
            // a fade started under it would skip its start.
            withFrameNanos { }
            withFrameNanos { }
            screenFade.animateTo(1f, tween(220))
        }
    }

    // The overview stays up empty, like Safari's; its Done goes.
    LaunchedEffect(session == null, showOverview) {
        if (session == null && !showOverview) onDismiss()
    }

    /**
     * A page from the browser's history: the page on screen takes it, or a new
     * one when the overview came up without a page.
     */
    fun openHistoryVisit(visit: BrowserVisit) {
        focusManager.clearFocus()
        keyboardController?.hide()
        pages.active?.viewModel?.endAddressEdit()
        // A page whose renderer died has no WebView to load into.
        val active = pages.active
        val page = if (active != null && active.hasLiveEngine) {
            active.engineLoad(visit.url)
            pages.store.page(active.id)
        } else {
            pages.store.page(pages.open(visit.url).id)
        }
        if (showOverview && page != null) closeOverview(page)
    }

    // Over the deck the status bar goes by the app's background, not the page's.
    val deckIsDark = LocalZenColors.current.isDark ||
        LocalZenColors.current.background.luminance() < 0.5f
    val systemBarsView = LocalView.current
    DisposableEffect(systemBarsView, overviewControls, deckIsDark) {
        val window = (systemBarsView.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, systemBarsView) }
        val lightStatusBars = bars?.isAppearanceLightStatusBars
        val lightNavigationBars = bars?.isAppearanceLightNavigationBars
        if (overviewControls) {
            bars?.isAppearanceLightStatusBars = !deckIsDark
            bars?.isAppearanceLightNavigationBars = !deckIsDark
        }
        onDispose {
            if (overviewControls && bars != null && lightStatusBars != null && lightNavigationBars != null) {
                bars.isAppearanceLightStatusBars = lightStatusBars
                bars.isAppearanceLightNavigationBars = lightNavigationBars
            }
        }
    }

    val saveKind = if (signedIn &&
        browserRepository.cachedSnapshot?.normalTabsCapability == ZenSpaces.NormalTabsCapability.ENABLED
    ) {
        browserRepository.saveKind()
    } else {
        SaveKind.PINNED
    }

    /** Writes the page into a space on the desktop, then closes it here. */
    fun sendPage(page: OpenPage, destination: PinDestination) {
        scope.launch {
            try {
                // Leaving the browser must not cut the write off.
                withContext(NonCancellable) {
                    browserRepository.addTab(
                        url = page.url,
                        title = PageTitle.headline(page.title, page.url),
                        spaceId = destination.spaceId,
                        folderId = if (saveKind == SaveKind.NORMAL) null else destination.folderId,
                        kind = saveKind,
                    )
                }
                Haptics.perform(context, Haptics.Kind.CONFIRM)
                pages.close(page.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pinErrorRes = FriendlyError.messageRes(e)
            }
        }
    }

    /** A desktop tab opens as a new page here, in the normal list. */
    fun openDesktopTab(url: String, title: String?) {
        if (incognito) {
            incognito = false
            deckGeneration++
        }
        val opened = pages.open(url, title, openedFromSpace = true)
        val page = pages.store.page(opened.id)
        if (showOverview && page != null) closeOverview(page)
    }

    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { alpha = screenFade.value }
            .onSizeChanged { screen = Size(it.width.toFloat(), it.height.toFloat()) },
    ) {
        // Nothing of the screen behind the browser shows around a flying page:
        // the page's own color lies under it, as it does on iOS.
        if ((pageFloats || privateCoverHolds) && session != null) {
            val floating by session.viewModel.state.collectAsState()
            val under = floating.siteThemeColor.takeIf { floating.pageError == null } ?: MaterialTheme.colorScheme.surface
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(-1f)
                    .background(under),
            )
            // The status bar goes dark with the private page's cover.
            if (session.isPrivate) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(-1f)
                        .graphicsLayer { alpha = privateCoverFade.value }
                        .background(if (LocalZenColors.current.isOled) Color.Black else PaperDark),
                )
            }
        }

        if (session != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (pageFloats) 2f else 0f)
                    .graphicsLayer {
                        if (pageFloats) {
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            scaleX = poseScale.value
                            scaleY = poseScale.value
                            translationX = poseX.value
                            translationY = poseY.value
                            // A card is the page alone: the status bar's strip
                            // stays behind, in the page's color under it all.
                            // The top corners round in as the page shrinks.
                            val share = if (floatCardScale < 1f) {
                                ((1f - poseScale.value) / (1f - floatCardScale)).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            shape = PageCardClip(floatCorner, floatCorner * share, topBand, poseBandCut.value)
                            clip = true
                            // No shadow on the moving page: a shadow whose outline
                            // changes every frame re-tessellates the whole layer and
                            // drops frames. The card underneath keeps its own.
                        }
                    }
                    .then(if (showOverview) Modifier.clearAndSetSemantics { } else Modifier),
            ) {
                BrowserPageScreen(
                    session = session,
                    pages = pages,
                    signedIn = signedIn,
                    pageCount = openPages.size,
                    onNewPage = ::toggleNewTabPage,
                    showNewTabPage = newTabPageVisible && !newTabPageFromOverview,
                    newTabBackProgress = newTabBack.progress,
                    newTabPagePrivate = newTabPagePrivate,
                    onToggleNewTabPrivate = { toggleNewTabPrivate() },
                    onOpenNewTabTarget = { openPageInNewTab(it) },
                    onDismissNewTabPage = ::closeNewTabPage,
                    currentSpace = currentSpace,
                    allSpaces = allSpaces,
                    browserRepository = browserRepository,
                    chromeAlpha = { chromeAlpha.value },
                    // A new page flies in on its own color, not on its way there.
                    colorArrives = excludedCardId != null,
                    onPullStart = ::beginPagePull,
                    onPullChange = ::updatePagePull,
                    onPullEnd = ::endPagePull,
                    onOpenOverview = ::toggleOverview,
                    onDismiss = ::toggleOverview,
                )
                // On its way to its card the page already is the card: the site
                // never shows in the move.
                if ((pageFloats || privateCoverHolds) && session.isPrivate) {
                    PrivatePageCover(
                        Modifier.graphicsLayer { alpha = privateCoverFade.value },
                        // The card shows the page between the status bar and
                        // the bar's band: centered there, nothing moves as it takes over.
                        contentPadding = with(density) {
                            PaddingValues(top = topBand.toDp(), bottom = bottomBand.toDp())
                        },
                    )
                }
            }
        }

        if (showOverview) {
            // Back closes the chips first, then leaves from the tabs view: the
            // swipe grows the card the deck rests on as it goes.
            val overviewBack = rememberBackSwipeState()
            key(deckGeneration, incognito) {
                Box(Modifier.zIndex(1f)) {
                    OpenPagesOverview(
                        pages = pages,
                        openPages = openPages.filter { it.isPrivate == incognito },
                        activeId = pages.active?.id.takeIf { excludedCardId == null },
                        signedIn = signedIn,
                        spaces = allSpaces,
                        spaceChipBounds = spaceChipBounds,
                        hiddenCardId = hiddenCardId,
                        expandingCardId = expandingCardId,
                        expansion = { cardExpansion.value },
                        excludedCardId = excludedCardId,
                        reveal = { overviewReveal.value },
                        aheadReveal = { aheadReveal.value },
                        topInsetPx = topBand,
                        bottomBandPx = bottomBand,
                        onOpen = ::closeOverview,
                        onPin = { page, destination ->
                            sendPage(page, destination)
                            if (sendingCardId == page.id) {
                                sendingCardId = null
                                chipsExpanded = false
                            }
                        },
                        onShare = { page -> shareUrl(context, page.url, page.title) },
                        showPrivate = incognito,
                        siteThemeColor = activeSiteColor,
                        canSend = signedIn && (allSpaces.isNotEmpty() || computers.isNotEmpty()),
                        dropSpaces = chips,
                        soloTarget = soloTarget,
                        sendingAway = pendingSends.toSet(),
                        onSendComputer = { page, chipId ->
                            sendToComputer(page, chipId)
                            sendingCardId = null
                            chipsExpanded = false
                        },
                        onSendRequest = { page ->
                            sendingCardId = page.id
                            chipsExpanded = true
                        },
                        onSendActionReady = { sendPageToSpace[0] = it },
                        onDropTargetChanged = { dropTargetSpaceId = it },
                        chipsOpen = chipsExpanded,
                        onDismissChips = {
                            chipsExpanded = false
                            sendingCardId = null
                        },
                        onSendCancel = { sendingCardId = null },
                        backProgress = overviewBack.progress,
                    )
                }
            }
            BackSwipeHandler(
                state = overviewBack,
                enabled = true,
                onBack = {
                    if (chipsExpanded || sendingCardId != null) {
                        chipsExpanded = false
                        sendingCardId = null
                    } else {
                        // Letting the swipe go opens the page the deck was showing.
                        val card = openPages.firstOrNull { it.id == pages.active?.id && it.isPrivate == incognito }
                        if (card != null) closeOverview(card) else context.activity()?.finish()
                    }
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
        androidx.compose.animation.AnimatedVisibility(
            visibleState = overviewNewTabVisibility,
            modifier = Modifier
                .fillMaxSize()
                .zIndex(4f)
                .backSwipeLeave(newTabBack.progress),
            enter = newTabSheetEnter,
            exit = newTabSheetExit,
        ) {
            StartPage(
                onOpen = { openPageInNewTab(it) },
                onSubmit = { openPageInNewTab(formatBrowserInput(it)) },
                isPrivate = newTabPagePrivate,
                onTogglePrivate = { toggleNewTabPrivate() },
                onDismiss = ::closeNewTabPage,
            )
        }

        // Composed after the page's own Back, so while a new tab is up it is
        // the new tab the system swipe pulls down.
        BackSwipeHandler(state = newTabBack, enabled = newTabPageVisible, onBack = ::closeNewTabPage)


        // A tap on the page while it lands takes it back.
        if (committingPull) {
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(2.5f)
                    .pointerInput(Unit) { detectTapGestures { returnPage() } },
            )
        }

        // From home the dock comes in with the deck instead of standing there
        // from the first frame while the cards fade in under it.
        val dockFade = remember { Animatable(if (overviewControls) 1f else 0f) }
        LaunchedEffect(overviewControls) {
            dockFade.animateTo(if (overviewControls) 1f else 0f, tween(200))
        }
        val dockAlpha = dockFade.value
        if (showOverview && dockAlpha > 0f) {
            if (!newTabPageVisible) {
                TabsIncognitoSwitch(
                    incognito = incognito,
                    onChange = { toIncognito ->
                        if (toIncognito != incognito) {
                            if (toIncognito) {
                                // Private tabs ask for the phone's lock first.
                                scope.launch {
                                    if (PrivateGuard.requestUnlock()) {
                                        incognito = true
                                        chipsExpanded = false
                                        sendingCardId = null
                                        deckGeneration++
                                    }
                                }
                            } else {
                                incognito = false
                                chipsExpanded = false
                                sendingCardId = null
                                deckGeneration++
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = with(density) { topBand.toDp() } + 8.dp, end = 16.dp)
                        .zIndex(3f)
                        .graphicsLayer { alpha = dockAlpha },
                )
            }
            if (!newTabPageVisible) TabsTopBar(
                spaces = chips,
                selectedSpaceId = currentSpace.id,
                chipsExpanded = chipsExpanded,
                sending = sendingCardId != null,
                dropTargetSpaceId = dropTargetSpaceId,
                onSpaceBoundsChanged = { id, bounds ->
                    spaceChipBounds[id] = bounds
                },
                onChip = { space ->
                    val waiting = sendingCardId?.let(pages.store::page)
                    if (space.id.startsWith("pc:")) {
                        if (waiting != null) {
                            sendPageToSpace[0]?.invoke(waiting, space) ?: sendToComputer(waiting, space.id)
                        } else if (allSpaces.isEmpty()) {
                            computersVisible = true
                        } else {
                            // The same panel as a space, so Zen is one switch away.
                            panelComputer = DeviceTabsService.Computer(
                                space.id.removePrefix("pc:"), space.name, emptyList(), emptyMap(),
                            )
                            panelSpaceId = allSpaces.firstOrNull { it.id == currentSpace.id }?.id ?: allSpaces.first().id
                        }
                        sendingCardId = null
                        chipsExpanded = false
                    } else if (waiting != null) {
                        sendPageToSpace[0]?.invoke(waiting, space)
                            ?: sendPage(waiting, PinDestination.of(space))
                        sendingCardId = null
                        chipsExpanded = false
                    } else {
                        val index = allSpaces.indexOfFirst { it.id == space.id }
                        if (index >= 0) spaceActions.onSelectSpace(index)
                        chipsExpanded = false
                        panelComputer = null
                        panelSpaceId = space.id
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 84.dp)
                    .zIndex(3f)
                    .graphicsLayer { alpha = dockAlpha },
            )
            OverviewDock(
                newTabPageOpen = newTabPageVisible,
                syncing = syncing,
                modifier = Modifier
                    .align(if (sideways()) Alignment.CenterEnd else Alignment.BottomCenter)
                    .zIndex(
                        if (newTabPageVisible ||
                            overviewNewTabVisibility.currentState ||
                            overviewNewTabVisibility.targetState
                        ) {
                            5f
                        } else {
                            3f
                        },
                    )
                    .graphicsLayer { alpha = dockAlpha },
                showSpacesButton = desktopTabsAvailable,
                computersOnly = allSpaces.isEmpty() && computers.isNotEmpty(),
                onToggleSpaces = {
                    if (newTabPageVisible) closeNewTabPage()
                    if (allSpaces.isEmpty() &&
                        sleepy.haven.browser.data.BrowserSettings.getSyncChoice(context, sleepy.haven.browser.data.SyncKind.TABS)
                    ) {
                        computersVisible = true
                    } else if (allSpaces.isEmpty()) {
                        onOpenSettings()
                    } else {
                        chipsExpanded = !chipsExpanded
                        if (!chipsExpanded) sendingCardId = null
                    }
                },
                onNewPage = ::toggleNewTabPage,
                onPlusLongPress = {
                    if (newTabPageVisible) closeNewTabPage()
                    if (openPages.isNotEmpty()) plusMenuOpen = true
                },
                onOpenSettings = {
                    if (newTabPageVisible) closeNewTabPage()
                    onOpenSettings()
                },
                plusMenu = {
                    ZenMenu(expanded = plusMenuOpen, onDismissRequest = { plusMenuOpen = false }) {
                        ZenMenuGroup(index = 0, count = 1) {
                            ZenMenuItem(
                                text = {
                                    Text(
                                        stringResource(R.string.kept_close_all),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    plusMenuOpen = false
                                    confirmCloseAll = true
                                },
                                index = 0,
                                count = 1,
                                colors = zenMenuItemColors(textColor = MaterialTheme.colorScheme.error),
                            )
                        }
                    }
                },
            )
        }

        if (confirmCloseAll) {
            AlertDialog(
                onDismissRequest = { confirmCloseAll = false },
                title = { Text(stringResource(R.string.kept_close_all_title)) },
                text = { Text(stringResource(R.string.kept_close_all_message)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmCloseAll = false
                            pages.closeAll(incognito)
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.kept_close_all), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmCloseAll = false }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        pinErrorRes?.let { message ->
            AlertDialog(
                onDismissRequest = { pinErrorRes = null },
                title = { Text(stringResource(R.string.browser_pin_failed)) },
                text = { Text(stringResource(message)) },
                confirmButton = {
                    TextButton(onClick = { pinErrorRes = null }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.common_done))
                    }
                },
            )
        }
    }

    allSpaces.firstOrNull { it.id == panelSpaceId }?.let { space ->
        SpacePanel(
            space = space,
            spaces = allSpaces,
            essentialsForSpace = snapshot::essentialsFor,
            essentialsColumns = essentialsColumns,
            normalTabsEnabled = snapshot.normalTabsCapability == ZenSpaces.NormalTabsCapability.ENABLED ||
                snapshot.normalTabsPrefMissing,
            actions = spaceActions,
            onSelectSpace = { index ->
                allSpaces.getOrNull(index)?.let { nextSpace ->
                    spaceActions.onSelectSpace(index)
                    panelSpaceId = nextSpace.id
                }
            },
            onOpenUrl = { url, title ->
                panelSpaceId = null
                openDesktopTab(url, title)
            },
            onDismiss = { panelSpaceId = null },
            startComputer = panelComputer,
        )
    }

    if (computersVisible) {
        ComputersSheet(
            onOpenUrl = { url, title ->
                computersVisible = false
                openDesktopTab(url, title)
            },
            onDismiss = { computersVisible = false },
        )
    }

    if (historyVisible) {
        BrowserHistoryScreen(
            onOpen = { visit ->
                historyVisible = false
                openHistoryVisit(visit)
            },
            onClose = { historyVisible = false },
        )
    }
}

/** A new page nothing has loaded in yet. */
internal fun PageSession.isBlank(state: MiniBrowserViewModel.State): Boolean =
    startUrl.isEmpty() && state.currentUrl.isEmpty() && state.pageError == null

/** What a new private page shows until something loads in it. */
@Composable
internal fun PrivatePageNote() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 160.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_incognito),
            contentDescription = null,
            tint = PrivateInk,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.browser_incognito_note),
            style = ZenType.rounded(19, FontWeight.SemiBold),
            color = PrivateInk,
        )
    }
}

// MARK: - Share

internal fun shareUrl(context: Context, url: String, title: String) {
    if (url.isEmpty()) return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, sleepy.haven.browser.data.cleanUrl(url))
        if (title.isNotEmpty()) putExtra(Intent.EXTRA_SUBJECT, title)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
}
