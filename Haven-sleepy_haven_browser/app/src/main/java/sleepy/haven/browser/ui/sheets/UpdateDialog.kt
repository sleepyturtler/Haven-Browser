package sleepy.haven.browser.ui.sheets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.ai.markdown
import sleepy.haven.browser.data.AppRelease
import sleepy.haven.browser.ui.UpdateDownloadState

/**
 * Popup shown when GitHub has a release newer than the running app. "Update"
 * downloads the release APK inside the app and opens the Android installer.
 * "Not now" hides this release until a newer one is published.
 */
@Composable
fun UpdateDialog(
    release: AppRelease,
    currentVersion: String,
    download: UpdateDownloadState,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val notes = release.notes.trim().take(MAX_NOTES_LENGTH)
    val percent = download.progress?.let { (it * 100).toInt().coerceIn(0, 100) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_available_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        R.string.update_available_message,
                        release.version,
                        currentVersion,
                    ),
                )
                if (notes.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = markdown(notes, MaterialTheme.colorScheme.surfaceContainerHighest),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (download.downloading) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (percent != null) {
                            stringResource(R.string.update_downloading, percent)
                        } else {
                            stringResource(R.string.update_downloading_unknown)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else if (download.error) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.update_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onUpdate,
                enabled = !download.downloading,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(
                    stringResource(
                        if (download.error) R.string.update_retry else R.string.update_now,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(stringResource(R.string.update_not_now))
            }
        },
    )
}

private const val MAX_NOTES_LENGTH = 4_000
