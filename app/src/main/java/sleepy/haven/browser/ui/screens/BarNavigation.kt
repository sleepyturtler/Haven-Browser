package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.util.rememberHaptic
import sleepy.haven.browser.util.Haptic
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.ui.sheets.icon
import sleepy.haven.browser.ui.sheets.title
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenType
import kotlinx.coroutines.flow.collectLatest

// MARK: - Navigation bar

@Composable
internal fun NavBar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    effectiveUrl: String,
    /** An error page is shown: no connection to vouch for. */
    pageFailed: Boolean = false,
    title: String,
    isLoading: Boolean,
    progress: Float,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
    onBeginAddressEdit: () -> Unit,
    barColor: Color,
) {
    val zen = LocalZenColors.current
    val haptic = rememberHaptic()
    // However the load ends, the fill first reaches the end of the bar and
    // only then fades away.
    val fillWidth = remember { Animatable(0f) }
    val fillAlpha = remember { Animatable(0f) }
    val currentProgress by rememberUpdatedState(progress)
    LaunchedEffect(isLoading) {
        if (isLoading) {
            fillWidth.snapTo(0f)
            fillAlpha.snapTo(1f)
            snapshotFlow { currentProgress }.collectLatest { next ->
                if (next > fillWidth.value) fillWidth.animateTo(next, tween(250))
            }
        } else if (fillAlpha.value > 0f) {
            fillWidth.animateTo(1f, tween(280))
            fillAlpha.animateTo(0f, tween(300))
            fillWidth.snapTo(0f)
        }
    }
    Box(modifier = Modifier.fillMaxWidth().pane(DockShape, zen.lift)) {
        // Loading fills the whole bar from the left, behind its controls.
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = fillAlpha.value }
                .drawBehind {
                    drawRect(zen.ink.copy(alpha = 0.1f), size = size.copy(width = size.width * fillWidth.value))
                },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .height(BarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavGlyph(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                description = stringResource(R.string.browser_back),
                enabled = canGoBack,
                onClick = { haptic.click(); onBack() },
            )
            NavGlyph(
                icon = Icons.AutoMirrored.Outlined.ArrowForward,
                description = stringResource(R.string.browser_forward),
                enabled = canGoForward,
                onClick = { haptic.click(); onForward() },
            )

            Surface(
                onClick = { haptic.click(); onBeginAddressEdit() },
                modifier = Modifier
                    .weight(1f)
                    .height(BarHeight - 12.dp),
                shape = RoundedCornerShape(10.dp),
                color = Color.Transparent,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteIcon(effectiveUrl = effectiveUrl, pageFailed = pageFailed)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        // Same fallback as the iOS bar: a page without a title -
                        // still loading, or one that failed to load - is named by
                        // its address instead of an empty placeholder.
                        text = when {
                            title.isNotBlank() -> title
                            effectiveUrl.isNotEmpty() -> addressDisplay(effectiveUrl)
                            else -> stringResource(R.string.browser_search_placeholder)
                        },
                        style = ZenType.rounded(16, FontWeight.SemiBold),
                        color = zen.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            NavGlyph(
                icon = if (isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh,
                description = stringResource(
                    if (isLoading) R.string.browser_stop else R.string.browser_reload,
                ),
                enabled = true,
                onClick = { haptic.click(); if (isLoading) onStop() else onReload() },
            )
        }
    }
}

/** Icon-only glyph for the navigation bar: no chrome of its own. */
@Composable
private fun NavGlyph(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val zen = LocalZenColors.current
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(10.dp)),
        modifier = Modifier.size(width = 34.dp, height = BarHeight - 12.dp),
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = Color.Transparent,
            contentColor = zen.ink.copy(alpha = 0.8f),
            disabledContentColor = zen.ink.copy(alpha = 0.3f),
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(18.dp),
        )
    }
}
