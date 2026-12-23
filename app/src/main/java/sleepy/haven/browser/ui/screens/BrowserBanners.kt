package sleepy.haven.browser.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.browser.BrowserDownloadCentre
import sleepy.haven.browser.ui.browser.DownloadFailure
import sleepy.haven.browser.ui.browser.DownloadState
import sleepy.haven.browser.ui.browser.DownloadSummary
import sleepy.haven.browser.ui.browser.DownloadTask
import sleepy.haven.browser.ui.browser.MiniBrowserViewModel
import sleepy.haven.browser.ui.browser.downloadPercent
import sleepy.haven.browser.ui.browser.downloadSummary
import sleepy.haven.browser.data.SaveKind
import sleepy.haven.browser.ui.components.PinDestinationPicker
import sleepy.haven.browser.ui.components.SaveKindMenuButton
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.liftBorder
import sleepy.haven.browser.util.Haptics
import kotlin.math.max

// MARK: - Pin banner

@Composable
internal fun PinBanner(
    state: MiniBrowserViewModel.State,
    allSpaces: List<ZenSpaces.ZenSpace>,
    context: Context,
    viewModel: MiniBrowserViewModel,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = LocalZenColors.current.solidLift,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = liftBorder(),
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (viewModel.allowsNormalTabs) {
                    // The same control as the share sheet: the round pin/tab
                    // menu opens the per-save choice.
                    SaveKindMenuButton(
                        selected = state.saveKind,
                        onSelect = viewModel::selectPinSaveKind,
                        onMenuWillOpen = viewModel::onMenuWillOpen,
                        onMenuDidDismiss = viewModel::onMenuDidDismiss,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.PushPin,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Text(
                    text = stringResource(
                        if (state.saveKind == sleepy.haven.browser.data.SaveKind.NORMAL) {
                            R.string.browser_normal
                        } else {
                            R.string.browser_pinned
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(Modifier.width(12.dp))

            VerticalDivider(
                modifier = Modifier
                    .height(20.dp)
                    .width(1.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
            )

            Spacer(Modifier.width(8.dp))

            PinDestinationPicker(
                spaces = allSpaces,
                selected = state.pinnedDestination,
                isSpaceMenuOpen = state.isSpaceMenuOpen,
                isFolderMenuOpen = state.isFolderMenuOpen,
                onSelect = { destination ->
                    Haptics.perform(context, Haptics.Kind.SELECTION)
                    viewModel.changePinDestination(destination)
                },
                onSpaceMenuOpenChange = viewModel::onSpaceMenuOpenChange,
                onFolderMenuOpenChange = viewModel::onFolderMenuOpenChange,
                onMenuWillOpen = viewModel::onMenuWillOpen,
                onMenuDidDismiss = viewModel::onMenuDidDismiss,
                hideFolders = state.hideFolders,
            )
        }
    }
}

@Composable
internal fun NoticeBanner(notice: MiniBrowserViewModel.Notice?) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = LocalZenColors.current.solidLift,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = liftBorder(),
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = listOfNotNull(
                    notice?.message?.let { stringResource(it) },
                    notice?.detail?.let { stringResource(it) },
                ).joinToString(" "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * The browser's downloads: a file still arriving with its bar and its cancel,
 * one waiting for the save screen, or what came of it. It shows on whichever
 * page is in front, wherever the file came from.
 */
@Composable
internal fun DownloadCapsule(tasks: List<DownloadTask>) {
    val summary = downloadSummary(tasks) ?: return
    val zen = LocalZenColors.current
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = zen.solidLift,
        contentColor = zen.ink,
        border = liftBorder(),
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = downloadTitle(summary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = zen.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 240.dp),
                    )
                    val fraction = summary.fraction
                    if (summary.state == DownloadState.Downloading && fraction != null) {
                        Text(
                            text = stringResource(
                                R.string.browser_download_percent,
                                downloadPercent(fraction) ?: 0,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = zen.ink,
                        )
                    }
                }
                when (summary.state) {
                    DownloadState.Downloading -> {
                        val fraction = summary.fraction
                        if (fraction == null) {
                            // The server named no size: a bar would be a guess.
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            DownloadBar(fraction)
                        }
                    }
                    is DownloadState.Failed -> Text(
                        text = downloadFailureText(summary.reason),
                        style = MaterialTheme.typography.labelSmall,
                        color = zen.ink,
                        maxLines = 2,
                    )
                    else -> Unit
                }
            }
            if (summary.state == DownloadState.Downloading) {
                IconButton(
                    onClick = { summary.ids.forEach(BrowserDownloadCentre::cancel) },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.browser_download_cancel),
                        tint = zen.ink,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** A thin bar that fills as the bytes arrive. */
@Composable
private fun DownloadBar(fraction: Float) {
    Box(
        modifier = Modifier
            .width(160.dp)
            .height(3.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(3.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun downloadTitle(summary: DownloadSummary): String {
    val single = summary.count == 1
    return when (summary.state) {
        DownloadState.Downloading -> if (single) {
            stringResource(R.string.browser_download_started, summary.name)
        } else {
            stringResource(R.string.browser_download_started_many, summary.count)
        }
        DownloadState.ChoosingLocation -> if (single) {
            stringResource(R.string.browser_download_choose, summary.name)
        } else {
            stringResource(R.string.browser_download_choose_many, summary.count)
        }
        DownloadState.Saved -> if (single) {
            stringResource(R.string.browser_download_finished, summary.name)
        } else {
            stringResource(R.string.browser_download_finished_many, summary.count)
        }
        is DownloadState.Failed -> if (single) {
            stringResource(R.string.browser_download_failed, summary.name)
        } else {
            stringResource(R.string.browser_download_failed_many, summary.count)
        }
    }
}

@Composable
private fun downloadFailureText(reason: DownloadFailure?): String = when (reason) {
    DownloadFailure.NETWORK -> stringResource(R.string.browser_download_reason_network)
    DownloadFailure.STORAGE -> stringResource(R.string.browser_download_reason_storage)
    DownloadFailure.SAVE, null -> stringResource(R.string.browser_download_reason_save)
}
