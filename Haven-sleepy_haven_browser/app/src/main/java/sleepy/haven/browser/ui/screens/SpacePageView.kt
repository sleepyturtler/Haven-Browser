package sleepy.haven.browser.ui.screens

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
    onSelectSpace: (Int) -> Unit,
    onSwipeProgress: (Float) -> Unit = {},
    onSwipeEnd: (Float, Int?) -> Unit = { _, index -> index?.let(onSelectSpace) },
    onDeleteTab: (String) -> Unit,
    onRenameTab: (String, String) -> Unit,
    onMoveTab: (String, String?) -> Unit = { _, _ -> },
    onPinTab: (String) -> Unit = {},
    onReorderTab: (String, List<String>, Int) -> Unit = { _, _, _ -> },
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
    // Null at either end of a section, which hides that menu item.
    fun shift(section: List<String>, id: String, delta: Int): (() -> Unit)? =
        if (section.getOrNull(section.indexOf(id) + delta) == null) null
        else ({ onReorderTab(id, section, delta) })
    val swipeThresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    // The gesture block outlives recompositions: it must call the latest callbacks, not the first.
    val currentOnSwipeProgress by rememberUpdatedState(onSwipeProgress)
    val currentOnSwipeEnd by rememberUpdatedState(onSwipeEnd)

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
                .pointerInput(space.id, spaces, swipeThresholdPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // From anywhere on the page, over a tab or beside it: a
                        // mostly vertical move is left to the list.
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var lastPosition = down.position
                        var totalX = 0f
                        var totalY = 0f
                        var horizontalSwipe = false
                        var released = false
                        try {
                        while (true) {
                            val change = awaitPointerEvent().changes
                                .firstOrNull { it.id == down.id } ?: break
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val delta = change.position - lastPosition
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
                                    val currentIndex = spaces.indexOfFirst { it.id == space.id }
                                    val canMove = if (totalX < 0f) {
                                        currentIndex in 0 until spaces.lastIndex
                                    } else {
                                        currentIndex > 0
                                    }
                                    currentOnSwipeProgress(if (canMove) totalX else totalX * 0.2f)
                                } else if (abs(totalY) > viewConfiguration.touchSlop) {
                                    return@awaitEachGesture
                                }
                            } else {
                                change.consume()
                                val currentIndex = spaces.indexOfFirst { it.id == space.id }
                                val canMove = if (totalX < 0f) {
                                    currentIndex in 0 until spaces.lastIndex
                                } else {
                                    currentIndex > 0
                                }
                                currentOnSwipeProgress(if (canMove) totalX else totalX * 0.2f)
                            }
                            lastPosition = change.position
                        }

                        if (horizontalSwipe) {
                            val currentIndex = spaces.indexOfFirst { it.id == space.id }
                            val nextIndex = currentIndex + if (totalX < 0f) 1 else -1
                            // A short pull still turns the page when it ends as a flick.
                            val velocityX = tracker.calculateVelocity().x
                            val flung = abs(velocityX) > 700.dp.toPx() && (velocityX < 0f) == (totalX < 0f)
                            val target = nextIndex.takeIf {
                                (abs(totalX) >= swipeThresholdPx || flung) && currentIndex >= 0 && it in spaces.indices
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
                            TabRow(
                                tab = item.tab,
                                deletable = true,
                                modifier = Modifier.padding(horizontal = ZenSidebar.RowInset),
                                currentFolderId = null,
                                spaceName = moveSpaceName,
                                moveFolders = moveFolders,
                                onMoveUp = shift(pinnedIds, item.id, -1),
                                onMoveDown = shift(pinnedIds, item.id, 1),
                                onDelete = { onDeleteTab(item.id) },
                                onRename = { label -> onRenameTab(item.tab.id, label) },
                                onMove = { folderId -> onMoveTab(item.tab.id, folderId) },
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
                                modifier = Modifier.padding(horizontal = ZenSidebar.RowInset),
                                accent = folderAccent,
                            )
                        }
                    }

                    is ZenSpaces.ZenItem.Split -> {
                        item(key = item.id) {
                            SplitRow(
                                split = item.split,
                                modifier = Modifier.padding(horizontal = ZenSidebar.RowInset),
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
                                TabRow(
                                    tab = item.tab,
                                    deletable = true,
                                    modifier = Modifier.padding(horizontal = ZenSidebar.RowInset),
                                    isNormalTab = true,
                                    onMoveUp = shift(tabIds, item.id, -1),
                                    onMoveDown = shift(tabIds, item.id, 1),
                                    onDelete = { onDeleteTab(item.id) },
                                    onRename = { label -> onRenameTab(item.tab.id, label) },
                                    onPin = { onPinTab(item.tab.id) },
                                    onOpenUrl = onOpenUrl,
                                )
                            }
                        }

                        is ZenSpaces.ZenItem.Split -> {
                            item(key = item.id) {
                                SplitRow(
                                    split = item.split,
                                    modifier = Modifier.padding(horizontal = ZenSidebar.RowInset),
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
                                    modifier = Modifier.padding(horizontal = ZenSidebar.RowInset),
                                    accent = folderAccent,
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
