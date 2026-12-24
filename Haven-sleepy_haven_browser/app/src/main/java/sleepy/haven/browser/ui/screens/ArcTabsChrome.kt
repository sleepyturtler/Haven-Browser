package sleepy.haven.browser.ui.screens

import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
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
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.components.EssentialsGrid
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
                Row(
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
                if (sending) {
                    Text(
                        text = stringResource(R.string.arc_send_hint),
                        style = ZenType.rounded(13, FontWeight.Medium),
                        color = zen.ink.copy(alpha = 0.7f),
                        modifier = Modifier.padding(start = 20.dp, top = 8.dp),
                    )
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
) {
    val isDark = LocalZenColors.current.isDark
    val scope = rememberCoroutineScope()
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
            Column(
                Modifier
                    .fillMaxSize()
                    .zIndex(100f)
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BottomSheetDefaults.DragHandle()
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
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
                                    onSelectSpace = onSelectSpace,
                                    onSwipeProgress = { totalX ->
                                        settleJob?.cancel()
                                        settleJob = null
                                        pendingSelect?.let {
                                            pendingSelect = null
                                            onSelectSpace(it)
                                        }
                                        // Catches a page mid-flight where it is.
                                        if (dragStart.isNaN()) dragStart = position
                                        // One swipe turns one page, however far the finger wanders.
                                        position = dragStart - (totalX / panelWidth[0]).coerceIn(-1f, 1f)
                                    },
                                    onSwipeEnd = { _, targetIndex ->
                                        dragStart = Float.NaN
                                        if (targetIndex != null) {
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
                                    onReorderTab = { id, section, delta ->
                                        actions.onReorderTab(pageSpace.id, id, section, delta)
                                    },
                                    onOpenUrl = onOpenUrl,
                                    modifier = Modifier.fillMaxSize(),
                                    header = {
                                        if (pageEssentials.isNotEmpty()) {
                                            EssentialsGrid(
                                                tabs = pageEssentials,
                                                columns = essentialsColumns,
                                                onOpenUrl = onOpenUrl,
                                                onRenameTab = actions.onRenameTab,
                                                modifier = Modifier.padding(bottom = 10.dp),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                if (spaces.size > 1) {
                    SpaceBar(
                        spaces = spaces,
                        selected = barSelected,
                        onSelect = { settleTo(it.toFloat(), it) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** The spaces at the foot of the panel. Holding grows it; sliding along it switches. */
@Composable
private fun SpaceBar(
    spaces: List<ZenSpaces.ZenSpace>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zen = LocalZenColors.current
    val select by rememberUpdatedState(onSelect)
    val current by rememberUpdatedState(selected)
    var held by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(
        targetValue = if (held) 1.3f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "spaceBarGrow",
    )
    val fallback = stringResource(R.string.share_workspace)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = spaces.getOrNull(selected)?.name?.ifEmpty { fallback }.orEmpty(),
            style = ZenType.rounded(14, FontWeight.SemiBold),
            color = zen.ink,
            maxLines = 1,
            modifier = Modifier.graphicsLayer {
                alpha = ((grow - 1f) / 0.3f).coerceIn(0f, 1f)
                translationY = -(grow - 1f) * 32.dp.toPx()
            },
        )
        Row(
            Modifier
                .graphicsLayer {
                    scaleX = grow
                    scaleY = grow
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .widthIn(max = 56.dp * spaces.size + 8.dp)
                .clip(RoundedCornerShape(50))
                .background(zen.lift)
                .padding(4.dp)
                .pointerInput(spaces.size) {
                    awaitEachGesture {
                        var last = current
                        fun pick(x: Float) {
                            val slot = (x / size.width * spaces.size).toInt().coerceIn(0, spaces.lastIndex)
                            if (slot != last) {
                                last = slot
                                select(slot)
                            }
                        }
                        val down = awaitFirstDown()
                        down.consume()
                        held = true
                        try {
                            pick(down.position.x)
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                                pick(change.position.x)
                            }
                        } finally {
                            held = false
                        }
                    }
                },
        ) {
            spaces.forEachIndexed { i, space ->
                val name = space.name.ifEmpty { fallback }
                // Named apart from the semantics property `selected`, which would shadow it below.
                val isCurrent = i == selected
                Box(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (isCurrent) zen.ink.copy(alpha = 0.16f) else Color.Transparent)
                        .semantics {
                            contentDescription = name
                            this.selected = isCurrent
                            onClick { select(i); true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (space.icon.isNullOrEmpty()) {
                        Text(name.take(1), style = ZenType.rounded(15, FontWeight.SemiBold), color = zen.ink)
                    } else {
                        ZenIconView(icon = space.icon, size = 20.dp, foreground = zen.ink)
                    }
                }
            }
        }
    }
}
