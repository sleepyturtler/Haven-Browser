package sleepy.haven.browser.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.engine.HavenMedia
import sleepy.haven.browser.ui.theme.ZenSidebar
import sleepy.haven.browser.ui.theme.zenSidebarTextColor

/**
 * What is playing, with its buttons, at the foot of the tabs list: Zen's
 * now-playing strip. Not there while no page has media.
 */
@Composable
fun NowPlayingBar(modifier: Modifier = Modifier) {
    val state by HavenMedia.state.collectAsState()
    val media = state ?: return
    val ink = zenSidebarTextColor()
    val scale = ZenSidebar.scale
    Surface(
        color = Color.Black.copy(alpha = 0.55f),
        shape = RoundedCornerShape(10.dp * scale),
        border = BorderStroke(1.dp, ink.copy(alpha = 0.14f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ZenSidebar.RowInset, vertical = ZenSidebar.RowInset),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(start = 12.dp * scale, end = 4.dp * scale, top = 2.dp, bottom = 2.dp),
        ) {
            Text(
                text = media.title,
                color = ink,
                style = ZenSidebar.TabTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (media.canPrevious) {
                BarButton(Icons.Outlined.SkipPrevious, stringResource(R.string.media_previous), ink) { HavenMedia.previous() }
            }
            BarButton(
                if (media.playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                stringResource(if (media.playing) R.string.media_pause else R.string.media_play),
                ink,
            ) { HavenMedia.togglePlay() }
            if (media.canNext) {
                BarButton(Icons.Outlined.SkipNext, stringResource(R.string.media_next), ink) { HavenMedia.next() }
            }
            BarButton(
                if (media.muted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                stringResource(R.string.media_mute),
                ink,
            ) { HavenMedia.toggleMute() }
        }
    }
}

@Composable
private fun BarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(22.dp))
    }
}
