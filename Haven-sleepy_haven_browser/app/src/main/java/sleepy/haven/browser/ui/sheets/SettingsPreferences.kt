package sleepy.haven.browser.ui.sheets

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.browser.FinishedDownload
import sleepy.haven.browser.ui.browser.DownloadHistory
import sleepy.haven.browser.engine.HavenEngine
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SettingsBrightness
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.VisibilityOff
import sleepy.haven.browser.data.AutoplayMode
import sleepy.haven.browser.data.CookieMode
import sleepy.haven.browser.data.DnsMode
import sleepy.haven.browser.data.PrivacySettings
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import sleepy.haven.browser.ui.theme.ZenType
import androidx.compose.ui.unit.sp
import sleepy.haven.browser.data.BrowserHistory
import sleepy.haven.browser.data.searchVisits
import sleepy.haven.browser.ui.screens.dayOf
import sleepy.haven.browser.ui.theme.liftBorder
import sleepy.haven.browser.ui.theme.liftRim
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import android.app.DownloadManager
import android.content.Intent
import sleepy.haven.browser.ui.browser.BrowserDownloadCentre
import sleepy.haven.browser.ui.browser.DownloadState
import sleepy.haven.browser.ui.browser.combinedDownloadFraction
import sleepy.haven.browser.ui.browser.downloadPercent
import sleepy.haven.browser.data.Bookmarks
import sleepy.haven.browser.ui.components.Favicon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.EssentialsColumns
import sleepy.haven.browser.data.BrowserSettings
import sleepy.haven.browser.data.KeptPageLifetime
import sleepy.haven.browser.data.SearchEngine
import sleepy.haven.browser.data.SearchEngines
import sleepy.haven.browser.data.ThemeMode
import sleepy.haven.browser.ui.PreferencesState
import sleepy.haven.browser.ui.components.DefaultBrowser
import sleepy.haven.browser.ui.components.rememberIsDefaultBrowser
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem
import sleepy.haven.browser.ui.theme.ZenListValue
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuCheck
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenSelectableMenuItem
import sleepy.haven.browser.ui.theme.ZenSwitchListItem

/** Small uppercase label above a card. */
@Composable
internal fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = LocalZenColors.current.ink.copy(alpha = 0.4f),
        modifier = Modifier.padding(start = 4.dp),
    )
}

/**
 * "Browser": three rows, each opening its own sub-screen. No values on the
 * right: the choices are made on the page, not previewed here.
 */
@Composable
internal fun SettingsBrowserSection(
    onOpenHistory: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenPages: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenPasswords: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        // What you do with pages.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSectionLabel(stringResource(R.string.settings_section_browsing))
            ZenListGroup {
                SettingsNavRow(
                    title = stringResource(R.string.settings_search),
                    icon = Icons.Outlined.Search,
                    onClick = onOpenSearch,
                )
                SettingsNavRow(
                    title = stringResource(R.string.settings_pages_tabs),
                    icon = Icons.Outlined.BookmarkBorder,
                    onClick = onOpenPages,
                )
                SettingsNavRow(
                    title = stringResource(R.string.whats_new_item_downloads),
                    icon = Icons.Outlined.Download,
                    onClick = onOpenDownloads,
                )
            }
        }

        // What the browser keeps for you.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSectionLabel(stringResource(R.string.settings_section_library))
            ZenListGroup {
                SettingsNavRow(
                    title = stringResource(R.string.history_title),
                    icon = Icons.Outlined.History,
                    onClick = onOpenHistory,
                )
                SettingsNavRow(
                    title = stringResource(R.string.bookmarks_title),
                    icon = Icons.Outlined.BookmarkBorder,
                    onClick = onOpenBookmarks,
                )
                SettingsNavRow(
                    title = stringResource(R.string.settings_passwords_title),
                    icon = Icons.Outlined.Key,
                    onClick = onOpenPasswords,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSectionLabel(stringResource(R.string.settings_section_privacy))
            ZenListGroup {
                SettingsNavRow(
                    title = stringResource(R.string.settings_privacy_blocking),
                    icon = Icons.Outlined.Shield,
                    onClick = onOpenPrivacy,
                )
            }
        }
    }
}

