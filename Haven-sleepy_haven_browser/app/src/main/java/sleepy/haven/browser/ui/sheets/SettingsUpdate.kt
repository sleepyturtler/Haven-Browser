package sleepy.haven.browser.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.BuildConfig
import sleepy.haven.browser.R
import sleepy.haven.browser.data.UpdateCheckResult
import sleepy.haven.browser.ui.theme.ZenListGroup

/**
 * "Updates": the running version, what the last check found, and a "Check now"
 * button inside the card. The button compares against GitHub releases, and
 * prereleases count too.
 */
@Composable
internal fun SettingsUpdateSection(
    checking: Boolean,
    result: UpdateCheckResult?,
    onCheckNow: () -> Unit,
) {
    val currentVersion = BuildConfig.VERSION_NAME
    val status = when {
        checking -> stringResource(R.string.settings_update_checking)
        result is UpdateCheckResult.Available ->
            stringResource(R.string.settings_update_available, result.release.version)
        result == UpdateCheckResult.UpToDate ->
            stringResource(R.string.settings_update_up_to_date)
        result == UpdateCheckResult.Failed ->
            stringResource(R.string.settings_update_failed)
        else -> stringResource(R.string.settings_update_current, currentVersion)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_section_updates))
        ZenListGroup {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.settings_update_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (result == UpdateCheckResult.Failed) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                Button(
                    onClick = onCheckNow,
                    enabled = !checking,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        stringResource(
                            if (checking) R.string.settings_update_checking_button
                            else R.string.settings_update_check_now,
                        ),
                    )
                }
            }
        }
    }
}
