package sleepy.haven.browser.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.motion.DampingFolderBody
import sleepy.haven.browser.ui.motion.StiffnessFolderBody
import sleepy.haven.browser.ui.theme.ZenSidebar
import sleepy.haven.browser.ui.theme.zenSidebarTextColor
import sleepy.haven.browser.ui.theme.rowPressFeedback
import sleepy.haven.browser.ui.theme.rowTitleMaxLines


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
) {
    val fallbackName = stringResource(R.string.tabs_folder)
    var isExpanded by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }

    Column(modifier) {
        Box(Modifier.fillMaxWidth()) {
            Surface(
                onClick = { isExpanded = !isExpanded },
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(ZenSidebar.RowRadius),
                interactionSource = source,
                modifier = Modifier
                    .padding(vertical = ZenSidebar.RowGap)
                    .fillMaxWidth()
                    .rowPressFeedback(source),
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
                children.forEach { child ->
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
                            )
                        } else {
                            val tab = child as ZenSpaces.ZenTab
                            TabRow(
                                tab = tab,
                                deletable = true,
                                modifier = Modifier.fillMaxWidth(),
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
            }
        }
    }
}
