package sleepy.haven.browser.ui.screens

import androidx.compose.foundation.layout.tappableElement
import sleepy.haven.browser.ui.theme.ZenLayout
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.data.BrowserVisit
import sleepy.haven.browser.data.PinnedPages
import sleepy.haven.browser.data.SiteBoosts
import sleepy.haven.browser.data.SitePermissionStore
import sleepy.haven.browser.data.SitePermissions
import sleepy.haven.browser.data.BlockCategory
import sleepy.haven.browser.data.ContentBlockingSettings
import sleepy.haven.browser.ui.browser.BlockingCard
import sleepy.haven.browser.ui.browser.MiniBrowserViewModel
import sleepy.haven.browser.ui.motion.BackSwipeHandler
import sleepy.haven.browser.ui.motion.backSwipeLeave
import sleepy.haven.browser.ui.motion.rememberBackSwipeState
import sleepy.haven.browser.ui.motion.rememberReducedMotion
import sleepy.haven.browser.ui.sheets.title
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.liftBorder

/**
 * The bar sits on the page's own color, nudged away from it so the plate is
 * visible: a touch darker on light colors, a touch lighter on dark ones.
 */
internal fun Color.nudgedForBar(amount: Float = 0.08f): Color {
    val target = if (luminance() < 0.5f) 1f else 0f
    return Color(
        red = red + (target - red) * amount,
        green = green + (target - green) * amount,
        blue = blue + (target - blue) * amount,
        alpha = alpha,
    )
}

/** A solid surface, not glass: the platform has no Liquid Glass, so the bar is
 * a hard pane that sits on the page. */
internal val DockShape = RoundedCornerShape(20.dp)

internal val BarHeight = 44.dp
internal val DockSide = 44.dp
internal val CloseWidth = 92.dp
internal val CloseHeight = 42.dp
internal val TileHeight = 76.dp
internal val RowGap = 8.dp

/** The bar turning into the composer, and the dock fading as it does. */
internal const val BarMorphMs = 160
/** How far the dock drops into the gesture area: the safe area is not touched,
 * only the slack above it is used up. */
private val BottomLift = 15.dp
/** Least air between the dock and the screen edge: enough to clear the gesture
 *  area, not so much that the bar floats. */
private val MinBottomGap = 16.dp

/** Air below the dock for a given navigation-bar inset. */
internal fun barBottomGap(navigationInset: Dp): Dp =
    (navigationInset - BottomLift).coerceAtLeast(MinBottomGap)

/**
 * The navigation-bar inset the dock is laid out against. The dock drops into
 * the gesture area ([BottomLift]), which only holds a handle. A tablet's
 * persistent taskbar or three-button navigation are tappable, so there the
 * dock stays clear of them: the inset grows by the lift it would take away,
 * plus a row gap of air.
 */
@Composable
internal fun dockNavigationInset(): Dp {
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val tappable = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding()
    return if (tappable > 0.dp) navigation + BottomLift + RowGap else navigation
}
/** Air above the first row, so the bar background does not end flush with it.
 *  Small on purpose: the band belongs to the page's last line, not to the bar. */
private val TopGap = 6.dp
/** Pulls the outer dock buttons inwards, like the iOS chrome. */
internal val DockInset = 7.dp

