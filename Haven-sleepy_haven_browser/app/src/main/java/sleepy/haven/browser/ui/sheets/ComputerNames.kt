package sleepy.haven.browser.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import sleepy.haven.browser.data.DeviceNames
import sleepy.haven.browser.sync.DeviceTabsService
import sleepy.haven.browser.sync.SendTabService
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem

private data class ListedComputer(val id: String, val originalName: String)

/**
 * The Firefox computers, each tappable to rename or remove, and the removed ones to restore.
 * Shows nothing when there are none of either.
 */
@Composable
internal fun ComputerNames() {
    val context = LocalContext.current
    val revision = DeviceNames.revision
    var editing by remember { mutableStateOf<ListedComputer?>(null) }
    val found by produceState(emptyList<ListedComputer>(), revision) {
        suspend fun <T> orEmpty(load: suspend () -> List<T>): List<T> = try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("Computers", "devices failed: $e")
            emptyList()
        }
        // Both lists: one with open tabs may be unable to receive a tab, and the other way round.
        val receivers = orEmpty { SendTabService.targets(context) }.map { ListedComputer(it.id, it.originalName) }
        val withTabs = orEmpty { DeviceTabsService.load(context, emptySet()) }.map { ListedComputer(it.id, it.originalName) }
        value = (receivers + withTabs).distinctBy { it.id }
    }
    val computers = found.filterNot { DeviceNames.isHidden(context, it.id) }
    val removed = DeviceNames.hidden(context)
    if (computers.isEmpty() && removed.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel("Computers")
        ZenListGroup {
            computers.forEach { computer ->
                val name = DeviceNames.get(context, computer.id) ?: computer.originalName
                ZenListItem(
                    headline = name,
                    supportingText = if (name == computer.originalName) "Tap to rename or remove" else computer.originalName,
                    leadingContent = { Icon(Icons.Outlined.Computer, contentDescription = null) },
                    onClick = { editing = computer },
                )
            }
            removed.forEach { (id, name) ->
                ZenListItem(
                    headline = name,
                    supportingText = "Removed. Tap to restore",
                    leadingContent = { Icon(Icons.Outlined.Computer, contentDescription = null) },
                    onClick = { DeviceNames.restore(context, id) },
                )
            }
        }
    }
    editing?.let { computer ->
        var name by remember(computer.id) {
            mutableStateOf(DeviceNames.get(context, computer.id) ?: computer.originalName)
        }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit computer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, singleLine = true)
                    Text("Remove hides it in Haven only. It stays on your account.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    // Left as its own name, there is no nickname to keep.
                    DeviceNames.set(context, computer.id, if (name == computer.originalName) "" else name)
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        DeviceNames.hide(context, computer.id, DeviceNames.get(context, computer.id) ?: computer.originalName)
                        editing = null
                    }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { editing = null }) { Text("Cancel") }
                }
            },
        )
    }
}
