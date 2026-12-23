package sleepy.haven.browser.ui.sheets

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import sleepy.haven.browser.engine.HavenEngine
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import sleepy.haven.browser.BuildConfig
import sleepy.haven.browser.R
import sleepy.haven.browser.data.SiteBoosts
import sleepy.haven.browser.engine.HavenGecko
import sleepy.haven.browser.engine.ext.AddonCatalog
import sleepy.haven.browser.engine.ext.CatalogAddon
import sleepy.haven.browser.engine.ext.HavenExtensions
import sleepy.haven.browser.engine.ext.InstalledExtension
import sleepy.haven.browser.engine.ext.PendingInstall
import sleepy.haven.browser.ui.components.Favicon
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem
import sleepy.haven.browser.ui.theme.ZenSwitchListItem

/**
 * The Extensions page: what is installed, a way to add one from a link, and
 * the add-ons Mozilla lists for Android. Extensions run on GeckoView, so with
 * a build that still uses WebView the page says so instead.
 */
@Composable
internal fun SettingsExtensionsBody() {
    val zen = LocalZenColors.current
    if (!HavenEngine.useGecko) {
        Text(
            text = stringResource(R.string.settings_extensions_needs_gecko),
            style = MaterialTheme.typography.bodyMedium,
            color = zen.ink.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
        )
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val installed by HavenExtensions.installed.collectAsState()
    val pending by HavenExtensions.pending.collectAsState()
    val error by HavenExtensions.error.collectAsState()

    // Extensions live in the Gecko runtime, so opening this page starts it
    // when no page has yet.
    LaunchedEffect(Unit) {
        HavenGecko.runtime(context)
        HavenExtensions.refresh()
    }

    var link by remember { mutableStateOf("") }
    var linkBusy by remember { mutableStateOf(false) }
    var linkProblem by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var catalog by remember { mutableStateOf<List<CatalogAddon>?>(null) }
    var removing by remember { mutableStateOf<InstalledExtension?>(null) }
    val actions by HavenExtensions.actions.collectAsState()
    ExtensionPopup()

    LaunchedEffect(query) {
        catalog = null
        // A short pause so typing does not search on every letter.
        if (query.isNotBlank()) kotlinx.coroutines.delay(400)
        catalog = AddonCatalog.search(query)
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = stringResource(R.string.settings_extensions_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = zen.ink.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        // A dialog, since the button that failed is usually far down the page.
        error?.let {
            AlertDialog(
                onDismissRequest = { HavenExtensions.clearError() },
                text = { Text(it) },
                confirmButton = { TextButton(onClick = { HavenExtensions.clearError() }) { Text("OK") } },
            )
        }
        val installing by HavenExtensions.installing.collectAsState()
        if (installing && pending == null) {
            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth(), color = zen.ink)
        }

        if (installed.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_extensions_none),
                style = MaterialTheme.typography.bodyLarge,
                color = zen.ink.copy(alpha = 0.5f),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        } else {
            installed.forEach { extension ->
                ZenListGroup {
                    ZenSwitchListItem(
                        headline = extension.name,
                        supportingText = listOf(extension.version, extension.description)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        checked = extension.enabled,
                        onCheckedChange = { HavenExtensions.setEnabled(extension.id, it) },
                    )
                    ZenSwitchListItem(
                        headline = stringResource(R.string.settings_extensions_private),
                        checked = extension.allowedInPrivate,
                        onCheckedChange = { HavenExtensions.setAllowedInPrivate(extension.id, it) },
                        enabled = extension.enabled,
                    )
                    // Only for extensions that have a toolbar button to press.
                    actions.firstOrNull { it.extensionId == extension.id }?.let { action ->
                        ZenListItem(
                            headline = "Open menu",
                            enabled = extension.enabled && action.enabled,
                            onClick = { HavenExtensions.click(extension.id) },
                        )
                    }
                    ZenListItem(
                        headline = stringResource(R.string.settings_extensions_remove),
                        onClick = { removing = extension },
                        trailingContent = {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                    )
                }
            }
        }

        // Add from a link: a .xpi address, or an add-on's page on addons.mozilla.org.
        OutlinedTextField(
            value = link,
            onValueChange = {
                link = it
                linkProblem = false
            },
            label = { Text(stringResource(R.string.settings_extensions_link)) },
            supportingText = {
                Text(
                    stringResource(
                        if (linkProblem) R.string.settings_extensions_link_problem else R.string.settings_extensions_link_hint,
                    ),
                )
            },
            isError = linkProblem,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                scope.launch {
                    linkBusy = true
                    val xpi = AddonCatalog.resolve(link)
                    linkBusy = false
                    if (xpi == null) {
                        linkProblem = true
                    } else {
                        HavenExtensions.install(xpi)
                        link = ""
                    }
                }
            },
            enabled = link.isNotBlank() && !linkBusy,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_extensions_add))
        }

        Text(
            text = stringResource(R.string.settings_extensions_browse),
            style = MaterialTheme.typography.titleSmall,
            color = zen.ink.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.settings_extensions_search)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        val results = catalog
        when {
            results == null -> CircularProgressIndicator(modifier = Modifier.padding(16.dp).size(24.dp))
            results.isEmpty() -> Text(
                text = stringResource(R.string.settings_extensions_catalog_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = zen.ink.copy(alpha = 0.5f),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            else -> ZenListGroup {
                results.forEach { addon ->
                    val have = installed.any { it.name.equals(addon.name, ignoreCase = true) }
                    ZenListItem(
                        headline = addon.name,
                        supportingText = addon.summary,
                        trailingContent = {
                            TextButton(
                                onClick = { HavenExtensions.install(addon.fileUrl) },
                                enabled = !have,
                            ) {
                                Text(stringResource(if (have) R.string.settings_extensions_added else R.string.settings_extensions_add))
                            }
                        },
                    )
                }
            }
        }
    }

    pending?.let { install -> InstallDialog(install) }

    removing?.let { extension ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.settings_extensions_remove_title, extension.name)) },
            text = { Text(stringResource(R.string.settings_extensions_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    HavenExtensions.uninstall(extension.id)
                    removing = null
                }) { Text(stringResource(R.string.settings_extensions_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/** The menu an extension opened, over the settings it was opened from. */
@Composable
private fun ExtensionPopup() {
    val popup by HavenExtensions.popup.collectAsState()
    popup?.let { page ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { HavenExtensions.closePopup() }) {
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(480.dp),
            ) {
                sleepy.haven.browser.engine.GeckoPageView(page = page, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

/** The question Gecko asks before an extension is added: what it can do, and whether private pages may use it. */
@Composable
private fun InstallDialog(install: PendingInstall) {
    var allowPrivate by remember(install) { mutableStateOf(false) }
    val wanted = (install.permissions.map(::permissionLabel) + install.origins.map(::originLabel)).distinct()
    AlertDialog(
        onDismissRequest = { install.decide(false) },
        title = { Text(stringResource(R.string.settings_extensions_install_title, install.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        if (wanted.isEmpty()) R.string.settings_extensions_install_none else R.string.settings_extensions_install_asks,
                    ),
                )
                wanted.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = allowPrivate, onCheckedChange = { allowPrivate = it })
                    Text(stringResource(R.string.settings_extensions_private))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { install.decide(true, allowPrivate) }) {
                Text(stringResource(R.string.settings_extensions_add))
            }
        },
        dismissButton = {
            TextButton(onClick = { install.decide(false) }) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

private fun originLabel(origin: String): String =
    if (origin == "<all_urls>" || origin.startsWith("*://*/")) "Access your data on every website" else "Access your data on $origin"

private fun permissionLabel(permission: String): String = when (permission) {
    "tabs" -> "See the pages you have open"
    "webRequest", "webRequestBlocking" -> "Watch and change what pages load"
    "declarativeNetRequest", "declarativeNetRequestWithHostAccess" -> "Block or change requests"
    "cookies" -> "Read and change cookies"
    "history" -> "Read and change your history"
    "bookmarks" -> "Read and change your bookmarks"
    "downloads" -> "Download files"
    "clipboardRead" -> "Read what you copied"
    "clipboardWrite" -> "Copy to your clipboard"
    "nativeMessaging" -> "Talk to other apps"
    "notifications" -> "Show notifications"
    "storage", "unlimitedStorage" -> "Keep its own data"
    "activeTab" -> "Work on the page you are viewing"
    "geolocation" -> "Know your location"
    else -> permission
}

/** The Boosts page: every site that has one, with a way to remove it. */
@Composable
internal fun SettingsBoostsBody() {
    val zen = LocalZenColors.current
    val context = LocalContext.current
    val boosts by SiteBoosts.all.collectAsState()
    LaunchedEffect(Unit) { SiteBoosts.ensureLoaded(context) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.settings_boosts_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = zen.ink.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (boosts.isEmpty()) {
            Text(
                text = stringResource(R.string.settings_boosts_none),
                style = MaterialTheme.typography.bodyLarge,
                color = zen.ink.copy(alpha = 0.5f),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        } else {
            ZenListGroup {
                boosts.entries.sortedBy { it.key }.forEach { (host, boost) ->
                    val changes = buildList {
                        if (boost.textScale != 100) add("${boost.textScale}%")
                        if (boost.mode.wire != "auto") add(boost.mode.wire)
                        if (boost.background != null || boost.text != null || boost.link != null) add("colours")
                        if (boost.zapped.isNotEmpty()) add("${boost.zapped.size} removed")
                    }.joinToString(" · ")
                    ZenListItem(
                        headline = host,
                        supportingText = changes,
                        singleLine = true,
                        leadingContent = { Favicon(urlString = "https://$host/", size = 22.dp) },
                        trailingContent = {
                            IconButton(
                                onClick = { SiteBoosts.remove(context, host) },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.settings_boosts_delete),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}
