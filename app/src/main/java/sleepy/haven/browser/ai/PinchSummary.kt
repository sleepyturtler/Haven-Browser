package sleepy.haven.browser.ai

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.util.rememberHaptic
import kotlin.math.cos
import kotlin.math.sin

/** The page's strongest hue and two neighbours, always fully lit. A grey page gets violet. */
private fun vibrant(shot: Bitmap): List<Color> {
    // Scaled down first: a screen capture may be a hardware bitmap, and is large.
    val small = Bitmap.createScaledBitmap(shot.copy(Bitmap.Config.ARGB_8888, false), 32, 32, true)
    val weight = FloatArray(12)
    val hsv = FloatArray(3)
    for (x in 0 until 32) for (y in 0 until 32) {
        android.graphics.Color.colorToHSV(small.getPixel(x, y), hsv)
        if (hsv[1] > 0.25f && hsv[2] > 0.2f) weight[(hsv[0] / 30f).toInt() % 12] += hsv[1] * hsv[2]
    }
    val best = weight.indices.maxBy { weight[it] }
    val hue = if (weight[best] > 4f) best * 30f + 15f else 265f
    return listOf(0f, 40f, -40f).map { Color.hsv((hue + it + 360f) % 360f, 0.9f, 1f) }
}

/**
 * One question and its answer ([asked] is empty for the summary), and what the AI is doing for it
 * right now. [stageSince] is on the [SystemClock.elapsedRealtime] clock; [expectedMs] is how long the
 * wait before the first word usually takes, which is what the hints are measured against.
 */
data class AiTurn(
    val asked: String,
    val answer: String = "",
    val busy: Boolean = true,
    val stage: String = "",
    val stageSince: Long = 0L,
    val expectedMs: Long = 4_000L,
)

/** A few words under the stage, by how close the first word is. Nothing once it is writing. */
private fun stageHint(stage: String, elapsed: Long, expected: Long): String = when (stage) {
    "Reading page" -> "Getting the text off the page"
    "Loading model" -> "Getting the model ready"
    "Downloading model" -> "This only happens once"
    "Waiting for the other answer" -> "It starts when that one is done"
    "Waiting for the server" -> "Sending the page over"
    "Thinking" -> {
        val near = elapsed.toFloat() / expected.coerceAtLeast(1L)
        when {
            near < 0.35f -> "Going through the page"
            near < 0.7f -> "Picking out what matters"
            near < 1f -> "Almost ready to write"
            else -> "Taking a little longer than usual"
        }
    }
    else -> ""
}

/** The stage in words, with the hint under it that follows how long it has been going. */
@Composable
private fun StageLine(turn: AiTurn) {
    val zen = LocalZenColors.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(turn.stage, turn.stageSince) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(400)
        }
    }
    val hint = stageHint(turn.stage, now - turn.stageSince, turn.expectedMs)
    Column(Modifier.padding(top = 4.dp)) {
        Text(turn.stage, color = zen.ink60, style = MaterialTheme.typography.labelLarge)
        Crossfade(hint, label = "hint") { Text(it, color = zen.ink45, style = MaterialTheme.typography.bodySmall) }
    }
}

/** How small the page's card ends up, as a share of the space it has. */
private const val CARD = 0.42f

/**
 * The page shrunk to a card on a field of colour. The last turn of the chat shows under it, and
 * [bottom] (the ask bar) sits under that. Typing in the bar fades the chat away and the card
 * stays. [snap] is true the first time this is shown: the card snaps in with a click.
 * Tapping the card grows it to fill [pageBounds], where the page is on the screen, and then
 * calls [onClose], so the card becomes the page instead of being cut to it.
 */