/** What changes how websites look and behave: Boosts and extensions. */
@Composable
internal fun SettingsWebsitesSection(
    onOpenBoosts: () -> Unit,
    onOpenExtensions: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_section_websites))
        ZenListGroup {
            SettingsNavRow(
                title = stringResource(R.string.settings_boosts_title),
                icon = Icons.Outlined.AutoFixHigh,
                onClick = onOpenBoosts,
            )
            SettingsNavRow(
                title = stringResource(R.string.settings_extensions_title),
                icon = Icons.Outlined.Extension,
                onClick = onOpenExtensions,
            )
        }
    }
}

/** Engine and other settings most people never need. */
@Composable
internal fun SettingsAdvancedSection(onOpenAdvanced: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_section_advanced))
        ZenListGroup {
            SettingsNavRow(
                title = stringResource(R.string.settings_advanced_title),
                icon = Icons.Outlined.Tune,
                onClick = onOpenAdvanced,
            )
        }
    }
}

/** The way into AI controls, on the main page where it can be found. */
@Composable
internal fun SettingsAiSection(onOpenAi: () -> Unit) {
    ZenListGroup {
        SettingsNavRow(title = "AI controls", icon = Icons.Outlined.Tune, onClick = onOpenAi)
    }
}

/** The Advanced page: which engine runs the pages. */
@Composable
internal fun SettingsAdvancedBody() {
    val context = LocalContext.current
    var gecko by remember { mutableStateOf(HavenEngine.chosen(context)) }
    val restartNeeded = gecko != HavenEngine.useGecko

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ZenListGroup {
            ZenSwitchListItem(
                headline = stringResource(R.string.settings_engine_gecko),
                supportingText = stringResource(R.string.settings_engine_gecko_subtitle),
                icon = Icons.Outlined.Tune,
                checked = gecko,
                onCheckedChange = {
                    gecko = it
                    HavenEngine.choose(context, it)
                },
            )
        }
        Text(
            text = stringResource(
                if (restartNeeded) R.string.settings_engine_restart else R.string.settings_engine_note,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalZenColors.current.ink.copy(alpha = if (restartNeeded) 0.9f else 0.55f),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
internal fun SettingsDownloadsBody() {
    val context = LocalContext.current
    val tasks by BrowserDownloadCentre.tasks.collectAsState()
    remember { DownloadHistory.load(context) }
    val recent by DownloadHistory.items.collectAsState()
    var ask by remember { mutableStateOf(BrowserSettings.getAskDownloadLocation(context)) }
    // Finished ones are in the recent list; here are only those still under way.
    val ongoing = tasks.filter {
        it.state is DownloadState.Downloading || it.state is DownloadState.ChoosingLocation
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ZenListGroup {
            ZenSwitchListItem(
                headline = "Ask where to save files",
                supportingText = "Off saves straight to Downloads. Images always go there.",
                checked = ask,
                onCheckedChange = {
                    ask = it
                    BrowserSettings.setAskDownloadLocation(context, it)
                },
            )
            SettingsNavRow(
                title = stringResource(R.string.system_downloads),
                icon = Icons.Outlined.Folder,
                onClick = {
                    val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
                    runCatching { context.startActivity(intent) }
                },
            )
        }

        if (ongoing.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionLabel("Ongoing")
                ZenListGroup {
                    ongoing.forEach { task ->
                        ZenListItem(
                            headline = task.name,
                            supportingText = if (task.state is DownloadState.Downloading) {
                                downloadPercent(task.fraction)?.let { "Downloading, $it%" } ?: "Downloading"
                            } else {
                                "Choosing location"
                            },
                            leadingContent = {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(22.dp))
                            },
                            trailingContent = {
                                if (task.state is DownloadState.Downloading) {
                                    IconButton(onClick = { BrowserDownloadCentre.cancel(task.id) }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Cancel")
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }

        if (recent.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsSectionLabel("Recent")
                ZenListGroup {
                    recent.forEach { item -> FinishedDownloadRow(item) }
                    SettingsNavRow(
                        title = "Clear list",
                        icon = Icons.Outlined.Close,
                        onClick = { DownloadHistory.clear() },
                    )
                }
            }
        }
    }
}

@Composable
private fun FinishedDownloadRow(item: FinishedDownload) {
    val context = LocalContext.current
    var menuOpen by remember(item) { mutableStateOf(false) }
    val size by produceState<Long?>(null, item) {
        value = withContext(Dispatchers.IO) { DownloadHistory.size(context, item) }
    }
    fun toast(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    val ago = android.text.format.DateUtils.getRelativeTimeSpanString(item.time).toString()
    ZenListItem(
        headline = item.name,
        supportingText = when {
            item.failed -> "Failed"
            else -> listOfNotNull(size?.let { android.text.format.Formatter.formatShortFileSize(context, it) }, ago)
                .joinToString(", ")
        },
        onClick = {
            if (!DownloadHistory.showInFiles(context, item)) toast("No file app found")
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete")
                }
                ZenMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    ZenMenuGroup(index = 0, count = 1) {
                        ZenMenuItem(
                            text = { Text("Delete file") },
                            onClick = {
                                menuOpen = false
                                if (!DownloadHistory.delete(context, item)) toast("Couldn't delete the file")
                            },
                            index = 0,
                            count = 2,
                        )
                        ZenMenuItem(
                            text = { Text("Remove from list") },
                            onClick = {
                                menuOpen = false
                                DownloadHistory.remove(item)
                            },
                            index = 1,
                            count = 2,
                        )
                    }
                }
            }
        },
    )
}

@Composable
internal fun SettingsBookmarksBody(onOpenUrl: (String) -> Unit) {
    val context = LocalContext.current
    val bookmarks by Bookmarks.bookmarks.collectAsState()

    if (bookmarks.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.bookmarks_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = LocalZenColors.current.ink.copy(alpha = 0.5f),
            )
        }
    } else {
        ZenListGroup {
            bookmarks.forEach { item ->
                ZenListItem(
                    headline = item.title.ifBlank { item.url },
                    supportingText = item.url,
                    onClick = { onOpenUrl(item.url) },
                    leadingContent = {
                        Favicon(urlString = item.url, size = 22.dp)
                    },
                    trailingContent = {
                        IconButton(onClick = { Bookmarks.removeBookmark(context, item.id) }) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = "Delete bookmark",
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

@Composable
internal fun SettingsAppearanceSection(
    preferences: PreferencesState,
    onOpenTheme: () -> Unit,
) {
    val dark = preferences.themeMode.isDark(isSystemInDarkTheme())
    val mode = stringResource(preferences.themeMode.labelRes())
    val summary = if (dark && preferences.oledMode) {
        stringResource(R.string.settings_theme_summary_oled, mode)
    } else {
        mode
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_appearance_section))
        ZenListGroup {
            SettingsNavRow(
                title = stringResource(R.string.settings_theme),
                icon = Icons.Outlined.DarkMode,
                supportingText = summary,
                onClick = onOpenTheme,
            )
        }
    }
}

/**
 * The Theme sub-screen: device theme, light or dark, and, whenever the app
 * ends up dark, whether its surfaces are OLED black.
 */
@Composable
internal fun SettingsThemeBody(
    preferences: PreferencesState,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetOledMode: (Boolean) -> Unit,
) {
    val dark = preferences.themeMode.isDark(isSystemInDarkTheme())
    val selectedMark: @Composable () -> Unit = {
        Icon(
            imageVector = Icons.Outlined.Check,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }
    ZenListGroup {
        for (mode in ThemeMode.entries) {
            val selected = mode == preferences.themeMode
            ZenListItem(
                headline = stringResource(mode.labelRes()),
                supportingText = when (mode) {
                    ThemeMode.SYSTEM -> stringResource(R.string.settings_theme_device_subtitle)
                    ThemeMode.LIGHT -> null
                    ThemeMode.DARK -> stringResource(R.string.settings_dark_mode_subtitle)
                },
                modifier = Modifier.semantics { this.selected = selected },
                onClick = { onSetThemeMode(mode) },
                leadingContent = {
                    Icon(
                        imageVector = when (mode) {
                            ThemeMode.SYSTEM -> Icons.Outlined.SettingsBrightness
                            ThemeMode.LIGHT -> Icons.Outlined.LightMode
                            ThemeMode.DARK -> Icons.Outlined.DarkMode
                        },
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                },
                trailingContent = if (selected) selectedMark else null,
            )
        }
    }
    if (dark) {
        ZenListGroup {
            ZenSwitchListItem(
                headline = stringResource(R.string.settings_oled_mode),
                supportingText = stringResource(R.string.settings_oled_mode_subtitle),
                icon = Icons.Outlined.DarkMode,
                checked = preferences.oledMode,
                onCheckedChange = onSetOledMode,
            )
        }
    }
}

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_device
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

/**
 * The Search sub-screen: every engine in one list (custom ones with a delete
 * button), adding a new one, and whether the app opens into a search tab.
 */
@Composable
internal fun SettingsSearchBody(
    preferences: PreferencesState,
    onSetSearchEngine: (SearchEngine) -> Unit,
    onDeleteSearchEngine: (String) -> Unit,
    onOpenAddSearchEngine: () -> Unit,
    onOpenShortcuts: () -> Unit,
    onSetOpenIntoSearch: (Boolean) -> Unit,
    onSetSuggestMostVisited: (Boolean) -> Unit,
) {
    val customIds = preferences.customSearchEngines.map { it.id }.toSet()
    val engines = SearchEngines.builtIn + preferences.customSearchEngines

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_search_engine))

        ZenListGroup {
            engines.forEach { engine ->
                val isSelected = engine.id == preferences.searchEngine.id
                ZenListItem(
                    headline = engine.displayName,
                    onClick = { onSetSearchEngine(engine) },
                    modifier = Modifier.semantics { selected = isSelected },
                    leadingContent = {
                        Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                    trailingContent = if (engine.id in customIds) {
                        {
                            IconButton(
                                onClick = { onDeleteSearchEngine(engine.id) },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.settings_search_engine_delete),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                )
            }

            ZenListItem(
                headline = stringResource(R.string.settings_search_engine_add_action),
                onClick = onOpenAddSearchEngine,
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                },
            )
        }
    }

    ZenListGroup {
        SettingsNavRow(
            title = stringResource(R.string.settings_shortcuts_title),
            supportingText = stringResource(R.string.settings_shortcuts_subtitle),
            icon = Icons.Outlined.Bolt,
            onClick = onOpenShortcuts,
        )
    }

    ZenListGroup {
        ZenSwitchListItem(
            headline = stringResource(R.string.settings_open_into_search),
            supportingText = stringResource(R.string.settings_open_into_search_subtitle),
            icon = Icons.Outlined.Keyboard,
            checked = preferences.openIntoSearch,
            onCheckedChange = onSetOpenIntoSearch,
        )
        ZenSwitchListItem(
            headline = stringResource(R.string.settings_suggest_most_visited),
            supportingText = stringResource(R.string.settings_suggest_most_visited_subtitle),
            icon = Icons.Outlined.History,
            checked = preferences.suggestMostVisited,
            onCheckedChange = onSetSuggestMostVisited,
        )
    }
}

/**
 * The Pages & tabs sub-screen: which pages survive, how long kept pages live,
 * whether tabs open in the default browser instead, and the system's browser
 * role.
 */
@Composable
internal fun SettingsPagesBody(
    preferences: PreferencesState,
    onSetKeepOnlyChosenPages: (Boolean) -> Unit,
    onSetKeptPageLifetime: (KeptPageLifetime) -> Unit,
    onSetAlwaysOpenExternally: (Boolean) -> Unit,
    onOpenArchived: () -> Unit,
) {
    val context = LocalContext.current
    // Asked in the role dialog or in the Settings app, so the rows update as
    // soon as the screen comes back.
    var isDefaultBrowser by rememberIsDefaultBrowser()
    val browserRoleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        // The system granted or kept the role; read it back once it is gone.
        isDefaultBrowser = DefaultBrowser.isDefault(context)
    }

    ZenListGroup {
        // Tabs that were archived for sitting untouched.
        SettingsNavRow(
            title = stringResource(R.string.settings_archived_title),
            icon = Icons.Outlined.Archive,
            onClick = onOpenArchived,
        )
        ZenSwitchListItem(
            headline = stringResource(R.string.settings_keep_only_chosen),
            supportingText = stringResource(R.string.settings_keep_only_chosen_subtitle),
            icon = Icons.Outlined.BookmarkBorder,
            checked = preferences.keepOnlyChosenPages,
            onCheckedChange = onSetKeepOnlyChosenPages,
        )
        if (preferences.keepOnlyChosenPages) {
            var archiveUnkept by remember { mutableStateOf(BrowserSettings.getArchiveUnkept(context)) }
            ZenSwitchListItem(
                headline = stringResource(R.string.settings_archive_unkept),
                supportingText = stringResource(R.string.settings_archive_unkept_subtitle),
                icon = Icons.Outlined.Archive,
                checked = archiveUnkept,
                onCheckedChange = {
                    archiveUnkept = it
                    BrowserSettings.setArchiveUnkept(context, it)
                },
            )
        }

        var lifetimeExpanded by remember { mutableStateOf(false) }
        Box(modifier = Modifier.fillMaxWidth()) {
            SettingsMenuRow(
                title = stringResource(R.string.settings_kept_lifetime),
                value = preferences.keptPageLifetime.label(),
                icon = Icons.Outlined.Schedule,
                onClick = { lifetimeExpanded = true },
            )
            Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                ZenMenu(
                    expanded = lifetimeExpanded,
                    onDismissRequest = { lifetimeExpanded = false },
                ) {
                    val options = KeptPageLifetime.entries
                    ZenMenuGroup(index = 0, count = 1, transparent = true) {
                        options.forEachIndexed { index, option ->
                            ZenSelectableMenuItem(
                                selected = option == preferences.keptPageLifetime,
                                onClick = {
                                    onSetKeptPageLifetime(option)
                                    lifetimeExpanded = false
                                },
                                text = { Text(option.label()) },
                                index = index,
                                count = options.size,
                                selectedLeadingIcon = { ZenMenuCheck() },
                            )
                        }
                    }
                }
            }
        }
    }

    ZenListGroup {
        // As the default browser, "open in the default browser" would only
        // open Z-Sync again, so the row goes. The stored choice stays and
        // comes back with the row once another app takes the role.
        if (!isDefaultBrowser) {
            ZenSwitchListItem(
                headline = stringResource(R.string.settings_external_browser),
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                checked = preferences.alwaysOpenExternally,
                onCheckedChange = onSetAlwaysOpenExternally,
            )
        }

        DefaultBrowserRow(
            isDefault = isDefaultBrowser,
            onRequestDefault = { browserRoleLauncher.launch(DefaultBrowser.requestIntent(context)) },
        )
    }
}

/**
 * The Privacy & blocking sub-screen: the blocking switches for every site,
 * and clearing what websites stored.
 */
@Composable
internal fun SettingsPrivacyBody(onClearWebsiteData: () -> Unit) {
    var confirmClearData by remember { mutableStateOf(false) }
    if (confirmClearData) {
        AlertDialog(
            onDismissRequest = { confirmClearData = false },
            title = { Text(stringResource(R.string.settings_clear_website_data)) },
            text = { Text(stringResource(R.string.settings_clear_website_data_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearData = false
                        onClearWebsiteData()
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(R.string.settings_clear_website_data)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmClearData = false },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    SettingsContentBlockingBody()

    SettingsSecuritySection()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_website_data_section))

        ZenListGroup {
            SettingsActionRow(
                title = stringResource(R.string.settings_clear_website_data),
                icon = Icons.Outlined.DeleteOutline,
                onClick = { confirmClearData = true },
            )
        }
    }
}

/**
 * Connection, cookies, media and private pages. Most of it is for pages on
 * Gecko; the two choices about private pages work for either engine.
 */
@Composable
private fun SettingsSecuritySection() {
    val context = LocalContext.current
    val privacy by PrivacySettings.state.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_connection_section))
        ZenListGroup {
            ZenSwitchListItem(
                headline = stringResource(R.string.settings_https_only),
                supportingText = stringResource(R.string.settings_https_only_subtitle),
                icon = Icons.Outlined.Lock,
                checked = privacy.httpsOnly,
                onCheckedChange = { PrivacySettings.setHttpsOnly(context, it) },
            )
            SettingsChoiceRow(
                title = stringResource(R.string.settings_dns),
                icon = Icons.Outlined.Public,
                options = DnsMode.entries,
                selected = privacy.dns,
                label = {
                    when (it) {
                        DnsMode.OFF -> stringResource(R.string.settings_dns_off)
                        DnsMode.CLOUDFLARE -> "Cloudflare"
                        DnsMode.QUAD9 -> "Quad9"
                        DnsMode.MULLVAD -> "Mullvad"
                    }
                },
                onSelect = { PrivacySettings.setDns(context, it) },
            )
        }

        SettingsSectionLabel(stringResource(R.string.settings_pages_section))
        ZenListGroup {
            SettingsChoiceRow(
                title = stringResource(R.string.settings_cookies),
                icon = Icons.Outlined.Shield,
                options = CookieMode.entries,
                selected = privacy.cookies,
                label = {
                    when (it) {
                        CookieMode.STANDARD -> stringResource(R.string.settings_cookies_standard)
                        CookieMode.ISOLATED -> stringResource(R.string.settings_cookies_isolated)
                        CookieMode.BLOCK_ALL -> stringResource(R.string.settings_cookies_block_all)
                    }
                },
                onSelect = { PrivacySettings.setCookies(context, it) },
            )
            SettingsChoiceRow(
                title = stringResource(R.string.settings_autoplay),
                icon = Icons.Outlined.PlayArrow,
                options = AutoplayMode.entries,
                selected = privacy.autoplay,
                label = {
                    when (it) {
                        AutoplayMode.ALLOW -> stringResource(R.string.settings_autoplay_allow)
                        AutoplayMode.BLOCK_AUDIBLE -> stringResource(R.string.settings_autoplay_block_audible)
                        AutoplayMode.BLOCK_ALL -> stringResource(R.string.settings_autoplay_block_all)
                    }
                },
                onSelect = { PrivacySettings.setAutoplay(context, it) },
            )
            ZenSwitchListItem(
                headline = stringResource(R.string.settings_webrtc),
                supportingText = stringResource(R.string.settings_webrtc_subtitle),
                icon = Icons.Outlined.VisibilityOff,
                checked = privacy.hideWebRtcAddress,
                onCheckedChange = { PrivacySettings.setHideWebRtcAddress(context, it) },
            )
        }

        SettingsSectionLabel(stringResource(R.string.settings_private_section))
        ZenListGroup {
            ZenSwitchListItem(
                headline = stringResource(R.string.settings_private_lock),
                supportingText = stringResource(R.string.settings_private_lock_subtitle),
                icon = Icons.Outlined.Fingerprint,
                checked = privacy.lockPrivatePages,
                onCheckedChange = { PrivacySettings.setLockPrivatePages(context, it) },
            )
            ZenSwitchListItem(
                headline = stringResource(R.string.settings_private_screenshots),
                supportingText = stringResource(R.string.settings_private_screenshots_subtitle),
                icon = Icons.Outlined.VisibilityOff,
                checked = privacy.blockPrivateScreenshots,
                onCheckedChange = { PrivacySettings.setBlockPrivateScreenshots(context, it) },
            )
        }
    }
}

/** A row that shows the current choice and opens a menu of [options], like the kept-pages lifetime. */
@Composable
private fun <T> SettingsChoiceRow(
    title: String,
    icon: ImageVector,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        SettingsMenuRow(
            title = title,
            value = label(selected),
            icon = icon,
            onClick = { expanded = true },
        )
        Box(modifier = Modifier.align(Alignment.BottomEnd)) {
            ZenMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                ZenMenuGroup(index = 0, count = 1, transparent = true) {
                    options.forEachIndexed { index, option ->
                        ZenSelectableMenuItem(
                            selected = option == selected,
                            onClick = {
                                onSelect(option)
                                expanded = false
                            },
                            text = { Text(label(option)) },
                            index = index,
                            count = options.size,
                            selectedLeadingIcon = { ZenMenuCheck() },
                        )
                    }
                }
            }
        }
    }
}

/** Row that opens a sub-screen: icon, title, chevron. */
@Composable
private fun SettingsNavRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    supportingText: String? = null,
) {
    ZenListItem(
        headline = title,
        supportingText = supportingText,
        onClick = onClick,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        },
    )
}

