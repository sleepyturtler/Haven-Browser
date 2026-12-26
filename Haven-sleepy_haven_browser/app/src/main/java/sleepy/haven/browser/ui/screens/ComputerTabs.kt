package sleepy.haven.browser.ui.screens

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import sleepy.haven.browser.ui.components.DropSlot
import sleepy.haven.browser.ui.components.holdToDrag
import androidx.compose.material3.HorizontalDivider
import android.widget.Toast
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.heightIn
import sleepy.haven.browser.data.ComputerTabState
import sleepy.haven.browser.sync.SendTabService
import sleepy.haven.browser.sync.SpacesSyncEdits
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.components.TabRow
import sleepy.haven.browser.ui.theme.ZenSidebar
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
    drop: SwitchDrop? = null,
) {
    val zen = LocalZenColors.current
    val first = if (showZen) 1 else 0
    val names = (if (showZen) listOf("Zen") else emptyList()) + computers.map { it.name }
    SlideSwitch(
        names,
        selected,
        onSelect,
        slotWidth = 96.dp,
        modifier = modifier,
        hugContent = true,
        onHeld = onHeld,
        dropIndex = computers.indexOfFirst { "pc:${it.id}" == drop?.hover }.takeIf { it >= 0 }?.plus(first),
        onSlot = { i, rect -> computers.getOrNull(i - first)?.let { drop?.bounds?.put("pc:${it.id}", rect) } },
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
    data object Divider : DeviceRow
    data object Slot : DeviceRow
    data class Page(val key: String, val tab: DeviceTabsService.Tab, val nested: Boolean) : DeviceRow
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
    val scope = rememberCoroutineScope()
    // Opening or closing a folder here changes nothing on the computer.
    val open = remember(computer.id) { mutableStateMapOf<String, Boolean>() }
    var order by remember(computer.id) { mutableStateOf(ComputerTabState.order(context, computer.id)) }
    var closed by remember(computer.id, computer.tabs) {
        mutableStateOf(ComputerTabState.closed(context, computer.id, computer.tabs.mapTo(HashSet()) { it.url }))
    }
    // Delete is offered only when the computer says it takes the command.
    val closeKeys by produceState<String?>(null, computer.id) {
        value = try {
            SendTabService.closeKeys(context, computer.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("DeviceTabs", "close support check failed: $e")
            null
        }
    }

    val tabs = ComputerTabState.arrange(computer.tabs.filterNot { it.url in closed }, order) { it.url }
        // Pinned tabs first, as Firefox shows them.
        .sortedByDescending { it.pinned }
    // The same address can be open twice, so each row's key counts them.
    val seen = HashMap<String, Int>()
    val keys = tabs.map { tab ->
        val n = seen.getOrDefault(tab.url, 0)
        seen[tab.url] = n + 1
        "${tab.url}\u0000$n"
    }
    val rows = mutableListOf<DeviceRow>()
    val listed = HashSet<String>()
    tabs.forEachIndexed { i, tab ->
        if (i > 0 && !tab.pinned && tabs[i - 1].pinned) rows.add(DeviceRow.Divider)
        val group = computer.groups[tab.groupId].takeUnless { tab.pinned }
        if (group == null) {
            rows.add(DeviceRow.Page(keys[i], tab, nested = false))
        } else if (listed.add(tab.groupId)) {
            rows.add(DeviceRow.Folder(tab.groupId, group))
            if (open[tab.groupId] ?: !group.collapsed) {
                tabs.forEachIndexed { j, member ->
                    if (member.groupId == tab.groupId) rows.add(DeviceRow.Page(keys[j], member, nested = true))
                }
            }
        }
    }

    // Pinned tabs trade places with each other, group members within their group,
    // and everything else (groups and loose tabs) with each other.
    fun groupOf(i: Int) = tabs[i].groupId.takeIf { it in computer.groups && !tabs[i].pinned }
    fun members(group: String) = keys.filterIndexed { i, _ -> groupOf(i) == group }
    val pins = keys.filterIndexed { i, _ -> tabs[i].pinned }
    val units = keys.indices.filterNot { tabs[it].pinned }
        .map { i -> groupOf(i)?.let { "group:$it" } ?: keys[i] }
        .distinct()

    fun sectionOf(id: String): List<String> {
        if (id in pins) return pins
        val group = keys.indexOf(id).takeIf { it >= 0 }?.let { groupOf(it) }
        return if (group != null) members(group) else units
    }

    fun move(id: String, to: Int) {
        val section = sectionOf(id)
        val moved = (section - id).toMutableList().apply { add(to.coerceIn(0, size), id) }
        fun flat(list: List<String>) = list.flatMap {
            when {
                !it.startsWith("group:") -> listOf(it)
                members(it.removePrefix("group:")) == section -> moved
                else -> members(it.removePrefix("group:"))
            }
        }
        val all = when (section) {
            pins -> moved + flat(units)
            units -> pins + flat(moved)
            else -> pins + flat(units)
        }
        order = all.map { it.substringBefore('\u0000') }
        ComputerTabState.setOrder(context, computer.id, order)
    }

    fun close(url: String) {
        val key = closeKeys ?: return
        closed = closed + url
        ComputerTabState.setClosed(context, computer.id, url, true)
        scope.launch {
            try {
                SendTabService.close(context, computer.id, key, url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("DeviceTabs", "close failed: $e")
                closed = closed - url
                ComputerTabState.setClosed(context, computer.id, url, false)
                Toast.makeText(context, "Couldn't close the tab", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val rowBounds = remember(computer.id) { mutableStateMapOf<String, Rect>() }
    var area by remember { mutableStateOf(Rect.Zero) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var dragStart by remember { mutableFloatStateOf(0f) }
    var target by remember { mutableStateOf(0) }

    fun idOf(row: DeviceRow) = when (row) {
        is DeviceRow.Page -> row.key
        is DeviceRow.Folder -> "group:${row.id}"
        DeviceRow.Divider -> "pinned-divider"
        DeviceRow.Slot -> "slot"
    }
    fun startDrag(id: String) {
        val bounds = rowBounds[id] ?: return
        dragStart = bounds.center.y
        dragDelta = 0f
        target = sectionOf(id).indexOf(id)
        dragKey = id
    }
    fun updateDrop() {
        val id = dragKey ?: return
        val y = dragStart + dragDelta
        val first = rows.indexOfFirst { row -> listState.layoutInfo.visibleItemsInfo.any { it.key == idOf(row) } }
        target = (sectionOf(id) - id).count { other ->
            if (listState.layoutInfo.visibleItemsInfo.any { it.key == other }) {
                (rowBounds[other]?.center?.y ?: Float.MAX_VALUE) < y
            } else {
                rows.indexOfFirst { idOf(it) == other } < first
            }
        }
    }
    fun endDrag(commit: Boolean) {
        val id = dragKey ?: return
        if (commit && target != sectionOf(id).indexOf(id)) move(id, target)
        dragKey = null
        dragDelta = 0f
    }

    val redrop by rememberUpdatedState({ updateDrop() })
    LaunchedEffect(dragKey) {
        if (dragKey == null) return@LaunchedEffect
        val edge = with(density) { 72.dp.toPx() }
        while (true) {
            withFrameNanos { }
            val y = dragStart + dragDelta
            val over = when {
                y < area.top + edge && dragDelta < 0f -> y - (area.top + edge)
                y > area.bottom - edge && dragDelta > 0f -> y - (area.bottom - edge)
                else -> 0f
            }
            if (over != 0f && listState.scrollBy(over.coerceIn(-edge, edge) * 0.2f) != 0f) redrop()
        }
    }

    // A held group folds up: only its row travels.
    val heldGroup = dragKey?.takeIf { it.startsWith("group:") }?.let { members(it.removePrefix("group:")) }.orEmpty()
    val shown = rows.filterNot { it is DeviceRow.Page && it.key in heldGroup }.toMutableList()
    dragKey?.let { id ->
        val others = sectionOf(id) - id
        val before = others.getOrNull(target)
        val at = when {
            before != null -> shown.indexOfFirst { idOf(it) == before }
            others.isEmpty() -> shown.indexOfFirst { idOf(it) == id }
            else -> {
                val last = others.last()
                val tail = if (last.startsWith("group:")) members(last.removePrefix("group:")) else emptyList()
                shown.indexOfLast { idOf(it) == last || idOf(it) in tail } + 1
            }
        }
        if (at >= 0) shown.add(at, DeviceRow.Slot)
    }

    /** The held row takes no room; a copy is drawn under the finger. It stays composed for its gesture. */
    @Composable
    fun heldRow(): Modifier {
        val pinnable = LocalPinnableContainer.current
        DisposableEffect(pinnable) {
            val pin = pinnable?.pin()
            onDispose { pin?.release() }
        }
        return Modifier
            .graphicsLayer { alpha = 0f }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, 0) { placeable.place(0, 0) }
            }
    }

    @Composable
    fun groupRow(row: DeviceRow.Folder, modifier: Modifier) {
        val expanded = open[row.id] ?: !row.group.collapsed
        Row(
            modifier
                .padding(horizontal = ZenSidebar.RowInset, vertical = ZenSidebar.RowGap)
                .fillMaxWidth()
                .clip(RoundedCornerShape(ZenSidebar.RowRadius))
                .clickable { open[row.id] = !expanded }
                .holdToDrag(
                    onHold = {},
                    onStart = { startDrag("group:${row.id}") },
                    onDrag = {
                        dragDelta += it.y
                        updateDrop()
                    },
                    onEnd = { endDrag(commit = true) },
                    onCancel = { endDrag(commit = false) },
                )
                .heightIn(min = ZenSidebar.RowMinHeight)
                .padding(start = ZenSidebar.RowContentStart, end = ZenSidebar.RowContentEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ZenSidebar.IconGap),
        ) {
            Box(
                Modifier.size(ZenSidebar.TabIcon).clip(RoundedCornerShape(4.dp))
                    .background(groupColor(row.group.color)),
            )
            Text(row.group.name.ifEmpty { "Group" }, style = ZenSidebar.TabTitle, color = zen.ink)
            Text(if (expanded) "▾" else "▸", color = zen.ink)
        }
    }

    fun asTab(row: DeviceRow.Page) =
        ZenSpaces.ZenTab(id = row.key, url = row.tab.url, title = row.tab.title, iconURL = row.tab.iconURL)

    Box(modifier.fillMaxSize().onGloballyPositioned { area = it.boundsInRoot() }) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item {
                Text(
                    computer.name,
                    style = ZenType.rounded(20, FontWeight.Bold),
                    color = zen.ink,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                )
            }
            items(shown, key = { idOf(it) }) { row ->
                val id = idOf(row)
                val place = if (id == dragKey) {
                    heldRow()
                } else {
                    Modifier.animateItem().onGloballyPositioned { rowBounds[id] = it.boundsInRoot() }
                }
                when (row) {
                    DeviceRow.Divider -> HorizontalDivider(
                        color = zen.ink.copy(alpha = 0.35f),
                        modifier = Modifier.padding(
                            horizontal = ZenSidebar.RowInset + ZenSidebar.RowContentStart,
                            vertical = 8.dp,
                        ),
                    )
                    DeviceRow.Slot -> DropSlot(
                        "Move tab",
                        Modifier
                            .animateItem()
                            .padding(horizontal = ZenSidebar.RowInset, vertical = ZenSidebar.RowGap)
                            .fillMaxWidth()
                            .heightIn(min = ZenSidebar.RowMinHeight),
                    )
                    is DeviceRow.Folder -> groupRow(row, place)
                    is DeviceRow.Page -> {
                        val section = sectionOf(row.key)
                        val at = section.indexOf(row.key)
                        TabRow(
                            tab = asTab(row),
                            deletable = closeKeys != null,
                            renamable = false,
                            highlighted = row.key == dragKey,
                            modifier = place.padding(
                                start = ZenSidebar.RowInset + if (row.nested) ZenSidebar.TitleStart else 0.dp,
                                end = ZenSidebar.RowInset,
                            ),
                            onMoveUp = if (at > 0) ({ move(row.key, at - 1) }) else null,
                            onMoveDown = if (at < section.lastIndex) ({ move(row.key, at + 1) }) else null,
                            onDragStart = { startDrag(row.key) },
                            onDrag = {
                                dragDelta += it.y
                                updateDrop()
                            },
                            onDragEnd = { endDrag(commit = true) },
                            onDragCancel = { endDrag(commit = false) },
                            onDelete = { close(row.tab.url) },
                            onOpenUrl = onOpenUrl,
                        )
                    }
                }
            }
        }
        val held = dragKey?.let { id -> rows.firstOrNull { idOf(it) == id } }
        if (held != null) {
            val copy = Modifier.offset {
                IntOffset(0, (dragStart + dragDelta - area.top - 24.dp.toPx()).roundToInt())
            }
            if (held is DeviceRow.Page) {
                TabRow(
                    tab = asTab(held),
                    deletable = false,
                    highlighted = true,
                    modifier = copy.padding(horizontal = ZenSidebar.RowInset),
                )
            } else if (held is DeviceRow.Folder) {
                groupRow(held, copy)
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
