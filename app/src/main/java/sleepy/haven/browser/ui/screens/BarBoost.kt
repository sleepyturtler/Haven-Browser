package sleepy.haven.browser.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.Boost
import sleepy.haven.browser.data.BoostMode
import sleepy.haven.browser.data.SiteBoosts
import sleepy.haven.browser.data.foldedSiteHost
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuGroupGap
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.util.rememberHaptic

/** What the Boost page needs from the screen that owns the page being boosted. */
internal class BoostHooks(
    val host: String,
    /** The Boost changed: send it to the open page so the change shows at once. */
    val onChanged: () -> Unit,
    /** Close the menu and let the user tap elements to remove them. */
    val onZap: () -> Unit,
    /** Close the menu to look at the page with the unsaved changes on it. */
    val onPreview: () -> Unit,
)

private val BackgroundChoices = listOf("#FFFFFF", "#F4ECD8", "#1E1E1E", "#000000", "#0B1F33", "#1F2A1F")
private val TextChoices = listOf("#111111", "#4B3A2A", "#E8E8E8", "#FFFFFF", "#FFD866", "#9CDCFE")
private val LinkChoices = listOf("#0A66FF", "#FF5A3C", "#2EA043", "#BB86FC", "#F5A623", "#00BCD4")

/**
 * The menu's page for the site on screen: how it looks, as one Boost that
 * applies every time the site opens. Changes show on the open page at once.
 */
@Composable
internal fun BoostMenuPage(
    hooks: BoostHooks,
    onBack: () -> Unit,
) {
    val zen = LocalZenColors.current
    val context = LocalContext.current
    val all by SiteBoosts.all.collectAsState()
    val drafts by SiteBoosts.drafts.collectAsState()
    val key = foldedSiteHost(hooks.host)
    val saved = all[key]
    val draft = drafts[key]
    // What the page shows now: the unsaved preview if there is one.
    val boost = draft ?: saved ?: Boost()
    val dirty = draft != null && draft != (saved ?: Boost())
    val haptic = rememberHaptic()

    LaunchedEffect(Unit) {
        SiteBoosts.ensureLoaded(context)
    }

    // A change is a preview: it shows on the page at once and is saved with Save.
    fun change(transform: (Boost) -> Boost) {
        SiteBoosts.setDraft(hooks.host, transform(boost))
        hooks.onChanged()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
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
                    .padding(start = 4.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                        tint = zen.ink,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.boost_title),
                        style = ZenType.rounded(15, FontWeight.SemiBold),
                        color = zen.ink,
                    )
                    Text(
                        text = if (dirty) stringResource(R.string.boost_unsaved, hooks.host) else hooks.host,
                        style = ZenType.rounded(12, FontWeight.Medium),
                        color = if (dirty) zen.coral else zen.ink.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = boost.enabled,
                    onCheckedChange = {
                        haptic.tick()
                        // An untouched Boost has nothing to switch, so this only
                        // sticks once something else has been changed.
                        change { b -> b.copy(enabled = it) }
                    },
                )
            }
        }

        ZenMenuGroup(index = 0, count = 1) {
            ReaderOption(stringResource(R.string.boost_text_size)) {
                SizeStepper(
                    percent = boost.textScale,
                    canShrink = boost.textScale > Boost.MIN_TEXT_SCALE,
                    canGrow = boost.textScale < Boost.MAX_TEXT_SCALE,
                    onShrink = { change { it.stepped(-1) } },
                    onGrow = { change { it.stepped(1) } },
                    onReset = { change { it.copy(textScale = 100) } },
                )
            }
            ReaderDivider()
            ReaderOption(stringResource(R.string.boost_mode)) {
                BoostMode.entries.forEach { mode ->
                    ReaderChoice(
                        selected = boost.mode == mode,
                        label = stringResource(mode.labelRes()),
                        modifier = Modifier.weight(1f),
                        onClick = { change { it.copy(mode = mode) } },
                    )
                }
            }
            ReaderDivider()
            ReaderOption(stringResource(R.string.boost_background)) {
                ColorChoices(BackgroundChoices, boost.background) { picked -> change { it.copy(background = picked) } }
            }
            ReaderDivider()
            ReaderOption(stringResource(R.string.boost_text)) {
                ColorChoices(TextChoices, boost.text) { picked -> change { it.copy(text = picked) } }
            }
            ReaderDivider()
            ReaderOption(stringResource(R.string.boost_links)) {
                ColorChoices(LinkChoices, boost.link) { picked -> change { it.copy(link = picked) } }
            }
        }

        ZenMenuGroupGap()

        ZenMenuGroup(index = 0, count = 1) {
            Surface(
                onClick = { haptic.click(); hooks.onZap() },
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, tint = zen.coral)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.boost_zap),
                            style = ZenType.rounded(15, FontWeight.SemiBold),
                            color = zen.ink,
                        )
                        Text(
                            text = stringResource(R.string.boost_zap_hint),
                            style = ZenType.rounded(12, FontWeight.Normal),
                            color = zen.ink.copy(alpha = 0.55f),
                        )
                    }
                }
            }
            if (boost.zapped.isNotEmpty()) {
                ReaderDivider()
                ReaderOption(stringResource(R.string.boost_zapped, boost.zapped.size)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        boost.zapped.take(6).forEach { selector ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = selector,
                                    style = ZenType.rounded(12, FontWeight.Normal).copy(fontFamily = FontFamily.Monospace),
                                    color = zen.ink.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { haptic.tick(); change { b -> b.copy(zapped = b.zapped - selector) } },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.boost_undo),
                                        modifier = Modifier.size(16.dp),
                                        tint = zen.ink.copy(alpha = 0.6f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = RowGap),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = { haptic.click(); hooks.onPreview() },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.boost_preview))
            }
            Button(
                onClick = {
                    haptic.confirm()
                    SiteBoosts.commit(context, hooks.host)
                    hooks.onChanged()
                },
                enabled = dirty,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.boost_save))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (dirty) {
                TextButton(onClick = {
                    haptic.tick()
                    SiteBoosts.clearDraft(hooks.host)
                    hooks.onChanged()
                }) { Text(stringResource(R.string.boost_discard)) }
            }
            TextButton(
                onClick = {
                    haptic.confirm()
                    SiteBoosts.remove(context, hooks.host)
                    hooks.onChanged()
                },
                enabled = saved != null || draft != null,
            ) {
                Text(stringResource(R.string.boost_reset))
            }
        }
    }
}