/** "Layout": how the essentials grid looks. */
@Composable
internal fun SettingsLayoutSection(
    signedIn: Boolean,
    preferences: PreferencesState,
    onSetEssentialsColumns: (EssentialsColumns) -> Unit,
) {
    if (!AccountOnlySettings.showsEssentialsColumns(signedIn)) return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSectionLabel(stringResource(R.string.settings_layout_section))

        ZenListGroup {
            var columnsExpanded by remember { mutableStateOf(false) }
            val columns = preferences.essentialsColumns

            Box(modifier = Modifier.fillMaxWidth()) {
                SettingsMenuRow(
                    title = stringResource(R.string.settings_essentials_columns),
                    value = columns.label(),
                    icon = Icons.Outlined.GridView,
                    onClick = { columnsExpanded = true },
                )
                Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                    ZenMenu(
                        expanded = columnsExpanded,
                        onDismissRequest = { columnsExpanded = false },
                    ) {
                        val options = EssentialsColumns.entries
                        ZenMenuGroup(index = 0, count = 1, transparent = true) {
                            options.forEachIndexed { index, option ->
                                ZenSelectableMenuItem(
                                    selected = option == columns,
                                    onClick = {
                                        onSetEssentialsColumns(option)
                                        columnsExpanded = false
                                    },
                                    text = { Text(option.label()) },
                                    index = index,
                                    count = options.size,
                                    selectedLeadingIcon = { ZenMenuCheck() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Row that opens a menu: icon, title, current value, drop-down caret. */
@Composable
private fun SettingsMenuRow(
    title: String,
    value: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    ZenListItem(
        headline = title,
        onClick = onClick,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ZenListValue(value)
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

/** "Default browser": the system's browser role, or the way to ask for it. */
@Composable
private fun DefaultBrowserRow(isDefault: Boolean, onRequestDefault: () -> Unit) {
    ZenListItem(
        headline = stringResource(R.string.settings_default_browser),
        supportingText = stringResource(R.string.settings_default_browser_subtitle),
        // Once held, the system decides; the row is a statement, not a button.
        onClick = if (isDefault) null else onRequestDefault,
        leadingContent = {
            Icon(
                imageVector = Icons.Outlined.Public,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        },
        trailingContent = {
            if (isDefault) {
                ZenListValue(stringResource(R.string.settings_default_browser_value))
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

/** Row that acts at once: icon, title, no value. */
@Composable
private fun SettingsActionRow(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    ZenListItem(
        headline = title,
        onClick = onClick,
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
        },
    )
}

/** "Automatic", or the bare number of essentials per row. */
@Composable
private fun KeptPageLifetime.label(): String = stringResource(
    when (this) {
        KeptPageLifetime.NEVER -> R.string.settings_kept_lifetime_never
        KeptPageLifetime.HALF_DAY -> R.string.settings_kept_lifetime_half_day
        KeptPageLifetime.DAY -> R.string.settings_kept_lifetime_day
        KeptPageLifetime.WEEK -> R.string.settings_kept_lifetime_week
        KeptPageLifetime.MONTH -> R.string.settings_kept_lifetime_month
    },
)

@Composable
private fun EssentialsColumns.label(): String = when (this) {
    EssentialsColumns.AUTOMATIC -> stringResource(R.string.settings_essentials_columns_automatic)
    else -> storageValue
}

@Composable
internal fun SettingsHistoryBody(onOpenUrl: (String) -> Unit) {
    val zen = LocalZenColors.current
    val visits by BrowserHistory.visits.collectAsState()
    var query by remember { mutableStateOf("") }
    val found = remember(visits, query) { searchVisits(visits, query) }
    val days = remember(found) {
        val calendar = Calendar.getInstance()
        found.groupBy { dayOf(it.lastVisited, calendar) }.toList()
    }
    val dayFormat = remember { DateFormat.getDateInstance(DateFormat.FULL) }
    val timeFormat = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            leadingIcon = {
                Icon(Icons.Outlined.Search, contentDescription = null, tint = zen.ink.copy(alpha = 0.5f))
            },
            placeholder = {
                Text(
                    text = stringResource(R.string.history_search),
                    style = ZenType.rounded(15, FontWeight.Normal),
                    color = zen.ink.copy(alpha = 0.4f),
                )
            },
            textStyle = ZenType.rounded(15, FontWeight.Normal),
            shape = RoundedCornerShape(16.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = zen.lift,
                unfocusedContainerColor = zen.lift,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = zen.coral,
                focusedTextColor = zen.ink,
                unfocusedTextColor = zen.ink,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .border(liftBorder(), RoundedCornerShape(16.dp)),
        )

        if (found.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(
                        if (query.isBlank()) R.string.history_empty else R.string.history_no_results,
                    ),
                    style = ZenType.rounded(15, FontWeight.Medium),
                    color = zen.ink.copy(alpha = 0.55f),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                days.forEach { (day, group) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = dayFormat.format(Date(day)),
                            style = ZenType.rounded(12, FontWeight.SemiBold).copy(letterSpacing = 0.8.sp),
                            color = zen.ink.copy(alpha = 0.4f),
                            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                        )
                        val shape = RoundedCornerShape(16.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(zen.lift)
                                .liftRim(shape),
                        ) {
                            group.forEachIndexed { index, visit ->
                                ZenListItem(
                                    headline = visit.title.ifEmpty { visit.host },
                                    supportingText = "${timeFormat.format(Date(visit.lastVisited))} · ${visit.displayAddress}",
                                    singleLine = true,
                                    onClick = { onOpenUrl(visit.url) },
                                    modifier = Modifier.background(zen.lift),
                                    leadingContent = { Favicon(urlString = visit.url, size = 26.dp) },
                                )
                                if (index < group.lastIndex) {
                                    HorizontalDivider(
                                        color = zen.ink.copy(alpha = 0.08f),
                                        thickness = 0.5.dp,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