/**
 * Bottom browser chrome (port of iOS `MiniBrowserChrome`), bottom to top:
 *
 *   [pages] [+] [⋯]   the open pages, a new page, the menu
 *   [navigation bar]  back, forward, favicon, title, reload
 *   [menu panel]      only while the menu is open: it grows above the bar
 *
 * Unlike iOS the surfaces are solid: no backdrop to blur at the page's edge
 * would read as glass anyway. The bar is wrapped in `ZenTheme(darkTheme =
 * isDark)` by the screen, so every color here follows the page rather than the
 * system theme.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun MiniBrowserBar(
    state: MiniBrowserViewModel.State,
    viewModel: MiniBrowserViewModel,
    /** Signed out there is no pin control and no save confirmation. */
    signedIn: Boolean,
    onNewPage: () -> Unit,
    /** Open pages on this phone; the dock's button shows the count. */
    pageCount: Int,
    newTabPageOpen: Boolean = false,
    onOpenPages: () -> Unit,
    onDismissNewTabPage: () -> Unit = {},
    /** The page has no history left, but a link opened it: Back returns there. */
    canReturnToOpener: Boolean,
    onReturnToOpener: () -> Unit,
    swipe: PageSwipe,
    /** The menu is open: the system back swipe pulls it down and closes it. */
    menuBackEnabled: Boolean = false,
    onMenuBack: () -> Unit = {},
    effectiveUrl: String,
    addressText: TextFieldValue,
    onAddressTextChange: (TextFieldValue) -> Unit,
    focusRequester: FocusRequester,
    /** The composer is on the keyboard, on its way up or down. */
    ridesKeyboard: Boolean,
    onAddressFocusedChange: (Boolean) -> Unit,
    onBeginAddressEdit: () -> Unit,
    onCancelAddressEdit: () -> Unit,
    onSubmitAddress: (String) -> Unit,
    /**
     * Whether the new page opens private; null where that is no choice (the
     * page has an address, or the WebView has a single profile).
     */
    isPrivate: Boolean? = null,
    onTogglePrivate: () -> Unit = {},
    /** The page's answers: a private page's never reach the phone's. */
    permissions: SitePermissionStore = SitePermissions,
    /** False while a page error covers the page: there is nothing to pin. */
    canPin: Boolean = true,
    onPickSuggestion: (String) -> Unit,
    onPickVisit: (BrowserVisit) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
    onCopyLink: () -> Unit,
    onCopyOriginalLink: () -> Unit = onCopyLink,
    onTranslate: () -> Unit,
    translationActive: Boolean,
    translationLanguage: String,
    onRestoreTranslation: () -> Unit,
    onTranslationLanguageChange: (String) -> Unit,
    findContent: @Composable () -> Unit,
    /** Saved logins for a focused page field: rises from the dock like the find bar. */
    loginVisible: Boolean = false,
    loginContent: @Composable () -> Unit = {},
    onFind: () -> Unit,
    onShare: () -> Unit,
    onPin: () -> Unit,
    /** What the card at the top of the menu says. */
    blockingCard: BlockingCard,
    onBlockingCard: () -> Unit,
    /** The site's own switches, on the menu's second page. */
    blockingSettings: ContentBlockingSettings,
    /** The site's Boost, on the menu's third page; null where the page cannot be boosted. */
    boostHooks: BoostHooks? = null,
    blockingHost: String?,
    onSiteBlockingChange: (BlockCategory, Boolean) -> Unit,
    barColor: Color,
    /** The page's own color this frame: it follows a swipe between pages. */
    liveBarColor: () -> Color = { barColor },
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    val pinnedPages by PinnedPages.pins.collectAsState()
    val isCurrentPagePinned = pinnedPages.any { it.url == effectiveUrl }

    val reducedMotion = rememberReducedMotion()
    // The back swipe pulls the menu down; let go and it closes.
    val menuBack = rememberBackSwipeState()
    // On a tablet or an unfolded foldable the controls keep to a centred
    // column; the bar's background strip still runs from edge to edge.
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (state.menuExpanded) {
                        Modifier.heightIn(max = (maxHeight - 6.dp).coerceAtLeast(0.dp))
                    } else {
                        Modifier
                    },
                )
                .then(
                if (state.menuExpanded) {
                    Modifier.pointerInput(state.menuExpanded) {
                        detectTapGestures(onTap = { viewModel.collapseMenu() })
                    }
                } else {
                    Modifier
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        // The open menu is its own layer: it floats over the page, above the
        // bar, and leaves the bar and the page where they are.
        AnimatedVisibility(
            visible = state.menuExpanded,
            // Shares the column with the bar, which is measured first, so a
            // tall menu scrolls instead of pushing the bar off the screen.
            modifier = Modifier
                .weight(1f, fill = false)
                // The back swipe shrinks it and brings it down over the bar.
                .backSwipeLeave(menuBack.progress),
            enter = if (reducedMotion) {
                fadeIn(tween(1))
            } else {
                slideInVertically(tween(260, easing = FastOutSlowInEasing)) { (it * 0.72f).toInt() }
            },
            exit = if (reducedMotion) {
                fadeOut(tween(1))
            } else {
                slideOutVertically(tween(220, easing = FastOutSlowInEasing)) { it }
            },
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(
                            start = 16.dp,
                            top = 16.dp,
                            end = 16.dp,
                            bottom = 8.dp,
                        ),
                ) {
                        // One menu, two pages: the tools, and the site's own switches.
                        // The swap happens inside the same menu, so Site Settings never
                        // opens as a second sheet on top of it. Every page is a set of
                        // Expressive menu groups (MenuChrome), the same system the rest
                        // of the app's menus use.
                        AnimatedContent(
                            // 0 the tools, 1 the site's switches, 2 its Boost.
                            targetState = when {
                                state.menuBoost && boostHooks != null -> 2
                                state.menuSiteSettings && blockingHost != null -> 1
                                else -> 0
                            },
                            transitionSpec = {
                                fadeIn(tween(MenuPageFadeMs)) togetherWith fadeOut(tween(MenuPageFadeMs))
                            },
                            label = "menuPage",
                        ) { menuPage ->
                            if (menuPage == 2 && boostHooks != null) {
                                BoostMenuPage(hooks = boostHooks, onBack = viewModel::closeBoost)
                            } else if (menuPage == 1 && blockingHost != null) {
                                SiteSettingsMenuPage(
                                    host = blockingHost,
                                    settings = blockingSettings,
                                    onBack = viewModel::closeSiteSettings,
                                    onChange = onSiteBlockingChange,
                                    permissions = permissions,
                                )
                            } else {
                                ExpandedMenu(
                                    state = state,
                                    viewModel = viewModel,
                                    canPin = canPin,
                                    isPinned = isCurrentPagePinned,
                                    effectiveUrl = effectiveUrl,
                                    canGoBack = state.canGoBack || canReturnToOpener,
                                    canGoForward = state.canGoForward,
                                    onBack = {
                                        viewModel.collapseMenu()
                                        if (state.canGoBack) onBack() else if (canReturnToOpener) onReturnToOpener()
                                    },
                                    onForward = { viewModel.collapseMenu(); onForward() },
                                    onReload = { viewModel.collapseMenu(); onReload() },
                                    onCopyLink = { viewModel.collapseMenu(); onCopyLink() },
                                    onCopyOriginalLink = { viewModel.collapseMenu(); onCopyOriginalLink() },
                                    onTranslate = onTranslate,
                                    translationActive = translationActive,
                                    translationLanguage = translationLanguage,
                                    onRestoreTranslation = onRestoreTranslation,
                                    onTranslationLanguageChange = onTranslationLanguageChange,
                                    findContent = findContent,
                                    onFind = onFind,
                                    onShare = { viewModel.collapseMenu(); onShare() },
                                    onPin = { viewModel.collapseMenu(); onPin() },
                                    blockingCard = blockingCard,
                                    onBlockingCard = onBlockingCard,
                                    onBoost = boostHooks?.let { { viewModel.openBoost() } },
                                    hasBoost = boostHooks?.let { SiteBoosts.effectiveFor(it.host) != null } == true,
                                )
                                }
                            }
                        }
                }
            }

            AnimatedVisibility(
                visible = state.findVisible,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                enter = if (reducedMotion) {
                    fadeIn(tween(1))
                } else {
                    slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it }
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(1))
                } else {
                    slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it }
                },
            ) {
                findContent()
            }

            AnimatedVisibility(
                visible = loginVisible,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                enter = if (reducedMotion) {
                    fadeIn(tween(1))
                } else {
                    slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it }
                },
                exit = if (reducedMotion) {
                    fadeOut(tween(1))
                } else {
                    slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it }
                },
            ) {
                loginContent()
            }

        // Part of the address editing state: the list floats over the page
        // above the composer, like the menu, and goes away with it. It keeps
        // each row's identity, so an answer that arrives only adds rows to
        // what is already on screen.
        AnimatedVisibility(
            visible = state.isAddressFocused && state.suggestionRows.isNotEmpty(),
            modifier = Modifier.weight(1f, fill = false),
            enter = if (reducedMotion) fadeIn(tween(1)) else fadeIn(tween(100)),
            exit = if (reducedMotion) fadeOut(tween(1)) else fadeOut(tween(80)),
        ) {
            SuggestionPanel(
                rows = state.suggestionRows,
                onSelectVisit = { onDismissNewTabPage(); onPickVisit(it) },
                onSelect = { onDismissNewTabPage(); onPickSuggestion(it) },
                modifier = Modifier
                    .widthIn(max = ZenLayout.MaxContentWidth + 24.dp)
                    .padding(start = 12.dp, end = 12.dp, bottom = RowGap),
            )
        }

        if (state.isAddressFocused && state.siteSearch == null) {
            BangChips(
                state.addressText.text,
                Modifier
                    .widthIn(max = ZenLayout.MaxContentWidth + 24.dp)
                    .padding(start = 12.dp, end = 12.dp, bottom = RowGap)
                    .clip(RoundedCornerShape(16.dp))
                    .background(LocalZenColors.current.background)
                    .padding(8.dp),
                onPick = viewModel::chooseSiteSearch,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                // The bar area has its own background already (the page ends above
                // it). Painting it here keeps the translucent tiles compositing
                // against that background instead of the page.
                .drawBehind {
                    drawRect(liveBarColor().copy(alpha = 1f))
                }
                // The strip is painted full width; the controls in it keep to
                // the centred column.
                .wrapContentWidth()
                .widthIn(max = ZenLayout.MaxContentWidth + 32.dp)
                // The background starts above the address row: it should not end
                // hard against it.
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = if (state.findVisible || loginVisible) 0.dp else TopGap,
                ),
            verticalArrangement = Arrangement.spacedBy(RowGap),
        ) {
            // Saved logins end at the last account: no address bar or dock under them.
            if (loginVisible) {
                val bottomInset = dockNavigationInset()
                val ime = WindowInsets.ime
                Box(
                    Modifier.layout { measurable, constraints ->
                        val height = maxOf(bottomInset.roundToPx() - ime.getBottom(this), 0)
                        val placeable = measurable.measure(constraints.copy(minHeight = 0))
                        layout(constraints.maxWidth, height) { placeable.place(0, 0) }
                    },
                )
            } else {
            // The bar turns into the composer in place.
            Crossfade(
                targetState = state.isAddressFocused,
                animationSpec = tween(BarMorphMs),
                label = "addressBar",
            ) { composing ->
                if (composing) {
                    ComposerBar(
                        addressText = addressText,
                        onAddressTextChange = onAddressTextChange,
                        focusRequester = focusRequester,
                        onAddressFocusedChange = onAddressFocusedChange,
                        onSubmitAddress = { onDismissNewTabPage(); onSubmitAddress(it) },
                        onCancel = { onDismissNewTabPage(); onCancelAddressEdit() },
                        barColor = barColor,
                        isPrivate = isPrivate,
                        onTogglePrivate = { onDismissNewTabPage(); onTogglePrivate() },
                        siteSearch = state.siteSearch,
                        onClearSiteSearch = viewModel::clearSiteSearch,
                    )
                } else if (!sideways()) {
                    SwipeableNavBar(swipe = swipe) {
                        NavBar(
                            canGoBack = state.canGoBack || canReturnToOpener,
                            canGoForward = state.canGoForward,
                            effectiveUrl = effectiveUrl,
                        pageFailed = state.pageError != null,
                            title = state.currentTitle,
                            isLoading = state.isLoading,
                            progress = state.progress,
                            onBack = {
                                onDismissNewTabPage()
                                if (state.canGoBack) onBack() else onReturnToOpener()
                            },
                            onForward = { onDismissNewTabPage(); onForward() },
                            onReload = { onDismissNewTabPage(); onReload() },
                            onStop = { onDismissNewTabPage(); onStop() },
                            onBeginAddressEdit = { onDismissNewTabPage(); onBeginAddressEdit() },
                            barColor = barColor,
                        )
                    }
                }
            }

            val navigationInset = dockNavigationInset()
            val keyboard = WindowInsets.ime
            val sideways = sideways()
            val dockAlpha by animateFloatAsState(
                targetValue = if (state.isAddressFocused) 0f else 1f,
                animationSpec = tween(BarMorphMs),
                label = "dockAlpha",
            )
            // The dock's room stays when the composer takes over: the keyboard
            // uses it up as it rises, so the bar holds its place until the keys
            // reach it and goes up in one move, never down first. Once it rides
            // them, only a small gap keeps the row off the keys.
            // Sideways the dock stands at the right edge, drawn by the page screen.
            val dockVisible = dockAlpha > 0f && !sideways()
            Box(
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                    val resting = ((if (sideways) 0.dp else DockSide + RowGap) + barBottomGap(navigationInset)).roundToPx()
                    val lifted = if (ridesKeyboard) keyboard.getBottom(this) else 0
                    val height = if (lifted > 0) maxOf(resting - lifted, 8.dp.roundToPx()) else resting
                    layout(constraints.maxWidth, height) { placeable.place(0, 0) }
                },
            ) {
                if (dockVisible) {
                    Dock(
                        modifier = Modifier.graphicsLayer { alpha = dockAlpha },
                        menuOpen = state.menuExpanded,
                        ink = zen.ink,
                        pageCount = pageCount,
                        newTabPageOpen = newTabPageOpen,
                        onOpenPages = { onDismissNewTabPage(); onOpenPages() },
                        onNewPage = onNewPage,
                        onToggleMenu = {
                            onDismissNewTabPage()
                            if (state.menuExpanded) viewModel.collapseMenu() else viewModel.toggleMenu()
                        },
                    )
                }
            }
            }
        }
    }
    // Last in the bar, so while the menu is open the system swipe comes here
    // before the page's own Back.
    BackSwipeHandler(state = menuBack, enabled = menuBackEnabled, onBack = onMenuBack)
}
}