@Composable
fun PinchSummary(
    shot: Bitmap,
    turns: List<AiTurn>,
    status: String,
    hasText: Boolean,
    snap: Boolean,
    pageBounds: Rect?,
    onSnapped: () -> Unit,
    onSource: (String) -> Unit,
    onClose: () -> Unit,
    bottom: (@Composable () -> Unit)? = null,
) {
    val zen = LocalZenColors.current
    val colors = remember(shot) { vibrant(shot) }
    val image = remember(shot) { shot.asImageBitmap() }
    val time by rememberInfiniteTransition(label = "drift").animateFloat(
        0f,
        6.2832f,
        infiniteRepeatable(tween(9_000, easing = LinearEasing)),
        label = "time",
    )
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val haptic = rememberHaptic()
        val shrink = remember { Animatable(if (snap) 1f else CARD) }
        // The colour and the text come in a beat after the card has snapped.
        val reveal = remember { Animatable(if (snap) 0f else 1f) }
        LaunchedEffect(Unit) {
            onSnapped()
            if (!snap) return@LaunchedEffect
            launch {
                delay(140)
                reveal.animateTo(1f, tween(380))
            }
            // Quick and a little bouncy: it goes past its size and settles back. The tick is the landing.
            var landed = false
            shrink.animateTo(CARD, spring(dampingRatio = 0.55f, stiffness = 450f)) {
                if (!landed && value <= CARD) {
                    landed = true
                    haptic.tick()
                }
            }
        }
        // The chat gives way only while a question is being written. Hide the keyboard with the
        // text still in the bar, and it comes back.
        val keyboardUp = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val typing = hasText && keyboardUp
        val shown by animateFloatAsState(if (typing) 0f else 1f, tween(200), label = "shown")

        // Tapping the card: 0 is the card at rest, 1 is the card as large as the page.
        val view = LocalView.current
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val grow = remember { Animatable(0f) }
        var closing by remember { mutableStateOf(false) }
        var cardRect by remember { mutableStateOf<Rect?>(null) }
        var rootSize by remember { mutableStateOf(IntSize.Zero) }
        val openPage: () -> Unit = {
            if (!closing && cardRect != null) {
                closing = true
                haptic.tick()
                scope.launch {
                    grow.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
                    haptic.click()
                    onClose()
                }
            } else if (!closing) {
                onClose()
            }
        }
        Box(
            Modifier.fillMaxSize().onSizeChanged { rootSize = it }
                // The field fades as the card grows, so the page's own bars are not hidden at the end.
                .drawBehind { drawRect(zen.background, alpha = 1f - grow.value) },
        ) {
            // Soft blobs: each fades to nothing at its edge, stretching and drifting as it goes.
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = reveal.value * (1f - grow.value) }) {
                colors.forEachIndexed { i, color ->
                    val t = time + i * 2.1f
                    val centre = Offset(size.width * (0.5f + 0.32f * cos(t)), size.height * (0.24f + 0.1f * sin(t * 2)))
                    val radius = size.width * (0.7f + 0.08f * sin(t * 3))
                    scale(1f + 0.25f * sin(t * 2), 1f + 0.25f * cos(t), centre) {
                        drawCircle(
                            Brush.radialGradient(listOf(color.copy(alpha = 0.6f), Color.Transparent), centre, radius),
                            radius,
                            centre,
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxSize().systemBarsPadding().imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BoxWithConstraints(Modifier.weight(0.46f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(
                        image,
                        contentDescription = "Back to the page",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(maxWidth * shrink.value).height(maxHeight * (shrink.value * 2f).coerceAtMost(0.9f))
                            .onGloballyPositioned { if (!closing) cardRect = it.boundsInWindow() }
                            .graphicsLayer {
                                // The grown copy below takes over, from this very spot.
                                alpha = if (closing) 0f else 1f
                                translationY = sin(time * 2) * 8.dp.toPx()
                                translationX = cos(time) * 6.dp.toPx()
                                rotationZ = sin(time) * 2f
                            }
                            .shadow(18.dp, RoundedCornerShape(24.dp))
                            .clip(RoundedCornerShape(24.dp))
                            .clickable(onClick = openPage),
                    )
                }
                // The whole chat, newest at the bottom; scroll up for the older answers and the summary.
                val scroll = rememberScrollState()
                LaunchedEffect(scroll) {
                    var end = 0
                    snapshotFlow { scroll.maxValue }.collect { max ->
                        // The text grew. Follow it, unless the reader has scrolled up from the end.
                        if (scroll.value >= end - 80) scroll.scrollTo(max)
                        end = max
                    }
                }
                // A new question always brings the view to its end.
                LaunchedEffect(turns.size) {
                    withFrameNanos { }
                    scroll.animateScrollTo(scroll.maxValue)
                }
                Column(
                    Modifier.weight(0.54f).fillMaxWidth()
                        .graphicsLayer { alpha = shown * reveal.value * (1f - grow.value) }
                        .verticalScroll(scroll).padding(24.dp),
                ) {
                    turns.forEachIndexed { index, turn ->
                        if (index > 0) Spacer(Modifier.height(20.dp))
                        if (turn.asked.isNotEmpty()) {
                            Box(Modifier.fillMaxWidth().padding(bottom = 12.dp), contentAlignment = Alignment.CenterEnd) {
                                Text(
                                    turn.asked,
                                    Modifier.clip(RoundedCornerShape(18.dp)).background(zen.lift)
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    color = zen.ink,
                                )
                            }
                        }
                        // Each turn keeps its own words, so only the one being written fades them in.
                        key(index) {
                            if (turn.answer.isNotEmpty()) {
                                AnswerText(turn.answer, !turn.busy && !typing, streaming = turn.busy, onItem = onSource)
                            }
                        }
                        if (turn.busy && turn.stage.isNotEmpty()) StageLine(turn)
                    }
                    if (status.isNotEmpty()) Text(status, color = zen.ink60, style = MaterialTheme.typography.labelLarge)
                }
                if (bottom != null) {
                    Box(
                        Modifier.fillMaxWidth().graphicsLayer { alpha = reveal.value * (1f - grow.value) }
                            .padding(horizontal = 20.dp).padding(bottom = 12.dp),
                    ) { bottom() }
                }
            }
            val from = cardRect
            if (closing && from != null) {
                // Where the page is, in this window's own coordinates. Without it: the whole window.
                val origin = IntArray(2).also { view.getLocationOnScreen(it) }
                val to = pageBounds?.translate(-origin[0].toFloat(), -origin[1].toFloat())
                    ?: Rect(0f, 0f, rootSize.width.toFloat(), rootSize.height.toFloat())
                val t = grow.value
                val now = lerp(from, to, t)
                Image(
                    image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .offset { IntOffset(now.left.roundToInt(), now.top.roundToInt()) }
                        .size(with(density) { now.width.toDp() }, with(density) { now.height.toDp() })
                        .graphicsLayer {
                            // The card's drift fades out as it grows, so it does not jump when tapped.
                            translationY = sin(time * 2) * 8.dp.toPx() * (1f - t)
                            translationX = cos(time) * 6.dp.toPx() * (1f - t)
                            rotationZ = sin(time) * 2f * (1f - t)
                        }
                        .clip(RoundedCornerShape((24f * (1f - t)).dp)),
                )
            }
        }
    }
}
