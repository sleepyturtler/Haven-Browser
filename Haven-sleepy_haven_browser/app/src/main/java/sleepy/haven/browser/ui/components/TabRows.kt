package sleepy.haven.browser.ui.components

import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.theme.ZenLoadingIndicator
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.theme.ZenSidebar
import sleepy.haven.browser.ui.theme.zenSidebarTextColor
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.ui.theme.rowPressFeedback
import sleepy.haven.browser.ui.theme.rowTitleMaxLines
import sleepy.haven.browser.ui.theme.zenListItemColors
import sleepy.haven.browser.ui.theme.zenMenuItemColors
import sleepy.haven.browser.util.Haptics
import kotlin.math.abs

internal fun displayTitle(tab: ZenSpaces.ZenTab): String = tab.displayTitle

internal fun renameSeed(tab: ZenSpaces.ZenTab): String {
    val label = tab.staticLabel?.trim().orEmpty()
    if (label.isNotEmpty()) return label
    return tab.title.trim()
}

/**
 * Native Material 3 Split Row.
 * One row whose width is divided into equal panes — one per split member —
 * each individually tappable. A vertical divider separates the panes; the
 * long titles fade out at their right edge instead of ellipsizing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SplitRow(
    split: ZenSpaces.ZenSplit,
    modifier: Modifier = Modifier,
    onDelete: () -> Unit = {},
    onOpenUrl: ((String, String?) -> Unit)? = null,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val deleteText = stringResource(R.string.tabs_unsplit)
    val source = remember { MutableInteractionSource() }

    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(ZenSidebar.RowRadius),
        modifier = modifier
            .padding(vertical = ZenSidebar.RowGap)
            .rowPressFeedback(source)
            .fillMaxWidth()
            .clip(RoundedCornerShape(ZenSidebar.RowRadius))
            .combinedClickable(
                interactionSource = source,
                indication = ripple(color = MaterialTheme.colorScheme.onSurface),
                onClick = {},
                onLongClick = { menuOpen = true },
            )
            .semantics {
                customActions = listOf(CustomAccessibilityAction(deleteText) { onDelete(); true })
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ZenSidebar.RowMinHeight)
                .padding(start = ZenSidebar.RowContentStart, end = ZenSidebar.RowContentEnd),
        ) {
            split.tabs.forEachIndexed { index, tab ->
                if (index > 0) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .height(24.dp)
                            .width(1.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                SplitCell(
                    tab = tab,
                    modifier = Modifier.weight(1f),
                    onOpenUrl = { url, title ->
                        if (onOpenUrl != null) onOpenUrl(url, title) else openURLExternally(context, url)
                    },
                    // The cell consumes the press, so it must open the row's
                    // menu itself or "Unsplit tabs" is unreachable by touch.
                    onLongPress = { menuOpen = true },
                )
            }
        }

        ZenMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
        ) {
            ZenMenuGroup(index = 0, count = 1) {
                ZenMenuItem(
                    text = {
                        Text(
                            deleteText,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onDelete()
                    },
                    index = 0,
                    count = 1,
                    leadingIcon = {
                        Icon(
                            imageVector = SplitRowGlyph,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    colors = zenMenuItemColors(
                        textColor = MaterialTheme.colorScheme.error,
                        iconColor = MaterialTheme.colorScheme.error,
                    ),
                )
            }
        }
    }
}

/** One equal-width pane inside a split row. Sizes mirror a normal `TabRow`. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SplitCell(
    tab: ZenSpaces.ZenTab,
    modifier: Modifier = Modifier,
    onOpenUrl: (String, String?) -> Unit,
    onLongPress: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .rowPressFeedback(source)
            .combinedClickable(
                interactionSource = source,
                indication = ripple(color = MaterialTheme.colorScheme.onSurface),
                onClick = {
                    Haptics.perform(context, Haptics.Kind.CLICK)
                    onOpenUrl(tab.url, tab.displayTitle)
                },
                onLongClick = onLongPress,
            ),
    ) {
        ZenTabIcon(tab = tab, size = ZenSidebar.TabIcon)

        Spacer(Modifier.width(ZenSidebar.IconGap))

        FadeOutTitle(
            text = displayTitle(tab),
            modifier = Modifier.weight(1f),
        )
    }
}

/** Single-line title truncated with an ellipsis when it overflows, exactly
 *  like a regular `TabRow`. */
