package sleepy.haven.browser.ui.screens

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import java.util.Locale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import sleepy.haven.browser.R
import sleepy.haven.browser.ui.browser.BlockingCard
import sleepy.haven.browser.ui.browser.MiniBrowserViewModel
import sleepy.haven.browser.ui.browser.MiniBrowserZoom
import sleepy.haven.browser.ui.sheets.icon
import sleepy.haven.browser.ui.sheets.title
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuGroupGap
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.theme.ZenSelectableMenuItem
import sleepy.haven.browser.ui.theme.ZenMenuCheck
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.ui.theme.liftBorder

// MARK: - Menu

@Composable
internal fun ExpandedMenu(
    state: MiniBrowserViewModel.State,
    viewModel: MiniBrowserViewModel,
    canPin: Boolean,
    isPinned: Boolean,
    effectiveUrl: String,
    canGoBack: Boolean,
    canGoForward: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onCopyLink: () -> Unit,
    onCopyOriginalLink: () -> Unit = onCopyLink,
    onTranslate: () -> Unit,
    translationActive: Boolean,
    translationLanguage: String,
    onRestoreTranslation: () -> Unit,
    onTranslationLanguageChange: (String) -> Unit,
    findContent: @Composable () -> Unit,
    onFind: () -> Unit,
    onShare: () -> Unit,
    onPin: () -> Unit,
    blockingCard: BlockingCard,
    onBlockingCard: () -> Unit,
    /** Opens the site's Boost; null where the page cannot be boosted (not on Gecko, or not a web page). */
    onBoost: (() -> Unit)? = null,
    hasBoost: Boolean = false,
) {
    // The reader has its own options, so its menu is not the page's menu.
    if (state.readerArticle != null) {
        ReaderMenu(
            viewModel = viewModel,
            hasPage = effectiveUrl.isNotBlank() && effectiveUrl != "about:blank",
            onCopyLink = onCopyLink,
            onShare = onShare,
        )
        return
    }

    val zen = LocalZenColors.current
    val dismissThreshold = with(LocalDensity.current) { 72.dp.toPx() }
    val hasPage = effectiveUrl.isNotBlank() && effectiveUrl != "about:blank"
    // A WebView page runs the translation script; a Gecko page translates on the device.
    val canTranslate = effectiveUrl.startsWith("http://") || effectiveUrl.startsWith("https://")
    val toolsCount = if (translationActive) 7 else 6
    var translationOptionsExpanded by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val bookmarks by sleepy.haven.browser.data.Bookmarks.bookmarks.collectAsState()
    val isBookmarked = remember(bookmarks, effectiveUrl) {
        sleepy.haven.browser.data.Bookmarks.isBookmarked(effectiveUrl)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        OpenInAppCard(effectiveUrl, Modifier.padding(bottom = RowGap), onOpened = viewModel::collapseMenu)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = RowGap),
            shape = RoundedCornerShape(24.dp),
            color = zen.lift,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .pointerInput(viewModel, dismissThreshold) {
                        var downwardDistance = 0f
                        detectVerticalDragGestures(
                            onDragStart = { downwardDistance = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                if (dragAmount > 0f || downwardDistance > 0f) {
                                    downwardDistance = (downwardDistance + dragAmount).coerceAtLeast(0f)
                                    change.consume()
                                }
                            },
                            onDragEnd = {
                                if (downwardDistance >= dismissThreshold) viewModel.collapseMenu()
                            },
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, enabled = canGoBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.browser_back),
                    )
                }
                IconButton(onClick = onForward, enabled = canGoForward) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = stringResource(R.string.browser_forward),
                    )
                }
                Text(
                    text = if (!hasPage) {
                        stringResource(R.string.browser_new_tab)
                    } else {
                        addressDisplay(effectiveUrl)
                    },
                    modifier = Modifier.weight(1f),
                    style = ZenType.rounded(13, FontWeight.Medium),
                    color = zen.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = {
                        val title = state.currentTitle.ifBlank { effectiveUrl }
                        sleepy.haven.browser.data.Bookmarks.toggleBookmark(context, effectiveUrl, title)
                    },
                    enabled = hasPage,
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = stringResource(R.string.bookmark_title),
                        tint = if (isBookmarked) zen.coral else zen.ink,
                    )
                }
                // Tap: super copy. Hold: the address exactly as it is.
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .combinedClickable(enabled = hasPage, onLongClick = onCopyOriginalLink, onClick = onCopyLink),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Link,
                        contentDescription = stringResource(R.string.browser_copy_link),
                        tint = zen.ink,
                    )
                }
                IconButton(
                    onClick = onReload,
                    enabled = hasPage,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.browser_reload),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = RowGap),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            MenuTile(
                icon = Icons.Outlined.Description,
                title = stringResource(R.string.browser_summarize),
                description = stringResource(R.string.browser_summarize),
                tint = zen.ink,
                isFirst = true,
                onClick = { viewModel.collapseMenu(); viewModel.toggleReader() },
            )
            MenuTile(
                icon = Icons.Outlined.PushPin,
                title = stringResource(if (isPinned) R.string.arc_unpin_home else R.string.arc_pin_home),
                description = stringResource(if (isPinned) R.string.arc_unpin_home else R.string.arc_pin_home),
                tint = when {
                    !canPin -> zen.ink.copy(alpha = 0.38f)
                    isPinned -> zen.coral
                    else -> zen.ink
                },
                onClick = onPin,
                enabled = canPin,
                isSelected = isPinned,
            )
            MenuTile(
                icon = Icons.Outlined.Search,
                title = stringResource(R.string.browser_find_short),
                description = stringResource(R.string.browser_find_on_page),
                tint = zen.ink,
                onClick = onFind,
            )
            MenuTile(
                icon = Icons.Outlined.Share,
                title = stringResource(R.string.browser_share),
                description = stringResource(R.string.browser_share),
                tint = zen.ink,
                onClick = onShare,
                isLast = onBoost == null,
            )
            if (onBoost != null) {
                MenuTile(
                    icon = Icons.Outlined.AutoFixHigh,
                    title = stringResource(R.string.boost_title),
                    description = stringResource(R.string.boost_title),
                    tint = if (hasBoost) zen.coral else zen.ink,
                    onClick = onBoost,
                    isSelected = hasBoost,
                    isLast = true,
                )
            }
        }

        ZenMenuGroup(index = 0, count = 1) {
            ZenMenuItem(
                text = { Text(stringResource(R.string.browser_translate)) },
                onClick = onTranslate,
                index = 0,
                count = toolsCount,
                leadingIcon = { Icon(Icons.Outlined.Language, contentDescription = null) },
                enabled = canTranslate,
                trailingContent = {
                    Box {
                        TextButton(onClick = { translationOptionsExpanded = true }) {
                            Text(stringResource(R.string.browser_translate_options))
                            Icon(
                                imageVector = Icons.Outlined.ArrowDropDown,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        ZenMenu(
                            expanded = translationOptionsExpanded,
                            onDismissRequest = { translationOptionsExpanded = false },
                        ) {
                            ZenMenuGroup(index = 0, count = 1, transparent = true) {
                                ZenMenuItem(
                                    text = { Text(stringResource(R.string.browser_translate_language)) },
                                    onClick = {},
                                    enabled = false,
                                    index = 0,
                                    count = translationLanguageChoices.size + 1,
                                )
                                translationLanguageChoices.forEachIndexed { index, (code, name) ->
                                    ZenSelectableMenuItem(
                                        selected = code == translationLanguage,
                                        onClick = {
                                            translationOptionsExpanded = false
                                            onTranslationLanguageChange(code)
                                        },
                                        text = { Text(name) },
                                        index = index + 1,
                                        count = translationLanguageChoices.size + 1,
                                        selectedLeadingIcon = { ZenMenuCheck() },
                                    )
                                }
                            }
                        }
                    }
                },
            )
            HorizontalDivider(color = zen.ink.copy(alpha = 0.08f), thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
            if (translationActive) {
                ZenMenuItem(
                    text = { Text(stringResource(R.string.browser_translate_show_original)) },
                    onClick = onRestoreTranslation,
                    index = 1,
                    count = toolsCount,
                    leadingIcon = { Icon(Icons.Outlined.Restore, contentDescription = null) },
                )
                HorizontalDivider(color = zen.ink.copy(alpha = 0.08f), thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
            }
            ZenMenuItem(
                text = { Text(stringResource(R.string.browser_zoom_short)) },
                onClick = { if (MiniBrowserZoom.canReset(state.pageZoom)) viewModel.resetPageZoom() },
                index = if (translationActive) 2 else 1,
                count = toolsCount,
                leadingIcon = { Icon(Icons.Outlined.FormatSize, contentDescription = null) },
                trailingContent = {
                    ZoomControls(
                        zoom = state.pageZoom,
                        onZoomOut = viewModel::zoomOut,
                        onZoomIn = viewModel::zoomIn,
                        onReset = viewModel::resetPageZoom,
                    )
                },
            )
            HorizontalDivider(color = zen.ink.copy(alpha = 0.08f), thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
            ZenMenuItem(
                text = { Text(stringResource(R.string.browser_desktop_site_short)) },
                onClick = viewModel::toggleDesktopSite,
                index = if (translationActive) 3 else 2,
                count = toolsCount,
                leadingIcon = { Icon(Icons.Outlined.Laptop, contentDescription = null) },
                trailingContent = {
                    Switch(
                        checked = state.requestsDesktopSite,
                        onCheckedChange = { viewModel.toggleDesktopSite() },
                    )
                },
            )
            HorizontalDivider(color = zen.ink.copy(alpha = 0.08f), thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
            ZenMenuItem(
                text = { Text(stringResource(R.string.browser_site_settings)) },
                onClick = viewModel::openSiteSettings,
                index = if (translationActive) 4 else 3,
                count = toolsCount,
                leadingIcon = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                trailingContent = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                },
            )
            HorizontalDivider(color = zen.ink.copy(alpha = 0.08f), thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
            ZenMenuItem(
                text = { Text(stringResource(R.string.browser_copy_uncleaned_link)) },
                onClick = onCopyOriginalLink,
                index = toolsCount - 2,
                count = toolsCount,
                leadingIcon = { Icon(Icons.Outlined.Link, contentDescription = null) },
                enabled = hasPage,
            )
            HorizontalDivider(color = zen.ink.copy(alpha = 0.08f), thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
            ZenMenuItem(
                text = { Text(stringResource(R.string.browser_copy_markdown_link)) },
                onClick = {
                    val url = sleepy.haven.browser.data.cleanUrl(effectiveUrl)
                    copyLink(context, markdownLink(state.currentTitle, url))
                    viewModel.collapseMenu()
                    viewModel.confirmCopied()
                },
                index = toolsCount - 1,
                count = toolsCount,
                leadingIcon = { Icon(Icons.Outlined.Code, contentDescription = null) },
                enabled = hasPage,
            )
        }

        if (blockingCard != BlockingCard.Hidden) {
            BlockingFooter(
                card = blockingCard,
                onCardClick = onBlockingCard,
                onSettingsClick = viewModel::openSiteSettings,
            )
        }
    }
}

/** `[title](url)`, escaped so brackets in either part don't break the link. */
private fun markdownLink(title: String, url: String): String {
    val label = title.ifBlank { url }
        .replace("\n", " ")
        .replace("\\", "\\\\")
        .replace("[", "\\[")
        .replace("]", "\\]")
    val target = url.replace("(", "%28").replace(")", "%29")
    return "[$label]($target)"
}

private val translationLanguageChoices = listOf(
    "en", "hu", "es", "fr", "de", "it", "pt", "nl", "pl", "ru", "ja", "ko", "zh-CN", "ar",
).map { code ->
    code to Locale.forLanguageTag(code).getDisplayName(Locale.getDefault())
}

/** How long the menu's two pages take to cross-fade. */
internal const val MenuPageFadeMs = 160
