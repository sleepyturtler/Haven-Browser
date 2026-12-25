package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.webapp.WebAppActivity
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.OpenPage
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.browser.BrowserPages
import sleepy.haven.browser.ui.browser.PageSession
import sleepy.haven.browser.data.PinnedPages
import sleepy.haven.browser.ui.components.Favicon
import sleepy.haven.browser.ui.components.PinDestination
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.PaperDark
import sleepy.haven.browser.ui.theme.PrivateInk
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuGroupGap
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.ui.theme.zenMenuItemColors
import sleepy.haven.browser.util.Haptics
import sleepy.haven.browser.util.PageTitle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One page: the whole screen in small, its icon and name above it. */
@Composable
internal fun OpenPageCard(
    page: OpenPage,
    pages: BrowserPages,
    isCurrent: Boolean,
    hidesPicture: Boolean,
    /** Growing to the whole screen: it casts nothing. */
    isExpanding: Boolean,
    expansion: () -> Float,
    /** Nothing lies on top of this card, so its name has the whole width. */
    isFrontCard: Boolean,
    width: Dp,
    height: Dp,
    offset: () -> Float,
    reveal: () -> Float,
    menuOpen: Boolean,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onOpen: () -> Unit,
    spaces: List<ZenSpaces.ZenSpace>,
    /** Signed in and with spaces, the menu offers "Pin to space". */
    canPin: Boolean,
    onClose: () -> Unit,
    onPin: (PinDestination) -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    val context = LocalContext.current
    val title = when {
        // A private page keeps its site to itself: one name for all of them.
        page.isPrivate -> stringResource(R.string.kept_private_tab)
        page.url.isEmpty() -> stringResource(R.string.kept_new_page)
        else -> PageTitle.headline(page.title, page.url)
    }
    val currentLabel = stringResource(R.string.kept_current_page)
    val closeLabel = stringResource(R.string.kept_close_page)
    val session = remember(page.id) { pages.session(page.id) }
    val cornerPx = rememberDeckCardCornerPx()
    val shape = remember(cornerPx) { RoundedCornerShape(cornerPx) }
    val surface = MaterialTheme.colorScheme.surface
    val iconSide = 22.dp
    val headerInset = 20.dp
    val iconGap = 8.dp

    // Only the cards near the focus hold a picture. Derived, so the card does
    // not recompose with every frame of a swipe, only as it crosses the edge.
    val currentOffset by rememberUpdatedState(offset)
    val near by remember {
        derivedStateOf { currentOffset().let { it > -PICTURE_CARDS_BEHIND && it < PICTURE_CARDS_AHEAD } }
    }
    LaunchedEffect(page.id, near) {
        session?.let { if (near) pages.loadShot(it) else pages.dropShot(it) }
    }

    Box(modifier.requiredSize(width, height)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = if (hidesPicture) 0f else 1f }
                .shadow(
                    elevation = if (isExpanding) 0.dp else 7.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.3f),
                    spotColor = Color.Black.copy(alpha = 0.3f),
                )
                .graphicsLayer {
                    // Grown to the page, its bottom edge meets the bar's plate
                    // and its top edge the status bar's strip. The top squares
                    // off only over the last stretch: until then it is a card.
                    val grown = if (isExpanding) expansion() else 0f
                    val bottom = cornerPx * (1f - grown)
                    val late = ((grown - 0.7f) / 0.3f).coerceIn(0f, 1f)
                    val top = cornerPx * (1f - late * late * (3f - 2f * late))
                    this.shape = RoundedCornerShape(top, top, bottom, bottom)
                    clip = true
                }
                // The deck's gestures sit on its parent; TalkBack needs them here.
                .semantics {
                    contentDescription = if (isCurrent) "$title, $currentLabel" else title
                    onClick {
                        onOpen()
                        true
                    }
                    onLongClick {
                        onMenuOpen()
                        true
                    }
                    customActions = listOf(
                        CustomAccessibilityAction(closeLabel) {
                            onClose()
                            true
                        },
                    )
                },
        ) {
            if (page.isPrivate) {
                PrivatePageCover()
            } else {
                OpenPageShot(page = page, session = session, surface = surface)
            }
            // Cards the deck is not resting on sit a little in the dark, the
            // ones behind more than the one lying on top. On a dark background
            // the shadows hardly show, so the dimming does more of the work.
            val dark = zen.isDark
            Box(
                Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val away = offset()
                        val dim = if (dark) {
                            if (away < 0f) min(0.45f, -away * 0.3f) else min(0.26f, away * 0.22f)
                        } else {
                            if (away < 0f) min(0.3f, -away * 0.2f) else min(0.16f, away * 0.14f)
                        }
                        drawRect(Color.Black, alpha = dim)
                    },
            )
            // Dark: a faint light rim draws each card's edge over the one below.
            if (dark && !isExpanding) {
                Box(Modifier.fillMaxSize().border(0.75.dp, Color.White.copy(alpha = 0.14f), shape))
            }
        }
        Row(
            modifier = Modifier
                .wrapContentSize(unbounded = true, align = Alignment.TopStart)
                .offset(x = headerInset, y = -(iconSide + iconGap))
                .graphicsLayer {
                    alpha = reveal() * (1f - (max(0f, -offset() - 1.5f) * 2f).coerceAtMost(1f))
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(iconGap),
        ) {
            if (page.isPrivate) {
                Icon(
                    painter = painterResource(R.drawable.ic_incognito),
                    contentDescription = null,
                    tint = zen.ink,
                    modifier = Modifier.size(iconSide),
                )
            } else if (page.url.isNotEmpty()) {
                Favicon(urlString = page.url, size = iconSide)
            } else {
                Spacer(Modifier.size(iconSide))
            }
            val room = if (isFrontCard) width - headerInset * 2 else width * 0.727f - 12.dp
            Text(
                text = title,
                style = ZenType.rounded(14, FontWeight.SemiBold),
                color = zen.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .widthIn(max = (room - iconSide - iconGap).coerceAtLeast(0.dp))
                    .graphicsLayer {
                        alpha = 1f - (abs(offset()) * 2.5f).coerceAtMost(1f)
                    },
            )
        }
        val appScope = rememberCoroutineScope()
        val pageFailed = session?.viewModel?.state?.collectAsState()?.value?.pageError != null
        PageCardMenu(
            expanded = menuOpen,
            page = page,
            canKeep = pages.keepsOnlyChosenPages() && pages.store.canKeep(page, pageFailed),
            spaces = spaces,
            canPin = canPin,
            onDismiss = onMenuDismiss,
            onToggleKeep = {
                onMenuDismiss()
                session?.let { pages.toggleKeep(it.id) }
            },
            onPin = { destination ->
                onMenuDismiss()
                onPin(destination)
            },
            onCopy = {
                onMenuDismiss()
                copyLink(context, page.url)
            },
            onSuperCopy = {
                onMenuDismiss()
                copyLink(context, sleepy.haven.browser.data.cleanUrl(page.url))
            },
            onShare = {
                onMenuDismiss()
                onShare()
            },
            onAddAsApp = {
                onMenuDismiss()
                appScope.launch { WebAppActivity.addToHomeScreen(context, page.url, page.title) }
            },
            onClose = onClose,
        )
    }
}

