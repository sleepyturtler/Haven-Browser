package sleepy.haven.browser.ui.screens

import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import sleepy.haven.browser.util.rememberHaptic
import sleepy.haven.browser.util.Haptic
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.SitePermission
import sleepy.haven.browser.data.SitePermissionChoice
import sleepy.haven.browser.data.SitePermissionStore
import sleepy.haven.browser.data.BlockCategory
import sleepy.haven.browser.data.ContentBlockingSettings
import sleepy.haven.browser.data.blockingSiteKey
import sleepy.haven.browser.ui.browser.BlockingCard
import sleepy.haven.browser.ui.browser.MiniBrowserZoom
import sleepy.haven.browser.ui.sheets.icon
import sleepy.haven.browser.ui.sheets.title
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuCheck
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuGroupGap
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.theme.ZenSelectableMenuItem
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.ui.theme.liftBorder

/**
 * The menu's second page: the site's own blocking switches, in the same
 * Expressive menu groups as the tools page. Its first row goes back, so the
 * sub-page reads as one step inside the menu instead of a sheet on top of it.
 * A switch that is off in Settings stays off here, with a note saying so.
 */
@Composable
internal fun SiteSettingsMenuPage(
    host: String,
    settings: ContentBlockingSettings,
    onBack: () -> Unit,
    onChange: (BlockCategory, Boolean) -> Unit,
    permissions: SitePermissionStore,
) {
    val zen = LocalZenColors.current
    val site = blockingSiteKey(host)
    // Header, the site's switches, the site's permissions.
    val groupCount = 3

    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        ZenMenuGroup(index = 0, count = groupCount) {
            ZenMenuItem(
                text = { Text(stringResource(R.string.browser_site_settings)) },
                onClick = onBack,
                index = 0,
                count = 1,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.browser_back),
                    )
                },
                supportingText = { Text(site) },
            )
        }

        ZenMenuGroupGap()

        ZenMenuGroup(index = 1, count = groupCount) {
            BlockCategory.entries.forEachIndexed { index, category ->
                SiteBlockingItem(
                    category = category,
                    host = host,
                    settings = settings,
                    onChange = onChange,
                    index = index,
                    count = BlockCategory.entries.size,
                )
            }
        }

        ZenMenuGroupGap()

        ZenMenuGroup(index = 2, count = groupCount) {
            SitePermissionRows(host, permissions)
        }

        Text(
            text = stringResource(R.string.site_settings_footer, site),
            style = ZenType.rounded(13, FontWeight.Normal),
            color = zen.ink.copy(alpha = 0.6f),
            // Inset from the card's rounded bottom, so the last line clears the curve.
            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = RowGap, bottom = 8.dp),
        )
    }
}

/** What the site may ask for. Ask lets the site's question come back. */
@Composable
private fun SitePermissionRows(host: String, store: SitePermissionStore) {
    val choices by store.choices.collectAsState()
    val count = SitePermission.entries.size
    SitePermission.entries.forEachIndexed { index, kind ->
        // Read through the collected map, so a change redraws the row.
        val current = choices.let { store.choice(kind, host) }
        var expanded by remember { mutableStateOf(false) }
        ZenMenuItem(
            text = { Text(stringResource(kind.title)) },
            onClick = { expanded = true },
            index = index,
            count = count,
            leadingIcon = { Icon(kind.icon, contentDescription = null) },
            trailingContent = {
                // Anchored to the value, the way the chooser sits on its row.
                Box {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(choiceTitle(current)))
                        Icon(
                            imageVector = Icons.Outlined.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    ZenMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        val options = listOf(null, SitePermissionChoice.ALLOW, SitePermissionChoice.BLOCK)
                        ZenMenuGroup(index = 0, count = 1) {
                            options.forEachIndexed { optionIndex, choice ->
                                ZenSelectableMenuItem(
                                    selected = choice == current,
                                    onClick = {
                                        expanded = false
                                        store.set(choice, listOf(kind), host)
                                    },
                                    text = { Text(stringResource(choiceTitle(choice))) },
                                    index = optionIndex,
                                    count = options.size,
                                    selectedLeadingIcon = { ZenMenuCheck() },
                                )
                            }
                        }
                    }
                }
            },
        )
    }
}

