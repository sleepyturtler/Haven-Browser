package sleepy.haven.browser.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import sleepy.haven.browser.R
import sleepy.haven.browser.data.OpenPage
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.browser.BrowserPages
import sleepy.haven.browser.ui.components.ZenSpaceGradientBackground
import sleepy.haven.browser.ui.components.PinDestination
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.util.Haptics
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

private enum class DeckDrag { SIDEWAYS, CARD, IGNORED }

private fun siteGradientTheme(color: Color): ZenSpaces.ZenSpaceTheme {
    val base = color.copy(alpha = 1f)
    fun dot(value: Color, primary: Boolean = false) = ZenSpaces.ZenThemeDot(
        color = ZenSpaces.ZenColorValue(
            red = value.red.toDouble(),
            green = value.green.toDouble(),
            blue = value.blue.toDouble(),
        ),
        isPrimary = primary,
    )
    return ZenSpaces.ZenSpaceTheme(
        type = null,
        dots = listOf(
            dot(base, primary = true),
            dot(lerp(base, Color.White, 0.24f)),
            dot(lerp(base, Color.Black, 0.18f)),
        ),
        opacity = 0.82,
        texture = null,
        lightness = null,
    )
}

private enum class DeckTouch { TAP, DRAG, LIFTED }

/**
 * Every open page as a card, the way the iPhone shows its running apps. The
 * deck slides sideways under the finger and comes to rest on a card. A card
 * opens with a tap and is pulled down to be sent to a space; long press has the
 * rest, closing included.
 */