/**
 * A private page in the overview, and on its way there: no picture of the
 * site, only the private page's dark surface, its eyes and its name, in the
 * system's own white.
 */
@Composable
internal fun PrivatePageCover(
    modifier: Modifier = Modifier,
    /** Around the part a card shows: the flying page centers its eyes where the card will. */
    contentPadding: PaddingValues = PaddingValues(),
) {
    // Laid out at a card's size and only scaled to the size it is shown at, so
    // the name does not shift as the card takes over from the flying page.
    BoxWithConstraints(
        modifier.fillMaxSize().background(PaperDark).padding(contentPadding),
        contentAlignment = Alignment.Center,
    ) {
        val factor = maxWidth / PrivateCoverCardWidth
        Column(
            modifier = Modifier.graphicsLayer {
                scaleX = factor
                scaleY = factor
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_incognito),
                contentDescription = null,
                tint = PrivateInk,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.browser_incognito),
                style = ZenType.rounded(17, FontWeight.SemiBold),
                color = PrivateInk,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** A focused card's width on a phone, where the cover's sizes are drawn at. */
private val PrivateCoverCardWidth = 276.dp

/**
 * The page as it looked when it was last on screen, on its own color; its
 * favicon until then. Only the page: the status bar's strip is not part of a card.
 */
@Composable
private fun OpenPageShot(page: OpenPage, session: PageSession?, surface: Color) {
    val state = session?.viewModel?.state?.collectAsState()?.value
    val color = state?.siteThemeColor.takeIf { state?.pageError == null } ?: surface
    val shot = session?.shot
    Box(
        Modifier
            .fillMaxSize()
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        if (shot != null) {
            Image(
                bitmap = shot,
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (page.url.isNotEmpty()) {
            Favicon(urlString = page.url, size = 36.dp)
        }
    }
}

/** Long press. Pin to space offers each space and, for a pin, its folders. */
@Composable
private fun PageCardMenu(
    expanded: Boolean,
    page: OpenPage,
    canKeep: Boolean,
    spaces: List<ZenSpaces.ZenSpace>,
    canPin: Boolean,
    onDismiss: () -> Unit,
    onToggleKeep: () -> Unit,
    onPin: (PinDestination) -> Unit,
    onCopy: () -> Unit,
    onSuperCopy: () -> Unit,
    onShare: () -> Unit,
    onAddAsApp: () -> Unit,
    onClose: () -> Unit,
) {
    var pinning by remember(expanded) { mutableStateOf(false) }
    ZenMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (pinning) {
            // Every space, then its folders, in the one group of destinations.
            val targets = spaces.map { space ->
                Triple(PinDestination(spaceId = space.id), space.name, 0)
            }
            ZenMenuGroup(index = 0, count = 1) {
                targets.forEachIndexed { index, (destination, name, depth) ->
                    ZenMenuItem(
                        text = { Text(name) },
                        onClick = { onPin(destination) },
                        index = index,
                        count = targets.size,
                        modifier = if (depth > 0) Modifier.padding(start = 12.dp * depth) else Modifier,
                    )
                }
            }
            return@ZenMenu
        }
        val hasUrl = page.url.isNotEmpty()
        val showsPin = hasUrl && canPin
        val showsHomePin = hasUrl && !page.isPrivate
        val homePins by PinnedPages.pins.collectAsState()
        val homePinned = homePins.any { it.url == page.url }
        val actionCount = (if (canKeep) 1 else 0) + (if (showsPin) 1 else 0) + (if (hasUrl) 3 else 0) +
            (if (showsHomePin) 2 else 0)
        if (actionCount > 0) {
            val keepIndex = if (canKeep) 0 else -1
            val pinIndex = if (canKeep) 1 else 0
            val copyIndex = if (showsPin) pinIndex + 1 else pinIndex
            val shareIndex = copyIndex + 2
            val appIndex = shareIndex + 1
            val homeIndex = appIndex + 1
            ZenMenuGroup(index = 0, count = 2) {
                if (canKeep) {
                    ZenMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (page.chosen) R.string.browser_kept else R.string.browser_keep_page,
                                ),
                            )
                        },
                        onClick = onToggleKeep,
                        index = keepIndex,
                        count = actionCount,
                        leadingIcon = {
                            Icon(
                                imageVector = if (page.chosen) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = null,
                            )
                        },
                    )
                }
                if (showsPin) {
                    ZenMenuItem(
                        text = { Text(stringResource(R.string.kept_pin_to_space)) },
                        onClick = { pinning = true },
                        index = pinIndex,
                        count = actionCount,
                        enabled = spaces.isNotEmpty(),
                        leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                        trailingContent = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = null,
                            )
                        },
                    )
                }
                if (hasUrl) {
                    ZenMenuItem(
                        text = { Text(stringResource(R.string.kept_copy_link)) },
                        onClick = onCopy,
                        index = copyIndex,
                        count = actionCount,
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                    )
                    ZenMenuItem(
                        text = { Text("Super copy") },
                        onClick = onSuperCopy,
                        index = copyIndex + 1,
                        count = actionCount,
                        leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null) },
                    )
                    ZenMenuItem(
                        text = { Text(stringResource(R.string.browser_share)) },
                        onClick = onShare,
                        index = shareIndex,
                        count = actionCount,
                        leadingIcon = { Icon(Icons.Outlined.Share, contentDescription = null) },
                    )
                }
                if (showsHomePin) {
                    ZenMenuItem(
                        text = { Text(stringResource(R.string.kept_add_as_app)) },
                        onClick = onAddAsApp,
                        index = appIndex,
                        count = actionCount,
                        leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                    )
                    ZenMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (homePinned) R.string.arc_unpin_home else R.string.arc_pin_home,
                                ),
                            )
                        },
                        onClick = {
                            PinnedPages.toggle(page.url, page.title)
                            onDismiss()
                        },
                        index = homeIndex,
                        count = actionCount,
                        leadingIcon = { Icon(Icons.Outlined.PushPin, contentDescription = null) },
                    )
                }
            }
            ZenMenuGroupGap()
        }
        ZenMenuGroup(index = 1, count = 2) {
            ZenMenuItem(
                text = {
                    Text(
                        stringResource(R.string.kept_close_page),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = onClose,
                index = 0,
                count = 1,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                colors = zenMenuItemColors(
                    textColor = MaterialTheme.colorScheme.error,
                    iconColor = MaterialTheme.colorScheme.error,
                ),
            )
        }
    }
}

