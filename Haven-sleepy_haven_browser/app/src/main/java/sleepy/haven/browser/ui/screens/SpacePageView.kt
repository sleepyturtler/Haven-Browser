package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.data.NodeMove
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import sleepy.haven.browser.ui.components.DragHooks
import sleepy.haven.browser.ui.components.FolderDrag
import sleepy.haven.browser.ui.components.ZenTabIcon
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import sleepy.haven.browser.data.EssentialsColumns
import sleepy.haven.browser.ui.components.DropSlot
import sleepy.haven.browser.ui.components.EssentialGeometry
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.AnimatedVisibility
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
import sleepy.haven.browser.ui.components.EssentialsGrid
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
    /** A normal tab was dropped into the pinned section, at this place in it. */
    onPinTabAt: (String, Int) -> Unit = { _, _ -> },
    /** A normal tab was dropped on the essentials. */
    onMakeEssential: (String, List<String>) -> Unit = { _, _ -> },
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
    essentials: List<ZenSpaces.ZenTab> = emptyList(),
    essentialsColumns: EssentialsColumns = EssentialsColumns.AUTOMATIC,
    /** An essential was moved; the list is the new order. */
    onReorderEssential: (String, List<String>) -> Unit = { _, _ -> },
    /** Anything but an essential reorder was dragged somewhere. */
    onMoveNode: (NodeMove) -> Unit = {},
    /** False when Zen does not sync regular tabs, so nothing can be unpinned. */
    normalTabsEnabled: Boolean = false,
    /** The switchers under the list: where a held tab can go besides this space. */
    drop: SwitchDrop = remember { SwitchDrop() },
    onSendTab: (String, ZenSpaces.ZenTab) -> Unit = { _, _ -> },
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
    // Drag state. While a tab is held, the list shows where everything would
    // end up: the others move over and a dashed box marks the landing place.
    val rowBounds = remember { mutableStateMapOf<String, Rect>() }
    val grid = remember { EssentialGeometry() }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragFrom by remember { mutableStateOf(TabSection.PINNED) }
    var dragFolder by remember { mutableStateOf<String?>(null) }
    var listBottom by remember { mutableFloatStateOf(0f) }
    var rootLeft by remember { mutableFloatStateOf(0f) }
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }
    var target by remember { mutableStateOf<DropTarget?>(null) }
    var listTop by remember { mutableFloatStateOf(0f) }
    var headerBounds by remember { mutableStateOf(Rect.Zero) }
    var dividerBounds by remember { mutableStateOf(Rect.Zero) }
    val density = LocalDensity.current
    val slotHeight = with(density) { 56.dp.toPx() }
    val slop = with(density) { 8.dp.toPx() }

    fun foldersIn(items: List<ZenSpaces.ZenItem>): List<ZenSpaces.ZenFolder> {
        fun all(f: ZenSpaces.ZenFolder): List<ZenSpaces.ZenFolder> =
            listOf(f) + f.subfolders.orEmpty().flatMap { all(it) }
        return items.filterIsInstance<ZenSpaces.ZenItem.Folder>().flatMap { all(it.folder) }
    }
    val folders = foldersIn(space.pinned)
    fun childIds(f: ZenSpaces.ZenFolder): List<String> {
        val rank = f.order.withIndex().associate { (i, id) -> id to i }
        return (f.subfolders.orEmpty().map { it.id } + f.tabs.map { it.id }).sortedBy { rank[it] ?: Int.MAX_VALUE }
    }
    val essentialTab = essentials.firstOrNull { it.id == dragId }
    val heldItem = (space.pinned + space.tabs).firstOrNull { it.id == dragId }
    val heldTab = essentialTab
        ?: (heldItem as? ZenSpaces.ZenItem.Tab)?.tab
        ?: folders.flatMap { it.tabs }.firstOrNull { it.id == dragId }
    val heldFolder = folders.firstOrNull { it.id == dragId }

    val otherEssentials = essentials.filter { it.id != dragId }
    val otherPinned = space.pinned.filter { it.id != dragId }
    val otherTabs = space.tabs.filter { it.id != dragId }
    fun shown(key: String) = listState.layoutInfo.visibleItemsInfo.any { it.key == key }
    fun showsSlot(section: TabSection): Boolean {
        if (dragId == null) return false
        if (target?.section == section) return target?.folder == null
        // An empty section has nowhere to aim at without its box.
        return when (section) {
            TabSection.ESSENTIALS -> otherEssentials.isEmpty()
            TabSection.PINNED -> otherPinned.isEmpty()
            TabSection.NORMAL -> normalTabsEnabled && otherTabs.isEmpty()
        }
    }
    fun slotIndex(section: TabSection) = target?.takeIf { it.section == section }?.index ?: 0

    // The list's item keys, top to bottom: tells whether an unseen row is above or below.
    fun listKeys(): List<String> = buildList {
        add("header")
        space.pinned.forEach { add(it.id) }
        add("normal-divider")
        space.tabs.forEach { add(it.id) }
    }

    /** How many rows of [items] sit above the finger. */
    fun countAbove(items: List<ZenSpaces.ZenItem>, y: Float): Int {
        val keys = listKeys()
        val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key
        val firstAt = keys.indexOf(first)
        return items.count { item ->
            if (shown(item.id)) (rowBounds[item.id]?.center?.y ?: Float.MAX_VALUE) < y
            else keys.indexOf(item.id) < firstAt
        }
    }

    /** Where the held item started: its section, its folder and its place there. */
    fun originIndex(id: String): Int = when {
        dragFolder != null -> folders.firstOrNull { it.id == dragFolder }?.let { childIds(it).indexOf(id) } ?: 0
        dragFrom == TabSection.ESSENTIALS -> essentials.indexOfFirst { it.id == id }
        dragFrom == TabSection.PINNED -> space.pinned.indexOfFirst { it.id == id }
        else -> space.tabs.indexOfFirst { it.id == id }
    }.coerceAtLeast(0)

    /** The folder spot under [y], innermost folder first, for a held tab. */
    fun folderTarget(y: Float): DropTarget? {
        val held = folders.firstOrNull { it.id == dragId }
        val own = held?.let { foldersIn(listOf(ZenSpaces.ZenItem.Folder(it))).map { f -> f.id } }.orEmpty()
        for (folder in folders.asReversed()) {
            if (folder.id in own) continue
            // A live folder's contents are generated; nothing goes into it.
            if (folder.live != null) continue
            val block = rowBounds[folder.id] ?: continue
            val head = rowBounds["head:${folder.id}"] ?: continue
            if (y < block.top || y > block.bottom) continue
            val others = childIds(folder).filter { it != dragId }
            if (y <= head.bottom) {
                // The middle of the folder's own row drops into it; its edges move past it.
                if (y < head.top + head.height / 4 || y > head.bottom - head.height / 4) continue
                return DropTarget(TabSection.PINNED, others.size, folder.id, onHead = true)
            }
            return DropTarget(
                TabSection.PINNED,
                others.count { (rowBounds[it]?.center?.y ?: Float.MAX_VALUE) < y },
                folder.id,
            )
        }
        return null
    }

    fun updateDrop() {
        if (dragId == null) return
        if (dragDelta.getDistance() < slop && target?.section == dragFrom) return
        val point = dragStart + dragDelta
        // Over another space's box at the bottom.
        val reach = with(density) { 12.dp.toPx() }
        drop.hover = drop.bounds.entries.firstOrNull { (key, rect) ->
            rect.inflate(reach).contains(point) && when {
                key.startsWith("pc:") -> heldTab != null
                else -> key != space.id && dragFrom != TabSection.ESSENTIALS
            }
        }?.key
        if (drop.hover != null) {
            target = null
            return
        }
        // Only single tabs can be essentials, and folders only exist among pinned tabs.
        val isFolder = heldItem is ZenSpaces.ZenItem.Folder ||
            folders.any { it.id == dragId }
        val isTab = heldTab != null
        val room = isTab && (dragFrom == TabSection.ESSENTIALS || essentials.size < MAX_ESSENTIALS_SHOWN)
        val inEssentials = room && shown("header") && when {
            otherEssentials.isEmpty() && dragFrom != TabSection.ESSENTIALS ->
                point.y < listTop + slotHeight && dragDelta.y < -slop
            else -> point.y < headerBounds.bottom
        }
        if (inEssentials) {
            target = DropTarget(TabSection.ESSENTIALS, grid.indexAt(point, otherEssentials.size, essentialsColumns))
            return
        }
        val pastDivider = if (shown("normal-divider")) {
            point.y > dividerBounds.center.y
        } else {
            val keys = listKeys()
            keys.indexOf(listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key) > keys.indexOf("normal-divider")
        }
        target = if (pastDivider && normalTabsEnabled && !isFolder) {
            DropTarget(TabSection.NORMAL, countAbove(otherTabs, point.y))
        } else {
            folderTarget(point.y) ?: DropTarget(TabSection.PINNED, countAbove(otherPinned, point.y))
        }
    }

    fun startDrag(id: String, from: TabSection, center: Offset, folder: String? = null) {
        dragFrom = from
        dragFolder = folder
        dragStart = center
        dragDelta = Offset.Zero
        dragId = id
        // The origin is worked out from the arguments: the state above is read on the next pass.
        val index = when {
            folder != null -> folders.firstOrNull { it.id == folder }?.let { childIds(it).indexOf(id) } ?: 0
            from == TabSection.ESSENTIALS -> essentials.indexOfFirst { it.id == id }
            from == TabSection.PINNED -> space.pinned.indexOfFirst { it.id == id }
            else -> space.tabs.indexOfFirst { it.id == id }
        }
        target = DropTarget(from, index.coerceAtLeast(0), folder)
    }

    fun moveDrag(delta: Offset) {
        if (dragId == null) return
        dragDelta += delta
        updateDrop()
    }

    fun drop(id: String, to: DropTarget) {
        val folder = to.folder
        val moved = to.section != dragFrom || folder != dragFolder || to.onHead || to.index != originIndex(id)
        if (!moved) return
        if (to.section == TabSection.ESSENTIALS) {
            val order = otherEssentials.map { it.id }.toMutableList()
            order.add(to.index.coerceIn(0, order.size), id)
            if (dragFrom == TabSection.ESSENTIALS) {
                onReorderEssential(id, order)
            } else {
                // Out of its folder first; the essentials write takes it from there.
                if (dragFolder != null) onMoveNode(NodeMove(id, space.id, null, true, pinnedIds + id, pinnedIds.size))
                onMakeEssential(id, order)
            }
            return
        }
        val ids = when {
            folder != null -> folders.firstOrNull { it.id == folder }?.let { childIds(it) }.orEmpty()
            to.section == TabSection.PINNED -> pinnedIds
            else -> tabIds
        }
        onMoveNode(
            NodeMove(
                id = id,
                spaceId = space.id,
                folderId = folder,
                pinned = to.section == TabSection.PINNED,
                section = if (id in ids) ids else ids + id,
                index = to.index,
            ),
        )
    }

    fun endDrag(commit: Boolean) {
        val id = dragId ?: return
        val to = target
        val hover = drop.hover
        val other = spaces.firstOrNull { it.id == hover }
        val sent = heldTab
        if (commit && hover != null && hover.startsWith("pc:") && sent != null) {
            // A copy goes to Firefox; the tab stays in Zen.
            onSendTab(hover.removePrefix("pc:"), sent)
        } else if (commit && other != null) {
            // To the end of the same section of that space.
            val pinned = dragFrom != TabSection.NORMAL
            val ids = (if (pinned) other.pinned else other.tabs).map { it.id }
            onMoveNode(NodeMove(id, other.id, null, pinned, ids + id, ids.size))
        } else if (commit && to != null) {
            drop(id, to)
        }
        dragId = null
        dragFolder = null
        drop.hover = null
        dragDelta = Offset.Zero
        target = null
    }

    // Near the top or bottom edge the list scrolls under the held tab, faster the closer it is.
    val redrop by rememberUpdatedState({ updateDrop() })
    LaunchedEffect(dragId) {
        if (dragId == null) return@LaunchedEffect
        val edge = with(density) { 72.dp.toPx() }
        while (true) {
            withFrameNanos { }
            val y = dragStart.y + dragDelta.y
            val over = when {
                drop.hover != null -> 0f
                y < listTop + edge && dragDelta.y < -slop -> y - (listTop + edge)
                y > listBottom - edge && dragDelta.y > slop -> y - (listBottom - edge)
                else -> 0f
            }
            if (over != 0f && listState.scrollBy(over.coerceIn(-edge, edge) * 0.2f) != 0f) redrop()
        }
    }

    /**
     * The held row takes no room and is not drawn; the page draws a copy under
     * the finger. It stays composed, even scrolled away, so its gesture lives on.
     */
    @Composable
    fun heldRow(): Modifier {
        val pinnable = LocalPinnableContainer.current
        DisposableEffect(pinnable) {
            val pin = pinnable?.pin()
            onDispose { pin?.release() }
        }
        return Modifier
            .graphicsLayer { alpha = 0f }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, 0) { placeable.place(0, 0) }
            }
    }

    @Composable
    fun heldRowPin() {
        val pinnable = LocalPinnableContainer.current
        DisposableEffect(pinnable) {
            val pin = pinnable?.pin()
            onDispose { pin?.release() }
        }
    }

    fun hooks(id: String, from: TabSection, folder: String? = null) = DragHooks(
        onStart = { rowBounds[if (id in folders.map { it.id }) "head:$id" else id]?.let { startDrag(id, from, it.center, folder) } },
        onDrag = { moveDrag(it) },
        onEnd = { endDrag(commit = true) },
        onCancel = { endDrag(commit = false) },
    )

    val folderDrag = FolderDrag(
        slotFolderId = target?.takeUnless { it.onHead }?.folder,
        slotIndex = target?.index ?: 0,
        highlightId = target?.takeIf { it.onHead }?.folder,
        heldId = dragId,
        place = { key ->
            when {
                key == dragId -> heldRow()
                else -> Modifier.onGloballyPositioned { rowBounds[key] = it.boundsInRoot() }
            }
        },
        folderHooks = { id ->
            val parent = folders.firstOrNull { f -> f.subfolders.orEmpty().any { it.id == id } }?.id
            hooks(id, TabSection.PINNED, parent)
        },
        tabHooks = { id, folder -> hooks(id, TabSection.PINNED, folder) },
        slot = {
            DropSlot(
                "Pin tab",
                Modifier.padding(vertical = ZenSidebar.RowGap).fillMaxWidth().heightIn(min = ZenSidebar.RowMinHeight),
            )
        },
    )

    fun LazyListScope.slot(section: TabSection) {
        item(key = "slot-$section") {
            DropSlot(
                when {
                    section == TabSection.PINNED -> "Pin tab"
                    dragFrom == TabSection.NORMAL -> "Move tab"
                    else -> "Unpin tab"
                },
                Modifier
                    .animateItem()
                    .padding(horizontal = ZenSidebar.RowInset, vertical = ZenSidebar.RowGap)
                    .fillMaxWidth()
                    .heightIn(min = ZenSidebar.RowMinHeight),
            )
        }
    }

    /** [items] with the box put where the held tab would land. */
    fun LazyListScope.section(
        section: TabSection,
        items: List<ZenSpaces.ZenItem>,
        row: @Composable LazyItemScope.(ZenSpaces.ZenItem) -> Unit,
    ) {
        var place = 0
        for (item in items) {
            val held = item.id == dragId
            if (!held) {
                if (showsSlot(section) && slotIndex(section) == place) slot(section)
                place++
            }
            item(key = item.id) { row(item) }
        }
        if (showsSlot(section) && slotIndex(section) >= place) slot(section)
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
                .onGloballyPositioned {
                    node[0] = it
                    listTop = it.boundsInRoot().top
                    listBottom = it.boundsInRoot().bottom
                    rootLeft = it.boundsInRoot().left
                }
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
            contentPadding = PaddingValues(top = 4.dp, bottom = if (dragId != null) 80.dp else 10.dp),
        ) {
            item(key = "header") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { headerBounds = it.boundsInRoot() },
                ) {
                    if (dragFrom == TabSection.ESSENTIALS && dragId != null) heldRowPin()
                    EssentialsGrid(
                        tabs = essentials,
                        geometry = grid,
                        columns = essentialsColumns,
                        onOpenUrl = onOpenUrl,
                        onRenameTab = onRenameTab,
                        dragId = dragId.takeIf { dragFrom == TabSection.ESSENTIALS },
                        point = dragStart + dragDelta,
                        slot = if (showsSlot(TabSection.ESSENTIALS)) {
                            slotIndex(TabSection.ESSENTIALS).coerceAtMost(otherEssentials.size)
                        } else {
                            null
                        },
                        onDragStart = { id, center -> startDrag(id, TabSection.ESSENTIALS, center) },
                        onDrag = { moveDrag(it) },
                        onDragEnd = { endDrag(commit = it) },
                    )
                }
            }
            section(TabSection.PINNED, space.pinned) { item ->
                val held = item.id == dragId
                val place = if (held) {
                    heldRow()
                } else {
                    Modifier.animateItem().onGloballyPositioned { rowBounds[item.id] = it.boundsInRoot() }
                }
                when (item) {
                    is ZenSpaces.ZenItem.Tab -> TabRow(
                        tab = item.tab,
                        deletable = true,
                        highlighted = held,
                        modifier = place.padding(horizontal = ZenSidebar.RowInset),
                        currentFolderId = null,
                        spaceName = moveSpaceName,
                        moveFolders = moveFolders,
                        onMoveUp = shift(pinnedIds, item.id, -1),
                        onMoveDown = shift(pinnedIds, item.id, 1),
                        onNewFolder = { name -> onCreateFolder(item.tab.id, name) },
                        onDragStart = {
                            rowBounds[item.id]?.let { startDrag(item.id, TabSection.PINNED, it.center) }
                        },
                        onDrag = { moveDrag(it) },
                        onDragEnd = { endDrag(commit = true) },
                        onDragCancel = { endDrag(commit = false) },
                        onDelete = { onDeleteTab(item.id) },
                        onRename = { label -> onRenameTab(item.tab.id, label) },
                        onMove = { folderId -> onMoveTab(item.tab.id, folderId) },
                        onOpenUrl = onOpenUrl,
                    )
                    is ZenSpaces.ZenItem.Folder -> FolderBlock(
                        folder = item.folder,
                        onDeleteTab = onDeleteTab,
                        onRenameTab = onRenameTab,
                        onMoveTab = onMoveTab,
                        spaceName = moveSpaceName,
                        moveFolders = moveFolders,
                        onOpenUrl = onOpenUrl,
                        modifier = place.padding(horizontal = ZenSidebar.RowInset),
                        accent = folderAccent,
                        drag = folderDrag,
                        onRenameFolder = onRenameFolder,
                        onUnpackFolder = onUnpackFolder,
                        onDeleteFolder = onDeleteFolder,
                    )
                    is ZenSpaces.ZenItem.Split -> SplitRow(
                        split = item.split,
                        modifier = place.padding(horizontal = ZenSidebar.RowInset),
                        onDelete = { onDeleteTab(item.id) },
                        onOpenUrl = onOpenUrl,
                        drag = hooks(item.id, TabSection.PINNED),
                    )
                }
            }

            // Between pinned and regular tabs. Shown during a drag even with one side empty,
            // as it is the line a tab crosses to be pinned or unpinned.
            if ((space.pinned.isNotEmpty() && space.tabs.isNotEmpty()) || dragId != null) {
                item(key = "normal-divider") {
                    // Ink-based (not `outlineVariant`): adapts to light/dark
                    // spaces and stays visible on dark gradients.
                    HorizontalDivider(
                        color = LocalZenColors.current.ink.copy(alpha = 0.35f),
                        thickness = 1.dp,
                        modifier = Modifier
                            .animateItem()
                            .onGloballyPositioned { dividerBounds = it.boundsInRoot() }
                            .padding(horizontal = ZenSidebar.RowInset + ZenSidebar.RowContentStart, vertical = 8.dp),
                    )
                }
            }

            section(TabSection.NORMAL, space.tabs) { item ->
                val held = item.id == dragId
                val place = if (held) {
                    heldRow()
                } else {
                    Modifier.animateItem().onGloballyPositioned { rowBounds[item.id] = it.boundsInRoot() }
                }
                when (item) {
                    is ZenSpaces.ZenItem.Tab -> TabRow(
                        tab = item.tab,
                        deletable = true,
                        highlighted = held,
                        modifier = place.padding(horizontal = ZenSidebar.RowInset),
                        isNormalTab = true,
                        onMoveUp = shift(tabIds, item.id, -1),
                        onMoveDown = shift(tabIds, item.id, 1),
                        onDragStart = {
                            rowBounds[item.id]?.let { startDrag(item.id, TabSection.NORMAL, it.center) }
                        },
                        onDrag = { moveDrag(it) },
                        onDragEnd = { endDrag(commit = true) },
                        onDragCancel = { endDrag(commit = false) },
                        onDelete = { onDeleteTab(item.id) },
                        onRename = { label -> onRenameTab(item.tab.id, label) },
                        onPin = { onPinTab(item.tab.id) },
                        onOpenUrl = onOpenUrl,
                    )
                    is ZenSpaces.ZenItem.Split -> SplitRow(
                        split = item.split,
                        modifier = place.padding(horizontal = ZenSidebar.RowInset),
                        onDelete = { onDeleteTab(item.id) },
                        onOpenUrl = onOpenUrl,
                        drag = hooks(item.id, TabSection.NORMAL),
                    )
                    is ZenSpaces.ZenItem.Folder -> FolderBlock(
                        folder = item.folder,
                        onDeleteTab = onDeleteTab,
                        onRenameTab = onRenameTab,
                        onMoveTab = onMoveTab,
                        spaceName = moveSpaceName,
                        moveFolders = moveFolders,
                        onOpenUrl = onOpenUrl,
                        modifier = place.padding(horizontal = ZenSidebar.RowInset),
                        accent = folderAccent,
                        onRenameFolder = onRenameFolder,
                        onUnpackFolder = onUnpackFolder,
                        onDeleteFolder = onDeleteFolder,
                    )
                }
            }

            if (space.pinned.isEmpty() && space.tabs.isEmpty() && dragId == null) {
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

        // The held item, drawn over everything so no folder or list edge clips it.
        if (dragId != null) {
            val half = with(density) { 24.dp.toPx() }
            val place = Modifier.offset {
                IntOffset(dragDelta.x.roundToInt(), (dragStart.y + dragDelta.y - listTop - half).roundToInt())
            }
            val folder = heldFolder
            val split = (heldItem as? ZenSpaces.ZenItem.Split)?.split
            when {
                essentialTab != null -> ZenTabIcon(
                    essentialTab,
                    32.dp,
                    Modifier.offset {
                        IntOffset(
                            (dragStart.x + dragDelta.x - rootLeft - half * 2 / 3).roundToInt(),
                            (dragStart.y + dragDelta.y - listTop - half * 2 / 3).roundToInt(),
                        )
                    },
                )
                heldTab != null -> TabRow(
                    tab = heldTab,
                    deletable = false,
                    highlighted = true,
                    modifier = place.padding(horizontal = ZenSidebar.RowInset),
                )
                folder != null -> FolderBlock(
                    folder = folder,
                    onDeleteTab = {},
                    accent = folderAccent,
                    highlighted = true,
                    modifier = place.padding(horizontal = ZenSidebar.RowInset),
                )
                split != null -> SplitRow(split = split, modifier = place.padding(horizontal = ZenSidebar.RowInset))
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

private enum class TabSection { ESSENTIALS, PINNED, NORMAL }

private data class DropTarget(
    val section: TabSection,
    val index: Int,
    /** A folder in the pinned section, with [index] among its contents. */
    val folder: String? = null,
    /** On the folder's own row: it goes in at the end, and the row lights up. */
    val onHead: Boolean = false,
)

/** Zen's default limit per container; the write refuses more. */
private const val MAX_ESSENTIALS_SHOWN = 12
