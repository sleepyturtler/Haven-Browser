package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.util.rememberHaptic
import sleepy.haven.browser.util.Haptic
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.ReaderBackground
import sleepy.haven.browser.data.ReaderFont
import sleepy.haven.browser.data.ReaderMargins
import sleepy.haven.browser.data.ReaderSettings
import sleepy.haven.browser.data.ReaderSpacing
import sleepy.haven.browser.data.ReaderStyle
import sleepy.haven.browser.ui.browser.MiniBrowserViewModel
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenType

/**
 * What the 3-dot menu holds while the reader is open: the reader's own
 * options instead of the page's tools. Every change applies at once to the
 * article behind the menu and is kept for the next one.
 */
@Composable
internal fun ReaderMenu(
    viewModel: MiniBrowserViewModel,
    hasPage: Boolean,
    onCopyLink: () -> Unit,
    onShare: () -> Unit,
) {
    val zen = LocalZenColors.current
    val context = LocalContext.current
    remember { ReaderSettings.ensureLoaded(context) }
    val style by ReaderSettings.style.collectAsState()
    val dismissThreshold = with(LocalDensity.current) { 72.dp.toPx() }

    fun change(transform: (ReaderStyle) -> ReaderStyle) = ReaderSettings.update(context, transform)

    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = RowGap),
            shape = RoundedCornerShape(24.dp),
            color = zen.lift,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(start = 18.dp, end = 4.dp)
                    // Dragging the menu down closes it, as the page menu does.
                    .pointerInput(viewModel, dismissThreshold) {
                        var downwardDistance = 0f
                        detectVerticalDragGestures(
                            onDragStart = { downwardDistance = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                if (dragAmount > 0f || downwardDistance > 0f) {
                                    downwardDistance = (downwardDistance + dragAmount).coerceAtLeast(0f)
                                    change.consume()
                                }
                            },
                            onDragEnd = {
                                if (downwardDistance >= dismissThreshold) viewModel.collapseMenu()
                            },
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.reader_menu_title),
                    modifier = Modifier.weight(1f),
                    style = ZenType.rounded(15, FontWeight.SemiBold),
                    color = zen.ink,
                    maxLines = 1,
                )
                TextButton(
                    onClick = { ReaderSettings.reset(context) },
                    enabled = !style.isDefault,
                ) {
                    Text(stringResource(R.string.reader_reset))
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = RowGap),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            MenuTile(
                icon = Icons.Outlined.Close,
                title = stringResource(R.string.reader_exit),
                description = stringResource(R.string.reader_exit_description),
                tint = zen.ink,
                isFirst = true,
                onClick = {
                    viewModel.collapseMenu()
                    viewModel.closeReader()
                },
            )
            MenuTile(
                icon = Icons.Outlined.Link,
                title = stringResource(R.string.browser_copy_link),
                description = stringResource(R.string.browser_copy_link),
                tint = if (hasPage) zen.ink else zen.ink.copy(alpha = 0.38f),
                enabled = hasPage,
                onClick = onCopyLink,
            )
            MenuTile(
                icon = Icons.Outlined.Share,
                title = stringResource(R.string.browser_share),
                description = stringResource(R.string.browser_share),
                tint = if (hasPage) zen.ink else zen.ink.copy(alpha = 0.38f),
                enabled = hasPage,
                isLast = true,
                onClick = onShare,
            )
        }

        ZenMenuGroup(index = 0, count = 1) {
            ReaderOption(stringResource(R.string.reader_font)) {
                ReaderFont.entries.forEach { font ->
                    ReaderChoice(
                        selected = style.font == font,
                        label = stringResource(font.labelRes()),
                        fontFamily = font.family(),
                        modifier = Modifier.weight(1f),
                        onClick = { change { it.copy(font = font) } },
                    )
                }
            }
            ReaderDivider()
            ReaderOption(stringResource(R.string.reader_text_size)) {
                SizeStepper(
                    percent = style.sizePercent,
                    canShrink = style.canShrink,
                    canGrow = style.canGrow,
                    onShrink = { change { it.stepped(-1) } },
                    onGrow = { change { it.stepped(1) } },
                    onReset = { change { it.copy(sizePercent = ReaderStyle.DEFAULT_SIZE_PERCENT) } },
                )
            }
            ReaderDivider()
            ReaderOption(stringResource(R.string.reader_line_spacing)) {
                ReaderSpacing.entries.forEach { spacing ->
                    ReaderChoice(
                        selected = style.spacing == spacing,
                        label = stringResource(spacing.labelRes()),
                        modifier = Modifier.weight(1f),
                        onClick = { change { it.copy(spacing = spacing) } },
                    )
                }
            }
            ReaderDivider()
            ReaderOption(stringResource(R.string.reader_margins)) {
                ReaderMargins.entries.forEach { margins ->
                    ReaderChoice(
                        selected = style.margins == margins,
                        label = stringResource(margins.labelRes()),
                        modifier = Modifier.weight(1f),
                        onClick = { change { it.copy(margins = margins) } },
                    )
                }
            }
            ReaderDivider()
            ReaderOption(stringResource(R.string.reader_background)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ReaderBackground.entries.forEach { choice ->
                        BackgroundSwatch(
                            choice = choice,
                            selected = style.background == choice,
                            onClick = { change { it.copy(background = choice) } },
                        )
                    }
                }
            }
        }
    }
}

