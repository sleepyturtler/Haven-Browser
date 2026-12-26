package sleepy.haven.browser.ui.screens

import sleepy.haven.browser.sync.SendTabService
import sleepy.haven.browser.data.DeviceNames
import sleepy.haven.browser.ui.components.holdToDrag
import sleepy.haven.browser.data.NodeMove
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import kotlin.math.floor
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.EssentialsColumns
import sleepy.haven.browser.sync.DeviceTabsService
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.data.ComputerTabState
import sleepy.haven.browser.ui.components.ZenSpaceGradientBackground
import sleepy.haven.browser.ui.components.ZenIconView
import sleepy.haven.browser.ui.sheets.ZenSheet
import sleepy.haven.browser.ui.sheets.settingsSheetPage
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.ZenType
import sleepy.haven.browser.ui.theme.liftBorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the tabs view can do to the desktop's tabs, handed down from the view model. */
class SpaceTabActions(
    val onDeleteTab: (String) -> Unit,
    val onRenameTab: (String, String) -> Unit,
    val onMoveTab: (String, String, String?) -> Unit,
    val onPinTab: (String, String) -> Unit,
    val onSelectSpace: (Int) -> Unit,
    val onRefresh: () -> Unit,
    /** A quiet refresh, for when the desktop tabs are opened: no spinner, no waiting. */
    val onSyncSilently: () -> Unit = {},
    val onReorderTab: (String, String, List<String>, Int) -> Unit = { _, _, _, _ -> },
    /** A dragged tab landed at a place in its section. */
    val onReorderTabTo: (String, String, List<String>, Int) -> Unit = { _, _, _, _ -> },
    /** A new folder around a pinned tab, at the space root. */
    val onCreateFolder: (String, String, String) -> Unit = { _, _, _ -> },
    /** A folder long-press menu: rename the folder. */
    val onRenameFolder: (String, String, String) -> Unit = { _, _, _ -> },
    /** A folder long-press menu: unpack the folder. */
    val onUnpackFolder: (String, String) -> Unit = { _, _ -> },
    /** A folder long-press menu: delete the folder. */
    val onDeleteFolder: (String, String) -> Unit = { _, _ -> },
    /** A normal tab dragged into the pinned section, at a place in it. */
    val onPinTabAt: (String, String, Int) -> Unit = { _, _, _ -> },
    /** A normal tab dragged onto the essentials. */
    val onMoveNode: (NodeMove) -> Unit = {},
    /** A space icon was dragged: its id and the new order of all spaces. */
    val onReorderSpaces: (String, List<String>) -> Unit = { _, _ -> },
    val onMakeEssential: (String, String, List<String>) -> Boolean = { _, _, _ -> true },
    /** An essential moved to a new order. False when sync cannot hold that order. */
    val onReorderEssential: (String, List<String>) -> Boolean = { _, _ -> true },
)

/**
 * The expanded space chips, shown above the tabs dock or while a tab is sent.
 */
@Composable
internal fun TabsTopBar(
    spaces: List<ZenSpaces.ZenSpace>,
    selectedSpaceId: String,
    chipsExpanded: Boolean,
    /** A tab is waiting for a chip. */
    sending: Boolean,
    dropTargetSpaceId: String?,
    onSpaceBoundsChanged: (String, Rect) -> Unit,
    onChip: (ZenSpaces.ZenSpace) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    Column(modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = chipsExpanded && spaces.isNotEmpty(),
            enter = EnterTransition.None,
            exit = fadeOut(tween(120)),
        ) {
            Column {
                if (sending) {
                    DropSwitch(spaces, dropTargetSpaceId, onSpaceBoundsChanged, onChip)
                } else Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    spaces.forEachIndexed { index, space ->
                        SpaceChip(
                            space = space,
                            index = index,
                            selected = space.id == selectedSpaceId,
                            sending = sending,
                            dropTarget = space.id == dropTargetSpaceId,
                            onBoundsChanged = { onSpaceBoundsChanged(space.id, it) },
                            onClick = { onChip(space) },
                        )
                    }
                }
                // Always takes its space, so the chips don't move while a card is aimed at them.
                Text(
                    text = stringResource(R.string.arc_send_hint),
                    style = ZenType.rounded(13, FontWeight.Medium),
                    color = zen.ink.copy(alpha = if (sending) 0.7f else 0f),
                    modifier = Modifier.padding(start = 20.dp, top = 8.dp),
                )
            }
        }
    }
}