@Composable
private fun FadeOutTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = ZenSidebar.TabTitle,
        color = zenSidebarTextColor(),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Small two-pane glyph used for the "unsplit" action. */
private val SplitRowGlyph: ImageVector
    get() = ImageVector.Builder(
        name = "SplitRowGlyph",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        // Left pane
        path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
            moveTo(4f, 7f)
            lineTo(11f, 7f)
            lineTo(11f, 17f)
            lineTo(4f, 17f)
            close()
        }
        // Right pane
        path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f) {
            moveTo(13f, 7f)
            lineTo(20f, 7f)
            lineTo(20f, 17f)
            lineTo(13f, 17f)
            close()
        }
    }.build()

/**
 * Native Material 3 Tab Row.
 * Interactive row with favicon, title, and long-press delete menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TabRow(
    tab: ZenSpaces.ZenTab,
    deletable: Boolean,
    modifier: Modifier = Modifier,
    deleting: Boolean = false,
    /** This row is being dragged: a tint marks it among the others. */
    highlighted: Boolean = false,
    /** Normal (unpinned) tabs never carry a `folderId`, so they rename but do not move. */
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    isNormalTab: Boolean = false,
    /** Null when the tab sits at the space root. Marked in the picker and not written. */
    currentFolderId: String? = null,
    spaceName: String = "",
    moveFolders: List<PinDestinationModel.FolderEntry> = emptyList(),
    onDelete: () -> Unit = {},
    onRename: (String) -> Unit = {},
    onMove: (String?) -> Unit = {},
    /** Pins a normal tab to its space root. Only offered when [isNormalTab]. */
    onPin: () -> Unit = {},
    /** Creates a folder around this tab; null hides the long-press action. */
    onNewFolder: ((String) -> Unit)? = null,
    /** Upward drag on the whole row, enabled only when set. */
    onDragStart: (() -> Unit)? = null,
    onDrag: ((Float) -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    onDragCancel: (() -> Unit)? = null,
    onOpenUrl: ((String, String?) -> Unit)? = null,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showMove by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    val deleteText = stringResource(R.string.tabs_delete)
    val renameText = stringResource(R.string.tabs_rename)
    val moveText = stringResource(R.string.tabs_move)
    val pinText = stringResource(R.string.tabs_pin)
    val upText = stringResource(R.string.tabs_move_up)
    val downText = stringResource(R.string.tabs_move_down)
    val newFolderText = stringResource(R.string.tabs_new_folder)
    val dragEnabled = onDragStart != null
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnDragCancel by rememberUpdatedState(onDragCancel)
    val moves = listOfNotNull(
        onMoveUp?.let { Triple(upText, Icons.Outlined.KeyboardArrowUp, it) },
        onMoveDown?.let { Triple(downText, Icons.Outlined.KeyboardArrowDown, it) },
    )
    val titleText = displayTitle(tab)
    val folderFallback = stringResource(R.string.tabs_folder)
    val rootFallback = stringResource(R.string.share_workspace)
    val moveDestinations = TabMove.destinations(spaceName, moveFolders, currentFolderId)
    val offersMove = TabMove.offersMove(renames = true, isNormalTab = isNormalTab) &&
        moveDestinations.any { !it.isCurrent }
    val source = remember { MutableInteractionSource() }
    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Surface(
        color = if (highlighted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
        } else {
            Color.Transparent
        },
        shape = RoundedCornerShape(ZenSidebar.RowRadius),
        modifier = modifier
            .padding(vertical = ZenSidebar.RowGap)
            .rowPressFeedback(source)
            .fillMaxWidth()
            .clip(RoundedCornerShape(ZenSidebar.RowRadius))
            .combinedClickable(
                interactionSource = source,
                indication = ripple(color = MaterialTheme.colorScheme.onSurface),
                onClick = {
                    Haptics.perform(context, Haptics.Kind.CLICK)
                    if (onOpenUrl != null) {
                        onOpenUrl(tab.url, tab.displayTitle)
                    } else {
                        openURLExternally(context, tab.url)
                    }
                },
                onLongClick = { menuOpen = true },
            )
            .then(
                if (dragEnabled) {
                    // The whole row drags, but only upward. Sideways pulls stay
                    // with the space pager, downward with the list scroll.
                    Modifier
                        // Inside the row's layer, so positions map to the screen
                        // and not to the moving row itself.
                        .onGloballyPositioned { rowCoords = it }
                        .pointerInput(Unit) {
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // Measure on the screen: the row moves under the finger,
                            // so row-local positions would feed back and judder.
                            fun onScreen(p: Offset): Offset =
                                rowCoords?.takeIf { it.isAttached }?.localToRoot(p) ?: p
                            var totalX = 0f
                            var totalY = 0f
                            var last = onScreen(down.position)
                            var decided = false
                            var dragging = false
                            var ended = false
                            try {
                                while (true) {
                                    val change = awaitPointerEvent().changes
                                        .firstOrNull { it.id == down.id } ?: break
                                    val position = onScreen(change.position)
                                    val dx = position.x - last.x
                                    val dy = position.y - last.y
                                    last = position
                                    totalX += dx
                                    totalY += dy
                                    if (!change.pressed) {
                                        if (dragging) {
                                            change.consume()
                                            ended = true
                                            currentOnDragEnd?.invoke()
                                        }
                                        break
                                    }
                                    if (!decided) {
                                        // A held finger opens the row menu instead.
                                        if (change.uptimeMillis - down.uptimeMillis >
                                            viewConfiguration.longPressTimeoutMillis
                                        ) break
                                        if (abs(totalX) > slop || abs(totalY) > slop) {
                                            decided = true
                                            if (totalY < 0f && abs(totalY) > abs(totalX) * 1.2f) {
                                                dragging = true
                                                Haptics.perform(context, Haptics.Kind.CONFIRM)
                                                currentOnDragStart?.invoke()
                                                change.consume()
                                                currentOnDrag?.invoke(totalY)
                                            } else {
                                                break
                                            }
                                        }
                                    } else if (dragging) {
                                        change.consume()
                                        currentOnDrag?.invoke(dy)
                                    }
                                }
                            } finally {
                                if (dragging && !ended) currentOnDragCancel?.invoke()
                            }
                        }
                    }
                } else {
                    Modifier
                },
            )
            .semantics {
                customActions = buildList {
                    if (TabPin.offersPin(isNormalTab)) add(CustomAccessibilityAction(pinText) { onPin(); true })
                    if (onNewFolder != null) add(CustomAccessibilityAction(newFolderText) { showNewFolder = true; true })
                    add(CustomAccessibilityAction(renameText) { showRename = true; true })
                    if (offersMove) add(CustomAccessibilityAction(moveText) { showMove = true; true })
                    if (deletable) add(CustomAccessibilityAction(deleteText) { onDelete(); true })
                    onMoveUp?.let { add(CustomAccessibilityAction(upText) { it(); true }) }
                    onMoveDown?.let { add(CustomAccessibilityAction(downText) { it(); true }) }
                }
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ZenSidebar.RowMinHeight)
                .padding(start = ZenSidebar.RowContentStart, end = ZenSidebar.RowContentEnd),
        ) {
            ZenTabIcon(tab = tab, size = ZenSidebar.TabIcon)

            Spacer(Modifier.width(ZenSidebar.IconGap))

            Text(
                text = titleText,
                style = ZenSidebar.TabTitle,
                color = zenSidebarTextColor(),
                maxLines = rowTitleMaxLines(),
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (deleting) {
                ZenLoadingIndicator(modifier = Modifier.size(16.dp))
            }
        }

        ZenMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
        ) {
            val offersPin = TabPin.offersPin(isNormalTab)
            val itemCount = (if (offersPin) 1 else 0) + 1 +
                (if (onNewFolder != null) 1 else 0) + (if (offersMove) 1 else 0) +
                (if (deletable) 1 else 0) + moves.size
            ZenMenuGroup(index = 0, count = 1) {
                var itemIndex = 0
                moves.forEach { (text, icon, move) ->
                    ZenMenuItem(
                        text = {
                            Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        },
                        leadingIcon = {
                            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            menuOpen = false
                            move()
                        },
                        index = itemIndex++,
                        count = itemCount,
                    )
                }
                if (offersPin) {
                    ZenMenuItem(
                        text = {
                            Text(
                                pinText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.PushPin,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onPin()
                        },
                        index = itemIndex++,
                        count = itemCount,
                    )
                }
                ZenMenuItem(
                    text = {
                        Text(
                            renameText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        menuOpen = false
                        showRename = true
                    },
                    index = itemIndex++,
                    count = itemCount,
                )
                if (offersMove) {
                    ZenMenuItem(
                        text = {
                            Text(
                                moveText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.DriveFileMove,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            showMove = true
                        },
                        index = itemIndex++,
                        count = itemCount,
                    )
                }
                if (onNewFolder != null) {
                    ZenMenuItem(
                        text = {
                            Text(
                                newFolderText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.CreateNewFolder,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            showNewFolder = true
                        },
                        index = itemIndex++,
                        count = itemCount,
                    )
                }
                if (deletable) {
                    ZenMenuItem(
                        text = {
                            Text(
                                deleteText,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                        index = itemIndex,
                        count = itemCount,
                        colors = zenMenuItemColors(
                            textColor = MaterialTheme.colorScheme.error,
                            iconColor = MaterialTheme.colorScheme.error,
                        ),
                    )
                }
            }
        }
    }

    if (showNewFolder && onNewFolder != null) {
        NewFolderDialog(
            onDismiss = { showNewFolder = false },
            onConfirm = { value ->
                showNewFolder = false
                onNewFolder(value)
            },
        )
    }

    if (showRename) {
        RenameTabDialog(
            tab = tab,
            onDismiss = { showRename = false },
            onConfirm = { value ->
                showRename = false
                onRename(value)
            },
        )
    }

    if (showMove) {
        MoveTabDialog(
            destinations = moveDestinations,
            currentFolderId = currentFolderId,
            folderFallback = folderFallback,
            rootFallback = rootFallback,
            onDismiss = { showMove = false },
            onConfirm = { folderId ->
                showMove = false
                if (TabMove.shouldWrite(currentFolderId, folderId)) onMove(folderId)
            },
        )
    }
}

@Composable
internal fun RenameTabDialog(
    tab: ZenSpaces.ZenTab,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var draft by remember { mutableStateOf(renameSeed(tab)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tabs_rename_title)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(stringResource(R.string.tabs_rename_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(draft) },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.tabs_rename))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
private fun NewFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val fallback = stringResource(R.string.tabs_new_folder_default)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tabs_new_folder_title)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(stringResource(R.string.tabs_new_folder_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(draft.trim().ifEmpty { fallback }) },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.tabs_new_folder))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}

@Composable
private fun MoveTabDialog(
    destinations: List<TabMove.Destination>,
    currentFolderId: String?,
    folderFallback: String,
    rootFallback: String,
    onDismiss: () -> Unit,
    onConfirm: (String?) -> Unit,
) {
    var selected by remember { mutableStateOf(TabMove.normalize(currentFolderId)) }
    val canConfirm = TabMove.shouldWrite(currentFolderId, selected)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tabs_move_title)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                for (destination in destinations) {
                    val trimmed = destination.name.trim()
                    val name = when {
                        trimmed.isNotEmpty() -> trimmed
                        destination.folderId == null -> rootFallback
                        else -> folderFallback
                    }
                    ListItem(
                        selected = TabMove.samePlace(selected, destination.folderId),
                        onClick = { selected = destination.folderId },
                        modifier = Modifier.padding(start = (destination.depth * 16).dp),
                        leadingContent = {
                            RadioButton(
                                selected = TabMove.samePlace(selected, destination.folderId),
                                onClick = null,
                            )
                        },
                        colors = zenListItemColors(),
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canConfirm,
                onClick = { if (canConfirm) onConfirm(TabMove.normalize(selected)) },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.tabs_move_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}