/** A row of colour dots, and one that clears the choice. The chosen dot has the accent ring. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.ColorChoices(
    choices: List<String>,
    selected: String?,
    onPick: (String?) -> Unit,
) {
    val zen = LocalZenColors.current
    val haptic = rememberHaptic()
    val none = stringResource(R.string.boost_color_none)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = { haptic.tick(); onPick(null) },
            shape = CircleShape,
            color = Color.Transparent,
            border = BorderStroke(if (selected == null) 2.5.dp else 1.dp, if (selected == null) zen.coral else zen.ink.copy(alpha = 0.25f)),
            modifier = Modifier
                .size(36.dp)
                .semantics { contentDescription = none; this.selected = selected == null },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, contentDescription = null, tint = zen.ink.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
            }
        }
        choices.forEach { hex ->
            val on = selected.equals(hex, ignoreCase = true)
            Surface(
                onClick = { haptic.tick(); onPick(hex) },
                shape = CircleShape,
                color = Color(android.graphics.Color.parseColor(hex)),
                border = BorderStroke(if (on) 2.5.dp else 1.dp, if (on) zen.coral else zen.ink.copy(alpha = 0.25f)),
                modifier = Modifier
                    .size(36.dp)
                    .semantics { contentDescription = hex; this.selected = on },
            ) {}
        }
    }
}

private fun BoostMode.labelRes(): Int = when (this) {
    BoostMode.AUTO -> R.string.boost_mode_auto
    BoostMode.DARK -> R.string.boost_mode_dark
    BoostMode.LIGHT -> R.string.boost_mode_light
}
