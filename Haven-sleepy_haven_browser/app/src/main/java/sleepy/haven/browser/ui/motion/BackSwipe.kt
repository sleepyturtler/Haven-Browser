package sleepy.haven.browser.ui.motion

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Follows the system back swipe on the screen under it.
 *
 * [onProgress] runs with how far the swipe has come, frame by frame: 0 at the
 * start, 1 with the swipe let go. A swipe that is let go calls [onBack]; one
 * that is cancelled calls [onCancel] and the screen puts itself back.
 */
@Composable
internal fun BackSwipeProgress(
    enabled: Boolean,
    onProgress: (Float) -> Unit,
    onBack: () -> Unit,
    onCancel: () -> Unit = {},
) {
    val progress by rememberUpdatedState(onProgress)
    val back by rememberUpdatedState(onBack)
    val cancel by rememberUpdatedState(onCancel)
    PredictiveBackHandler(enabled = enabled) { events ->
        try {
            events.collect { event -> progress(event.progress) }
            back()
        } catch (cancelled: CancellationException) {
            cancel()
            throw cancelled
        }
    }
}

/** The spring a cancelled swipe comes home on. */
internal val BackSwipeSpring: AnimationSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 500f)

/**
 * The system back swipe's progress for one screen: 0 at rest, 1 with the
 * swipe let go. Read [progress] inside a graphics layer; [BackSwipeHandler]
 * writes it and springs it home when a swipe is cancelled.
 */
internal class BackSwipeState(
    private val scope: CoroutineScope,
    private val reduced: Boolean,
) {
    private val value = mutableFloatStateOf(0f)
    private var settling by mutableStateOf<Job?>(null)
    private val settleSpec: AnimationSpec<Float> = if (reduced) snap() else BackSwipeSpring

    /** How far the swipe has come. */
    val progress: () -> Float = { value.floatValue }

    /** The finger is pulling: the screen follows it, a move home stops where it is. */
    fun pull(pulled: Float) {
        settling?.cancel()
        settling = null
        value.floatValue = pulled
    }

    /** The swipe was cancelled: the screen goes back to where it was. */
    fun cancel() {
        settling = scope.launch {
            animate(value.floatValue, 0f, animationSpec = settleSpec) { frame, _ ->
                value.floatValue = frame
            }
        }
    }

    /** The swipe was let go: the screen starts over at rest. */
    fun commit() {
        settling?.cancel()
        settling = null
        value.floatValue = 0f
    }
}

/** Holds where the system back swipe is, for a screen that draws it itself. */
@Composable
internal fun rememberBackSwipeState(): BackSwipeState {
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()
    return remember(scope, reduced) { BackSwipeState(scope, reduced) }
}

/**
 * Sends the system back swipe into [state]. Place it where Back should land:
 * the last one composed while its screen is up is the one that takes it.
 */
@Composable
internal fun BackSwipeHandler(
    state: BackSwipeState,
    enabled: Boolean,
    onBack: () -> Unit,
) {
    BackSwipeProgress(
        enabled = enabled,
        onProgress = state::pull,
        onCancel = state::cancel,
        onBack = {
            state.commit()
            onBack()
        },
    )
}

/**
 * How far the system back swipe has come for one screen, as a value to read
 * inside a `graphicsLayer`: 0 at rest, 1 with the swipe let go. A cancelled
 * swipe springs back to 0 by itself.
 */
@Composable
internal fun rememberBackSwipeLeave(
    enabled: Boolean,
    onBack: () -> Unit,
): () -> Float {
    val state = rememberBackSwipeState()
    BackSwipeHandler(state = state, enabled = enabled, onBack = onBack)
    return state.progress
}

/**
 * Shrinks and drops a layer with the back swipe, its bottom edge coming down
 * with it: what reads as going away while the finger pulls.
 */
internal fun Modifier.backSwipeLeave(
    progress: () -> Float,
    shrink: Float = 0.06f,
    drop: Dp = 12.dp,
): Modifier = graphicsLayer {
    val pulled = progress().coerceIn(0f, 1f)
    transformOrigin = TransformOrigin(0.5f, 1f)
    scaleX = 1f - shrink * pulled
    scaleY = 1f - shrink * pulled
    translationY = drop.toPx() * pulled
}

/**
 * Shrinks a layer with the back swipe about its bottom edge, which stays on
 * the screen: a sheet that goes down without leaving its place.
 */
internal fun Modifier.backSwipeSink(
    progress: () -> Float,
    shrink: Float = 0.05f,
): Modifier = backSwipeLeave(progress, shrink = shrink, drop = 0.dp)