/** Long press on a link or an image in a page: the same grouped menus, in a dialog. */
@Composable
internal fun LinkMenu(
    menu: BrowserHitMenu,
    onOpenInNewPage: () -> Unit,
    onCopy: () -> Unit,
    onSuperCopy: () -> Unit,
    onShare: () -> Unit,
    onSaveImage: () -> Unit,
    onOpenImageInNewPage: () -> Unit,
    onCopyImage: () -> Unit,
    onCopyImageFile: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(menu.title, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                val link = menu.link
                if (link != null) {
                    ZenMenuGroup(index = 0, count = if (menu.hasImageActions) 2 else 1) {
                        ZenMenuItem(
                            text = { Text(stringResource(R.string.browser_open_in_new_page)) },
                            onClick = onOpenInNewPage,
                            index = 0,
                            count = 4,
                        )
                        ZenMenuItem(
                            text = { Text(stringResource(R.string.kept_copy_link)) },
                            onClick = onCopy,
                            index = 1,
                            count = 4,
                        )
                        ZenMenuItem(
                            text = { Text("Super copy") },
                            onClick = onSuperCopy,
                            index = 2,
                            count = 4,
                        )
                        ZenMenuItem(
                            text = { Text(stringResource(R.string.browser_share)) },
                            onClick = onShare,
                            index = 3,
                            count = 4,
                        )
                    }
                }
                if (menu.hasImageActions) {
                    // The image's own actions sit below the link's, as two groups.
                    if (link != null) ZenMenuGroupGap()
                    val imageActions = buildList {
                        if (menu.canSaveImage) add(R.string.browser_image_save to onSaveImage)
                        if (menu.canOpenImage) add(R.string.browser_image_open to onOpenImageInNewPage)
                        if (menu.canCopyImage) {
                            add(R.string.browser_image_copy_file to onCopyImageFile)
                            add(R.string.browser_image_copy to onCopyImage)
                        }
                    }
                    ZenMenuGroup(
                        index = if (link != null) 1 else 0,
                        count = if (link != null) 2 else 1,
                    ) {
                        imageActions.forEachIndexed { index, (label, action) ->
                            ZenMenuItem(
                                text = { Text(stringResource(label)) },
                                onClick = action,
                                index = index,
                                count = imageActions.size,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
    )
}

internal fun copyLink(context: Context, url: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("URL", url))
    Haptics.perform(context, Haptics.Kind.SELECTION)
}