/** One option: its name over the controls that set it. */
@Composable
internal fun ReaderOption(label: String, controls: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val zen = LocalZenColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            text = label,
            style = ZenType.rounded(12, FontWeight.SemiBold),
            color = zen.ink.copy(alpha = 0.55f),
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = controls,
        )
    }
}

@Composable
internal fun ReaderDivider() {
    val zen = LocalZenColors.current
    androidx.compose.material3.HorizontalDivider(
        color = zen.ink.copy(alpha = 0.08f),
        thickness = 0.5.dp,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

/** One of a few exclusive choices. The chosen one is filled in the accent. */
@Composable
internal fun ReaderChoice(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily? = null,
) {
    val zen = LocalZenColors.current
    val haptic = rememberHaptic()
    Surface(
        onClick = { haptic.tick(); onClick() },
        modifier = modifier
            .heightIn(min = 40.dp)
            .semantics { this.selected = selected },
        shape = RoundedCornerShape(12.dp),
        color = if (selected) zen.coral.copy(alpha = if (zen.isDark) 0.22f else 0.14f) else zen.ink.copy(alpha = 0.06f),
        border = if (selected) BorderStroke(1.5.dp, zen.coral) else null,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = ZenType.rounded(14, if (selected) FontWeight.SemiBold else FontWeight.Medium)
                    .let { if (fontFamily != null) it.copy(fontFamily = fontFamily) else it },
                color = if (selected) zen.coral else zen.ink,
                maxLines = 1,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Smaller, larger, and the readout that sets the size back to normal. */
@Composable
internal fun androidx.compose.foundation.layout.RowScope.SizeStepper(
    percent: Int,
    canShrink: Boolean,
    canGrow: Boolean,
    onShrink: () -> Unit,
    onGrow: () -> Unit,
    onReset: () -> Unit,
) {
    val zen = LocalZenColors.current
    val atDefault = percent == ReaderStyle.DEFAULT_SIZE_PERCENT
    val haptic = rememberHaptic()
    StepButton(
        icon = Icons.Outlined.Remove,
        description = stringResource(R.string.reader_text_smaller),
        enabled = canShrink,
        onClick = { haptic.tick(); onShrink() },
    )
    Surface(
        onClick = { haptic.tick(); onReset() },
        enabled = !atDefault,
        shape = RoundedCornerShape(12.dp),
        color = zen.ink.copy(alpha = 0.06f),
        modifier = Modifier
            .weight(1f)
            .height(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = "$percent%",
                style = ZenType.rounded(14, FontWeight.SemiBold),
                color = zen.ink,
            )
        }
    }
    StepButton(
        icon = Icons.Outlined.Add,
        description = stringResource(R.string.reader_text_larger),
        enabled = canGrow,
        onClick = { haptic.tick(); onGrow() },
    )
}

@Composable
private fun StepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val zen = LocalZenColors.current
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(zen.ink.copy(alpha = 0.06f)),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) zen.ink else zen.ink.copy(alpha = 0.3f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/** A round sample of the page colours with "Aa" in the text colour. */
@Composable
private fun BackgroundSwatch(choice: ReaderBackground, selected: Boolean, onClick: () -> Unit) {
    val zen = LocalZenColors.current
    val palette = readerPalette(choice)
    val name = stringResource(choice.labelRes())
    val haptic = rememberHaptic()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = { haptic.tick(); onClick() },
            shape = CircleShape,
            color = palette.background,
            border = BorderStroke(
                width = if (selected) 2.5.dp else 1.dp,
                color = if (selected) zen.coral else zen.ink.copy(alpha = 0.22f),
            ),
            modifier = Modifier
                .size(44.dp)
                .semantics {
                    contentDescription = name
                    this.selected = selected
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "Aa",
                    style = ZenType.rounded(14, FontWeight.SemiBold),
                    color = palette.ink,
                )
            }
        }
        Text(
            text = name,
            style = ZenType.rounded(10, FontWeight.Medium),
            color = zen.ink.copy(alpha = if (selected) 0.85f else 0.5f),
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp).width(48.dp),
            textAlign = TextAlign.Center,
        )
    }
}

private fun ReaderFont.labelRes(): Int = when (this) {
    ReaderFont.APP -> R.string.reader_font_sans
    ReaderFont.SERIF -> R.string.reader_font_serif
    ReaderFont.MONO -> R.string.reader_font_mono
}

private fun ReaderSpacing.labelRes(): Int = when (this) {
    ReaderSpacing.COMPACT -> R.string.reader_spacing_tight
    ReaderSpacing.NORMAL -> R.string.reader_spacing_normal
    ReaderSpacing.RELAXED -> R.string.reader_spacing_loose
}

private fun ReaderMargins.labelRes(): Int = when (this) {
    ReaderMargins.NARROW -> R.string.reader_margins_narrow
    ReaderMargins.NORMAL -> R.string.reader_margins_normal
    ReaderMargins.WIDE -> R.string.reader_margins_wide
}

private fun ReaderBackground.labelRes(): Int = when (this) {
    ReaderBackground.AUTO -> R.string.reader_background_auto
    ReaderBackground.LIGHT -> R.string.reader_background_light
    ReaderBackground.SEPIA -> R.string.reader_background_sepia
    ReaderBackground.DARK -> R.string.reader_background_dark
    ReaderBackground.BLACK -> R.string.reader_background_black
}