@Composable
internal fun OpenPagesOverview(
    pages: BrowserPages,
    openPages: List<OpenPage>,
    activeId: String?,
    /** Signed out a card offers no "Pin to space": there is nowhere to pin. */
    signedIn: Boolean,
    spaces: List<ZenSpaces.ZenSpace>,
    spaceChipBounds: Map<String, Rect>,
    /** The card the page itself stands in for right now. */
    hiddenCardId: String?,
    /** The card growing back into its page, and how far it has got. */
    expandingCardId: String?,
    expansion: () -> Float,
    /** A page that is not part of the deck yet. */
    excludedCardId: String?,
    /** 0 with only the page on screen, 1 with the deck fully there. */
    reveal: () -> Float,
    /**
     * Cards that lie on top of the page's own card wait until it has landed:
     * the page flies above the deck and could not pass under them.
     */
    aheadReveal: () -> Float,
    /** Status bar height: the page, and so each card, starts below it. */
    topInsetPx: Float,
    /** The strip under the page, behind the bar: no part of a card. */
    bottomBandPx: Float,
    onOpen: (OpenPage) -> Unit,
    onPin: (OpenPage, PinDestination) -> Unit,
    onShare: (OpenPage) -> Unit,
    /** The deck holds the incognito pages, or the normal ones: never both. */
    showPrivate: Boolean,
    /** The current space's colors, behind the cards. */
    siteThemeColor: Color?,
    /** Signed in with spaces: pulling a card down may ask for a space to send it to. */
    canSend: Boolean,
    onSendRequest: (OpenPage) -> Unit,
    onSendActionReady: (((OpenPage, ZenSpaces.ZenSpace) -> Unit) -> Unit),
    onDropTargetChanged: (String?) -> Unit,
    /** The space chips are showing: a tap puts them away, and a new drag drops the waiting card. */
    chipsOpen: Boolean = false,
    onDismissChips: () -> Unit = {},
    onSendCancel: () -> Unit = {},
    /** What a pulled card can be dropped on: spaces, then computers (ids start with "pc:"). */
    dropSpaces: List<ZenSpaces.ZenSpace> = spaces,
    onSendComputer: (OpenPage, String) -> Unit = { _, _ -> },
    /** The only place a tab can go: no chips, a long pull sends it there. */
    soloTarget: ZenSpaces.ZenSpace? = null,
    /** Cards on their way to a computer: out of the deck, closed only once the send succeeds. */
    sendingAway: Set<String> = emptySet(),
    /** How far the system back swipe has come: the card at the front grows a little under it. */
    backProgress: () -> Float = { 0f },
) {
    var soloArmed by remember { mutableStateOf(false) }
    val solo by androidx.compose.runtime.rememberUpdatedState(soloTarget)
    val chipsShowing by androidx.compose.runtime.rememberUpdatedState(chipsOpen)
    val dismissChips by androidx.compose.runtime.rememberUpdatedState(onDismissChips)
    val cancelSend by androidx.compose.runtime.rememberUpdatedState(onSendCancel)
    val zen = LocalZenColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Fixed when the deck comes up: like the running apps, the deck reorders
    // only the next time it opens, never under the finger or a tapped card.
    val order = remember {
        pages.store.deckOrder().filter { it.id != excludedCardId && it.isPrivate == showPrivate }.map { it.id }
    }
    // Gone from the deck in the very frame the others have closed the gap.
    val closed = remember { mutableStateListOf<String>() }
    // Plain state, not an Animatable: the drag sets it right inside the touch
    // event, so the deck never lags a frame behind the finger or jumps when
    // the drag turns from a sideways scroll into lifting a card.
    var focusValue by remember {
        mutableFloatStateOf(
            (order.indexOf(activeId).takeIf { it >= 0 } ?: (order.size - 1).coerceAtLeast(0)).toFloat(),
        )
    }
    var focusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // The card the deck last ticked on: a slight haptic each time another card comes under the hand.
    var tickedFocus by remember { mutableFloatStateOf(kotlin.math.round(focusValue)) }
    fun tickCard(target: Float) {
        val card = kotlin.math.round(target)
        if (card != tickedFocus) {
            tickedFocus = card
            Haptics.perform(context, Haptics.Kind.SELECTION)
        }
    }
    fun snapFocus(target: Float) {
        focusJob?.cancel()
        focusJob = null
        focusValue = target
    }
    fun animateFocus(
        target: Float,
        spec: androidx.compose.animation.core.AnimationSpec<Float>,
        initialVelocity: Float = 0f,
    ) {
        focusJob?.cancel()
        focusJob = scope.launch {
            animate(focusValue, target, initialVelocity, spec) { value, _ -> focusValue = value }
        }
    }
    var liftedId by remember { mutableStateOf<String?>(null) }
    val liftX = remember { Animatable(0f) }
    val lift = remember { Animatable(0f) }
    var cardDragActive by remember { mutableStateOf(false) }
    var cardDragX by remember { mutableFloatStateOf(0f) }
    var cardDragY by remember { mutableFloatStateOf(0f) }
    var cardApproachProgress by remember { mutableFloatStateOf(0f) }
    val sendProgress = remember { Animatable(0f) }
    // Eased, so the card doesn't snap smaller the moment the chips are measured.
    val shownApproach by animateFloatAsState(cardApproachProgress, spring(stiffness = 900f), label = "cardApproach")
    var dropTargetId by remember { mutableStateOf<String?>(null) }
    var dropTargetCenter by remember { mutableStateOf<Offset?>(null) }
    var deckCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    /** How far the other cards have closed the gap the lifted one will leave. */
    val gap = remember { Animatable(0f) }
    var menuCardId by remember { mutableStateOf<String?>(null) }
    val siteTheme = remember(siteThemeColor) {
        siteThemeColor?.let(::siteGradientTheme)
    }

    val open = openPages.filter { it.id != excludedCardId && it.id !in closed && it.id !in sendingAway && it.isPrivate == showPrivate }
    val known = order.mapNotNull { id -> open.firstOrNull { it.id == id } }
    // A popup can arrive while the deck is up; it is the newest.
    val cards = known + open.filter { it.id !in order }
    val lifted = cards.indexOfFirst { it.id == liftedId }.takeIf { it >= 0 }

    LaunchedEffect(cards.size) {
        val last = (cards.size - 1).coerceAtLeast(0).toFloat()
        if (focusValue > last) snapFocus(last)
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .semantics { isTraversalGroup = true },
    ) {
        val deck = PageDeckGeometry(
            Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()),
            cards.size,
            bottomBandPx,
            topInsetPx,
        )
        val density = LocalDensity.current
        val cardWidth = with(density) { deck.cardSize.width.toDp() }
        val cardHeight = with(density) { deck.cardSize.height.toDp() }
        val chipApproachRangePx = max(deck.screen.height * 0.34f, with(density) { 200.dp.toPx() })
        val current by rememberUpdatedState(cards)
        val currentSpaces by rememberUpdatedState(dropSpaces)
        val currentSpaceChipBounds by rememberUpdatedState(spaceChipBounds)
        val interactive = expandingCardId == null

        fun rootToDeck(point: Offset): Offset? {
            val coordinates = deckCoordinates?.takeIf { it.isAttached } ?: return null
            return point - coordinates.localToRoot(Offset.Zero)
        }

        fun updateCardApproach(point: Offset?, page: OpenPage, movingTowardChips: Boolean) {
            if (point == null || !movingTowardChips || !canSend || page.isPrivate) {
                cardApproachProgress = 0f
                return
            }
            var nearestDistanceSquared = Float.POSITIVE_INFINITY
            for (space in currentSpaces) {
                val bounds = currentSpaceChipBounds[space.id] ?: continue
                val dx = maxOf(bounds.left - point.x, 0f, point.x - bounds.right)
                val dy = maxOf(bounds.top - point.y, 0f, point.y - bounds.bottom)
                nearestDistanceSquared = min(
                    nearestDistanceSquared,
                    dx * dx + dy * dy,
                )
            }
            cardApproachProgress = if (nearestDistanceSquared.isFinite()) {
                (1f - sqrt(nearestDistanceSquared) / chipApproachRangePx).coerceIn(0f, 1f)
            } else {
                0f
            }
        }

        fun focusAfterClosing(index: Int, count: Int): Float {
            var target = kotlin.math.round(focusValue)
            if (index < target) target -= 1f
            return target.coerceIn(0f, max(0, count - 2).toFloat())
        }

        /** The card leaves over the top and the others take its place, in one move. */
        fun throwAway(page: OpenPage, velocity: Float = 0f) {
            val list = current
            val index = list.indexOfFirst { it.id == page.id }
            if (index < 0) return
            liftedId = page.id
            scope.launch {
                launch { gap.animateTo(1f, spring(stiffness = 500f, visibilityThreshold = 0.002f)) }
                launch { liftX.animateTo(0f, spring(stiffness = 500f, visibilityThreshold = 1f)) }
                lift.animateTo(
                    -deck.screen.height,
                    spring(stiffness = 500f, visibilityThreshold = 4f),
                    initialVelocity = velocity,
                )
                val target = focusAfterClosing(index, list.size)
                closed.add(page.id)
                liftedId = null
                liftX.snapTo(0f)
                lift.snapTo(0f)
                gap.snapTo(0f)
                snapFocus(target)
                pages.close(page.id)
            }
        }

        /** To the only computer: off the bottom, the way it was pulled. */
        fun sendDown(page: OpenPage, chipId: String) {
            val list = current
            val index = list.indexOfFirst { it.id == page.id }
            if (index < 0) return
            liftedId = page.id
            scope.launch {
                launch { gap.animateTo(1f, spring(stiffness = 500f, visibilityThreshold = 0.002f)) }
                lift.animateTo(deck.screen.height, spring(stiffness = 500f, visibilityThreshold = 4f))
                val target = focusAfterClosing(index, list.size)
                onSendComputer(page, chipId)
                liftedId = null
                liftX.snapTo(0f)
                lift.snapTo(0f)
                gap.snapTo(0f)
                snapFocus(target)
            }
        }

        fun sendToSpace(page: OpenPage, space: ZenSpaces.ZenSpace) {
            val computer = space.id.startsWith("pc:")
            val target = spaceChipBounds[space.id]?.center?.let { center ->
                rootToDeck(center)
            }
            if (target == null) {
                onDropTargetChanged(null)
                cardApproachProgress = 0f
                if (computer) {
                    sendDown(page, space.id)
                    return
                }
                onPin(page, PinDestination.of(space))
                throwAway(page)
                return
            }
            val list = current
            val index = list.indexOfFirst { it.id == page.id }
            if (index < 0) return
            liftedId = page.id
            dropTargetId = space.id
            dropTargetCenter = target
            onDropTargetChanged(space.id)
            scope.launch {
                launch {
                    gap.animateTo(
                        1f,
                        spring(stiffness = 500f, visibilityThreshold = 0.002f),
                    )
                }
                sendProgress.animateTo(
                    1f,
                    tween(durationMillis = 420, easing = FastOutSlowInEasing),
                )
                val targetFocus = focusAfterClosing(index, list.size)
                if (computer) {
                    onSendComputer(page, space.id)
                } else {
                    onPin(page, PinDestination.of(space))
                    closed.add(page.id)
                }
                liftedId = null
                dropTargetId = null
                dropTargetCenter = null
                cardApproachProgress = 0f
                onDropTargetChanged(null)
                liftX.snapTo(0f)
                lift.snapTo(0f)
                scope.launch { sendProgress.snapTo(0f) }
                gap.snapTo(0f)
                snapFocus(targetFocus)
                if (!computer) pages.close(page.id)
            }
        }

        solo?.let { target ->
            if (cardDragActive) {
                androidx.compose.material3.Text(
                    text = if (soloArmed) "Release to send to ${target.name}" else "Pull down to send to ${target.name}",
                    color = zen.ink,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp).zIndex(10f),
                )
            }
        }

        SideEffect {
            onSendActionReady(::sendToSpace)
        }

        val heldSpan = max(deck.screen.width * 0.5f, 1f)

        // While a card grows into its page the page stays hidden behind it:
        // only the strips above and below the page, which are no part of a
        // card, let the page's own show through as the deck goes.
        val backdrop = zen.background
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val shown = reveal()
                    val page = deck.pageFrame
                    // Whole pixels: strips meeting on a fractional edge both
                    // blend it, and what lies below shows through as a hairline.
                    val top = kotlin.math.round(page.top)
                    val bottom = kotlin.math.round(page.bottom)
                    drawRect(backdrop, size = Size(size.width, top), alpha = shown)
                    drawRect(
                        backdrop,
                        topLeft = Offset(0f, top),
                        size = Size(size.width, bottom - top),
                        alpha = if (expandingCardId != null) 1f else shown,
                    )
                    drawRect(
                        backdrop,
                        topLeft = Offset(0f, bottom),
                        size = Size(size.width, size.height - bottom),
                        alpha = shown,
                    )
                },
        )
        // The space's gradient over the plain backdrop, softened so the cards
        // and their names stay easy to read on any space.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = reveal() },
        ) {
            ZenSpaceGradientBackground(
                theme = siteTheme,
                darkenDots = LocalZenColors.current.isDark,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(zen.background.copy(alpha = 0.5f)),
            )
        }

        if (openPages.isEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 40.dp)
                    .graphicsLayer { alpha = reveal() },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.browser_no_tabs),
                    style = ZenType.rounded(20, FontWeight.Medium),
                    color = zen.ink,
                )
            }
        }

        // Horizontal movement scrolls the deck; vertical movement picks up a
        // card, after which it follows both axes. The invisible centre band
        // keeps small upward drift from stealing a horizontal swipe.
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { deckCoordinates = it }
                .then(
                    if (interactive) {
                        Modifier.pointerInput(deck.screen, deck.count) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (reveal() < 0.85f) return@awaitEachGesture
                                val list = current
                                val touchedIndex = list.indices.reversed().firstOrNull { index ->
                                    deck.frame(index.toFloat(), focusValue).contains(down.position)
                                }
                                val scrollZoneHalfHeight = with(density) { 72.dp.toPx() }
                                val scrollZoneTop = size.height / 2f - scrollZoneHalfHeight
                                val scrollZoneBottom = size.height / 2f + scrollZoneHalfHeight
                                val startedInScrollZone =
                                    down.position.y in scrollZoneTop..scrollZoneBottom
                                var velocity = VelocityTracker()
                                velocity.addPosition(down.uptimeMillis, down.position)
                                var travelled = Offset.Zero
                                val outcome = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                    var result = DeckTouch.TAP
                                    while (true) {
                                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                        if (change == null) {
                                            result = DeckTouch.LIFTED
                                            break
                                        }
                                        velocity.addPosition(change.uptimeMillis, change.position)
                                        travelled = change.position - down.position
                                        if (!change.pressed) {
                                            result = DeckTouch.TAP
                                            break
                                        }
                                        if (travelled.getDistance() > viewConfiguration.touchSlop) {
                                            change.consume()
                                            result = DeckTouch.DRAG
                                            break
                                        }
                                    }
                                    result
                                }
                                if (chipsShowing && (outcome == null || outcome == DeckTouch.TAP)) {
                                    dismissChips()
                                    if (outcome == DeckTouch.TAP) return@awaitEachGesture
                                }
                                if (outcome == null) {
                                    // Held still: the card's menu.
                                    touchedIndex?.let {
                                        Haptics.perform(context, Haptics.Kind.SELECTION)
                                        menuCardId = list[it].id
                                    }
                                    while (true) {
                                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                        change.consume()
                                        if (!change.pressed) break
                                    }
                                    return@awaitEachGesture
                                }
                                if (outcome == DeckTouch.TAP) {
                                    touchedIndex?.let { index ->
                                        Haptics.perform(context, Haptics.Kind.CLICK)
                                        animateFocus(index.toFloat(), DeckOpenSpring)
                                        onOpen(list[index])
                                    }
                                    return@awaitEachGesture
                                }
                                if (outcome != DeckTouch.DRAG) return@awaitEachGesture
                                cancelSend()

                                dropTargetId = null
                                dropTargetCenter = null
                                cardApproachProgress = 0f
                                onDropTargetChanged(null)
                                scope.launch { sendProgress.snapTo(0f) }
                                var axis = when {
                                    touchedIndex != null && startedInScrollZone -> DeckDrag.SIDEWAYS
                                    touchedIndex != null &&
                                        abs(travelled.y) > viewConfiguration.touchSlop &&
                                        abs(travelled.y) > abs(travelled.x) * 1.25f -> DeckDrag.CARD
                                    touchedIndex != null && abs(travelled.x) > viewConfiguration.touchSlop ->
                                        DeckDrag.SIDEWAYS
                                    touchedIndex != null -> DeckDrag.CARD
                                    abs(travelled.x) > abs(travelled.y) -> DeckDrag.SIDEWAYS
                                    else -> DeckDrag.IGNORED
                                }
                                // Measured from where the drag was recognised, so the card doesn't jump by the slop.
                                var dragOrigin = down.position + travelled
                                val sidewaysStartY = travelled.y
                                val startFocus = focusValue
                                var requestedSend = false
                                if (axis == DeckDrag.CARD) {
                                    liftedId = list[touchedIndex!!].id
                                    cardDragX = 0f
                                    cardDragY = 0f
                                    cardDragActive = true
                                    // The deck slides the lifted card to the middle as it lifts.
                                    animateFocus(
                                        touchedIndex.toFloat(),
                                        spring(stiffness = 300f, visibilityThreshold = 0.002f),
                                    )
                                }
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                    change.consume()
                                    velocity.addPosition(change.uptimeMillis, change.position)
                                    when (axis) {
                                        DeckDrag.SIDEWAYS -> {
                                            val moved = change.position - down.position
                                            travelled = moved
                                            val last = (list.size - 1).coerceAtLeast(0).toFloat()
                                            val raw = startFocus - moved.x / heldSpan
                                            val banded = when {
                                                raw < 0f -> raw * 0.3f
                                                raw > last -> last + (raw - last) * 0.3f
                                                else -> raw
                                            }
                                            snapFocus(banded)
                                            tickCard(banded)
                                            val leftScrollZone = startedInScrollZone &&
                                                change.position.y !in scrollZoneTop..scrollZoneBottom
                                            val verticalDragUnlocked = if (startedInScrollZone) {
                                                leftScrollZone
                                            } else {
                                                abs(moved.y - sidewaysStartY) > viewConfiguration.touchSlop * 2f
                                            }
                                            if (touchedIndex != null && verticalDragUnlocked) {
                                                axis = DeckDrag.CARD
                                                // Start the vertical drag where the finger is:
                                                // the card picks up with no jump from the scroll.
                                                dragOrigin = change.position
                                                travelled = Offset.Zero
                                                liftedId = list[touchedIndex].id
                                                cardDragX = 0f
                                                cardDragY = 0f
                                                cardDragActive = true
                                                cardApproachProgress = 0f
                                                // The deck slides the lifted card to the middle as it lifts.
                                                animateFocus(
                                                    touchedIndex.toFloat(),
                                                    spring(stiffness = 300f, visibilityThreshold = 0.002f),
                                                )
                                                velocity = VelocityTracker().also {
                                                    it.addPosition(change.uptimeMillis, change.position)
                                                }
                                                val page = list[touchedIndex]
                                                if (moved.y > 0f && canSend && !page.isPrivate && solo == null) {
                                                    if (!requestedSend) {
                                                        requestedSend = true
                                                        onSendRequest(page)
                                                    }
                                                    val rootPosition = deckCoordinates?.localToRoot(change.position)
                                                    updateCardApproach(rootPosition, page, moved.y > 0f)
                                                    val target = rootPosition?.let { point ->
                                                        currentSpaces.firstOrNull { space ->
                                                            currentSpaceChipBounds[space.id]?.contains(point) == true
                                                        }
                                                    }
                                                    val targetId = target?.id
                                                    if (targetId != dropTargetId) {
                                                        if (targetId != null) {
                                                            Haptics.perform(context, Haptics.Kind.SELECTION)
                                                        }
                                                        dropTargetId = targetId
                                                        onDropTargetChanged(targetId)
                                                        dropTargetCenter = target?.let { space ->
                                                            currentSpaceChipBounds[space.id]?.center?.let(::rootToDeck)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        DeckDrag.CARD -> {
                                            val moved = change.position - dragOrigin
                                            travelled = moved
                                            val height = moved.y
                                            cardDragX = moved.x
                                            cardDragY = moved.y
                                            val page = list[touchedIndex!!]
                                            val rootPosition = deckCoordinates?.localToRoot(change.position)
                                            updateCardApproach(rootPosition, page, height > 0f)
                                            val armed = solo != null && !page.isPrivate && height > 140.dp.toPx()
                                            if (armed != soloArmed) {
                                                soloArmed = armed
                                                if (armed) Haptics.perform(context, Haptics.Kind.SELECTION)
                                            }
                                            if (!requestedSend && height > 0f && canSend && !page.isPrivate && solo == null) {
                                                requestedSend = true
                                                onSendRequest(page)
                                            }
                                            val target = if (height > 0f && canSend && !page.isPrivate) {
                                                rootPosition?.let { point ->
                                                    currentSpaces.firstOrNull { space ->
                                                        currentSpaceChipBounds[space.id]?.contains(point) == true
                                                    }
                                                }
                                            } else {
                                                null
                                            }
                                            val targetId = target?.id
                                            if (targetId != dropTargetId) {
                                                if (targetId != null) {
                                                    Haptics.perform(context, Haptics.Kind.SELECTION)
                                                }
                                                dropTargetId = targetId
                                                onDropTargetChanged(targetId)
                                                dropTargetCenter = target?.let { space ->
                                                    currentSpaceChipBounds[space.id]?.center?.let { center ->
                                                        rootToDeck(center)
                                                    }
                                                }
                                            }
                                        }
                                        DeckDrag.IGNORED -> Unit
                                    }
                                    if (!change.pressed) break
                                }
                                val speed = velocity.calculateVelocity()
                                when (axis) {
                                    DeckDrag.SIDEWAYS -> {
                                        val last = (list.size - 1).coerceAtLeast(0).toFloat()
                                        val cardsPerSecond = -speed.x / heldSpan
                                        val settled = kotlin.math.round(focusValue)
                                        val coasted = kotlin.math.round(focusValue + cardsPerSecond * 0.18f)
                                        val target = coasted.coerceIn(settled - 4f, settled + 4f).coerceIn(0f, last)
                                        // A fling can carry the deck to a card no finger crossed.
                                        tickCard(target)
                                        animateFocus(
                                            target,
                                            spring(stiffness = 220f, visibilityThreshold = 0.002f),
                                            initialVelocity = cardsPerSecond,
                                        )
                                    }
                                    DeckDrag.CARD -> {
                                        val page = list[touchedIndex!!]
                                        val releasedY = travelled.y
                                        val isDismissed = releasedY < -with(density) { 80.dp.toPx() } || speed.y < -1500f
                                        val draggedX = cardDragX
                                        val draggedY = cardDragY
                                        scope.launch {
                                            liftX.snapTo(draggedX)
                                            lift.snapTo(draggedY)
                                            cardDragActive = false
                                            val soloSend = solo.takeIf { soloArmed }
                                            soloArmed = false

                                            if (soloSend != null) {
                                                sendDown(page, soloSend.id)
                                            } else if (isDismissed) {
                                                throwAway(page, speed.y)
                                            } else {
                                                val targetSpace = dropTargetId?.let { targetId ->
                                                    currentSpaces.firstOrNull { it.id == targetId }
                                                }
                                                if (targetSpace != null && dropTargetCenter != null) {
                                                    sendToSpace(page, targetSpace)
                                                } else {
                                                    val returnSpec = spring<Float>(
                                                        dampingRatio = 0.62f,
                                                        stiffness = 400f,
                                                        visibilityThreshold = 1f,
                                                    )
                                                    listOf(
                                                        launch {
                                                            liftX.animateTo(0f, returnSpec, initialVelocity = speed.x)
                                                        },
                                                        launch {
                                                            lift.animateTo(0f, returnSpec, initialVelocity = speed.y)
                                                        },
                                                        // The card grows back to full size on its way home.
                                                        launch {
                                                            animate(
                                                                initialValue = cardApproachProgress,
                                                                targetValue = 0f,
                                                                animationSpec = spring(
                                                                    dampingRatio = 1f,
                                                                    stiffness = 400f,
                                                                    visibilityThreshold = 0.002f,
                                                                ),
                                                            ) { value, _ -> cardApproachProgress = value }
                                                            cardApproachProgress = 0f
                                                        },
                                                    ).joinAll()
                                                    liftedId = null
                                                    dropTargetId = null
                                                    dropTargetCenter = null
                                                    onDropTargetChanged(null)
                                                }
                                            }
                                        }
                                    }
                                    DeckDrag.IGNORED -> Unit
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            cards.forEachIndexed { index, page ->
                androidx.compose.runtime.key(page.id) {
                    val closing = lifted != null && index != lifted
                    val isExpanding = page.id == expandingCardId
                    fun place(): Float = if (closing && index > lifted!!) index - gap.value else index.toFloat()
                    fun deckFocus(): Float {
                        if (!closing) return focusValue
                        val closedFocus = focusAfterClosing(lifted!!, cards.size)
                        return focusValue + (closedFocus - focusValue) * gap.value
                    }
                    OpenPageCard(
                        page = page,
                        pages = pages,
                        isCurrent = page.id == activeId,
                        hidesPicture = page.id == hiddenCardId,
                        isExpanding = isExpanding,
                        expansion = expansion,
                        isFrontCard = index == cards.size - 1,
                        width = cardWidth,
                        height = cardHeight,
                        offset = { place() - deckFocus() },
                        reveal = reveal,
                        menuOpen = menuCardId == page.id,
                        onMenuOpen = { menuCardId = page.id },
                        onMenuDismiss = { menuCardId = null },
                        onOpen = {
                            animateFocus(index.toFloat(), DeckOpenSpring)
                            onOpen(page)
                        },
                        spaces = spaces,
                        canPin = signedIn && spaces.isNotEmpty(),
                        onClose = {
                            menuCardId = null
                            throwAway(page)
                        },
                        onPin = { onPin(page, it) },
                        onShare = { onShare(page) },
                        modifier = Modifier
                            .zIndex(index.toFloat())
                            .graphicsLayer {
                                val focused = deckFocus()
                                val spot = place()
                                // A lifted card already counts as gone for the deck's end,
                                // so the others settle once instead of moving again.
                                val resting = deck.frame(spot, focused, max(1f, deck.count - gap.value))
                                val grown = if (isExpanding) expansion() else 0f
                                val left = resting.left * (1f - grown)
                                // Grown all the way, the card is the page: below the status bar.
                                val top = resting.top + (deck.pageFrame.top - resting.top) * grown
                                val frameWidth = resting.width + (deck.screen.width - resting.width) * grown
                                val frameHeight = resting.height + (deck.pageFrame.height - resting.height) * grown
                                val shown = if (spot > focused) min(reveal(), aheadReveal()) else reveal()
                                val away = spot - focused
                                val aside = if (abs(away) < 0.01f || grown > 0f) {
                                    0f
                                } else {
                                    (if (away < 0f) -1f else 1f) * deck.screen.width * 0.75f * (1f - shown)
                                }
                                val scale = frameWidth / max(deck.cardSize.width, 1f)
                                val sendingProgress = if (page.id == liftedId) sendProgress.value else 0f
                                val dragged = page.id == liftedId && cardDragActive
                                val cardCenter = Offset(
                                    x = left + frameWidth / 2f + aside +
                                        if (dragged) cardDragX else if (page.id == liftedId) liftX.value else 0f,
                                    y = top + frameHeight / 2f +
                                        if (dragged) cardDragY else if (page.id == liftedId) lift.value else 0f,
                                )
                                val destination = dropTargetCenter
                                val approachProgress = sendingProgress * sendingProgress
                                // Only the card in the hand shrinks as it nears a chip.
                                val dragScale = if (page.id == liftedId) {
                                    1f - 0.52f * shownApproach
                                } else {
                                    1f
                                }
                                val sendScale = 1f - 0.94f * approachProgress
                                // The back swipe grows the card the deck rests on: letting go opens it.
                                val backGrow = if (
                                    abs(spot - focused) < 0.01f &&
                                    grown == 0f &&
                                    page.id != liftedId
                                ) {
                                    1f + 0.045f * backProgress()
                                } else {
                                    1f
                                }
                                val extraScale = dragScale * sendScale * backGrow
                                scaleX = scale * extraScale
                                scaleY = scale * extraScale
                                translationX = left + frameWidth / 2f - deck.cardSize.width / 2f + aside +
                                    (if (dragged) cardDragX else if (page.id == liftedId) liftX.value else 0f) +
                                    ((destination?.x ?: cardCenter.x) - cardCenter.x) * sendingProgress
                                translationY = top + frameHeight / 2f - deck.cardSize.height / 2f +
                                    (if (dragged) cardDragY else if (page.id == liftedId) lift.value else 0f) +
                                    ((destination?.y ?: cardCenter.y) - cardCenter.y) * sendingProgress
                            },
                    )
                }
            }
        }
    }
}
