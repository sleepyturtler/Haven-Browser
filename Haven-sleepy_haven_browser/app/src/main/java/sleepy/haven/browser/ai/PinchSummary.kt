package sleepy.haven.browser.ai

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sleepy.haven.browser.R
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.util.rememberHaptic
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The violet field, shown until the page's own colours have been read. */
private val NeutralVibrancy: List<Color> =
    listOf(0f, 40f, -40f).map { Color.hsv((265f + it + 360f) % 360f, 0.9f, 1f) }

/** The page's strongest hue and two neighbours, always fully lit. A grey page gets violet. */
private fun vibrant(shot: Bitmap): List<Color> {
    // Scaled down first: a screen capture may be a hardware bitmap, and is large.
    // Runs on a worker thread: copying a full-screen bitmap takes too long for the main one.
    val copy = runCatching { shot.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return NeutralVibrancy
    val small = runCatching { Bitmap.createScaledBitmap(copy, 32, 32, true) }.getOrNull()
    if (small == null) {
        copy.recycle()
        return NeutralVibrancy
    }
    val weight = FloatArray(12)
    val hsv = FloatArray(3)
    for (x in 0 until 32) for (y in 0 until 32) {
        android.graphics.Color.colorToHSV(small.getPixel(x, y), hsv)
        if (hsv[1] > 0.25f && hsv[2] > 0.2f) weight[(hsv[0] / 30f).toInt() % 12] += hsv[1] * hsv[2]
    }
    if (small !== copy && small !== shot) small.recycle()
    copy.recycle()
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
@Composable
private fun stageHint(stage: String, elapsed: Long, expected: Long): String = when (stage) {
    "Reading page" -> stringResource(R.string.ai_hint_reading_page)
    "Loading model" -> stringResource(R.string.ai_hint_loading_model)
    "Downloading model" -> stringResource(R.string.ai_hint_downloading_model)
    "Waiting for the other answer" -> stringResource(R.string.ai_hint_waiting_other)
    "Waiting for the server" -> stringResource(R.string.ai_hint_waiting_server)
    "Thinking" -> {
        val near = elapsed.toFloat() / expected.coerceAtLeast(1L)
        when {
            near < 0.35f -> stringResource(R.string.ai_hint_thinking_close)
            near < 0.7f -> stringResource(R.string.ai_hint_thinking_mid)
            near < 1f -> stringResource(R.string.ai_hint_thinking_almost)
            else -> stringResource(R.string.ai_hint_thinking_long)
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
    val colors by produceState(NeutralVibrancy, shot) {
        value = withContext(Dispatchers.Default) {
            runCatching { vibrant(shot) }.getOrDefault(NeutralVibrancy)
        }
    }
    val image = remember(shot) { shot.asImageBitmap() }
    val time by rememberInfiniteTransition(label = "drift").animateFloat(
        0f,
        6.2832f,
        infiniteRepeatable(tween(9_000, easing = LinearEasing)),
        label = "time",
    )
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            // Back is handled below, so it plays the same move as a tap on the card.
            dismissOnBackPress = false,
        ),
    ) {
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
        // A swipe or tap on the system back button grows the card back the same way.
        BackHandler(enabled = !closing) { openPage() }
        Box(
            Modifier.fillMaxSize().onSizeChanged { rootSize = it }
                // The field fades as the card grows, so the page's own bars are not hidden at the end.
                .drawBehind { drawRect(zen.background, alpha = 1f - grow.value) },
        ) {
            // Soft blobs: each fades to nothing at its edge, stretching and drifting as it goes.
            // Each blob is painted once into its own layer; the drift only moves and scales that
            // layer, so no radial gradient is redrawn per frame.
            if (rootSize.width > 0) {
                colors.forEachIndexed { i, color ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = reveal.value * (1f - grow.value)
                                val t = time + i * 2.1f
                                transformOrigin = TransformOrigin(0.5f, 0.24f)
                                translationX = rootSize.width * 0.32f * cos(t)
                                translationY = rootSize.height * 0.1f * sin(t * 2f)
                                val r = (0.7f + 0.08f * sin(t * 3f)) / 0.7f
                                scaleX = r * (1f + 0.25f * sin(t * 2f))
                                scaleY = r * (1f + 0.25f * cos(t))
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithCache {
                                val centre = Offset(size.width * 0.5f, size.height * 0.24f)
                                val radius = size.width * 0.7f
                                val brush = Brush.radialGradient(
                                    listOf(color.copy(alpha = 0.6f), Color.Transparent),
                                    centre,
                                    radius,
                                )
                                onDrawBehind { drawCircle(brush, radius, centre) }
                            },
                    )
                }
            }
            Column(
                Modifier.fillMaxSize().systemBarsPadding().imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BoxWithConstraints(Modifier.weight(0.46f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    // Laid out at the card's resting size and only scaled while it snaps in,
                    // so the move never triggers a relayout of the bitmap and its shadow.
                    val startShare = (CARD * 2f).coerceAtMost(0.9f)
                    Image(
                        image,
                        contentDescription = stringResource(R.string.ai_back_to_page),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(maxWidth * CARD)
                            .height(maxHeight * startShare)
                            .onGloballyPositioned { if (!closing) cardRect = it.boundsInWindow() }
                            .graphicsLayer {
                                val s = shrink.value
                                scaleX = s / CARD
                                scaleY = (s * 2f).coerceAtMost(0.9f) / startShare
                                // The grown copy below takes over, from this very spot.
                                alpha = if (closing) 0f else 1f
                                translationY = sin(time * 2f) * 8.dp.toPx()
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
                val toWidth = to.width.coerceAtLeast(1f)
                val toHeight = to.height.coerceAtLeast(1f)
                val startScaleX = from.width / toWidth
                val startScaleY = from.height / toHeight
                // Laid out at the page's size and only transformed: the bitmap is never
                // re-measured or re-cropped per frame, so the move stays smooth.
                Box(
                    Modifier
                        .offset { IntOffset(to.left.roundToInt(), to.top.roundToInt()) }
                        .size(with(density) { toWidth.toDp() }, with(density) { toHeight.toDp() }),
                ) {
                    Image(
                        image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val t = grow.value
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = startScaleX + (1f - startScaleX) * t
                                scaleY = startScaleY + (1f - startScaleY) * t
                                // The card's drift fades out as it grows, so it does not jump when tapped.
                                translationX = (from.left - to.left) * (1f - t) + cos(time) * 6.dp.toPx() * (1f - t)
                                translationY = (from.top - to.top) * (1f - t) + sin(time * 2f) * 8.dp.toPx() * (1f - t)
                                rotationZ = sin(time) * 2f * (1f - t)
                                // Keep the card's corner radius on screen while it stretches to the page.
                                val radius = 24.dp.toPx() * (1f - t) / scaleX.coerceAtLeast(0.001f)
                                shape = RoundedCornerShape(radius)
                                clip = true
                            },
                    )
                }
            }
        }
    }
}
