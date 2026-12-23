package sleepy.haven.browser.ui.screens

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import sleepy.haven.browser.ui.components.EyesIcons
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.outlined.Close
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import sleepy.haven.browser.data.SiteShortcut
import sleepy.haven.browser.ui.components.Favicon
import sleepy.haven.browser.data.BrowserVisit
import sleepy.haven.browser.ui.browser.AddressSuggestion
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenListItem
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.ui.theme.liftBorder

// MARK: - Suggestions

/**
 * The address list, as a card floating over the page with the app's native
 * list rows, the same layer as the open menu.
 *
 * One list, keyed by what each row says: the model puts the pages from the
 * history first and appends the engine's phrases, so a row that stays is not
 * rebuilt when an answer changes the rows around it.
 */
@Composable
internal fun SuggestionPanel(
    rows: List<AddressSuggestion>,
    onSelectVisit: (BrowserVisit) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = zen.background,
        shadowElevation = 12.dp,
    ) {
        // The list can outgrow the space over the keyboard, so it scrolls
        // inside its own card instead of pushing the bar off the screen.
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
        ) {
            rows.forEach { row ->
                key(row.id) {
                    SuggestionRow(row = row, onSelectVisit = onSelectVisit, onSelect = onSelect)
                }
            }
        }
    }
}

/** A page prints its name over its address, a search phrase prints alone. */
@Composable
private fun SuggestionRow(
    row: AddressSuggestion,
    onSelectVisit: (BrowserVisit) -> Unit,
    onSelect: (String) -> Unit,
) {
    val visit = row.visit
    ZenListItem(
        headline = row.text,
        supportingText = visit?.displayAddress,
        singleLine = true,
        onClick = { if (visit != null) onSelectVisit(visit) else onSelect(row.address ?: row.text) },
        leadingContent = {
            // A page, or an address, shows its own icon; only a search phrase gets the magnifier.
            val iconUrl = visit?.url ?: row.address
            if (iconUrl != null) {
                Favicon(urlString = iconUrl, size = 18.dp)
            } else {
                Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        },
    )
}

// MARK: - Composer

@Composable
internal fun ComposerBar(
    addressText: TextFieldValue,
    onAddressTextChange: (TextFieldValue) -> Unit,
    focusRequester: FocusRequester,
    onAddressFocusedChange: (Boolean) -> Unit,
    onSubmitAddress: (String) -> Unit,
    onCancel: () -> Unit,
    barColor: Color,
    isPrivate: Boolean?,
    onTogglePrivate: () -> Unit,
    /** The site shortcut that is on, shown as a chip before the text. */
    siteSearch: SiteShortcut? = null,
    onClearSiteSearch: () -> Unit = {},
) {
    val zen = LocalZenColors.current
    // The composer is composed by the address state, so its field reports
    // `false` once before the screen's focus request lands. Only a loss after a
    // real gain ends the edit: tapping the page takes the keyboard away, and
    // the bar must close the editor the way Cancel does instead of staying an
    // editor without a keyboard.
    var hadFocus by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pane(DockShape, zen.lift)
            .padding(horizontal = 6.dp)
            .height(BarHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: leave the field. Android browsers put the way back here, and
        // keep the trailing side for clearing the text.
        IconButton(
            onClick = onCancel,
            shapes = IconButtonDefaults.shapes(shape = CircleShape),
            modifier = Modifier.size(32.dp),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = Color.Transparent,
                contentColor = zen.ink.copy(alpha = 0.8f),
            ),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.common_cancel),
                modifier = Modifier.size(18.dp),
            )
        }
        if (siteSearch != null) {
            SiteSearchChip(shortcut = siteSearch, onClear = onClearSiteSearch)
        }
        BasicTextField(
            value = addressText,
            onValueChange = onAddressTextChange,
            singleLine = true,
            textStyle = ZenType.rounded(16, FontWeight.Medium).copy(color = zen.ink),
            cursorBrush = SolidColor(zen.ink),
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Go,
                // A site's search takes words, not an address.
                keyboardType = if (siteSearch != null) KeyboardType.Text else KeyboardType.Uri,
                autoCorrectEnabled = false,
            ),
            keyboardActions = KeyboardActions(onGo = { onSubmitAddress(addressText.text) }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester)
                // Backspace in an empty field takes the chip off, like a tag
                // in a tag field: the way out that needs no tap.
                .onPreviewKeyEvent { event ->
                    if (
                        siteSearch != null &&
                        addressText.text.isEmpty() &&
                        event.type == KeyEventType.KeyDown &&
                        event.key == Key.Backspace
                    ) {
                        onClearSiteSearch()
                        true
                    } else {
                        false
                    }
                }
                // Only a focus *gain* is reported: the composer is composed by
                // the address state, so its first attach reports `false` and
                // would close the field again on the same frame. Closing is
                // explicit (Cancel, submit, back).
                .onFocusChanged { focus ->
                    if (focus.isFocused) {
                        hadFocus = true
                        onAddressFocusedChange(true)
                    } else if (hadFocus) {
                        // Losing the focus ends the edit; a submit that clears
                        // the focus itself has loaded the address already.
                        onAddressFocusedChange(false)
                    }
                },
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (addressText.text.isEmpty()) {
                        Text(
                            text = if (siteSearch != null) {
                                stringResource(R.string.browser_search_site, siteSearch.name)
                            } else {
                                stringResource(R.string.browser_search_placeholder)
                            },
                            style = ZenType.rounded(16, FontWeight.Medium),
                            color = zen.ink.copy(alpha = 0.5f),
                            maxLines = 1,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (addressText.text.isNotEmpty()) {
            IconButton(
                onClick = { onAddressTextChange(TextFieldValue("", selection = TextRange.Zero)) },
                shapes = IconButtonDefaults.shapes(shape = CircleShape),
                modifier = Modifier.size(32.dp),
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = zen.ink.copy(alpha = 0.55f),
                ),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Cancel,
                    contentDescription = stringResource(R.string.browser_clear_search),
                    modifier = Modifier.size(18.dp),
                )
            }
        } else if (isPrivate != null) {
            // Nothing typed into a new page yet: the clear button's slot
            // chooses whether the page opens private.
            PrivateToggle(isPrivate = isPrivate, onToggle = onTogglePrivate)
        }
    }
}