private fun choiceTitle(choice: SitePermissionChoice?): Int = when (choice) {
    SitePermissionChoice.ALLOW -> R.string.site_permission_allow
    SitePermissionChoice.BLOCK -> R.string.site_permission_block
    null -> R.string.site_permission_ask
}

private val SitePermission.title: Int
    get() = when (this) {
        SitePermission.CAMERA -> R.string.site_permission_camera
        SitePermission.MICROPHONE -> R.string.site_permission_microphone
        SitePermission.LOCATION -> R.string.site_permission_location
        SitePermission.NOTIFICATIONS -> R.string.site_permission_notifications
    }

private val SitePermission.icon: ImageVector
    get() = when (this) {
        SitePermission.CAMERA -> Icons.Outlined.PhotoCamera
        SitePermission.MICROPHONE -> Icons.Outlined.Mic
        SitePermission.LOCATION -> Icons.Outlined.LocationOn
        SitePermission.NOTIFICATIONS -> Icons.Outlined.Notifications
    }

/** One site switch, as a menu item with the native switch on its right. */
@Composable
private fun SiteBlockingItem(
    category: BlockCategory,
    host: String,
    settings: ContentBlockingSettings,
    onChange: (BlockCategory, Boolean) -> Unit,
    index: Int,
    count: Int,
) {
    val enabled = settings.isOn(category)
    val on = settings.isOn(category, host)
    ZenMenuItem(
        text = { Text(stringResource(category.title)) },
        onClick = { onChange(category, !on) },
        index = index,
        count = count,
        leadingIcon = { Icon(category.icon, contentDescription = null) },
        supportingText = if (!enabled) {
            ({ Text(stringResource(R.string.blocking_off_in_settings)) })
        } else {
            null
        },
        trailingContent = {
            Switch(
                checked = on,
                onCheckedChange = { onChange(category, it) },
                enabled = enabled,
            )
        },
        enabled = enabled,
    )
}

