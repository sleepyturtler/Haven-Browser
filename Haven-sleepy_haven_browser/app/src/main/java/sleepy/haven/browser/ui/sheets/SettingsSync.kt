package sleepy.haven.browser.ui.sheets

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import sleepy.haven.browser.R
import sleepy.haven.browser.data.SyncKind
import sleepy.haven.browser.sync.PasswordSyncService
import sleepy.haven.browser.ui.PreferencesState
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem
import sleepy.haven.browser.ui.theme.ZenSwitchListItem

/** For a sheet shown without a view model: nothing has synced. */
internal val NeverSynced: StateFlow<Long?> = MutableStateFlow(null)

/**
 * The account menu behind the Mozilla account row: when the account last
 * synced, a button to sync now, and which kinds of data take part.
 */
@Composable
internal fun SettingsSyncBody(
    preferences: PreferencesState,
    lastSyncedAt: StateFlow<Long?>,
    syncing: Boolean,
    onSetSyncChoice: (SyncKind, Boolean) -> Unit,
    onSyncNow: () -> Unit,
) {
    val syncedAt by lastSyncedAt.collectAsState()
    val logins by PasswordSyncService.savedLogins.collectAsState()
    val passwordStatus by PasswordSyncService.status.collectAsState()
    val passwordsHint = when {
        !preferences.syncPasswords -> stringResource(R.string.settings_sync_passwords_hint)
        passwordStatus.error != null ->
            stringResource(R.string.settings_sync_passwords_failed, passwordStatus.error.orEmpty())
        logins.isNotEmpty() -> {
            val count = pluralStringResource(R.plurals.settings_sync_passwords_count, logins.size, logins.size)
            if (passwordStatus.skipped > 0) {
                count + ", " + stringResource(R.string.settings_sync_passwords_skipped, passwordStatus.skipped)
            } else {
                count
            }
        }
        syncedAt != null -> stringResource(R.string.settings_sync_passwords_none)
        else -> stringResource(R.string.settings_sync_passwords_hint)
    }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ZenListGroup {
            ZenListItem(
                headline = stringResource(
                    if (syncing) R.string.settings_sync_syncing else R.string.settings_sync_now,
                ),
                supportingText = lastSyncedText(syncedAt),
                enabled = !syncing,
                onClick = onSyncNow,
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSectionLabel(stringResource(R.string.settings_sync_section))
            ZenListGroup {
                ZenSwitchListItem(
                    headline = stringResource(R.string.settings_sync_spaces),
                    supportingText = stringResource(R.string.settings_sync_spaces_hint),
                    icon = Icons.Outlined.Computer,
                    checked = preferences.syncSpaces,
                    onCheckedChange = { onSetSyncChoice(SyncKind.SPACES, it) },
                )
                ZenSwitchListItem(
                    headline = stringResource(R.string.settings_sync_passwords),
                    supportingText = passwordsHint,
                    icon = Icons.Outlined.Key,
                    checked = preferences.syncPasswords,
                    onCheckedChange = { onSetSyncChoice(SyncKind.PASSWORDS, it) },
                )
                ZenSwitchListItem(
                    headline = stringResource(R.string.settings_sync_activity),
                    supportingText = stringResource(R.string.settings_sync_activity_hint),
                    icon = Icons.Outlined.History,
                    checked = preferences.syncActivity,
                    onCheckedChange = { onSetSyncChoice(SyncKind.ACTIVITY, it) },
                )
                ZenSwitchListItem(
                    headline = stringResource(R.string.settings_sync_tabs),
                    supportingText = stringResource(R.string.settings_sync_tabs_hint),
                    icon = Icons.Outlined.Computer,
                    checked = preferences.syncTabs,
                    onCheckedChange = { onSetSyncChoice(SyncKind.TABS, it) },
                )
            }
        }
        if (preferences.syncTabs) ComputerNames()
    }
}

@Composable
private fun lastSyncedText(lastSyncedAt: Long?): String {
    if (lastSyncedAt == null) return stringResource(R.string.settings_sync_never)
    val now = System.currentTimeMillis()
    if (now - lastSyncedAt < DateUtils.MINUTE_IN_MILLIS) {
        return stringResource(R.string.settings_sync_just_now)
    }
    val relative = DateUtils.getRelativeTimeSpanString(
        lastSyncedAt,
        now,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()
    return stringResource(R.string.settings_sync_last, relative)
}