/** The site whose search is on: its icon and name, and a close to go back to the normal bar. */
@Composable
internal fun SiteSearchChip(shortcut: SiteShortcut, onClear: () -> Unit) {
    val zen = LocalZenColors.current
    val description = stringResource(R.string.browser_search_site_off, shortcut.name)
    Row(
        modifier = Modifier
            .padding(start = 2.dp, end = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(zen.coral.copy(alpha = if (zen.isDark) 0.22f else 0.14f))
            .padding(start = 8.dp, end = 2.dp)
            .height(30.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Favicon(urlString = shortcut.homeUrl, size = 14.dp)
        Text(
            text = shortcut.name,
            style = ZenType.rounded(13, FontWeight.SemiBold),
            color = zen.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .widthIn(max = 110.dp)
                .padding(start = 6.dp),
        )
        IconButton(
            onClick = onClear,
            modifier = Modifier
                .size(26.dp)
                .semantics { contentDescription = description },
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = null,
                tint = zen.ink.copy(alpha = 0.6f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * Open eyes for a normal page; lowered lids once it is private. The field is
 * short, so no label: the private page says so behind it.
 */
@Composable
private fun PrivateToggle(isPrivate: Boolean, onToggle: () -> Unit) {
    val zen = LocalZenColors.current
    val label = stringResource(R.string.browser_incognito)
    val hint = stringResource(R.string.browser_incognito_hint)
    Row(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .toggleable(value = isPrivate, role = Role.Switch, onValueChange = { onToggle() })
            .semantics { contentDescription = "$label. $hint" }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = if (isPrivate) painterResource(R.drawable.ic_incognito) else rememberVectorPainter(EyesIcons.Open),
            contentDescription = null,
            tint = zen.ink.copy(alpha = if (isPrivate) 0.8f else 0.45f),
            modifier = Modifier.size(20.dp),
        )
    }
}
