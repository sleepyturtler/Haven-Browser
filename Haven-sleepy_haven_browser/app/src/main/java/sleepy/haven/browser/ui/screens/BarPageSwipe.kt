package sleepy.haven.browser.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.ui.sheets.icon
import sleepy.haven.browser.ui.sheets.title
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenType

// MARK: - Metrics

// MARK: - Swipe between pages

/** What the address bar needs for the swipe between pages. */
internal class PageSwipe(
    /** How far the page has moved, in pixels. */
    val offset: () -> Float,
    /** One page plus the gap: the distance a full swipe travels. */
    val span: () -> Float,
    val previous: PeekBar?,
    val next: PeekBar?,
    val onStart: () -> Unit,
    val onDrag: (Float) -> Unit,
    /** The finger let go, at this speed in pixels per second. */
    val onEnd: (Float) -> Unit,
    /** A pull upwards on the bar: the page follows the finger from the first point on. */
    val onPullStart: () -> Unit = {},
    /** How far the finger has moved since the pull took over, in window pixels. */
    val onPullChange: (Offset) -> Unit = {},
    val onPullEnd: (PagePullEnd) -> Unit = {},
)

/** How a pull upwards on the address bar ended. */
internal class PagePullEnd(
    val translation: Offset,
    /** Pixels per second; negative is upwards. */
    val velocity: Float,
    /** The system took the finger away. */
    val cancelled: Boolean,
)

/** A neighbour's bar: what it shows when it is the real one. No address means the new page past the last one. */
internal data class PeekBar(
    val url: String?,
    val title: String,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
)

/** The bars beside this one wait off the edges and follow the finger. */
@Composable
internal fun SwipeableNavBar(swipe: PageSwipe, bar: @Composable () -> Unit) {
    val current by rememberUpdatedState(swipe)
    var barWidth by remember { mutableIntStateOf(0) }
    val gap = with(LocalDensity.current) { BarPeekGap.toPx() }
    fun barOffset(): Float {
        val span = current.span()
        return if (span > 0f) current.offset() * (barWidth + gap) / span else current.offset()
    }
    // The bar moves and shrinks under the finger during a pull, so the pull is
    // measured in window coordinates.
    val barCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { barWidth = it.width }
            .onGloballyPositioned { barCoordinates[0] = it }
            .pointerInput(Unit) {
                fun inWindow(position: Offset): Offset =
                    barCoordinates[0]?.takeIf { it.isAttached }?.localToRoot(position) ?: position
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var moved = Offset.Zero
                    val first = awaitTouchSlopOrCancellation(down.id) { change, over ->
                        moved = over
                        change.consume()
                    } ?: return@awaitEachGesture
                    val pulling = moved.y < 0f && abs(moved.y) > abs(moved.x)
                    if (!pulling && abs(moved.x) <= abs(moved.y) * 1.2f) return@awaitEachGesture
                    val velocity = VelocityTracker()
                    if (pulling) {
                        val origin = inWindow(first.position)
                        velocity.addPosition(first.uptimeMillis, origin)
                        current.onPullStart()
                        var last = Offset.Zero
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                current.onPullEnd(PagePullEnd(last, 0f, cancelled = true))
                                break
                            }
                            if (!change.pressed) {
                                current.onPullEnd(PagePullEnd(last, velocity.calculateVelocity().y, cancelled = false))
                                break
                            }
                            change.consume()
                            val here = inWindow(change.position)
                            velocity.addPosition(change.uptimeMillis, here)
                            last = here - origin
                            current.onPullChange(last)
                        }
                    } else {
                        velocity.addPosition(first.uptimeMillis, first.position)
                        current.onStart()
                        current.onDrag(moved.x * current.span() / (barWidth + gap).coerceAtLeast(1f))
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                current.onEnd(0f)
                                break
                            }
                            if (!change.pressed) {
                                current.onEnd(velocity.calculateVelocity().x)
                                break
                            }
                            val amount = change.positionChange().x
                            change.consume()
                            velocity.addPosition(change.uptimeMillis, change.position)
                            current.onDrag(amount * current.span() / (barWidth + gap).coerceAtLeast(1f))
                        }
                    }
                }
            },
    ) {
        swipe.previous?.let { peek ->
            PeekNavBar(
                peek,
                Modifier.graphicsLayer {
                    translationX = barOffset() - (barWidth + gap)
                    alpha = if (current.offset() == 0f) 0f else 1f
                },
            )
        }
        swipe.next?.let { peek ->
            if (peek.url == null) {
                NewPagePill(
                    width = { (-barOffset() - gap).coerceAtLeast(0f) },
                    start = { barOffset() + barWidth + gap },
                )
            } else {
                PeekNavBar(
                    peek,
                    Modifier.graphicsLayer {
                        translationX = barOffset() + barWidth + gap
                        alpha = if (current.offset() == 0f) 0f else 1f
                    },
                )
            }
        }
        Box(Modifier.graphicsLayer { translationX = barOffset() }) { bar() }
    }
}

/**
 * Past the last page there is nothing to show an address for: a pill opens in
 * the space the bar leaves behind, as wide as the finger has pulled it.
 */
@Composable
private fun NewPagePill(width: () -> Float, start: () -> Float) {
    val zen = LocalZenColors.current
    val icon = with(LocalDensity.current) { 20.dp.toPx() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(BarHeight)
            .graphicsLayer { translationX = start() }
            .drawBehind {
                val radius = CornerRadius(20.dp.toPx())
                drawRoundRect(zen.lift, size = Size(width(), size.height), cornerRadius = radius)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = null,
            tint = zen.ink.copy(alpha = 0.8f),
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer {
                    translationX = (width() - icon) / 2
                    alpha = (width() / (90.dp.toPx())).coerceIn(0f, 1f)
                },
        )
    }
}

/**
 * The whole bar of the page coming in, drawn by the same code as the real one:
 * when the swipe ends, the real bar takes over without a visible change.
 */
@Composable
private fun PeekNavBar(peek: PeekBar, modifier: Modifier) {
    val zen = LocalZenColors.current
    Box(modifier) {
        NavBar(
            canGoBack = peek.canGoBack,
            canGoForward = peek.canGoForward,
            effectiveUrl = peek.url.orEmpty(),
            title = "",
            isLoading = false,
            progress = 0f,
            onBack = {},
            onForward = {},
            onReload = {},
            onStop = {},
            onBeginAddressEdit = {},
            barColor = zen.lift,
        )
    }
}

/** Space between two bars while they slide past each other. */
private val BarPeekGap = 12.dp

/** The page count in a rounded square, the way Safari shows open tabs. */
@Composable
internal fun PageCountBadge(count: Int, color: Color) {
    val shape = RoundedCornerShape(7.dp)
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 23.dp, minHeight = 23.dp)
            .border(2.dp, color, shape)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = ZenType.rounded(13, FontWeight.Bold),
            color = color,
            maxLines = 1,
        )
    }
}
