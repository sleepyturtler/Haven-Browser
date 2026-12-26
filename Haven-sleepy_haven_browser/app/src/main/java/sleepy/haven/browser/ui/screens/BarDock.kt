package sleepy.haven.browser.ui.screens

import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.outlined.Computer
import sleepy.haven.browser.util.rememberHaptic
import sleepy.haven.browser.util.Haptic
import sleepy.haven.browser.ui.theme.ZenLayout
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Check
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.ui.sheets.icon
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.liftBorder
import sleepy.haven.browser.ui.theme.rowPressFeedback

// MARK: - Dock

/** The phone is turned on its side: the dock stands on the right edge. */
@Composable
internal fun sideways(): Boolean =
    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

/** Three controls in a row, or in a column with the first at the bottom, where the turned phone has it. */
@Composable
private fun DockLine(
    modifier: Modifier,
    vertical: Boolean,
    first: @Composable () -> Unit,
    middle: @Composable () -> Unit,
    last: @Composable () -> Unit,
) {
    if (vertical) {
        Column(modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            last()
            Spacer(Modifier.weight(1f))
            middle()
            Spacer(Modifier.weight(1f))
            first()
        }
    } else {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            first()
            Spacer(Modifier.weight(1f))
            middle()
            Spacer(Modifier.weight(1f))
            last()
        }
    }
}

@Composable
internal fun Dock(
    modifier: Modifier = Modifier,
    menuOpen: Boolean,
    ink: Color,
    pageCount: Int,
    newTabPageOpen: Boolean,
    onOpenPages: () -> Unit,
    onNewPage: () -> Unit,
    onToggleMenu: () -> Unit,
    vertical: Boolean = sideways(),
) {
    val zen = LocalZenColors.current
    val pagesDescription = pluralStringResource(R.plurals.browser_page_count, pageCount, pageCount)
    val haptic = rememberHaptic()
    DockLine(
        modifier = modifier.padding(horizontal = DockInset, vertical = if (vertical) DockInset else 0.dp),
        vertical = vertical,
        first = {
            Surface(
                onClick = { haptic.click(); onOpenPages() },
                modifier = Modifier
                    .size(DockSide)
                    .semantics { contentDescription = pagesDescription },
                shape = DockShape,
                color = zen.lift,
                border = liftBorder(),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    PageCountBadge(count = pageCount, color = ink.copy(alpha = 0.8f))
                }
            }
        },
        middle = { NewTabButton(ink, newTabPageOpen, vertical, onNewPage) },
        last = {
            DockButton(
                icon = Icons.Outlined.MoreHoriz,
                description = stringResource(if (menuOpen) R.string.browser_close_menu else R.string.browser_more),
                tint = ink,
                onClick = onToggleMenu,
            )
        },
    )
}

@Composable
private fun NewTabButton(ink: Color, newTabPageOpen: Boolean, vertical: Boolean, onClick: () -> Unit) {
    DockButton(
        icon = if (newTabPageOpen) Icons.Outlined.Close else Icons.Outlined.Add,
        description = stringResource(if (newTabPageOpen) R.string.common_close else R.string.kept_new_page),
        tint = ink,
        width = if (vertical) CloseHeight else CloseWidth,
        height = if (vertical) CloseWidth else CloseHeight,
        onClick = onClick,
    )
}

/**
 * The tabs view's controls: spaces, a new page, and settings. A long press
 * on the plus closes everything.
 */
@Composable
internal fun OverviewDock(
    newTabPageOpen: Boolean,
    onNewPage: () -> Unit,
    /** Hidden when there are no desktop tabs to show: the plus stays centred. */
    showSpacesButton: Boolean = true,
    /** No Zen spaces: the button stands for the Firefox computers. */
    computersOnly: Boolean = false,
    syncing: Boolean = false,
    onToggleSpaces: () -> Unit,
    onPlusLongPress: () -> Unit,
    onOpenSettings: () -> Unit,
    plusMenu: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    val navigationInset = dockNavigationInset()

    var showSyncDone by remember { mutableStateOf(false) }
    var previousSyncing by remember { mutableStateOf(false) }

    LaunchedEffect(syncing) {
        if (previousSyncing && !syncing) {
            showSyncDone = true
            delay(3000L)
            showSyncDone = false
        }
        previousSyncing = syncing
    }

    val spacesIcon = when {
        syncing -> Icons.Outlined.Sync
        showSyncDone -> Icons.Outlined.Check
        else -> Icons.Outlined.GridView
    }

    val vertical = sideways()
    DockLine(
        modifier = if (vertical) {
            modifier
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(8.dp)
        } else {
            modifier
                // The same column as the browser bar on a wide screen.
                .widthIn(max = ZenLayout.MaxContentWidth + 32.dp)
                .padding(
                    start = 16.dp + DockInset,
                    end = 16.dp + DockInset,
                    bottom = barBottomGap(navigationInset) + RowGap,
                )
        },
        vertical = vertical,
        first = {
            if (showSpacesButton) {
                DockButton(
                    icon = if (computersOnly) Icons.Outlined.Computer else spacesIcon,
                    description = stringResource(R.string.arc_spaces_button),
                    tint = zen.ink,
                    onClick = onToggleSpaces,
                )
            } else {
                Spacer(Modifier.size(DockSide))
            }
        },
        middle = {
            Box {
                DockButton(
                    icon = if (newTabPageOpen) Icons.Outlined.Close else Icons.Outlined.Add,
                    description = stringResource(if (newTabPageOpen) R.string.common_close else R.string.kept_new_page),
                    tint = zen.ink,
                    width = if (vertical) CloseHeight else CloseWidth,
                    height = if (vertical) CloseWidth else CloseHeight,
                    onLongClick = onPlusLongPress,
                    // The same label the custom action carries: a long press is
                    // invisible to TalkBack, so the action has to be listed.
                    onLongClickLabel = stringResource(R.string.kept_close_all_label),
                    onClick = onNewPage,
                )
                plusMenu()
            }
        },
        last = {
            DockButton(
                icon = Icons.Outlined.Settings,
                description = stringResource(R.string.arc_settings),
                tint = zen.ink,
                onClick = onOpenSettings,
            )
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockButton(
    icon: ImageVector,
    description: String,
    tint: Color,
    width: Dp = DockSide,
    height: Dp = DockSide,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
) {
    val zen = LocalZenColors.current
    val haptic = rememberHaptic()
    val content: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint.copy(alpha = 0.8f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
    if (onLongClick == null) {
        // A native Material surface: the theme's ripple and press motion.
        Surface(
            onClick = { haptic.click(); onClick() },
            modifier = Modifier.size(width, height),
            shape = DockShape,
            color = zen.lift,
            border = liftBorder(),
            content = content,
        )
    } else {
        // The overview's plus also has a long press, which a Material surface
        // does not expose: the same look with the theme's press and ripple.
        val source = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(width, height)
                .rowPressFeedback(source)
                .clip(DockShape)
                .background(zen.lift)
                .border(liftBorder(), DockShape)
                .combinedClickable(
                    interactionSource = source,
                    indication = ripple(color = zen.ink),
                    onClick = { haptic.click(); onClick() },
                    onLongClick = { haptic.confirm(); onLongClick() },
                    onLongClickLabel = onLongClickLabel,
                )
                // TalkBack only finds a long press by holding the finger
                // down. The same action as its own entry makes it reachable
                // from the actions list as well.
                .then(
                    if (onLongClickLabel != null) {
                        Modifier.semantics {
                            customActions = listOf(
                                CustomAccessibilityAction(onLongClickLabel) {
                                    onLongClick()
                                    true
                                },
                            )
                        }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
