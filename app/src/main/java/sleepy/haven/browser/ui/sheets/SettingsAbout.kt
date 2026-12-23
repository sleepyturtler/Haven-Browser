package sleepy.haven.browser.ui.sheets

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.ui.screens.Legal
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem

/** "Feedback": the two links that leave the app. */
@Composable
internal fun SettingsFeedbackSection() {
    val context = LocalContext.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_feedback_section))

        ZenListGroup {
            LinkRow(
                label = stringResource(R.string.legal_feedback),
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(Legal.feedbackURL)),
                        )
                    }
                },
            )

            LinkRow(
                label = stringResource(R.string.legal_write_review),
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(Legal.writeReviewURL)),
                        )
                    }
                },
            )
        }
    }
}

/**
 * Disclaimer and icon attribution. The disclaimer leads: it is the legal
 * notice, so it sits above the attribution and reads one step larger.
 */
@Composable
internal fun SettingsFooter() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
    ) {
        Text(
            text = stringResource(R.string.home_disclaimer),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.home_license_attribution),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
        )
    }
}

/** A row that opens a link outside the app. */
@Composable
private fun LinkRow(label: String, onClick: () -> Unit) {
    ZenListItem(
        headline = label,
        onClick = onClick,
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        },
    )
}
