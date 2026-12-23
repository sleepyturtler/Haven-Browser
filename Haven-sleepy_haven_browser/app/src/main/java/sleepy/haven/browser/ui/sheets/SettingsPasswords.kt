package sleepy.haven.browser.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sleepy.haven.browser.R
import sleepy.haven.browser.data.LoginInput
import sleepy.haven.browser.sync.PasswordSyncService
import sleepy.haven.browser.sync.SyncSafety
import sleepy.haven.browser.sync.SyncedLogin
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem
import sleepy.haven.browser.ui.theme.ZenSwitchListItem
import java.net.URI

/**
 * The logins saved on this phone. Works signed out; when an account is signed
 * in, a switch decides whether changes here are uploaded to Mozilla Sync.
 */
@Composable
internal fun SettingsPasswordsBody(
    canUpload: Boolean,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logins by PasswordSyncService.savedLogins.collectAsState()
    val status by PasswordSyncService.status.collectAsState()
    var uploadOn by remember { mutableStateOf(SyncSafety.loginWriteBackEnabled) }
    var confirmUpload by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SyncedLogin?>(null) }
    var adding by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (canUpload) {
            ZenListGroup {
                ZenSwitchListItem(
                    headline = stringResource(R.string.settings_passwords_upload),
                    supportingText = when {
                        status.writesBlocked -> stringResource(R.string.settings_passwords_blocked)
                        uploadOn && status.pendingWrites > 0 ->
                            stringResource(R.string.settings_passwords_pending, status.pendingWrites)
                        else -> stringResource(R.string.settings_passwords_upload_hint)
                    },
                    icon = Icons.Outlined.Sync,
                    checked = uploadOn,
                    onCheckedChange = { wanted ->
                        if (wanted) {
                            confirmUpload = true
                        } else {
                            uploadOn = false
                            SyncSafety.loginWriteBackEnabled = false
                        }
                    },
                )
            }
        }

        ZenListGroup {
            ZenListItem(
                headline = stringResource(R.string.settings_passwords_add),
                onClick = { adding = true },
                leadingContent = {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(22.dp))
                },
            )
        }

        if (logins.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_passwords_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            ZenListGroup {
                logins.sortedBy { hostOf(it.hostname) }.forEach { login ->
                    ZenListItem(
                        headline = hostOf(login.hostname),
                        supportingText = login.username.ifEmpty { null },
                        onClick = { editing = login },
                        singleLine = true,
                        leadingContent = {
                            Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(22.dp))
                        },
                    )
                }
            }
        }
    }

    if (confirmUpload) {
        AlertDialog(
            onDismissRequest = { confirmUpload = false },
            title = { Text(stringResource(R.string.settings_passwords_upload_confirm_title)) },
            text = { Text(stringResource(R.string.settings_passwords_upload_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmUpload = false
                    uploadOn = true
                    SyncSafety.loginWriteBackEnabled = true
                    onChanged()
                }) { Text(stringResource(R.string.settings_passwords_upload_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmUpload = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    if (adding) {
        LoginEditDialog(
            existing = null,
            onDismiss = { adding = false },
            onSave = { website, username, password ->
                val origin = originOf(website)
                if (origin == null || password.isEmpty()) {
                    false
                } else {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                PasswordSyncService.saveLogin(
                                    context,
                                    LoginInput(origin, origin, null, username, password),
                                )
                            }
                        }
                        onChanged()
                    }
                    adding = false
                    true
                }
            },
            onDelete = null,
        )
    }

    editing?.let { login ->
        LoginEditDialog(
            existing = login,
            onDismiss = { editing = null },
            onSave = { _, username, password ->
                if (password.isEmpty()) {
                    false
                } else {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            runCatching { PasswordSyncService.updateLogin(context, login.id, username, password) }
                        }
                        onChanged()
                    }
                    editing = null
                    true
                }
            },
            onDelete = {
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { PasswordSyncService.deleteLogin(context, login.id) } }
                    onChanged()
                }
                editing = null
            },
        )
    }
}

@Composable
private fun LoginEditDialog(
    existing: SyncedLogin?,
    onDismiss: () -> Unit,
    /** Returns false when the input is not usable, which keeps the dialog open. */
    onSave: (website: String, username: String, password: String) -> Boolean,
    onDelete: (() -> Unit)?,
) {
    var website by remember { mutableStateOf(existing?.hostname.orEmpty()) }
    var username by remember { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember { mutableStateOf(existing?.password.orEmpty()) }
    var visible by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.settings_passwords_add else R.string.settings_passwords_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = website,
                    onValueChange = { website = it },
                    label = { Text(stringResource(R.string.settings_passwords_website)) },
                    singleLine = true,
                    enabled = existing == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.settings_passwords_username)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.settings_passwords_password)) },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { visible = !visible }) {
                    Text(stringResource(if (visible) R.string.settings_passwords_hide else R.string.settings_passwords_show))
                }
                if (invalid) {
                    Text(
                        text = stringResource(R.string.settings_passwords_invalid),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { invalid = !onSave(website, username, password) }) {
                Text(stringResource(R.string.settings_passwords_save))
            }
        },
        dismissButton = {
            LoginDialogDismissButtons(onDelete, onDismiss)
        },
    )
}

@Composable
private fun LoginDialogDismissButtons(onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    Row {
        if (onDelete != null) {
            TextButton(onClick = onDelete) {
                Text(
                    text = stringResource(R.string.settings_passwords_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
    }
}

private fun hostOf(origin: String): String =
    runCatching { URI(origin).host }.getOrNull()?.removePrefix("www.") ?: origin

/** `example.com` or `https://example.com/login` become `https://example.com`; anything without a host is rejected. */
internal fun originOf(input: String): String? {
    val text = input.trim()
    if (text.isEmpty()) return null
    val withScheme = if ("://" in text) text else "https://$text"
    val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    return if (uri.port == -1) "$scheme://$host" else "$scheme://$host:${uri.port}"
}