@Composable
internal fun BlockingFooter(
    card: BlockingCard,
    onCardClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    val (icon, title, detail) = when (card) {
        is BlockingCard.Blocked -> Triple(
            Icons.Outlined.Shield,
            pluralStringResource(R.plurals.blocking_card_blocked, card.count, card.count),
            stringResource(R.string.browser_blocking_help),
        )
        BlockingCard.ShowingOriginal -> Triple(
            Icons.Outlined.Restore,
            stringResource(R.string.blocking_card_original),
            stringResource(R.string.blocking_card_block_again),
        )
        is BlockingCard.OffForSite -> Triple(
            Icons.Outlined.Tune,
            stringResource(R.string.blocking_card_off_for_site, card.site),
            stringResource(R.string.blocking_card_open_site_settings),
        )
        BlockingCard.Hidden -> return
    }
    val onDetailClick = if (card is BlockingCard.ShowingOriginal) onCardClick else onSettingsClick

    Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(-4.dp)) {
        Surface(
            onClick = onCardClick,
            color = Color.Transparent,
            shape = RoundedCornerShape(16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Surface(
            onClick = onDetailClick,
            color = Color.Transparent,
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(
                text = detail,
                modifier = Modifier.padding(start = 52.dp, end = 12.dp, top = 0.dp, bottom = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Minus, the readout that resets, plus: the menu's one inline control. */
@Composable
internal fun ZoomControls(
    zoom: Float,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onReset: () -> Unit,
) {
    val zen = LocalZenColors.current
    val resetLabel = stringResource(R.string.browser_zoom_reset)
    val canReset = MiniBrowserZoom.canReset(zoom)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ZoomStep(
            icon = Icons.Outlined.Remove,
            description = stringResource(R.string.browser_zoom_out),
            enabled = MiniBrowserZoom.canZoomOut(zoom),
            onClick = onZoomOut,
        )
        // The readout is the reset: same gesture as a browser's zoom
        // percentage, and it keeps the row to one control.
        Surface(
            onClick = onReset,
            enabled = canReset,
            shape = CircleShape,
            color = Color.Transparent,
            modifier = Modifier
                .width(56.dp)
                .height(40.dp)
                // At 100% the readout is plain text and announces itself;
                // zoomed, it is the reset button.
                .semantics {
                    if (canReset) contentDescription = resetLabel
                },
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = MiniBrowserZoom.percentLabel(zoom),
                    style = ZenType.rounded(15, FontWeight.SemiBold),
                    color = zen.ink,
                    textAlign = TextAlign.Center,
                    softWrap = false,
                )
            }
        }
        ZoomStep(
            icon = Icons.Outlined.Add,
            description = stringResource(R.string.browser_zoom_in),
            enabled = MiniBrowserZoom.canZoomIn(zoom),
            onClick = onZoomIn,
        )
    }
}

/** One zoom step: a tonal Material icon button. */
@Composable
private fun ZoomStep(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val zen = LocalZenColors.current
    IconButton(
        onClick = onClick,
        enabled = enabled,
        shapes = IconButtonDefaults.shapes(shape = CircleShape),
        modifier = Modifier.size(40.dp),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = zen.lift,
            contentColor = zen.ink.copy(alpha = 0.9f),
            disabledContainerColor = zen.lift,
            disabledContentColor = zen.ink.copy(alpha = 0.3f),
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
internal fun RowScope.MenuTile(
    icon: ImageVector,
    title: String,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
    isSelected: Boolean = false,
    isFirst: Boolean = false,
    isLast: Boolean = false,
) {
    val zen = LocalZenColors.current
    val haptic = rememberHaptic()
    val shape = when {
        isFirst && isLast -> RoundedCornerShape(16.dp)
        isFirst -> RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
        isLast -> RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
        else -> RoundedCornerShape(0.dp)
    }
    Surface(
        onClick = { haptic.click(); onClick() },
        enabled = enabled,
        modifier = Modifier
            .weight(1f)
            .height(TileHeight),
        shape = shape,
        color = if (isSelected) {
            zen.coral.copy(alpha = if (zen.isDark) 0.18f else 0.12f)
        } else {
            zen.lift
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.height(6.dp))
            // Five tiles share the row, so a tile's label is set small and stays
            // on one line, whatever text size the phone is set to.
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = minOf(density.fontScale, 1f)),
            ) {
                Text(
                    text = title,
                    style = ZenType.rounded(10, FontWeight.SemiBold),
                    color = tint,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 3.dp),
                )
            }
        }
    }
}

@Composable
internal fun SiteIcon(effectiveUrl: String, pageFailed: Boolean = false) {
    val zen = LocalZenColors.current
    val icon = when {
        effectiveUrl.isEmpty() -> Icons.Outlined.Search
        // An insecure page must not wear the padlock a trusted one does.
        effectiveUrl.startsWith("http://") -> Icons.Outlined.LockOpen
        // A failed load (a bad certificate among them) made no trusted
        // connection, so it gets no closed padlock either.
        effectiveUrl.startsWith("https://") && !pageFailed -> Icons.Outlined.Lock
        else -> Icons.Outlined.Language
    }
    // The padlock is the only sign a page is encrypted, so it has to say so:
    // the clickable row around it merges its children, and the description is
    // read with the page's name. A search or a plain address says nothing
    // about a connection and stays silent.
    val description = when {
        pageFailed -> null
        effectiveUrl.startsWith("https://") -> stringResource(R.string.browser_connection_secure)
        effectiveUrl.startsWith("http://") -> stringResource(R.string.browser_connection_insecure)
        else -> null
    }
    Icon(
        imageVector = icon,
        contentDescription = description,
        tint = zen.ink.copy(alpha = 0.7f),
        modifier = Modifier.size(18.dp),
    )
}