/**
 * The browser's bar over a loaded page, drawn by the real [NavBar] and [Dock]
 * with nothing to do on a tap: the onboarding's picture of the browser stays
 * the browser as it is. Wrap it in `ZenTheme(darkTheme = …)` for the page, as
 * the screen does.
 */
@Composable
internal fun MiniBrowserBarPicture(
    url: String,
    title: String,
    pageCount: Int,
    barColor: Color,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(barColor)
            .padding(start = 16.dp, end = 16.dp, top = TopGap, bottom = MinBottomGap),
        verticalArrangement = Arrangement.spacedBy(RowGap),
    ) {
        NavBar(
            canGoBack = true,
            canGoForward = false,
            effectiveUrl = url,
            title = title,
            isLoading = false,
            progress = 0f,
            onBack = {},
            onForward = {},
            onReload = {},
            onStop = {},
            onBeginAddressEdit = {},
            barColor = barColor,
        )
        Dock(
            menuOpen = false,
            ink = zen.ink,
            pageCount = pageCount,
            newTabPageOpen = false,
            onOpenPages = {},
            onNewPage = {},
            onToggleMenu = {},
            vertical = false,
        )
    }
}

/**
 * A pane in the bar: same fill and hairline as the dock buttons, no shadow.
 */
@Composable
internal fun Modifier.pane(shape: Shape, color: Color): Modifier = this
    .clip(shape)
    .background(color)
    .border(liftBorder(), shape)

/** Height of the chrome's rows, without the air below the dock. */
internal fun pageBottomBand(navigationInset: Dp): Dp =
    CollapsedBarHeightBase + barBottomGap(navigationInset)

internal val CollapsedBarHeightBase: Dp =
    TopGap + BarHeight + RowGap + DockSide + RowGap
