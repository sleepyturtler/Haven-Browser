package sleepy.haven.browser.ui.sheets

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.KeptPageLifetime
import sleepy.haven.browser.data.EssentialsColumns
import sleepy.haven.browser.data.SaveKind
import sleepy.haven.browser.data.SearchEngine
import sleepy.haven.browser.data.SearchEngineValidation
import sleepy.haven.browser.data.SyncKind
import sleepy.haven.browser.data.ThemeMode
import sleepy.haven.browser.data.UpdateCheckResult
import kotlinx.coroutines.flow.StateFlow
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.PreferencesState
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem
import sleepy.haven.browser.ui.theme.ZenListValue
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuCheck
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenSelectableMenuItem

/**
 * Settings rows that only make sense with a Mozilla account. Signed out they
 * are gone rather than disabled: they would have nothing to change.
 */
internal object AccountOnlySettings {
    /** Saves a shared link as pinned or normal: needs a space to save into. */
    fun showsSaveKind(signedIn: Boolean): Boolean = signedIn

    /** Essentials per row shapes the grid only an account fills. */
    fun showsEssentialsColumns(signedIn: Boolean): Boolean = signedIn
}

/**
 * Native Material 3 Settings Bottom Sheet.
 *
 * Rows are grouped (account, layout, appearance, browsing, library, privacy,
 * websites, AI) and change in place or open their own sub-screen, so the
 * browser's many options stay one tap away without crowding the main sheet.
 *
 * @param onDone dismisses the whole sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    /** Signed out the account card offers sign-in instead of email and sign-out. */
    signedIn: Boolean,
    email: String?,
    isDemo: Boolean,
    preferences: PreferencesState,
    normalTabsCapability: ZenSpaces.NormalTabsCapability,
    onSignIn: () -> Unit,
    onSetSearchEngine: (SearchEngine) -> Unit,
    onAddSearchEngine: (String, String) -> SearchEngineValidation?,
    onDeleteSearchEngine: (String) -> Unit,
    onSetAlwaysOpenExternally: (Boolean) -> Unit,
    onClearWebsiteData: () -> Unit,
    onSetEssentialsColumns: (EssentialsColumns) -> Unit,
    onSetSaveKind: (SaveKind) -> Unit,
    onSetOpenIntoSearch: (Boolean) -> Unit,
    onSetSuggestMostVisited: (Boolean) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetOledMode: (Boolean) -> Unit,
    onSetKeepOnlyChosenPages: (Boolean) -> Unit,
    onSetKeptPageLifetime: (KeptPageLifetime) -> Unit,
    /** A sync is running: the account menu's button shows it. */
    syncing: Boolean = false,
    lastSyncedAt: StateFlow<Long?> = NeverSynced,
    onSetSyncChoice: (SyncKind, Boolean) -> Unit = { _, _ -> },
    onSyncNow: () -> Unit = {},
    onSignOut: () -> Unit,
    onOpenUrl: ((String) -> Unit)? = null,
    /** An archived page was taken out of the archive and should open again. */
    onOpenArchivedUrl: ((String) -> Unit)? = null,
    /** The update card: a manual check is running, and what the last one found. */
    updateChecking: Boolean = false,
    updateCheckResult: UpdateCheckResult? = null,
    onCheckForUpdate: () -> Unit = {},
    onDone: () -> Unit,
) {
    var editingShortcut by remember { mutableStateOf<sleepy.haven.browser.data.SiteShortcut?>(null) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(SettingsPage.MAIN) }

    val back: () -> Unit = {
        if (page == SettingsPage.MAIN) onDone() else page = page.parent
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = {
                Text(
                    text = stringResource(
                        if (isDemo) R.string.demo_exit else R.string.settings_sign_out_dialog_title,
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = if (isDemo) {
                null
            } else {
                {
                    Text(
                        text = stringResource(R.string.settings_sign_out_dialog_message),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        onSignOut()
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(
                        text = stringResource(
                            if (isDemo) R.string.demo_exit else R.string.settings_sign_out_confirm,
                        ),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }, shapes = ButtonDefaults.shapes()) {
                    Text(text = stringResource(R.string.common_cancel))
                }
            },
        )
    }

    ZenSheet(
        onDismiss = onDone,
        skipPartiallyExpanded = true,
        onBack = back,
        // Back from a subpage returns to the page before it, which is no
        // dismissal: only the main page follows the back swipe down.
        predictiveBack = page == SettingsPage.MAIN,
    ) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState.depth > initialState.depth
                val slideSpec = tween<androidx.compose.ui.unit.IntOffset>(220, easing = FastOutSlowInEasing)
                val fadeSpec = tween<Float>(220, easing = FastOutSlowInEasing)
                if (forward) {
                    (slideInHorizontally(slideSpec) { it / 3 } + fadeIn(fadeSpec))
                        .togetherWith(slideOutHorizontally(slideSpec) { -it / 3 } + fadeOut(fadeSpec))
                } else {
                    (slideInHorizontally(slideSpec) { -it / 3 } + fadeIn(fadeSpec))
                        .togetherWith(slideOutHorizontally(slideSpec) { it / 3 } + fadeOut(fadeSpec))
                }
            },
            label = "settingsSubpageTransition",
        ) { targetPage ->
            when (targetPage) {
                SettingsPage.MAIN -> {
                    Column(
                        Modifier
                            .settingsSheetPage()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp)
                            .padding(
                                top = SheetContentTopSpacing,
                                bottom = SheetContentBottomSpacing,
                            ),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        SettingsSheetHeader(onDone = onDone)

                        SettingsAccountCard(
                            signedIn = signedIn,
                            email = email,
                            isDemo = isDemo,
                            onSignIn = onSignIn,
                            onOpenSync = { page = SettingsPage.SYNC },
                            onSignOut = { showSignOutDialog = true },
                        )

                        if (AccountOnlySettings.showsSaveKind(signedIn) &&
                            normalTabsCapability != ZenSpaces.NormalTabsCapability.ABSENT
                        ) {
                            SettingsSaveKindCard(
                                saveKind = preferences.saveKind,
                                normalTabsCapability = normalTabsCapability,
                                onSetSaveKind = onSetSaveKind,
                            )
                        }

                        // What depends on the account sits together, right under it.
                        SettingsLayoutSection(
                            signedIn = signedIn,
                            preferences = preferences,
                            onSetEssentialsColumns = onSetEssentialsColumns,
                        )

                        SettingsAppearanceSection(
                            preferences = preferences,
                            onOpenTheme = { page = SettingsPage.THEME },
                        )

                        SettingsBrowserSection(
                            onOpenHistory = { page = SettingsPage.HISTORY },
                            onOpenBookmarks = { page = SettingsPage.BOOKMARKS },
                            onOpenDownloads = { page = SettingsPage.DOWNLOADS },
                            onOpenSearch = { page = SettingsPage.SEARCH },
                            onOpenPages = { page = SettingsPage.PAGES },
                            onOpenPrivacy = { page = SettingsPage.PRIVACY },
                            onOpenPasswords = { page = SettingsPage.PASSWORDS },
                        )

                        SettingsWebsitesSection(
                            onOpenBoosts = { page = SettingsPage.BOOSTS },
                            onOpenExtensions = { page = SettingsPage.EXTENSIONS },
                        )

                        SettingsAiSection(onOpenAi = { page = SettingsPage.AI })

                        SettingsUpdateSection(
                            checking = updateChecking,
                            result = updateCheckResult,
                            onCheckNow = onCheckForUpdate,
                        )

                        SettingsFooter()
                        Text(
                            "Build ${sleepy.haven.browser.BuildConfig.BUILD_NUMBER} \u00b7 ${sleepy.haven.browser.BuildConfig.BUILD_DATE}",
                            Modifier.align(Alignment.CenterHorizontally),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                SettingsPage.SEARCH -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_search),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsSearchBody(
                            preferences = preferences,
                            onSetSearchEngine = onSetSearchEngine,
                            onDeleteSearchEngine = onDeleteSearchEngine,
                            onOpenAddSearchEngine = { page = SettingsPage.ADD_ENGINE },
                            onOpenShortcuts = { page = SettingsPage.SHORTCUTS },
                            onSetOpenIntoSearch = onSetOpenIntoSearch,
                            onSetSuggestMostVisited = onSetSuggestMostVisited,
                        )
                    }
                }
                SettingsPage.AI -> {
                    SettingsSubpage(
                        title = "AI controls",
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        sleepy.haven.browser.ai.AiControls(
                            onOpen = {
                                page = when (it) {
                                    sleepy.haven.browser.ai.AiPage.SUMMARIZE -> SettingsPage.AI_SUMMARIZE
                                    sleepy.haven.browser.ai.AiPage.ASK -> SettingsPage.AI_ASK
                                    sleepy.haven.browser.ai.AiPage.VOICE -> SettingsPage.AI_VOICE
                                    sleepy.haven.browser.ai.AiPage.IMPORT -> SettingsPage.AI_IMPORT
                                    sleepy.haven.browser.ai.AiPage.DOWNLOAD -> SettingsPage.AI_DOWNLOAD
                                    sleepy.haven.browser.ai.AiPage.NANO -> SettingsPage.AI_NANO
                                    sleepy.haven.browser.ai.AiPage.SERVER -> SettingsPage.AI_SERVER
                                }
                            },
                        )
                    }
                }
                SettingsPage.AI_SUMMARIZE -> {
                    SettingsSubpage("Summarize page", { page = page.parent }, onDone) {
                        sleepy.haven.browser.ai.AiFeaturePage(sleepy.haven.browser.ai.AiMode.SUMMARIZE)
                    }
                }
                SettingsPage.AI_ASK -> {
                    SettingsSubpage("Ask this page", { page = page.parent }, onDone) {
                        sleepy.haven.browser.ai.AiFeaturePage(sleepy.haven.browser.ai.AiMode.ASK)
                    }
                }
                SettingsPage.AI_VOICE -> {
                    SettingsSubpage("Voice", { page = page.parent }, onDone) {
                        sleepy.haven.browser.ai.AiVoicePage()
                    }
                }
                SettingsPage.AI_IMPORT -> {
                    SettingsSubpage("Import a model", { page = page.parent }, onDone) {
                        sleepy.haven.browser.ai.AiImportPage()
                    }
                }
                SettingsPage.AI_DOWNLOAD -> {
                    SettingsSubpage("Download models", { page = page.parent }, onDone) {
                        sleepy.haven.browser.ai.AiDownloadPage()
                    }
                }
                SettingsPage.AI_NANO -> {
                    SettingsSubpage("Gemini Nano", { page = page.parent }, onDone) {
                        sleepy.haven.browser.ai.AiNanoPage()
                    }
                }
                SettingsPage.AI_SERVER -> {
                    SettingsSubpage("Server model", { page = page.parent }, onDone) {
                        sleepy.haven.browser.ai.AiServerPage()
                    }
                }
                SettingsPage.PAGES -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_pages_tabs),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsPagesBody(
                            preferences = preferences,
                            onSetKeepOnlyChosenPages = onSetKeepOnlyChosenPages,
                            onSetKeptPageLifetime = onSetKeptPageLifetime,
                            onSetAlwaysOpenExternally = onSetAlwaysOpenExternally,
                            onOpenArchived = { page = SettingsPage.ARCHIVED },
                        )
                    }
                }
                SettingsPage.PRIVACY -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_privacy_blocking),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsPrivacyBody(onClearWebsiteData = onClearWebsiteData)
                    }
                }
                SettingsPage.THEME -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_theme),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsThemeBody(
                            preferences = preferences,
                            onSetThemeMode = onSetThemeMode,
                            onSetOledMode = onSetOledMode,
                        )
                    }
                }
                SettingsPage.SYNC -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_sync_title),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsSyncBody(
                            preferences = preferences,
                            lastSyncedAt = lastSyncedAt,
                            syncing = syncing,
                            onSetSyncChoice = onSetSyncChoice,
                            onSyncNow = onSyncNow,
                        )
                    }
                }
                SettingsPage.PASSWORDS -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_passwords_title),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsPasswordsBody(
                            canUpload = signedIn && !isDemo,
                            onChanged = { if (signedIn && !isDemo && preferences.syncPasswords) onSyncNow() },
                        )
                    }
                }
                SettingsPage.ADD_ENGINE -> {
                    SettingsAddSearchEngineScreen(
                        onSubmit = onAddSearchEngine,
                        onBack = { page = page.parent },
                        onDone = onDone,
                    )
                }
                SettingsPage.SHORTCUTS -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_shortcuts_title),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsShortcutsBody(
                            onAdd = {
                                editingShortcut = null
                                page = SettingsPage.EDIT_SHORTCUT
                            },
                            onEdit = {
                                editingShortcut = it
                                page = SettingsPage.EDIT_SHORTCUT
                            },
                            onOpenBangs = { page = SettingsPage.BANGS },
                        )
                    }
                }
                SettingsPage.BANGS -> {
                    SettingsSubpage("Bangs", { page = page.parent }, onDone) {
                        SettingsBangsBody()
                    }
                }
                SettingsPage.EDIT_SHORTCUT -> {
                    SettingsSiteShortcutEditor(
                        initial = editingShortcut,
                        onBack = { page = page.parent },
                        onDone = onDone,
                    )
                }
                SettingsPage.EXTENSIONS -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_extensions_title),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsExtensionsBody()
                    }
                }
                SettingsPage.BOOSTS -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_boosts_title),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsBoostsBody()
                    }
                }
                SettingsPage.ARCHIVED -> {
                    SettingsSubpage(
                        title = stringResource(R.string.settings_archived_title),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsArchivedBody(
                            onUnarchive = { archived ->
                                onDone()
                                (onOpenArchivedUrl ?: onOpenUrl)?.invoke(archived.url)
                            },
                        )
                    }
                }
                SettingsPage.BOOKMARKS -> {
                    SettingsSubpage(
                        title = stringResource(R.string.bookmarks_title),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsBookmarksBody(
                            onOpenUrl = { url ->
                                onDone()
                                onOpenUrl?.invoke(url)
                            },
                        )
                    }
                }
                SettingsPage.DOWNLOADS -> {
                    SettingsSubpage(
                        title = stringResource(R.string.whats_new_item_downloads),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsDownloadsBody()
                    }
                }
                SettingsPage.HISTORY -> {
                    SettingsSubpage(
                        title = stringResource(R.string.history_title),
                        onBack = { page = page.parent },
                        onDone = onDone,
                    ) {
                        SettingsHistoryBody(
                            onOpenUrl = { url ->
                                onDone()
                                onOpenUrl?.invoke(url)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsSheetHeader(onDone: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onDone,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.padding(end = 4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.common_done),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Email on the left, the destructive action as a compact icon button beside it.
 * Signed out, one row that starts the sign-in flow in their place.
 */
@Composable
private fun SettingsAccountCard(
    signedIn: Boolean,
    email: String?,
    isDemo: Boolean,
    onSignIn: () -> Unit,
    onOpenSync: () -> Unit,
    onSignOut: () -> Unit,
) {
    if (!signedIn) {
        ZenListGroup(modifier = Modifier.fillMaxWidth()) {
            ZenListItem(
                headline = stringResource(R.string.home_sign_in),
                onClick = onSignIn,
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Person,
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
        return
    }

    val openSyncChevron: @Composable () -> Unit = {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
    }

    // The button takes the card's height, whatever the card's lines make it.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZenListGroup(modifier = Modifier.weight(1f)) {
            ZenListItem(
                headline = if (isDemo) {
                    stringResource(R.string.demo_account_name)
                } else {
                    email.orEmpty()
                },
                supportingText = if (isDemo) {
                    stringResource(R.string.demo_account_caption)
                } else {
                    null
                },
                // The demo account has nothing to choose: only a real one opens the sync menu.
                onClick = if (isDemo) null else onOpenSync,
                leadingContent = {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                },
                trailingContent = if (isDemo) null else openSyncChevron,
            )
        }

        FilledTonalIconButton(
            onClick = onSignOut,
            shapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(16.dp)),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                contentColor = MaterialTheme.colorScheme.error,
            ),
            modifier = Modifier
                .width(56.dp)
                .fillMaxHeight(),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ExitToApp,
                contentDescription = stringResource(
                    if (isDemo) R.string.demo_exit else R.string.home_sign_out,
                ),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * Pinned or normal tabs for links shared into the app. Stands on its own above
 * the groups: it is the only choice about what happens to a shared link.
 */
@Composable
private fun SettingsSaveKindCard(
    saveKind: SaveKind,
    normalTabsCapability: ZenSpaces.NormalTabsCapability,
    onSetSaveKind: (SaveKind) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val displayed = if (normalTabsCapability == ZenSpaces.NormalTabsCapability.ENABLED) {
        saveKind
    } else {
        SaveKind.PINNED
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ZenListGroup {
            Box(modifier = Modifier.fillMaxWidth()) {
                ZenListItem(
                    headline = stringResource(R.string.settings_save_kind),
                    onClick = { menuExpanded = true },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.PushPin,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ZenListValue(stringResource(displayed.labelRes()))
                            Icon(
                                imageVector = Icons.Outlined.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )

                // The value and its arrow sit at the row's end: the menu opens there.
                Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                    ZenMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        ZenMenuGroup(index = 0, count = 1, transparent = true) {
                            SaveKind.entries.forEachIndexed { index, kind ->
                                val enabled = kind != SaveKind.NORMAL ||
                                    normalTabsCapability == ZenSpaces.NormalTabsCapability.ENABLED
                                ZenSelectableMenuItem(
                                    selected = kind == displayed,
                                    onClick = {
                                        onSetSaveKind(kind)
                                        menuExpanded = false
                                    },
                                    text = { Text(stringResource(kind.labelRes())) },
                                    index = index,
                                    count = SaveKind.entries.size,
                                    enabled = enabled,
                                    selectedLeadingIcon = { ZenMenuCheck() },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (normalTabsCapability == ZenSpaces.NormalTabsCapability.DISABLED) {
            Text(
                text = stringResource(R.string.settings_save_kind_normal_hint),
                style = MaterialTheme.typography.labelSmall,
                color = LocalZenColors.current.ink.copy(alpha = 0.45f),
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** Which screen the sheet shows; [parent] is where Back leads. */
private enum class SettingsPage {
    MAIN, SEARCH, PAGES, PRIVACY, ADD_ENGINE, SYNC, THEME, BOOKMARKS, DOWNLOADS, HISTORY, PASSWORDS,
    SHORTCUTS, EDIT_SHORTCUT, BANGS, ARCHIVED, EXTENSIONS, BOOSTS, AI,
    AI_SUMMARIZE, AI_ASK, AI_VOICE, AI_IMPORT, AI_DOWNLOAD, AI_NANO, AI_SERVER;

    /** How many pages deep this one is: 0 for the first, 1 for its sub pages. */
    val depth: Int get() = if (this == MAIN) 0 else parent.depth + 1

    val parent: SettingsPage
        get() = when (this) {
            ADD_ENGINE, SHORTCUTS -> SEARCH
            EDIT_SHORTCUT, BANGS -> SHORTCUTS
            AI_SUMMARIZE, AI_ASK, AI_VOICE, AI_IMPORT, AI_DOWNLOAD, AI_NANO, AI_SERVER -> AI
            ARCHIVED -> PAGES
            else -> MAIN
        }
}

/**
 * The frame of a Browser sub-screen: back, title, done, then the page's own
 * groups in one scroll.
 */
@Composable
private fun SettingsSubpage(
    title: String,
    onBack: () -> Unit,
    onDone: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier
            .settingsSheetPage()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(
                top = SheetContentTopSpacing,
                bottom = SheetContentBottomSpacing,
            ),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp),
        ) {
            IconButton(
                onClick = onBack,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.padding(end = 4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDone,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.padding(end = 4.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.common_done),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        content()
    }
}

private fun SaveKind.labelRes(): Int = when (this) {
    SaveKind.PINNED -> R.string.settings_save_kind_pinned
    SaveKind.NORMAL -> R.string.settings_save_kind_normal
}