/** The space switcher as a place to drop an open page: spaces, then Firefox computers. */
@Composable
private fun DropSwitch(
    spaces: List<ZenSpaces.ZenSpace>,
    hover: String?,
    onBounds: (String, Rect) -> Unit,
    onPick: (ZenSpaces.ZenSpace) -> Unit,
) {
    val zen = LocalZenColors.current
    // Grows as it appears, like the tabs panel's switcher when held. The sizes
    // themselves grow, not a layer, so the drop bounds stay true to what is seen.
    val grow = remember { Animatable(1f) }
    LaunchedEffect(Unit) { grow.animateTo(1.3f, spring(dampingRatio = 0.6f, stiffness = 500f)) }
    Column(
        Modifier.fillMaxWidth().padding(end = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Always takes its line, so the slots don't move when a name shows.
        Text(
            text = spaces.firstOrNull { it.id == hover }?.name.orEmpty(),
            style = ZenType.rounded(14, FontWeight.SemiBold),
            color = zen.ink,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(zen.background)
                .background(zen.lift)
                .horizontalScroll(rememberScrollState())
                .padding(4.dp),
        ) {
            spaces.forEach { space ->
                Box(
                    Modifier
                        .onGloballyPositioned { onBounds(space.id, it.boundsInRoot()) }
                        .clip(RoundedCornerShape(50))
                        .background(if (space.id == hover) zen.ink.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { onPick(space) }
                        .height(48.dp * grow.value)
                        .padding(horizontal = 14.dp * grow.value),
                    contentAlignment = Alignment.Center,
                ) {
                    val icon = space.icon
                    if (space.id.startsWith("pc:") || icon.isNullOrEmpty()) {
                        Text(space.name, style = ZenType.rounded(14, FontWeight.SemiBold), color = zen.ink, maxLines = 1)
                    } else {
                        ZenIconView(icon = icon, size = 22.dp * grow.value, foreground = zen.ink)
                    }
                }
            }
        }
    }
}

/**
 * One space. Each chip springs out of the button: it starts small, pulled back
 * toward the button's edge, and the chips after it follow a beat later.
 */
@Composable
private fun SpaceChip(
    space: ZenSpaces.ZenSpace,
    index: Int,
    selected: Boolean,
    sending: Boolean,
    dropTarget: Boolean,
    onBoundsChanged: (Rect) -> Unit,
    onClick: () -> Unit,
) {
    val zen = LocalZenColors.current
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 40L)
        progress.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 380f))
    }
    val pullBackPx = with(LocalDensity.current) { (index * 104).dp.toPx() }
    val shape = RoundedCornerShape(50)
    val name = space.name.ifEmpty { stringResource(R.string.share_workspace) }
    val description = if (sending) stringResource(R.string.arc_send_to, name) else name
    Row(
        modifier = Modifier
            // Before the layer: reports where the chip comes to rest, not where the spring starts it.
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .graphicsLayer {
                val p = progress.value
                alpha = p.coerceIn(0f, 1f)
                val scale = 0.4f + 0.6f * p
                scaleX = scale
                scaleY = scale
                translationX = -(1f - p) * pullBackPx
            }
            .clip(shape)
            .background(
                when {
                    dropTarget -> zen.ink.copy(alpha = 0.28f)
                    selected && !sending -> zen.ink.copy(alpha = 0.16f)
                    else -> zen.lift
                },
            )
            .border(liftBorder(), shape)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!space.icon.isNullOrEmpty()) {
            ZenIconView(icon = space.icon, size = 16.dp, foreground = zen.ink)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = name,
            style = ZenType.rounded(14, FontWeight.SemiBold),
            color = zen.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Normal tabs or incognito tabs: two lists, one switch. */
@Composable
internal fun TabsIncognitoSwitch(
    incognito: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    val shape = RoundedCornerShape(50)
    val incognitoLabel = stringResource(R.string.browser_incognito)
    var normalWidth by remember { mutableIntStateOf(0) }
    var privateWidth by remember { mutableIntStateOf(0) }
    val indicatorOffset by animateIntAsState(
        targetValue = if (incognito) normalWidth else 0,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "incognitoIndicatorOffset",
    )
    val indicatorWidth by animateIntAsState(
        targetValue = if (incognito) privateWidth else normalWidth,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "incognitoIndicatorWidth",
    )
    Box(
        modifier
            .clip(shape)
            .background(zen.lift)
            .border(liftBorder(), shape)
            .padding(3.dp)
            .drawBehind {
                if (indicatorWidth > 0) {
                    drawRoundRect(
                        color = zen.ink.copy(alpha = 0.16f),
                        topLeft = Offset(indicatorOffset.toFloat(), 0f),
                        size = Size(indicatorWidth.toFloat(), size.height),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                }
            },
    ) {
        Row {
            SwitchSegment(
                isSelected = !incognito,
                onClick = { onChange(false) },
                modifier = Modifier.onSizeChanged { normalWidth = it.width },
            ) {
                Text(
                    text = stringResource(R.string.arc_normal_tabs),
                    style = ZenType.rounded(14, FontWeight.SemiBold),
                    color = zen.ink,
                )
            }
            SwitchSegment(
                isSelected = incognito,
                onClick = { onChange(true) },
                modifier = Modifier
                    .semantics { contentDescription = incognitoLabel }
                    .onSizeChanged { privateWidth = it.width },
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_incognito),
                    contentDescription = null,
                    tint = zen.ink,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun SwitchSegment(
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .semantics { selected = isSelected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

private const val ESSENTIAL_ORDER = "zen-essentials"

/**
 * A space's desktop tabs: its essentials, pinned tabs and folders, and the
 * normal tabs when Zen syncs them. A tap opens a tab as a new page here; the
 * rows keep their own rename, move and close menus.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun SpacePanel(
    space: ZenSpaces.ZenSpace,
    spaces: List<ZenSpaces.ZenSpace>,
    essentialsForSpace: (ZenSpaces.ZenSpace) -> List<ZenSpaces.ZenTab>,
    essentialsColumns: EssentialsColumns,
    actions: SpaceTabActions,
    onSelectSpace: (Int) -> Unit,
    onOpenUrl: (String, String?) -> Unit,
    onDismiss: () -> Unit,
    /** Opens on this computer's page instead of the space. Its tabs may still be loading. */
    startComputer: DeviceTabsService.Computer? = null,
    /** False when Zen does not sync regular tabs, so nothing can be unpinned. */
    normalTabsEnabled: Boolean = false,
) {
    val isDark = LocalZenColors.current.isDark
    // An order for essentials from several containers, which sync cannot hold: kept on this phone.
    val orderContext = androidx.compose.ui.platform.LocalContext.current
    var essentialOrder by remember { mutableStateOf(ComputerTabState.order(orderContext, ESSENTIAL_ORDER)) }
    fun saveEssentialOrder(order: List<String>, synced: Boolean) {
        val others = essentialOrder.filterNot { it in order }
        essentialOrder = if (synced) others else order + others
        ComputerTabState.setOrder(orderContext, ESSENTIAL_ORDER, essentialOrder)
    }
    val scope = rememberCoroutineScope()
    val drop = remember { SwitchDrop() }
    fun sendToFirefox(computerId: String, tab: ZenSpaces.ZenTab) {
        scope.launch {
            val message = try {
                val target = SendTabService.targets(orderContext).first { it.id == computerId }
                SendTabService.send(orderContext, target, tab.displayTitle, tab.url)
                "Sent to ${DeviceNames.get(orderContext, computerId) ?: target.name}"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("SendTab", "send failed: $e")
                "Couldn't send the tab"
            }
            android.widget.Toast.makeText(orderContext, message, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val haptic = sleepy.haven.browser.util.rememberHaptic()
    val lastIndex = spaces.lastIndex
    val index = spaces.indexOfFirst { it.id == space.id }.coerceAtLeast(0)

    // Where the pages are, counted in pages: 2.0 shows the third space and 2.5
    // is halfway to the fourth. Every space sits one page-width past the last,
    // just out of view, and a finger (or a settle) only moves this number.
    var position by remember { mutableFloatStateOf(index.toFloat()) }
    var dragStart by remember { mutableFloatStateOf(Float.NaN) }
    var settleTarget by remember { mutableFloatStateOf(index.toFloat()) }
    var settleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // The chosen space is told to the rest of the screen only once the page has
    // landed: recomposing it mid-slide is what made the end of a pull stutter.
    var pendingSelect by remember { mutableStateOf<Int?>(null) }
    val panelWidth = remember { floatArrayOf(1f) }

    fun settleTo(target: Float, thenSelect: Int? = null) {
        settleTarget = target
        settleJob?.cancel()
        pendingSelect = thenSelect
        settleJob = scope.launch {
            animate(
                initialValue = position,
                targetValue = target,
                animationSpec = tween(300, easing = LinearOutSlowInEasing),
            ) { value, _ -> position = value }
            pendingSelect?.let {
                pendingSelect = null
                onSelectSpace(it)
            }
        }
    }

    // A space chosen from outside (a chip, a sync) slides in the same way.
    LaunchedEffect(index) {
        if (dragStart.isNaN() && settleTarget != index.toFloat()) settleTo(index.toFloat())
    }

    val baseColor = space.theme?.dots?.firstOrNull()?.color?.let {
        Color(it.red.toFloat(), it.green.toFloat(), it.blue.toFloat())
    }
    val surfaceColor = MaterialTheme.colorScheme.surface
    val containerColor = if (baseColor != null && !isDark) {
        lerp(surfaceColor, baseColor, 0.14f)
    } else {
        surfaceColor
    }
    val animatedContainerColor by animateColorAsState(
        targetValue = containerColor,
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "spacePanelContainerColor",
    )

    // The pages kept ready: the nearest space and the one on each side, so a
    // pull never waits for one to be composed.
    val centre by remember(spaces.size) {
        derivedStateOf { position.roundToInt().coerceIn(0, lastIndex.coerceAtLeast(0)) }
    }
    // Once the sheet has settled every space is kept ready (a few spaces, so
    // cheap), so no page is composed in the middle of a pull.
    var warmed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(400)
        warmed = true
    }
    val reach = if (!warmed) 1 else if (spaces.size <= 6) spaces.size else 2
    val window = (centre - reach).coerceAtLeast(0)..(centre + reach).coerceAtMost(lastIndex)

    ZenSheet(
        onDismiss = onDismiss,
        skipPartiallyExpanded = true,
        dragHandle = null,
        // The back swipe sinks the panel; its bottom edge holds the screen's.
        predictiveBack = true,
        containerColor = animatedContainerColor,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0.dp, 0.dp, 0.dp, 0.dp) },
    ) {
        Box(
            Modifier
                .settingsSheetPage()
                .onSizeChanged { panelWidth[0] = it.width.toFloat().coerceAtLeast(1f) },
        ) {
            // The backgrounds stay put and blend with the pull: the space on
            // the left is always fully there, the one after it fades in as the
            // pages move, so the colours mix instead of meeting at an edge.
            for (i in window) {
                val backdropSpace = spaces[i]
                key(backdropSpace.id) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .zIndex(i.toFloat())
                            .graphicsLayer {
                                // Drawn once into a texture: the pull only fades it,
                                // instead of repainting the gradients every frame.
                                compositingStrategy = CompositingStrategy.Offscreen
                                val p = position
                                val base = floor(p).toInt().coerceIn(0, lastIndex)
                                alpha = when (i) {
                                    base -> 1f
                                    base + 1 -> (p - base).coerceIn(0f, 1f)
                                    else -> 0f
                                }
                            },
                    ) {
                        ZenSpaceGradientBackground(
                            theme = backdropSpace.theme,
                            darkenDots = isDark,
                            matchZen = true,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }

            val barSelected = centre
            val zenPinned = remember(spaces) {
                spaces.flatMap { space ->
                    essentialsForSpace(space) + space.pinned.flatMap { item ->
                        when (item) {
                            is ZenSpaces.ZenItem.Tab -> listOf(item.tab)
                            is ZenSpaces.ZenItem.Folder -> item.folder.tabs
                            is ZenSpaces.ZenItem.Split -> item.split.tabs
                        }
                    }
                }.mapTo(HashSet()) { it.url }
            }
            val loaded = rememberComputers(zenPinned)
            // Stands in until the fetch brings the real one, so the panel opens there.
            val computers = if (startComputer == null || loaded.any { it.id == startComputer.id }) {
                loaded
            } else {
                listOf(startComputer) + loaded
            }
            // Page 0 is Zen, then one page per Firefox computer.
            val strip = rememberPageStrip(start = if (startComputer == null) 0 else 1)
            var shownId by remember { mutableStateOf(startComputer?.id) }
            LaunchedEffect(strip.target) {
                shownId = computers.getOrNull(strip.target - 1)?.id
            }
            // A fetch can reorder the computers: stay on the same one.
            LaunchedEffect(computers.map { it.id }) {
                val at = computers.indexOfFirst { it.id == shownId }
                if (at >= 0) {
                    if (strip.target != at + 1) strip.jump(at + 1)
                } else if (strip.target > computers.size) {
                    strip.jump(0)
                }
            }
            val onFirefox by remember { derivedStateOf { strip.position > 0.5f } }
            val zenColors = LocalZenColors.current
            val firefox = rememberFirefoxColors()
            val chromeColors = if (onFirefox) firefox else zenColors
            var switchHeld by remember { mutableStateOf(false) }
            var spaceBarShown by remember { mutableStateOf(true) }
            // Left alone while the switch is held, so it doesn't move from under the finger.
            if (!switchHeld) spaceBarShown = !onFirefox
            if (computers.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(50f)
                        .graphicsLayer { alpha = strip.position.coerceIn(0f, 1f) }
                        .background(firefox.background),
                )
            }
            Column(
                Modifier
                    .fillMaxSize()
                    .zIndex(100f)
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BottomSheetDefaults.DragHandle(color = chromeColors.ink.copy(alpha = 0.4f))
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .pageSwipe(
                            strip = strip,
                            lastPage = computers.size,
                            enabled = { strip.target > 0 },
                            onTurn = { haptic.tick() },
                        ),
                ) {
                    // Clipped, so a neighbouring space can't show over a Firefox page.
                    Box(Modifier.fillMaxSize().graphicsLayer { translationX = -strip.position * size.width }.clipToBounds()) {
                    for (i in window) {
                        val pageSpace = spaces[i]
                        key(pageSpace.id) {
                            val pageEssentials = essentialsForSpace(pageSpace)
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { translationX = (i - position) * size.width },
                            ) {
                                SpacePageView(
                                    space = pageSpace,
                                    spaces = spaces,
                                    selectedIndex = index,
                                    onSelectSpace = onSelectSpace,
                                    hasNextPage = computers.isNotEmpty(),
                                    onSwipeProgress = { totalX ->
                                        settleJob?.cancel()
                                        settleJob = null
                                        pendingSelect?.let {
                                            pendingSelect = null
                                            onSelectSpace(it)
                                        }
                                        // Catches a page mid-flight where it is.
                                        if (dragStart.isNaN()) dragStart = position + strip.position
                                        // One swipe turns one page, however far the finger wanders.
                                        val to = dragStart - (totalX / panelWidth[0]).coerceIn(-1f, 1f)
                                        if (computers.isEmpty()) {
                                            position = to
                                        } else {
                                            // Past the last space the pull carries on into Firefox.
                                            position = to.coerceAtMost(lastIndex.toFloat())
                                            strip.drag((to - lastIndex).coerceAtLeast(0f))
                                        }
                                    },
                                    onSwipeEnd = { _, targetIndex ->
                                        dragStart = Float.NaN
                                        val toFirefox = computers.isNotEmpty() && targetIndex == spaces.size
                                        strip.settle(if (toFirefox) 1 else 0)
                                        if (toFirefox) {
                                            haptic.tick()
                                            settleTo(lastIndex.toFloat())
                                        } else if (targetIndex != null) {
                                            // A small tick as a swipe lands on the next space.
                                            if (targetIndex != index) haptic.tick()
                                            settleTo(targetIndex.toFloat(), targetIndex)
                                        } else {
                                            settleTo(index.toFloat())
                                        }
                                    },
                                    onDeleteTab = actions.onDeleteTab,
                                    onRenameTab = actions.onRenameTab,
                                    onMoveTab = { id, folderId ->
                                        actions.onMoveTab(id, pageSpace.id, folderId)
                                    },
                                    onPinTab = { id -> actions.onPinTab(id, pageSpace.id) },
                                    onPinTabAt = { id, at -> actions.onPinTabAt(id, pageSpace.id, at) },
                                    onMakeEssential = { id, order ->
                                        saveEssentialOrder(order, actions.onMakeEssential(id, pageSpace.id, order))
                                    },
                                    onReorderEssential = { id, order ->
                                        saveEssentialOrder(order, actions.onReorderEssential(id, order))
                                    },
                                    essentials = ComputerTabState.arrange(pageEssentials, essentialOrder) { it.id },
                                    essentialsColumns = essentialsColumns,
                                    normalTabsEnabled = normalTabsEnabled,
                                    drop = drop,
                                    onSendTab = ::sendToFirefox,
                                    onMoveNode = actions.onMoveNode,
                                    onReorderTab = { id, section, delta ->
                                        actions.onReorderTab(pageSpace.id, id, section, delta)
                                    },
                                    onReorderTabTo = { id, section, targetIndex ->
                                        actions.onReorderTabTo(pageSpace.id, id, section, targetIndex)
                                    },
                                    onCreateFolder = { tabId, name ->
                                        actions.onCreateFolder(pageSpace.id, tabId, name)
                                    },
                                    onRenameFolder = { folderId, name ->
                                        actions.onRenameFolder(pageSpace.id, folderId, name)
                                    },
                                    onUnpackFolder = { folderId ->
                                        actions.onUnpackFolder(pageSpace.id, folderId)
                                    },
                                    onDeleteFolder = { folderId ->
                                        actions.onDeleteFolder(pageSpace.id, folderId)
                                    },
                                    onOpenUrl = onOpenUrl,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                    }
                    computers.forEachIndexed { i, computer ->
                        key(computer.id) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { translationX = (i + 1 - strip.position) * size.width },
                            ) {
                                CompositionLocalProvider(LocalZenColors provides firefox) {
                                    ComputerTabList(computer, onOpenUrl)
                                }
                            }
                        }
                    }
                }
                // The computer switch sits to the right and pushes the spaces left.
                CompositionLocalProvider(LocalZenColors provides chromeColors) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        // Shrinks away instead of vanishing, so the switch glides to the middle.
                        androidx.compose.animation.AnimatedVisibility(
                            visible = spaces.size > 1 && spaceBarShown,
                            modifier = Modifier.weight(1f, fill = false),
                            enter = androidx.compose.animation.expandHorizontally(tween(300)) + androidx.compose.animation.fadeIn(tween(300)),
                            exit = androidx.compose.animation.shrinkHorizontally(tween(300)) + fadeOut(tween(200)),
                        ) {
                            SpaceBar(
                                spaces = spaces,
                                selected = barSelected,
                                onSelect = {
                                    strip.settle(0)
                                    settleTo(it.toFloat(), it)
                                },
                                modifier = Modifier.padding(end = if (computers.isNotEmpty()) 10.dp else 0.dp),
                                onReorder = actions.onReorderSpaces,
                                drop = drop,
                            )
                        }
                        if (computers.isNotEmpty()) {
                            val page by remember { derivedStateOf { strip.position.roundToInt() } }
                            ComputerSwitch(
                                computers = computers,
                                selected = page.coerceIn(0, computers.size),
                                showZen = true,
                                onSelect = { strip.settle(it) },
                                onHeld = { switchHeld = it },
                                drop = drop,
                                modifier = Modifier.widthIn(max = 190.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The spaces at the foot of the panel. */
@Composable
private fun SpaceBar(
    spaces: List<ZenSpaces.ZenSpace>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onReorder: (String, List<String>) -> Unit = { _, _ -> },
    drop: SwitchDrop? = null,
) {
    val zen = LocalZenColors.current
    var held by remember { mutableStateOf(-1) }
    var moved by remember { mutableStateOf(0f) }
    val slot = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    fun landing() = (held + kotlin.math.round(moved / slot).toInt()).coerceIn(0, spaces.lastIndex)
    fun drop(commit: Boolean) {
        val from = held
        if (from < 0) return
        val to = landing()
        held = -1
        if (!commit || to == from) return
        val ids = spaces.map { it.id }.toMutableList()
        val id = ids.removeAt(from)
        ids.add(to, id)
        val keep = ids.indexOf(spaces.getOrNull(selected)?.id)
        onReorder(id, ids)
        if (keep >= 0) onSelect(keep)
    }
    val fallback = stringResource(R.string.share_workspace)
    val names = spaces.map { it.name.ifEmpty { fallback } }
    SlideSwitch(
        names,
        selected,
        onSelect,
        slotWidth = 56.dp,
        modifier = modifier,
        dropIndex = spaces.indexOfFirst { it.id == drop?.hover }.takeIf { it >= 0 },
        onSlot = { i, rect -> spaces.getOrNull(i)?.let { drop?.bounds?.put(it.id, rect) } },
    ) { i ->
        val icon = spaces[i].icon
        androidx.compose.foundation.layout.Box(
            Modifier
                .graphicsLayer {
                    translationX = when {
                        held < 0 -> 0f
                        i == held -> moved
                        i > held && i <= landing() -> -slot
                        i < held && i >= landing() -> slot
                        else -> 0f
                    }
                }
                .holdToDrag(
                    onHold = {},
                    onStart = {
                        moved = 0f
                        held = i
                    },
                    onDrag = { moved += it.x },
                    onEnd = { drop(commit = true) },
                    onCancel = { drop(commit = false) },
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            if (icon.isNullOrEmpty()) {
                Text(names[i].take(1), style = ZenType.rounded(15, FontWeight.SemiBold), color = zen.ink)
            } else {
                ZenIconView(icon = icon, size = 20.dp, foreground = zen.ink)
            }
        }
    }
}
