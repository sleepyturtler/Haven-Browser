package sleepy.haven.browser.ui.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.SearchEngineTemplate
import sleepy.haven.browser.data.SiteShortcut
import sleepy.haven.browser.data.SiteShortcutValidation
import sleepy.haven.browser.data.SiteShortcuts
import sleepy.haven.browser.ui.components.Favicon
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenListGroup
import sleepy.haven.browser.ui.theme.ZenListItem
import sleepy.haven.browser.ui.theme.ZenNavListItem

/**
 * The site shortcuts: websites the address bar can search directly. Tapping
 * one edits it; the bin deletes it.
 */
@Composable
internal fun SettingsShortcutsBody(
    onAdd: () -> Unit,
    onEdit: (SiteShortcut) -> Unit,
    onOpenBangs: () -> Unit,
) {
    val context = LocalContext.current
    val shortcuts by SiteShortcuts.shortcuts.collectAsState()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.settings_shortcuts_explainer),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalZenColors.current.ink.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        ZenListGroup {
            ZenNavListItem(
                headline = "Bangs",
                supportingText = "Search thousands of sites with !trigger. All on, each can be switched off.",
                onClick = onOpenBangs,
            )
        }

        ZenListGroup {
            shortcuts.forEach { shortcut ->
                ZenListItem(
                    headline = shortcut.name,
                    supportingText = stringResource(
                        R.string.settings_shortcut_row_detail,
                        shortcut.keyword,
                        shortcut.homeUrl.substringAfter("://").removePrefix("www.").trimEnd('/'),
                    ),
                    singleLine = true,
                    onClick = { onEdit(shortcut) },
                    leadingContent = { Favicon(urlString = shortcut.homeUrl, size = 22.dp) },
                    trailingContent = {
                        IconButton(
                            onClick = { SiteShortcuts.remove(context, shortcut.id) },
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.settings_shortcut_delete),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )
            }
            ZenListItem(
                headline = stringResource(R.string.settings_shortcut_add_action),
                onClick = onAdd,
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
}

/**
 * Own page for adding or editing a site shortcut ([initial] is null when
 * adding). The site is a search address with `{query}` in it; pasting a real
 * search link from the site fills that in.
 */
@Composable
internal fun SettingsSiteShortcutEditor(
    initial: SiteShortcut?,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val existing by SiteShortcuts.shortcuts.collectAsState()

    var keyword by remember(initial) { mutableStateOf(initial?.keyword.orEmpty()) }
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var template by remember(initial) { mutableStateOf(initial?.template.orEmpty()) }
    var error by remember { mutableStateOf<SiteShortcutValidation?>(null) }

    Column(
        Modifier
            .settingsSheetPage()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(
                top = SheetContentTopSpacing,
                bottom = SheetContentBottomSpacing,
            ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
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
                text = stringResource(
                    if (initial == null) R.string.settings_shortcut_add_title else R.string.settings_shortcut_edit_title,
                ),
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

        OutlinedTextField(
            value = keyword,
            // A keyword is one word: spaces are what ends it, so they are not typed into it.
            onValueChange = {
                keyword = it.filterNot(Char::isWhitespace)
                error = null
            },
            label = { Text(stringResource(R.string.settings_shortcut_keyword)) },
            placeholder = { Text(stringResource(R.string.settings_shortcut_keyword_hint)) },
            supportingText = { Text(stringResource(R.string.settings_shortcut_keyword_support)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                error = null
            },
            label = { Text(stringResource(R.string.settings_search_engine_name)) },
            placeholder = { Text(stringResource(R.string.settings_shortcut_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = template,
            onValueChange = {
                template = it
                error = null
            },
            label = { Text(stringResource(R.string.settings_search_engine_url)) },
            placeholder = { Text("https://example.com/search?q={query}") },
            supportingText = { Text(stringResource(R.string.settings_shortcut_url_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let { violation ->
            Text(
                text = stringResource(violation.messageRes()),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = {
                // One field takes both: an address with {query} in it, or a real
                // search link copied from the site, which is turned into one.
                val typed = template.trim()
                val resolved = if (typed.contains(SearchEngineTemplate.PLACEHOLDER)) {
                    typed
                } else {
                    SearchEngineTemplate.derive(typed) ?: typed
                }
                val resolvedName = name.ifBlank { SearchEngineTemplate.suggestedName(resolved).orEmpty() }
                val problem = SiteShortcuts.validate(
                    keyword = keyword,
                    name = resolvedName,
                    template = resolved,
                    existing = existing,
                    editingId = initial?.id,
                )
                if (problem == null) {
                    SiteShortcuts.save(
                        context,
                        SiteShortcut(
                            id = initial?.id ?: SiteShortcuts.newId(),
                            keyword = keyword,
                            name = resolvedName,
                            template = resolved,
                        ),
                    )
                    onBack()
                } else {
                    error = problem
                }
            },
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.settings_shortcut_save))
        }
    }
}

private fun SiteShortcutValidation.messageRes(): Int = when (this) {
    SiteShortcutValidation.EMPTY_KEYWORD -> R.string.settings_shortcut_error_empty_keyword
    SiteShortcutValidation.KEYWORD_HAS_SPACE -> R.string.settings_shortcut_error_keyword_space
    SiteShortcutValidation.KEYWORD_TAKEN -> R.string.settings_shortcut_error_keyword_taken
    SiteShortcutValidation.EMPTY_NAME -> R.string.settings_search_engine_error_empty_name
    SiteShortcutValidation.INVALID_URL -> R.string.settings_search_engine_error_invalid_url
    SiteShortcutValidation.MISSING_PLACEHOLDER -> R.string.settings_search_engine_error_missing_placeholder
}
