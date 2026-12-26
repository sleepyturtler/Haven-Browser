package sleepy.haven.browser.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.motion.DampingFolderBody
import sleepy.haven.browser.ui.motion.StiffnessFolderBody
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.theme.ZenSidebar
import sleepy.haven.browser.ui.theme.zenSidebarTextColor
import sleepy.haven.browser.ui.theme.rowPressFeedback
import sleepy.haven.browser.ui.theme.rowTitleMaxLines
import sleepy.haven.browser.ui.theme.zenMenuItemColors


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderBlock(
    folder: ZenSpaces.ZenFolder,
    onDeleteTab: (String) -> Unit,
    onRenameTab: (String, String) -> Unit = { _, _ -> },
    onMoveTab: (String, String?) -> Unit = { _, _ -> },
    spaceName: String = "",
    moveFolders: List<PinDestinationModel.FolderEntry> = emptyList(),
    onOpenUrl: ((String, String?) -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** The space's folder colour; see [folderAccentFor]. Null draws the neutral folder. */
    accent: androidx.compose.ui.graphics.Color? = null,
    /** A dragged tab is over this folder: a tinted row says it can be dropped here. */
    highlighted: Boolean = false,
    /** Long-press menu: rename this folder to a new name. */
    onRenameFolder: ((String, String) -> Unit)? = null,
    /** Long-press menu: remove the folder and move its contents up one level. */
    onUnpackFolder: ((String) -> Unit)? = null,
    /** Long-press menu: delete the folder and the tabs inside it. */
    onDeleteFolder: ((String) -> Unit)? = null,
    drag: FolderDrag? = null,
) {
    val hooks = drag?.folderHooks?.invoke(folder.id)
    val headPlace = drag?.place?.invoke("head:${folder.id}") ?: Modifier
    val blockPlace = drag?.place?.invoke(folder.id) ?: Modifier
    val fallbackName = stringResource(R.string.tabs_folder)
    var isExpanded by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    val renameText = stringResource(R.string.tabs_folder_rename)
    val unpackText = stringResource(R.string.tabs_folder_unpack)
    val deleteText = stringResource(R.string.tabs_folder_delete)

    Column(modifier.then(blockPlace)) {
        Box(Modifier.fillMaxWidth().then(headPlace)) {
            Surface(
                color = when {
                    highlighted || drag?.highlightId == folder.id -> (accent ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.22f)
                    else -> Color.Transparent
                },
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(ZenSidebar.RowRadius),
                modifier = Modifier
                    .padding(vertical = ZenSidebar.RowGap)
                    .fillMaxWidth()
                    .rowPressFeedback(source)
                    .clip(RoundedCornerShape(ZenSidebar.RowRadius))
                    .combinedClickable(
                        interactionSource = source,
                        indication = ripple(color = MaterialTheme.colorScheme.onSurface),
                        onClick = { isExpanded = !isExpanded },
                        onLongClick = if (hooks != null) null else ({ menuOpen = true }),
                    )
                    .then(
                        if (hooks != null) {
                            Modifier.holdToDrag(
                                onHold = { menuOpen = true },
                                onStart = hooks.onStart,
                                onDrag = hooks.onDrag,
                                onEnd = hooks.onEnd,
                                onCancel = hooks.onCancel,
                            )
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = ZenSidebar.RowMinHeight)
                        .padding(end = ZenSidebar.RowContentEnd),
                ) {
                    // The folder glyph is drawn over this space, centred where a tab's icon is.
                    Spacer(Modifier.width(ZenSidebar.TitleStart))
                    Text(
                        text = folder.name.ifEmpty { fallbackName },
                        style = ZenSidebar.FolderName,
                        color = zenSidebarTextColor(),
                        maxLines = rowTitleMaxLines(),
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            ZenMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                val itemCount = (if (onRenameFolder != null) 1 else 0) +
                    (if (onUnpackFolder != null) 1 else 0) +
                    (if (onDeleteFolder != null) 1 else 0)
                if (itemCount > 0) {
                    ZenMenuGroup(index = 0, count = 1) {
                        var itemIndex = 0
                        if (onRenameFolder != null) {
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
                        }
                        if (onUnpackFolder != null) {
                            ZenMenuItem(
                                text = {
                                    Text(
                                        unpackText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.FolderOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onUnpackFolder(folder.id)
                                },
                                index = itemIndex++,
                                count = itemCount,
                            )
                        }
                        if (onDeleteFolder != null) {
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
                                    showDelete = true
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
            ZenFolderSidebarIcon(
                isExpanded = isExpanded,
                userIcon = folder.icon,
                accent = accent,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = ZenSidebar.RowContentStart + ZenSidebar.TabIcon / 2 - FolderIconBox / 2),
            )
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = fadeIn(spring(dampingRatio = DampingFolderBody, stiffness = StiffnessFolderBody)) +
                expandVertically(spring(dampingRatio = DampingFolderBody, stiffness = StiffnessFolderBody)),
            exit = fadeOut(spring(dampingRatio = DampingFolderBody, stiffness = StiffnessFolderBody)) +
                shrinkVertically(spring(dampingRatio = DampingFolderBody, stiffness = StiffnessFolderBody)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = ZenSidebar.NestIndent),
            ) {
                // Zen's own order; anything it does not list goes after, as before.
                val children: List<Any> = remember(folder) {
                    val rank = folder.order.withIndex().associate { (i, id) -> id to i }
                    (folder.subfolders.orEmpty() + folder.tabs).sortedBy {
                        val id = if (it is ZenSpaces.ZenFolder) it.id else (it as ZenSpaces.ZenTab).id
                        rank[id] ?: Int.MAX_VALUE
                    }
                }
                val showSlot = drag != null && drag.slotFolderId == folder.id
                var place = 0
                children.forEach { child ->
                    val childId = if (child is ZenSpaces.ZenFolder) child.id else (child as ZenSpaces.ZenTab).id
                    if (childId != drag?.heldId) {
                        if (showSlot && place == drag?.slotIndex) drag?.slot?.invoke()
                        place++
                    }
                    key(if (child is ZenSpaces.ZenFolder) child.id else (child as ZenSpaces.ZenTab).id) {
                        if (child is ZenSpaces.ZenFolder) {
                            FolderBlock(
                                folder = child,
                                onDeleteTab = onDeleteTab,
                                onRenameTab = onRenameTab,
                                onMoveTab = onMoveTab,
                                spaceName = spaceName,
                                moveFolders = moveFolders,
                                onOpenUrl = onOpenUrl,
                                modifier = Modifier.fillMaxWidth(),
                                accent = accent,
                                onRenameFolder = onRenameFolder,
                                onUnpackFolder = onUnpackFolder,
                                onDeleteFolder = onDeleteFolder,
                                drag = drag,
                            )
                        } else {
                            val tab = child as ZenSpaces.ZenTab
                            val tabHooks = drag?.tabHooks?.invoke(tab.id, folder.id)
                            TabRow(
                                tab = tab,
                                deletable = true,
                                modifier = Modifier.fillMaxWidth().then(drag?.place?.invoke(tab.id) ?: Modifier),
                                onDragStart = tabHooks?.onStart,
                                onDrag = tabHooks?.onDrag,
                                onDragEnd = tabHooks?.onEnd,
                                onDragCancel = tabHooks?.onCancel,
                                currentFolderId = folder.id,
                                spaceName = spaceName,
                                moveFolders = moveFolders,
                                onDelete = { onDeleteTab(tab.id) },
                                onRename = { label -> onRenameTab(tab.id, label) },
                                onMove = { folderId -> onMoveTab(tab.id, folderId) },
                                onOpenUrl = onOpenUrl,
                            )
                        }
                    }
                }
                if (showSlot && (drag?.slotIndex ?: 0) >= place) drag?.slot?.invoke()
            }
        }
    }

    if (showRename && onRenameFolder != null) {
        RenameFolderDialog(
            initial = folder.name.ifEmpty { fallbackName },
            onDismiss = { showRename = false },
            onConfirm = { value ->
                showRename = false
                onRenameFolder(folder.id, value)
            },
        )
    }

    if (showDelete && onDeleteFolder != null) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.tabs_folder_delete_title)) },
            text = { Text(stringResource(R.string.tabs_folder_delete_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDelete = false
                        onDeleteFolder(folder.id)
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(
                        stringResource(R.string.tabs_folder_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun RenameFolderDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    val fallback = stringResource(R.string.tabs_new_folder_default)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tabs_folder_rename_title)) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(stringResource(R.string.tabs_folder_rename_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(draft.trim().ifEmpty { fallback }) },
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.tabs_folder_rename_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
}
