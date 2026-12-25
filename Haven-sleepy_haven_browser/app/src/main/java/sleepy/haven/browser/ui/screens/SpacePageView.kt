package sleepy.haven.browser.ui.screens

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.components.FolderBlock
import sleepy.haven.browser.ui.components.NowPlayingBar
import sleepy.haven.browser.ui.components.PinDestinationModel
import sleepy.haven.browser.ui.components.SplitRow
import sleepy.haven.browser.ui.components.TabRow
import sleepy.haven.browser.ui.components.ZenIconView
import sleepy.haven.browser.ui.components.folderAccentFor
import sleepy.haven.browser.ui.components.sidebarTextTintFor
import sleepy.haven.browser.ui.theme.LocalZenSidebarText
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenSidebar
import sleepy.haven.browser.ui.theme.zenSidebarTextColor
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.ui.theme.rowTitleMaxLines
import kotlin.math.abs

/** One space page: fixed title row + vertically scrolling tab list (pinned &
 *  normal), with conditional top & bottom strokes when the list is scrollable. */
@Composable
internal fun SpacePageView(
    space: ZenSpaces.ZenSpace,
    spaces: List<ZenSpaces.ZenSpace>,
    /** The space shown now: a swipe is judged from it, even mid-slide. */
    selectedIndex: Int = -1,
    onSelectSpace: (Int) -> Unit,
    /** There is a page after the last space (a Firefox computer). */
    hasNextPage: Boolean = false,
    onSwipeProgress: (Float) -> Unit = {},
    onSwipeEnd: (Float, Int?) -> Unit = { _, index -> index?.let(onSelectSpace) },
    onDeleteTab: (String) -> Unit,
    onRenameTab: (String, String) -> Unit,
    onMoveTab: (String, String?) -> Unit = { _, _ -> },
    onPinTab: (String) -> Unit = {},
    onReorderTab: (String, List<String>, Int) -> Unit = { _, _, _ -> },
    /** A dragged tab landed at a place in its section (the ids shown with it, including itself). */
    onReorderTabTo: (String, List<String>, Int) -> Unit = { _, _, _ -> },
    /** A long-press menu asked for a new folder around a pinned tab. */
    onCreateFolder: (String, String) -> Unit = { _, _ -> },
    /** A folder long-press menu asked for a new name. */
    onRenameFolder: (String, String) -> Unit = { _, _ -> },
    /** A folder long-press menu asked to unpack the folder. */
    onUnpackFolder: (String) -> Unit = {},
    /** A folder long-press menu asked to delete the folder. */
    onDeleteFolder: (String) -> Unit = {},
    onOpenUrl: (String, String?) -> Unit,
    modifier: Modifier = Modifier,
    /** Shown above the tabs and scrolling with them: the space's essentials. */
    header: @Composable () -> Unit = {},
) {
    val fallbackName = stringResource(R.string.share_workspace)
    val moveSpaceName = space.name.ifEmpty { fallbackName }
    val moveFolders = PinDestinationModel.folderEntries(space)
    // Folders take the space's colour, as in Zen's sidebar.
    val folderAccent = remember(space.theme) { folderAccentFor(space.theme) }
    val sidebarText = sidebarTextTintFor(space.theme, LocalZenColors.current.isDark)
    val listState = rememberLazyListState()
    val pinnedIds = space.pinned.map { it.id }
    val tabIds = space.tabs.map { it.id }
    // Drag state: the tab row follows the finger; on release it lands at a new
    // place or in a folder it was dropped on. Bounds are measured on screen.
    val rowBounds = remember { mutableStateMapOf<String, Rect>() }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var dragStartCenter by remember { mutableFloatStateOf(0f) }
    var dragSection by remember { mutableStateOf<List<String>>(emptyList()) }
    var dragHeights by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var dragPinned by remember { mutableStateOf(true) }
    var dropFolderId by remember { mutableStateOf<String?>(null) }
    var dropIndex by remember { mutableStateOf<Int?>(null) }

    fun updateDrop() {
        val id = dragId ?: return
        val pointY = dragStartCenter + dragDelta
        dropFolderId = if (dragPinned) {
            space.pinned.firstOrNull { item ->
                item is ZenSpaces.ZenItem.Folder && item.id != id &&
                    rowBounds[item.id]?.let { pointY >= it.top && pointY <= it.bottom } == true
            }?.id
        } else {
            null
        }
        dropIndex = if (dropFolderId != null) {
            null
        } else {
            dragSection.count { other ->
                other != id && (rowBounds[other]?.center?.y ?: Float.MAX_VALUE) < pointY
            }
        }
    }

    fun startDrag(itemId: String, pinned: Boolean) {
        val bounds = rowBounds[itemId] ?: return
        val section = if (pinned) pinnedIds else tabIds
        dragSection = section
        dragPinned = pinned
        dragStartCenter = bounds.center.y
        // Slot heights stay fixed for the whole drag, so the preview never jumps.
        val measured = section.mapNotNull { rowBounds[it]?.height }.filter { it > 0f }
        val fallback = if (measured.isEmpty()) 0f else measured.sum() / measured.size
        dragHeights = section.associateWith { id ->
            rowBounds[id]?.height?.takeIf { it > 0f } ?: fallback
        }
        dragId = itemId
        dragDelta = 0f
        dropFolderId = null
        dropIndex = null
    }

    fun moveDrag(dy: Float) {
        if (dragId == null) return
        dragDelta += dy
        updateDrop()
    }

    fun endDrag(commit: Boolean) {
        val id = dragId ?: return
        if (commit) {
            val folderId = dropFolderId
            val slot = dropIndex
            if (folderId != null && dragPinned) {
                val dragged = space.pinned.firstOrNull { it.id == id }
                if (dragged is ZenSpaces.ZenItem.Tab) onMoveTab(dragged.tab.id, folderId)
            } else if (slot != null) {
                // Where the row rests now, counted without itself.
                val currentSlot = dragSection.count { other ->
                    other != id && (rowBounds[other]?.center?.y ?: Float.MAX_VALUE) < dragStartCenter
                }
                if (slot != currentSlot) onReorderTabTo(id, dragSection, slot)
            }
        }
        dragId = null
        dragDelta = 0f
        dropFolderId = null
        dropIndex = null
    }
    // Where a row moves while a drag previews the drop: the dragged row leaves
    // its slot and takes the drop slot, so every row between the two moves one
    // slot the other way. Slots sum the measured row heights, so no gap opens.
    fun previewShift(itemId: String): Float {
        val draggedId = dragId ?: return 0f
        val slot = dropIndex ?: return 0f
        if (itemId == draggedId) return 0f
        val section = dragSection
        val heights = dragHeights
        val at = section.indexOf(itemId)
        if (at < 0 || draggedId !in section || heights.isEmpty()) return 0f
        val order = section.toMutableList().apply {
            remove(draggedId)
            add(slot.coerceIn(0, size), draggedId)
        }
        val movedTo = order.indexOf(itemId)
        var oldTop = 0f
        for (i in 0 until at) oldTop += heights[section[i]] ?: 0f
        var newTop = 0f
        for (i in 0 until movedTo) newTop += heights[order[i]] ?: 0f
        return newTop - oldTop
    }
    // Null at either end of a section, which hides that menu item.
    fun shift(section: List<String>, id: String, delta: Int): (() -> Unit)? =
        if (section.getOrNull(section.indexOf(id) + delta) == null) null
        else ({ onReorderTab(id, section, delta) })
    // The pager moves this page under the finger, so local positions shift with it: measure on screen.
    val node = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun onScreen(local: Offset): Offset = node[0]?.takeIf { it.isAttached }?.localToRoot(local) ?: local
    val swipeThresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    // The gesture block outlives recompositions: it must call the latest callbacks, not the first.
    val currentOnSwipeProgress by rememberUpdatedState(onSwipeProgress)
    val currentOnSwipeEnd by rememberUpdatedState(onSwipeEnd)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)
    val latestHasNextPage by rememberUpdatedState(hasNextPage)

    val showTopStroke by remember {
        derivedStateOf { listState.canScrollBackward }
    }
    val showBottomStroke by remember {
        derivedStateOf { listState.canScrollForward }
    }

    CompositionLocalProvider(LocalZenSidebarText provides sidebarText) {
    Column(modifier.fillMaxSize()) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { node[0] = it }
                .pointerInput(space.id, spaces, swipeThresholdPx) {
                    awaitEachGesture {
                        // A fast swipe can start on the page that is still sliding
                        // out: aim from the chosen space, not from this page.
                        fun pageIndex(): Int =
                            latestSelectedIndex.takeIf { it in spaces.indices }
                                ?: spaces.indexOfFirst { it.id == space.id }
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // From anywhere on the page, over a tab or beside it: a
                        // mostly vertical move is left to the list.
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, onScreen(down.position))
                        var lastPosition = onScreen(down.position)
                        var totalX = 0f
                        var totalY = 0f
                        var horizontalSwipe = false
                        var released = false
                        try {
                        while (true) {
                            val change = awaitPointerEvent().changes
                                .firstOrNull { it.id == down.id } ?: break
                            val position = onScreen(change.position)
                            tracker.addPosition(change.uptimeMillis, position)
                            val delta = position - lastPosition
                            totalX += delta.x
                            totalY += delta.y

                            if (!change.pressed) break
                            if (!horizontalSwipe) {
                                // A held finger belongs to the row (its menu), not to the pager.
                                if (change.isConsumed ||
                                    change.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis
                                ) return@awaitEachGesture
                                if (abs(totalX) > viewConfiguration.touchSlop &&
                                    abs(totalX) > abs(totalY) * 1.2f
                                ) {
                                    horizontalSwipe = true
                                    change.consume()
                                    val currentIndex = pageIndex()
                                    val canMove = if (totalX < 0f) {
                                        currentIndex >= 0 && currentIndex < spaces.lastIndex + if (latestHasNextPage) 1 else 0
                                    } else {
                                        currentIndex > 0
                                    }
                                    currentOnSwipeProgress(if (canMove) totalX else totalX * 0.2f)
                                } else if (abs(totalY) > viewConfiguration.touchSlop) {
                                    return@awaitEachGesture
                                }
                            } else {
                                change.consume()
                                val currentIndex = pageIndex()
                                val canMove = if (totalX < 0f) {
                                    currentIndex >= 0 && currentIndex < spaces.lastIndex + if (latestHasNextPage) 1 else 0
                                } else {
                                    currentIndex > 0
                                }
                                currentOnSwipeProgress(if (canMove) totalX else totalX * 0.2f)
                            }
                            lastPosition = position
                        }

                        if (horizontalSwipe) {
                            val currentIndex = pageIndex()
                            val nextIndex = currentIndex + if (totalX < 0f) 1 else -1
                            // A short pull still turns the page when it ends as a flick.
                            val velocityX = tracker.calculateVelocity().x
                            val flung = abs(velocityX) > 700.dp.toPx() && (velocityX < 0f) == (totalX < 0f)
                            val target = nextIndex.takeIf {
                                (abs(totalX) >= swipeThresholdPx || flung) && currentIndex >= 0 &&
                                    (it in spaces.indices || (latestHasNextPage && it == spaces.size))
                            }
                            released = true
                            currentOnSwipeEnd(totalX, target)
                        }
                        } finally {
                            // A sync can restart this gesture mid-hold: never leave the page half way.
                            if (horizontalSwipe && !released) currentOnSwipeEnd(totalX, null)
                        }
                    }
                },
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 10.dp),
        ) {
            item(key = "header") { header() }
            for (item in space.pinned) {
                when (item) {
                    is ZenSpaces.ZenItem.Tab -> {
                        item(key = item.id) {
                            val dragging = dragId == item.id
                            val shift by animateFloatAsState(
                                targetValue = previewShift(item.id),
                                label = "tabShift",
                            )
                            TabRow(
                                tab = item.tab,
                                deletable = true,
                                highlighted = dragging,
                                modifier = Modifier
                                    .padding(horizontal = ZenSidebar.RowInset)
                                    .zIndex(if (dragging) 10f else 0f)
                                    .onGloballyPositioned {
                                        if (dragId != item.id) rowBounds[item.id] = it.boundsInRoot()
                                    }
                                    .graphicsLayer {
                                        translationY = if (dragging) dragDelta else shift
                                    },
                                currentFolderId = null,
                                spaceName = moveSpaceName,
                                moveFolders = moveFolders,
                                onMoveUp = shift(pinnedIds, item.id, -1),
                                onMoveDown = shift(pinnedIds, item.id, 1),
                                onNewFolder = { name -> onCreateFolder(item.tab.id, name) },
                                onDragStart = { startDrag(item.id, pinned = true) },
                                onDrag = { dy -> moveDrag(dy) },
                                onDragEnd = { endDrag(commit = true) },
                                onDragCancel = { endDrag(commit = false) },
                                onDelete = { onDeleteTab(item.id) },
                                onRename = { label -> onRenameTab(item.tab.id, label) },
                                onMove = { folderId -> onMoveTab(item.tab.id, folderId) },
                                onOpenUrl = onOpenUrl,
                            )
                        }
                    }

                    is ZenSpaces.ZenItem.Folder -> {
                        item(key = item.id) {
                            val shift by animateFloatAsState(
                                targetValue = previewShift(item.id),
                                label = "folderShift",
                            )
                            FolderBlock(
                                folder = item.folder,
                                onDeleteTab = onDeleteTab,
                                onRenameTab = onRenameTab,
                                onMoveTab = onMoveTab,
                                spaceName = moveSpaceName,
                                moveFolders = moveFolders,
                                onOpenUrl = onOpenUrl,
                                modifier = Modifier
                                    .padding(horizontal = ZenSidebar.RowInset)
                                    .onGloballyPositioned { rowBounds[item.id] = it.boundsInRoot() }
                                    .graphicsLayer { translationY = shift },
                                accent = folderAccent,
                                highlighted = dropFolderId == item.id,
                                onRenameFolder = onRenameFolder,
                                onUnpackFolder = onUnpackFolder,
                                onDeleteFolder = onDeleteFolder,
                            )
                        }
                    }

                    is ZenSpaces.ZenItem.Split -> {
                        item(key = item.id) {
                            val shift by animateFloatAsState(
                                targetValue = previewShift(item.id),
                                label = "splitShift",
                            )
                            SplitRow(
                                split = item.split,
                                modifier = Modifier
                                    .padding(horizontal = ZenSidebar.RowInset)
                                    .graphicsLayer { translationY = shift }
                                    .onGloballyPositioned { rowBounds[item.id] = it.boundsInRoot() },
                                onDelete = { onDeleteTab(item.id) },
                                onOpenUrl = onOpenUrl,
                            )
                        }
                    }
                }
            }

            // Normal (unpinned) tabs synced via the desktop opt-in
            // `zen.spaces-sync.normal-tabs`, separated from pinned by a divider.
            if (space.tabs.isNotEmpty()) {
                if (space.pinned.isNotEmpty()) {
                    item(key = "normal-divider") {
                        // Ink-based (not `outlineVariant`): adapts to light/dark
                        // spaces and stays visible on dark gradients. 1dp at 35%
                        // ink so the pinned / normal section break reads.
                        HorizontalDivider(
                            color = LocalZenColors.current.ink.copy(alpha = 0.35f),
                            thickness = 1.dp,
                            modifier = Modifier.padding(horizontal = ZenSidebar.RowInset + ZenSidebar.RowContentStart, vertical = 8.dp),
                        )
                    }
                }
                for (item in space.tabs) {
                    when (item) {
                        is ZenSpaces.ZenItem.Tab -> {
                            item(key = item.id) {
                                val dragging = dragId == item.id
                                val shift by animateFloatAsState(
                                    targetValue = previewShift(item.id),
                                    label = "tabShift",
                                )
                                TabRow(
                                    tab = item.tab,
                                    deletable = true,
                                    highlighted = dragging,
                                    modifier = Modifier
                                        .padding(horizontal = ZenSidebar.RowInset)
                                        .zIndex(if (dragging) 10f else 0f)
                                        .onGloballyPositioned {
                                            if (dragId != item.id) rowBounds[item.id] = it.boundsInRoot()
                                        }
                                        .graphicsLayer {
                                            translationY = if (dragging) dragDelta else shift
                                        },
                                    isNormalTab = true,
                                    onMoveUp = shift(tabIds, item.id, -1),
                                    onMoveDown = shift(tabIds, item.id, 1),
                                    onDragStart = { startDrag(item.id, pinned = false) },
                                    onDrag = { dy -> moveDrag(dy) },
                                    onDragEnd = { endDrag(commit = true) },
                                    onDragCancel = { endDrag(commit = false) },
                                    onDelete = { onDeleteTab(item.id) },
                                    onRename = { label -> onRenameTab(item.tab.id, label) },
                                    onPin = { onPinTab(item.tab.id) },
                                    onOpenUrl = onOpenUrl,
                                )
                            }
                        }

                        is ZenSpaces.ZenItem.Split -> {
                            item(key = item.id) {
                                val shift by animateFloatAsState(
                                    targetValue = previewShift(item.id),
                                    label = "splitShift",
                                )
                                SplitRow(
                                    split = item.split,
                                    modifier = Modifier
                                        .padding(horizontal = ZenSidebar.RowInset)
                                        .graphicsLayer { translationY = shift }
                                        .onGloballyPositioned { rowBounds[item.id] = it.boundsInRoot() },
                                    onDelete = { onDeleteTab(item.id) },
                                    onOpenUrl = onOpenUrl,
                                )
                            }
                        }

                        is ZenSpaces.ZenItem.Folder -> {
                            item(key = item.id) {
                                FolderBlock(
                                    folder = item.folder,
                                    onDeleteTab = onDeleteTab,
                                    onRenameTab = onRenameTab,
                                    onMoveTab = onMoveTab,
                                    spaceName = moveSpaceName,
                                    moveFolders = moveFolders,
                                    onOpenUrl = onOpenUrl,
                                    modifier = Modifier
                                        .padding(horizontal = ZenSidebar.RowInset)
                                        .onGloballyPositioned { rowBounds[item.id] = it.boundsInRoot() },
                                    accent = folderAccent,
                                    onRenameFolder = onRenameFolder,
                                    onUnpackFolder = onUnpackFolder,
                                    onDeleteFolder = onDeleteFolder,
                                )
                            }
                        }
                    }
                }
            }

            if (space.pinned.isEmpty() && space.tabs.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.tabs_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier
                            .padding(horizontal = ZenSidebar.RowInset + ZenSidebar.RowContentStart)
                            .padding(top = 12.dp),
                    )
                }
            }
        }

        // Top Stroke (Visible only when content is scrolled past top edge)
        androidx.compose.animation.AnimatedVisibility(
            visible = showTopStroke,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            HorizontalDivider(
                color = LocalZenColors.current.ink.copy(alpha = 0.22f),
            )
        }

        // Bottom Stroke (Visible only when remaining content extends below bottom edge)
        androidx.compose.animation.AnimatedVisibility(
            visible = showBottomStroke,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            HorizontalDivider(
                color = LocalZenColors.current.ink.copy(alpha = 0.22f),
            )
        }
        }
        // Zen's now-playing strip, when a page has media.
        NowPlayingBar()
    }
    }
}
