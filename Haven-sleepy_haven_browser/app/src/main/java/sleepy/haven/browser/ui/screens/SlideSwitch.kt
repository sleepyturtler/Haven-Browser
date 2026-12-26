package sleepy.haven.browser.ui.screens

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenType

/**
 * The switcher at the foot of the tabs panel. Holding grows it; sliding along it switches.
 * One equal slot per label; the label of the selected one shows above while held.
 */
@Composable
internal fun SlideSwitch(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    /** The most a slot takes. */
    slotWidth: Dp,
    /** Each slot is only as wide as what's in it, instead of all being [slotWidth]. */
    hugContent: Boolean = false,
    modifier: Modifier = Modifier,
    onHeld: (Boolean) -> Unit = {},
    /** A dragged tab is over this slot. */
    dropIndex: Int? = null,
    onSlot: (Int, Rect) -> Unit = { _, _ -> },
    content: @Composable (Int) -> Unit,
) {
    val zen = LocalZenColors.current
    val haptic = sleepy.haven.browser.util.rememberHaptic()
    val select by rememberUpdatedState(onSelect)
    val current by rememberUpdatedState(selected)
    val heldChanged by rememberUpdatedState(onHeld)
    var held by remember { mutableStateOf(false) }
    // Where each slot lies in the row, for the highlight and the finger.
    var bounds by remember(labels.size) { mutableStateOf(List(labels.size) { 0f to 0f }) }
    val grow by animateFloatAsState(
        targetValue = if (held || dropIndex != null) 1.3f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "slideSwitchGrow",
    )
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = labels.getOrNull(dropIndex ?: selected).orEmpty(),
            style = ZenType.rounded(14, FontWeight.SemiBold),
            color = zen.ink,
            maxLines = 1,
            modifier = Modifier.graphicsLayer {
                alpha = if (dropIndex != null) 1f else ((grow - 1f) / 0.3f).coerceIn(0f, 1f)
                translationY = -(grow - 1f) * 32.dp.toPx()
            },
        )
        val slide by animateFloatAsState(
            targetValue = (dropIndex ?: selected).toFloat(),
            animationSpec = spring(dampingRatio = 0.55f, stiffness = 380f),
            label = "slideSwitchSlide",
        )
        Row(
            Modifier
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .widthIn(max = slotWidth * labels.size + 8.dp)
                .clip(RoundedCornerShape(50))
                .background(zen.lift)
                .padding(4.dp)
                .drawBehind {
                    // The highlight slides like the incognito switch and squashes against either end.
                    // Between two slots, and past the ends with the spring, it is in proportion.
                    val from = slide.toInt().coerceIn(0, (bounds.size - 2).coerceAtLeast(0))
                    val to = (from + 1).coerceAtMost(bounds.lastIndex)
                    val t = slide - from
                    val (aLeft, aWidth) = bounds.getOrNull(from) ?: return@drawBehind
                    val (bLeft, bWidth) = bounds[to]
                    val width = aWidth + (bWidth - aWidth) * t.coerceIn(0f, 1f)
                    val x = if (from == to) aLeft + t * aWidth else aLeft + (bLeft - aLeft) * t
                    val left = x.coerceIn(0f, (size.width - width * 0.6f).coerceAtLeast(0f))
                    val right = (x + width).coerceIn((width * 0.6f).coerceAtMost(size.width), size.width)
                    drawRoundRect(
                        color = zen.ink.copy(alpha = 0.16f),
                        topLeft = Offset(left, 0f),
                        size = Size(right - left, size.height),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                }
                .pointerInput(labels.size) {
                    awaitEachGesture {
                        var last = current
                        fun pick(x: Float) {
                            val slot = bounds.indexOfLast { x >= it.first }.coerceAtLeast(0)
                            if (slot != last) {
                                last = slot
                                haptic.tick()
                                select(slot)
                            }
                        }
                        val down = awaitFirstDown()
                        down.consume()
                        held = true
                        heldChanged(true)
                        try {
                            pick(down.position.x)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                                pick(change.position.x)
                            }
                        } finally {
                            held = false
                            heldChanged(false)
                        }
                    }
                },
        ) {
            labels.forEachIndexed { i, name ->
                // Named apart from the semantics property `selected`, which would shadow it below.
                val isCurrent = i == selected
                Box(
                    Modifier
                        .weight(1f, fill = !hugContent)
                        .onPlaced { at ->
                            val placed = at.positionInParent().x to at.size.width.toFloat()
                            if (bounds.getOrNull(i) != placed) {
                                bounds = bounds.toMutableList().also { it[i] = placed }
                            }
                        }
                        .onGloballyPositioned { onSlot(i, it.boundsInRoot()) }
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .semantics {
                            contentDescription = name
                            this.selected = isCurrent
                            onClick { select(i); true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    content(i)
                }
            }
        }
    }
}

/** Where a dragged tab can be let go on the switchers: a space id, or "pc:" and a computer id. */
internal class SwitchDrop {
    val bounds = mutableStateMapOf<String, Rect>()
    var hover by mutableStateOf<String?>(null)
}

/** A position counted in pages, moved by a finger and then settled on one. */
internal class PageStrip(private val scope: CoroutineScope, start: Int = 0) {
    var position by mutableFloatStateOf(start.toFloat())
        private set
    var target by mutableIntStateOf(start)
        private set
    private var job: Job? = null

    fun drag(to: Float) {
        job?.cancel()
        position = to
    }

    /** Straight to a page, when the pages were reordered under it. */
    fun jump(page: Int) {
        job?.cancel()
        target = page
        position = page.toFloat()
    }

    fun settle(page: Int) {
        target = page
        job?.cancel()
        job = scope.launch {
            animate(position, page.toFloat(), animationSpec = tween(300, easing = LinearOutSlowInEasing)) { value, _ ->
                position = value
            }
        }
    }
}

@Composable
internal fun rememberPageStrip(start: Int = 0): PageStrip {
    val scope = rememberCoroutineScope()
    return remember { PageStrip(scope, start) }
}

/**
 * One swipe turns one page. Goes on a parent that stays put while its pages move.
 * [enabled] is asked at the start of each swipe.
 */
internal fun Modifier.pageSwipe(
    strip: PageStrip,
    lastPage: Int,
    enabled: () -> Boolean = { true },
    onTurn: () -> Unit = {},
): Modifier = pointerInput(strip, lastPage) {
    val tracker = VelocityTracker()
    var active = false
    var start = 0
    var total = 0f
    fun finish(cancelled: Boolean) {
        if (!active) return
        active = false
        val velocity = tracker.calculateVelocity().x
        val flung = abs(velocity) > 700.dp.toPx() && (velocity < 0f) == (total < 0f)
        val turn = !cancelled && (abs(total) >= 64.dp.toPx() || flung)
        val page = if (turn) (start + if (total < 0f) 1 else -1).coerceIn(0, lastPage) else start
        if (page != start) onTurn()
        strip.settle(page)
    }
    detectHorizontalDragGestures(
        onDragStart = {
            active = enabled()
            start = strip.target
            total = 0f
            tracker.resetTracking()
        },
        onDragEnd = { finish(cancelled = false) },
        onDragCancel = { finish(cancelled = true) },
    ) { change, amount ->
        if (active) {
            change.consume()
            total += amount
            tracker.addPosition(change.uptimeMillis, Offset(total, 0f))
            val to = start - (total / size.width).coerceIn(-1f, 1f)
            // A little give past either end.
            strip.drag(to.coerceIn(-0.08f, lastPage + 0.08f))
        }
    }
}
