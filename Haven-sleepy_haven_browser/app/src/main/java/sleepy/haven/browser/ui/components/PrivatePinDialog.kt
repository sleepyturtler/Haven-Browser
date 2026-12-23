package sleepy.haven.browser.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.PrivatePin

/** Which app PIN dialog is up: entering the saved PIN, or setting one for the first time. */
enum class PrivatePinPrompt { ENTER, SET }

/**
 * The PIN dialog for private pages. SET asks for a new PIN, with a way to
 * skip and have no protection. ENTER checks the saved PIN.
 */
@Composable
fun PrivatePinDialog(
    prompt: PrivatePinPrompt,
    onUnlocked: () -> Unit,
    onSkip: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val setting = prompt == PrivatePinPrompt.SET
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val canConfirm = if (setting) pin.length >= PrivatePin.MIN_LENGTH else pin.isNotEmpty()

    fun confirm() {
        if (!canConfirm) return
        if (setting) {
            PrivatePin.set(context, pin)
            onUnlocked()
        } else if (PrivatePin.check(context, pin)) {
            onUnlocked()
        } else {
            wrong = true
            pin = ""
        }
    }

    AlertDialog(
        onDismissRequest = { if (setting) onSkip() else onCancel() },
        title = {
            Text(
                stringResource(
                    if (setting) R.string.private_pin_set_title else R.string.private_pin_enter_title,
                ),
            )
        },
        text = {
            Column {
                Text(
                    stringResource(
                        if (setting) R.string.private_pin_set_message else R.string.private_pin_enter_message,
                    ),
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { text ->
                        pin = text.filter { it.isDigit() }.take(PrivatePin.MAX_LENGTH)
                        wrong = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = wrong,
                    label = { Text(stringResource(R.string.private_pin_hint)) },
                    supportingText = if (wrong) {
                        { Text(stringResource(R.string.private_pin_wrong)) }
                    } else {
                        null
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { confirm() }, enabled = canConfirm) {
                Text(
                    stringResource(
                        if (setting) R.string.private_pin_save else R.string.private_pin_unlock,
                    ),
                )
            }
        },
        dismissButton = {
            if (setting) {
                TextButton(onClick = onSkip) {
                    Text(stringResource(R.string.private_pin_skip))
                }
            } else {
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        },
    )
}
