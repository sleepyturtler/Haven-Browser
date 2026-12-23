package sleepy.haven.browser.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sleepy.haven.browser.ai.Field
import sleepy.haven.browser.data.Bang
import sleepy.haven.browser.data.Bangs
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem
import sleepy.haven.browser.ui.theme.ZenSwitchListItem

/**
 * The bangs directory. All of it works from the address bar ("!yt cats") until switched off here,
 * as a whole or one site at a time. A search finds the bang for a site.
 */
@Composable
internal fun SettingsBangsBody() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zen = LocalZenColors.current
    val ready by Bangs.ready.collectAsState()
    val on by Bangs.on.collectAsState()
    val disabled by Bangs.disabled.collectAsState()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(listOf<Bang>()) }
    var shown by remember { mutableIntStateOf(30) }

    LaunchedEffect(Unit) { Bangs.load(context) }
    // A moment after the last key, so a fast typist does not search for every letter.
    LaunchedEffect(query, ready) {
        delay(150)
        results = withContext(Dispatchers.Default) { Bangs.search(query) }
        shown = 30
    }

    fun download() {
        error = ""
        progress = 0f
        scope.launch {
            try {
                Bangs.download(context) { progress = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                error = e.message ?: "Download failed."
            } finally {
                progress = null
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Type ! and a site's trigger in the address bar, then a space, to search that site: !yt for YouTube, " +
                "!w for Wikipedia. \"cats !yt\" works too. Your own shortcuts are not affected.",
            style = MaterialTheme.typography.bodyMedium,
            color = zen.ink60,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        ZenListGroup {
            ZenSwitchListItem(
                headline = "Use bangs",
                checked = on,
                onCheckedChange = { Bangs.setOn(context, it) },
                supportingText = "Off turns every bang off at once.",
            )
            val shownProgress = progress
            ZenListItem(
                headline = if (ready) "Update the list" else "Download the list",
                supportingText = when {
                    shownProgress != null -> "Downloading ${(shownProgress * 100).toInt()}%"
                    error.isNotEmpty() -> error
                    ready -> "${Bangs.count} bangs. Updated " +
                        DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(Bangs.updatedAt(context))) + "."
                    else -> "About 2 MB, once, from GitHub. Fetched on its own the first time you type a bang."
                },
                enabled = shownProgress == null,
                onClick = ::download,
            )
        }
        if (ready) {
            ZenListGroup {
                Field("Search bangs by site or trigger", query) { query = it }
            }
            if (query.isNotBlank() && results.isEmpty()) {
                Text(
                    "No bang for that.",
                    color = zen.ink45,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                )
            }
            if (results.isNotEmpty()) {
                ZenListGroup {
                    results.take(shown).forEach { bang ->
                        val extra = bang.triggers.drop(1).joinToString("") { "  !$it" }
                        ZenSwitchListItem(
                            headline = bang.name,
                            checked = bang.trigger !in disabled,
                            onCheckedChange = { Bangs.setBangOn(context, bang, it) },
                            supportingText = "!${bang.trigger}$extra  \u00B7  ${bang.domain}",
                            enabled = on,
                        )
                    }
                    if (results.size > shown) {
                        ZenListItem(
                            headline = "Show more",
                            supportingText = "${results.size - shown} more",
                            onClick = { shown += 30 },
                        )
                    }
                }
            }
        }
    }
}
