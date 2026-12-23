package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.ui.browser.typedSuggestionRows
import androidx.compose.foundation.interaction.DragInteraction
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sleepy.haven.browser.data.AppContextHolder
import sleepy.haven.browser.data.Bang
import sleepy.haven.browser.data.Bangs
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import sleepy.haven.browser.R
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import sleepy.haven.browser.data.SearchEngines
import sleepy.haven.browser.data.SearchSuggestions
import sleepy.haven.browser.data.SiteShortcut
import sleepy.haven.browser.data.SiteShortcuts
import sleepy.haven.browser.ui.browser.AddressSuggestion
import sleepy.haven.browser.ui.browser.LiveSearchSuggestionClient
import sleepy.haven.browser.ui.components.EyesIcons
import sleepy.haven.browser.data.BrowserHistory
import sleepy.haven.browser.data.PinnedPage
import sleepy.haven.browser.data.PinnedPages
import sleepy.haven.browser.ui.components.Favicon
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.theme.ZenType
import kotlinx.coroutines.delay

/**
 * The new-tab sheet overlays the current page or tab overview. A tap opens a
 * pinned or recent page directly in a new tab.
 */
@Composable
internal fun StartPage(
    onOpen: (String) -> Unit,
    onSubmit: (String) -> Unit,
    isPrivate: Boolean,
    onTogglePrivate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    val pins by PinnedPages.pins.collectAsState()
    val visits by BrowserHistory.visits.collectAsState()
    val recent = remember(visits, isPrivate) { if (isPrivate) emptyList() else visits.take(30) }
    var query by remember { mutableStateOf("") }
    val suggestionClient = remember { LiveSearchSuggestionClient() }
    var suggestions by remember { mutableStateOf<List<AddressSuggestion>>(emptyList()) }
    // A keyword, or "!" and a bang, and a space turns the field into a search of that site.
    var siteSearch by remember { mutableStateOf<SiteShortcut?>(null) }
    // Typing, or a site chip, takes the pinned tabs and the history off the page.
    val typing = query.isNotBlank() || siteSearch != null

    androidx.compose.runtime.LaunchedEffect(query, siteSearch) {
        val raw = query.trim()
        if (raw.isEmpty() || siteSearch != null) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        val history = BrowserHistory.suggestions(raw, null, limit = 3)
        suggestions = typedSuggestionRows(raw, history, emptyList())
        val url = SearchSuggestions.requestUrl(raw, SearchEngines.current)
        if (url != null) {
            delay(SearchSuggestions.DEBOUNCE_MS)
            val body = runCatching { suggestionClient.fetch(url) }.getOrNull()
            if (body != null) {
                suggestions = typedSuggestionRows(raw, history, SearchSuggestions.parse(body))
            }
        }
    }
    val listState = rememberLazyListState()
    // Dragging the list means reading it: the keyboard gets out of the way.
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    androidx.compose.runtime.LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }
    }
    val dismissThreshold = with(LocalDensity.current) { 72.dp.toPx() }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(onDismiss) {
                detectTapGestures { tap ->
                    if (tap.y < size.height * 0.28f) onDismiss()
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(maxHeight * 0.72f)
                .align(Alignment.BottomCenter)
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(zen.background)
                .pointerInput(onDismiss, dismissThreshold, listState) {
                    var dragDistance = 0f
                    var beganAtTop = false
                    detectVerticalDragGestures(
                        onDragStart = {
                            // A list too short to scroll never reports a drag of its own.
                            focusManager.clearFocus()
                            keyboard?.hide()
                            dragDistance = 0f
                            beganAtTop = !listState.canScrollBackward
                        },
                        onVerticalDrag = { change, dragAmount ->
                            if (beganAtTop && (dragAmount > 0f || dragDistance > 0f)) {
                                dragDistance = (dragDistance + dragAmount).coerceAtLeast(0f)
                                change.consume()
                            }
                        },
                        onDragEnd = {
                            if (dragDistance >= dismissThreshold) onDismiss()
                        },
                        onDragCancel = { dragDistance = 0f },
                    )
                },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = 24.dp,
                ),
            ) {
                item(key = "new-tab-search") {
                    StartPageSearchField(
                        query = query,
                        onQueryChange = { query = it },
                        siteSearch = siteSearch,
                        onSiteSearchChange = { siteSearch = it },
                        onSubmit = onSubmit,
                        isPrivate = isPrivate,
                        onTogglePrivate = onTogglePrivate,
                    )
                }
                item(key = "search-gap") {
                    Spacer(Modifier.height(20.dp))
                }
                if (siteSearch == null) item(key = "bang-chips") {
                    BangChips(query, Modifier.padding(bottom = 16.dp)) {
                        siteSearch = it
                        query = ""
                    }
                }
                if (query.isNotBlank() && suggestions.isNotEmpty()) {
                    item(key = "suggestions-label") {
                        SectionLabel(stringResource(R.string.whats_new_item_suggestions))
                    }
                    items(suggestions, key = { it.id }) { suggestion ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val visit = suggestion.visit
                                    val address = suggestion.address
                                    if (visit != null) {
                                        onOpen(visit.url)
                                    } else if (address != null) {
                                        onSubmit(address)
                                    } else {
                                        onSubmit(SearchSuggestions.target(suggestion.text, SearchEngines.current))
                                    }
                                }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // A page, or an address, shows its own icon; only a search phrase gets the magnifier.
                            val iconUrl = suggestion.visit?.url ?: suggestion.address ?: typedUrl(suggestion.text)
                            if (iconUrl != null) {
                                Favicon(urlString = iconUrl, size = 18.dp)
                            } else {
                                Icon(
                                    imageVector = androidx.compose.material.icons.Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = zen.ink.copy(alpha = 0.55f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = suggestion.text,
                                    style = ZenType.rounded(16, FontWeight.Medium),
                                    color = zen.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                suggestion.visit?.displayAddress?.let { address ->
                                    Text(
                                        text = address,
                                        style = ZenType.rounded(12, FontWeight.Normal),
                                        color = zen.ink.copy(alpha = 0.55f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    item(key = "suggestions-gap") {
                        Spacer(Modifier.height(16.dp))
                    }
                }
                if (!typing) item(key = "pinned-label") {
                    SectionLabel(stringResource(R.string.arc_pinned))
                }
                if (!typing) item(key = "pinned") {
                    if (pins.isEmpty()) {
                        Text(
                            text = stringResource(R.string.arc_pinned_empty),
                            style = ZenType.rounded(14, FontWeight.Medium),
                            color = zen.ink.copy(alpha = 0.55f),
                            modifier = Modifier.padding(bottom = 20.dp),
                        )
                    } else {
                        // Four equal slots to a row; more pins start a new row.
                        Column(
                            Modifier.padding(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pins.chunked(PinColumns).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    row.forEach { pin ->
                                        androidx.compose.runtime.key(pin.url) { PinnedTile(pin, onOpen, Modifier.weight(1f)) }
                                    }
                                    repeat(PinColumns - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
                if (!typing && recent.isNotEmpty()) {
                    item(key = "history-label") {
                        SectionLabel(stringResource(R.string.history_title))
                    }
                    items(recent, key = { it.url }) { visit ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpen(visit.url) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Favicon(urlString = visit.url, size = 22.dp)
                            Spacer(Modifier.width(14.dp))
                            Text(
                                text = visit.title.ifEmpty { visit.displayAddress },
                                style = ZenType.rounded(16, FontWeight.Medium),
                                color = zen.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StartPageSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    siteSearch: SiteShortcut?,
    onSiteSearchChange: (SiteShortcut?) -> Unit,
    onSubmit: (String) -> Unit,
    isPrivate: Boolean,
    onTogglePrivate: () -> Unit,
) {
    val zen = LocalZenColors.current
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val placeholder = siteSearch?.let { stringResource(R.string.browser_search_site, it.name) }
        ?: stringResource(R.string.browser_search_placeholder)

    // Once per sheet: scrolling this field off the list and back must not raise the keyboard again.
    var autoFocused by rememberSaveable { mutableStateOf(false) }
    // Offline dictation; the words land in the field so they can be fixed first.
    var dictating by remember { mutableStateOf(false) }
    // The field comes back once dictation ends; put the cursor in it then.
    var dictated by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(dictating) {
        if (!dictating && dictated) focusRequester.requestFocus()
        if (dictating) dictated = true
    }

    fun submit() {
        val text = query.trim()
        val shortcut = siteSearch
        if (shortcut != null) {
            // The words are the site's search term; nothing typed opens the site.
            onSubmit(if (text.isEmpty()) shortcut.homeUrl else shortcut.searchUrl(text))
            focusManager.clearFocus()
            keyboard?.hide()
        } else if (text.isNotEmpty()) {
            // "!yt cats" and "cats !yt" typed out in full reach a bang's site without the chip.
            val bang = Bangs.resolve(text)
            onSubmit(
                when {
                    bang == null -> text
                    bang.second.isEmpty() -> bang.first.toShortcut().homeUrl
                    else -> bang.first.toShortcut().searchUrl(bang.second)
                },
            )
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }

    val view = LocalView.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            // Asked for the moment the field is placed, as the sheet starts to rise: waiting
            // for an effect left the keyboard trailing behind it.
            .onGloballyPositioned {
                if (!autoFocused) {
                    autoFocused = true
                    focusRequester.requestFocus()
                    keyboard?.show()
                    ViewCompat.getWindowInsetsController(view)?.show(WindowInsetsCompat.Type.ime())
                }
            },
        shape = CircleShape,
        color = zen.lift,
    ) {
        if (dictating) {
            sleepy.haven.browser.voice.InlineDictation(onText = onQueryChange, onDone = { dictating = false })
        } else Row(
            modifier = Modifier
                .fillMaxSize()
                .clickable { focusRequester.requestFocus() }
                .padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            siteSearch?.let { shortcut ->
                SiteSearchChip(shortcut = shortcut, onClear = { onSiteSearchChange(null) })
            }
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = ZenType.rounded(16, FontWeight.Normal),
                        color = zen.ink.copy(alpha = 0.58f),
                        maxLines = 1,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { text ->
                        // Typing a bang fetches the list the first time, if it is not on the phone yet.
                        if (text.startsWith("!") && AppContextHolder.isInitialized) Bangs.fetchIfMissing(AppContextHolder.appContext)
                        val hit = if (siteSearch == null) {
                            SiteShortcuts.activation(text, SiteShortcuts.shortcuts.value)
                                ?: Bangs.activation(text)?.toShortcut()
                        } else {
                            null
                        }
                        if (hit != null) {
                            onSiteSearchChange(hit)
                            onQueryChange("")
                        } else {
                            onQueryChange(text)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        // Backspace in an empty field takes the chip off.
                        .onPreviewKeyEvent { event ->
                            if (
                                siteSearch != null &&
                                query.isEmpty() &&
                                event.type == KeyEventType.KeyDown &&
                                event.key == Key.Backspace
                            ) {
                                onSiteSearchChange(null)
                                true
                            } else {
                                false
                            }
                        },
                    textStyle = ZenType.rounded(16, FontWeight.Normal).copy(color = zen.ink),
                    cursorBrush = SolidColor(zen.ink),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                )
            }
            IconButton(onClick = {
                focusManager.clearFocus()
                keyboard?.hide()
                dictating = true
            }) {
                Icon(
                    imageVector = Icons.Outlined.Mic,
                    contentDescription = stringResource(R.string.browser_voice_input),
                    tint = zen.ink.copy(alpha = 0.55f),
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(onClick = onTogglePrivate) {
                Icon(
                    painter = if (isPrivate) {
                        androidx.compose.ui.res.painterResource(R.drawable.ic_incognito)
                    } else {
                        rememberVectorPainter(EyesIcons.Open)
                    },
                    contentDescription = stringResource(R.string.browser_incognito),
                    tint = zen.ink.copy(alpha = 0.55f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val zen = LocalZenColors.current
    Text(
        text = text,
        style = ZenType.rounded(13, FontWeight.SemiBold),
        color = zen.ink.copy(alpha = 0.6f),
        modifier = Modifier.padding(bottom = 10.dp, start = 4.dp),
    )
}

private const val PinColumns = 4

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedTile(pin: PinnedPage, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val zen = LocalZenColors.current
    val shape = RoundedCornerShape(16.dp)
    var menuOpen by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .clip(shape)
            .background(zen.lift)
            // Not a raw gesture detector: that kept the first onOpen it saw,
            // and a screen reader could not press the tile.
            .combinedClickable(
                onClick = { onOpen(pin.url) },
                onLongClick = { menuOpen = true },
            )
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
            Favicon(urlString = pin.url, size = 28.dp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = pin.title.ifEmpty { pin.url.substringAfter("://").removePrefix("www.").substringBefore('/') },
            style = ZenType.rounded(12, FontWeight.Medium),
            color = zen.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ZenMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            ZenMenuGroup(index = 0, count = 1) {
                ZenMenuItem(
                    text = { Text(stringResource(R.string.arc_unpin_home)) },
                    onClick = {
                        menuOpen = false
                        PinnedPages.remove(pin.url)
                    },
                    index = 0,
                    count = 1,
                )
            }
        }
    }
}

/** "!" and a few letters shows the bangs they could be, as chips to tap. Nothing otherwise. */
@Composable
internal fun BangChips(query: String, modifier: Modifier = Modifier, onPick: (SiteShortcut) -> Unit) {
    val ready by Bangs.ready.collectAsState()
    var chips by remember { mutableStateOf<List<Bang>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(query, ready) {
        val word = query.removePrefix("!")
        chips = if (ready && query.length >= 2 && query.startsWith("!") && word.none { it.isWhitespace() }) {
            withContext(Dispatchers.Default) {
                Bangs.search(word).filter { Bangs.lookup(it.trigger) != null }.take(10)
            }
        } else {
            emptyList()
        }
    }
    if (chips.isEmpty()) return
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        chips.forEach { bang -> BangChip(bang) { onPick(bang.toShortcut()) } }
    }
}

/** A bang to tap: it puts the site chip in the field, like a shortcut does. */
@Composable
private fun BangChip(bang: Bang, onClick: () -> Unit) {
    val zen = LocalZenColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(zen.coral.copy(alpha = if (zen.isDark) 0.22f else 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
            .height(34.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Favicon(urlString = bang.toShortcut().homeUrl, size = 14.dp)
        Text(
            text = bang.name,
            style = ZenType.rounded(13, FontWeight.SemiBold),
            color = zen.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = 120.dp)
                .padding(start = 6.dp),
        )
        Text(
            text = "!${bang.trigger}",
            style = ZenType.rounded(12, FontWeight.Normal),
            color = zen.ink.copy(alpha = 0.55f),
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}
