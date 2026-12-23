package sleepy.haven.browser.ui.theme

import sleepy.haven.browser.util.rememberHaptic
import sleepy.haven.browser.util.Haptic
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuItemColors
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.SelectableMenuItemColors
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp

/**
 * The Expressive Material 3 menu, in the app's colors.
 *
 * A menu is a popup of one or more rounded groups ([ZenMenuGroup]); items
 * morph their corners as the finger moves between them. Items come in two
 * flavours: [ZenMenuItem] for actions and [ZenSelectableMenuItem] for a
 * single-choice list, where the current row shows a checkmark. Call sites pass
 * the item's [index] and the group's item count so the corners round off at
 * the top and bottom edges of the group.
 */

/** The popup itself: the stock Material dropdown, with no styling of its own. */
@Composable
internal fun ZenMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        // Material's own rounded group shape; the plain dropdown default is nearly square.
        shape = MenuDefaults.groupShape(index = 0, count = 1).shape,
    ) {
        CompositionLocalProvider(LocalInPopupMenu provides true) {
            Column(content = content)
        }
    }
}

/** True inside a [ZenMenu] popup, where groups are plain and the popup stays stock. */
private val LocalInPopupMenu = compositionLocalOf { false }

/**
 * One rounded group inside [ZenMenu]. [index] of [count] decides whether the
 * group rounds off at both ends or joins the next group, the same way the
 * items inside it do.
 */
@Composable
internal fun ZenMenuGroup(
    index: Int,
    count: Int,
    border: androidx.compose.foundation.BorderStroke? = null,
    transparent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val zen = LocalZenColors.current
    if (transparent || LocalInPopupMenu.current) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    } else {
        Surface(
            shape = MenuDefaults.groupShape(index, count).shape,
            color = zen.lift,
            shadowElevation = 0.dp,
            border = border,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    }
}

/** Gap between two [ZenMenuGroup]s: the Expressive segment gap. */
@Composable
internal fun ZenMenuGroupGap() {
    if (LocalInPopupMenu.current) {
        HorizontalDivider()
    } else {
        Spacer(Modifier.height(MenuDefaults.GroupSpacing))
    }
}

/** An action row: the stock Material menu item. [index] and [count] are kept for callers. */
@Composable
internal fun ZenMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors = MenuDefaults.itemColors(),
) {
    val haptic = rememberHaptic()
    DropdownMenuItem(
        onClick = { haptic.tick(); onClick() },
        text = text,
        // Material's own item shape for this row's place in its group.
        shape = MenuDefaults.itemShape(index = index, count = count).shape,
        modifier = modifier,
        leadingIcon = leadingIcon,
        trailingContent = trailingContent,
        supportingText = supportingText,
        enabled = enabled,
        colors = colors,
    )
}

/**
 * A row in a single-choice list: the stock Material selectable menu item with
 * its default colours. A checkmark marks the chosen row.
 */
@Composable
internal fun ZenSelectableMenuItem(
    selected: Boolean,
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    selectedLeadingIcon: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
    colors: SelectableMenuItemColors = MenuDefaults.selectableItemColors(),
) {
    val haptic = rememberHaptic()
    SelectableDropdownMenuItem(
        selected = selected,
        onClick = { haptic.tick(); onClick() },
        text = text,
        shapes = MenuDefaults.itemShape(index = index, count = count),
        modifier = modifier,
        leadingIcon = leadingIcon,
        selectedLeadingIcon = selectedLeadingIcon,
        trailingContent = trailingContent,
        enabled = enabled,
        colors = colors,
    )
}

/** The checkmark a selected row in a [ZenSelectableMenuItem] list shows. */
@Composable
internal fun ZenMenuCheck() {
    Icon(
        imageVector = Icons.Outlined.Check,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
    )
}

/**
 * Colors for [ZenMenuItem]. Pass [textColor] and [iconColor] for a destructive
 * or accented row; the defaults are the app's ink and quiet ink.
 */
@Composable
internal fun zenMenuItemColors(
    textColor: Color = Color.Unspecified,
    iconColor: Color = Color.Unspecified,
): MenuItemColors =
    MenuDefaults.itemColors(
        textColor = textColor,
        leadingIconColor = iconColor,
        trailingIconColor = iconColor,
    )
