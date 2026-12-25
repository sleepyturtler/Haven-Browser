package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.ui.sheets.ZenSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import kotlin.math.roundToInt
import sleepy.haven.browser.data.DeviceNames
import sleepy.haven.browser.sync.FirefoxTheme
import sleepy.haven.browser.ui.components.Favicon
import sleepy.haven.browser.ui.theme.ZenColors
import sleepy.haven.browser.ui.theme.zenColors
import sleepy.haven.browser.data.BrowserSettings
import sleepy.haven.browser.data.SyncKind
import sleepy.haven.browser.sync.DeviceTabsService
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenType

/** The Firefox computers and their open tabs, fetched each time the caller appears. */
@Composable
internal fun rememberComputers(pinned: Set<String>): List<DeviceTabsService.Computer> {
    val context = LocalContext.current
    val computers by produceState(emptyList<DeviceTabsService.Computer>(), DeviceNames.revision) {
        if (!BrowserSettings.getSyncChoice(context, SyncKind.TABS)) return@produceState
        value = try {
            DeviceTabsService.load(context, pinned)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("DeviceTabs", "load failed: $e")
            emptyList()
        }
    }
    // Renames and removals show at once, without waiting for the next fetch.
    val revision = DeviceNames.revision
    return remember(computers, revision) {
        computers
            .filterNot { DeviceNames.isHidden(context, it.id) }
            .map { it.copy(name = DeviceNames.get(context, it.id) ?: it.originalName) }
    }
}

/** "Zen" and one slot per Firefox computer. [selected] is the slot's place, Zen first when shown. */
@Composable
internal fun ComputerSwitch(
    computers: List<DeviceTabsService.Computer>,
    selected: Int,
    showZen: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onHeld: (Boolean) -> Unit = {},
) {
    val zen = LocalZenColors.current
    val names = (if (showZen) listOf("Zen") else emptyList()) + computers.map { it.name }
    SlideSwitch(
        names,
        selected,
        onSelect,
        slotWidth = 96.dp,
        modifier = modifier,
        hugContent = true,
        onHeld = onHeld,
    ) { i ->
        Text(
            text = names[i],
            style = ZenType.rounded(14, FontWeight.SemiBold),
            color = zen.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

/** The colours of the account's Firefox theme, for the pages that show Firefox computers. */
@Composable
internal fun rememberFirefoxColors(): ZenColors {
    val context = LocalContext.current
    val dark = LocalZenColors.current.isDark
    val colors by produceState(FirefoxTheme.cached(context, dark), dark) {
        value = FirefoxTheme.cached(context, dark)
        if (BrowserSettings.getSyncChoice(context, SyncKind.TABS)) value = FirefoxTheme.load(context, dark)
    }
    val ink = Color(colors.ink)
    val inkIsLight = ink.luminance() > 0.5f
    return ZenColors(
        paper = Color(colors.background),
        background = Color(colors.background),
        ink = ink,
        lift = ink.copy(alpha = 0.07f),
        coral = zenColors(inkIsLight).coral,
        isDark = inkIsLight,
    )
}

private sealed interface DeviceRow {
    data class Folder(val id: String, val group: DeviceTabsService.Group) : DeviceRow
    data class Page(val tab: DeviceTabsService.Tab, val nested: Boolean) : DeviceRow
}

/** One computer's open tabs, with its tab groups as folders. */
@Composable
internal fun ComputerTabList(
    computer: DeviceTabsService.Computer,
    onOpenUrl: (String, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    val context = LocalContext.current
    // Opening or closing a folder here changes nothing on the computer.
    val open = remember(computer.id) { mutableStateMapOf<String, Boolean>() }
    val rows = mutableListOf<DeviceRow>()
    val listed = HashSet<String>()
    for (tab in computer.tabs) {
        val group = computer.groups[tab.groupId]
        if (group == null) {
            rows.add(DeviceRow.Page(tab, nested = false))
        } else if (listed.add(tab.groupId)) {
            rows.add(DeviceRow.Folder(tab.groupId, group))
            if (open[tab.groupId] ?: !group.collapsed) {
                computer.tabs.filter { it.groupId == tab.groupId }.forEach { rows.add(DeviceRow.Page(it, nested = true)) }
            }
        }
    }
    LazyColumn(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Text(
                computer.name,
                style = ZenType.rounded(20, FontWeight.Bold),
                color = zen.ink,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            )
        }
        items(rows) { row ->
            when (row) {
                is DeviceRow.Folder -> {
                    val expanded = open[row.id] ?: !row.group.collapsed
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { open[row.id] = !expanded }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(if (expanded) "▾" else "▸", color = zen.ink)
                        Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(groupColor(row.group.color)))
                        Text(row.group.name.ifEmpty { "Group" }, style = ZenType.rounded(16, FontWeight.SemiBold), color = zen.ink)
                    }
                }
                is DeviceRow.Page -> Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            sleepy.haven.browser.util.Haptics.perform(context, sleepy.haven.browser.util.Haptics.Kind.CLICK)
                            onOpenUrl(row.tab.url, row.tab.title)
                        }
                        .padding(start = if (row.nested) 56.dp else 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Favicon(urlString = row.tab.url, directURL = row.tab.iconURL, size = 20.dp)
                    Text(row.tab.title, style = ZenType.rounded(15, FontWeight.Medium), color = zen.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Firefox's tab group colour names. */
private fun groupColor(name: String): Color = when (name) {
    "blue" -> Color(0xFF0090ED)
    "purple" -> Color(0xFF9059FF)
    "cyan" -> Color(0xFF00B3C4)
    "orange" -> Color(0xFFFF7139)
    "yellow" -> Color(0xFFFFBD4F)
    "pink" -> Color(0xFFFF4AA2)
    "green" -> Color(0xFF2AC3A2)
    "red" -> Color(0xFFE22850)
    else -> Color(0xFF8F8F9D)
}

/** The whole desktop tabs view for an account without Zen spaces. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComputersSheet(onOpenUrl: (String, String?) -> Unit, onDismiss: () -> Unit) {
    val computers = rememberComputers(emptySet())
    val strip = rememberPageStrip()
    val haptic = sleepy.haven.browser.util.rememberHaptic()
    val last = (computers.size - 1).coerceAtLeast(0)
    LaunchedEffect(last) {
        if (strip.target > last) strip.settle(last)
    }
    val firefox = rememberFirefoxColors()
    CompositionLocalProvider(LocalZenColors provides firefox) {
        ZenSheet(onDismiss = onDismiss, skipPartiallyExpanded = true, containerColor = firefox.background) {
            Column(Modifier.fillMaxSize().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (computers.isEmpty()) {
                    Text(
                        "No open tabs yet. Check that open tabs sync is on in Firefox.",
                        color = firefox.ink,
                        modifier = Modifier.weight(1f).padding(24.dp),
                    )
                } else {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clipToBounds()
                            .pageSwipe(strip, last, onTurn = { haptic.tick() }),
                    ) {
                        computers.forEachIndexed { i, computer ->
                            key(computer.id) {
                                Box(Modifier.fillMaxSize().graphicsLayer { translationX = (i - strip.position) * size.width }) {
                                    ComputerTabList(computer, onOpenUrl)
                                }
                            }
                        }
                    }
                }
                if (computers.size > 1) {
                    val page by remember { derivedStateOf { strip.position.roundToInt() } }
                    ComputerSwitch(
                        computers = computers,
                        selected = page.coerceIn(0, last),
                        showZen = false,
                        onSelect = { strip.settle(it) },
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}
