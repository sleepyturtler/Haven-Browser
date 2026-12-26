package sleepy.haven.browser.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import sleepy.haven.browser.util.Haptics

/**
 * Hold, then move to drag; hold and let go for the menu. Moving or lifting
 * before the hold is left to scrolling, the space swipe and the tap.
 * Goes after the clickable in the chain, so it sees the events first.
 */
@Composable
internal fun Modifier.holdToDrag(
    onHold: () -> Unit,
    onStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
): Modifier {
    val context = LocalContext.current
    val hold by rememberUpdatedState(onHold)
    val start by rememberUpdatedState(onStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onGloballyPositioned { coords[0] = it }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Measured on screen: the item moves under the finger.
            fun onScreen(p: Offset) = coords[0]?.takeIf { it.isAttached }?.localToRoot(p) ?: p
            val origin = onScreen(down.position)
            val movedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || change.isConsumed ||
                        (onScreen(change.position) - origin).getDistance() > viewConfiguration.touchSlop
                    ) break
                }
            }
            if (movedEarly != null) return@awaitEachGesture
            Haptics.perform(context, Haptics.Kind.CONFIRM)
            var last = origin
            var dragging = false
            var ended = false
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    val position = onScreen(change.position)
                    val pressed = change.pressed
                    // Ours now: no scroll, no sheet drag, no tap.
                    change.consume()
                    if (!pressed) {
                        ended = true
                        if (dragging) end() else hold()
                        break
                    }
                    if (!dragging && (position - origin).getDistance() > viewConfiguration.touchSlop) {
                        dragging = true
                        start()
                    }
                    if (dragging) {
                        drag(position - last)
                        last = position
                    }
                }
            } finally {
                if (dragging && !ended) cancel()
            }
        }
    }
}

/** What a draggable row reports back to the page. */
class DragHooks(
    val onStart: () -> Unit,
    val onDrag: (Offset) -> Unit,
    val onEnd: () -> Unit,
    val onCancel: () -> Unit,
)

/** What a folder needs so its tabs can be dragged within it, out of it and into it. */
class FolderDrag(
    /** The folder whose contents show the dashed box, and where among them. */
    val slotFolderId: String?,
    val slotIndex: Int,
    val highlightId: String?,
    val heldId: String?,
    /** Records an item's bounds for hit testing, or hides it while it is held. */
    val place: @Composable (String) -> Modifier,
    /** Null for a folder that cannot be dragged itself. */
    val folderHooks: (String) -> DragHooks?,
    val tabHooks: (String, String) -> DragHooks,
    val slot: @Composable () -> Unit,
)
