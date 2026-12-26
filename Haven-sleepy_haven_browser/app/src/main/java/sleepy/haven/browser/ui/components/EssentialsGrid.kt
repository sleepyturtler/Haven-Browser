package sleepy.haven.browser.ui.components

import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.EssentialsColumns
import sleepy.haven.browser.sync.ZenSpaces
import sleepy.haven.browser.ui.theme.ZenSidebar
import sleepy.haven.browser.ui.theme.liftBorder
import sleepy.haven.browser.ui.theme.ZenMenu
import sleepy.haven.browser.ui.theme.ZenMenuGroup
import sleepy.haven.browser.ui.theme.ZenMenuItem
import sleepy.haven.browser.ui.theme.rememberTilePress

/** Where the grid sits and how its cells are sized, so the page can turn a finger into a slot. */
class EssentialGeometry {
    var bounds: Rect = Rect.Zero
    var width = 0f
    var tileHeight = 0f
    var gap = 0f

    private fun perRow(row: Int, count: Int, columns: Int) = (count - row * columns).coerceIn(1, columns)

    /** Left, top and width of cell [index] in a grid of [count]. A short last row stretches. */
    fun cell(index: Int, count: Int, columns: Int): Triple<Float, Float, Float> {
        val row = index / columns
        val inRow = perRow(row, count, columns)
        val cellWidth = (width - gap * (inRow - 1)) / inRow
        return Triple((index % columns) * (cellWidth + gap), row * (tileHeight + gap), cellWidth)
    }

    /** The slot under [point] when one tab joins [others] tiles. */
    fun indexAt(point: Offset, others: Int, columns: EssentialsColumns): Int {
        if (others == 0 || tileHeight <= 0f) return 0
        val count = others + 1
        val perFull = columns.columnCountFor(count)
        val row = ((point.y - bounds.top) / (tileHeight + gap)).toInt().coerceIn(0, (count - 1) / perFull)
        val inRow = perRow(row, count, perFull)
        val column = ((point.x - bounds.left) / (width / inRow)).toInt().coerceIn(0, inRow - 1)
        return (row * perFull + column).coerceIn(0, others)
    }
}

/**
 * The essentials, placed by hand so that a tile keeps its identity (and its
 * gesture) while the others move out of its way. Short rows stretch to fill
 * the width.
 */
@Composable
fun EssentialsGrid(
    tabs: List<ZenSpaces.ZenTab>,
    geometry: EssentialGeometry,
    modifier: Modifier = Modifier,
    columns: EssentialsColumns = EssentialsColumns.AUTOMATIC,
    onOpenUrl: ((String, String?) -> Unit)? = null,
    onRenameTab: (String, String) -> Unit = { _, _ -> },
    /** The essential being dragged, if any, and where the finger has taken it. */
    dragId: String? = null,
    point: Offset = Offset.Zero,
    /** Where the dashed box goes, or null when the drop would not land here. */
    slot: Int? = null,
    onDragStart: (String, Offset) -> Unit = { _, _ -> },
    onDrag: (Offset) -> Unit = {},
    onDragEnd: (Boolean) -> Unit = {},
) {
    val others = tabs.filter { it.id != dragId }
    val count = others.size + if (slot != null) 1 else 0
    val perRow = columns.columnCountFor(count)
    // Every tile has Zen's proportions as if the row were full, so a short last row keeps the same height.
    val tileHeight = ZenSidebar.essentialHeight(perRow)
    val gap = ZenSidebar.EssentialGap
    val rows = if (count == 0) 0 else (count - 1) / perRow + 1
    val height = tileHeight * rows + gap * (rows - 1).coerceAtLeast(0)
    val density = LocalDensity.current
    geometry.tileHeight = with(density) { tileHeight.toPx() }
    geometry.gap = with(density) { gap.toPx() }

    BoxWithConstraints(
        modifier
            .padding(horizontal = ZenSidebar.RowInset)
            .padding(bottom = if (count > 0) 10.dp else 0.dp)
            .fillMaxWidth()
            .height(height)
            .onGloballyPositioned { geometry.bounds = it.boundsInRoot() },
    ) {
        geometry.width = constraints.maxWidth.toFloat()
        fun size(width: Float) = with(density) { width.toDp() }
        if (slot != null) {
            val (x, y, width) = geometry.cell(slot, count, perRow)
            DropSlot(
                "Pin to essentials",
                Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.width(size(width)).height(tileHeight),
                radius = ZenSidebar.EssentialRadius,
            )
        }
        for (tab in tabs) {
            key(tab.id) {
                val dragged = tab.id == dragId
                val at = others.indexOfFirst { it.id == tab.id }.let { if (slot != null && it >= slot) it + 1 else it }
                val (x, y, width) = if (dragged) {
                    val w = geometry.cell(0, perRow, perRow).third
                    Triple(
                        point.x - geometry.bounds.left - w / 2,
                        point.y - geometry.bounds.top - geometry.tileHeight / 2,
                        w,
                    )
                } else {
                    geometry.cell(at, count, perRow)
                }
                val place = IntOffset(x.roundToInt(), y.roundToInt())
                val moved by animateIntOffsetAsState(place, label = "essential")
                Box(
                    Modifier
                        .graphicsLayer { alpha = if (dragged) 0f else 1f }
                        .offset { if (dragged) place else moved }
                        .width(size(width)),
                ) {
                    EssentialTile(
                        tab = tab,
                        height = tileHeight,
                        onOpenUrl = onOpenUrl,
                        onRename = { label -> onRenameTab(tab.id, label) },
                        onDragStart = {
                            onDragStart(tab.id, geometry.bounds.topLeft + Offset(x + width / 2, y + geometry.tileHeight / 2))
                        },
                        onDrag = onDrag,
                        onDragEnd = { onDragEnd(true) },
                        onDragCancel = { onDragEnd(false) },
                    )
                }
            }
        }
    }
}

/** The dashed outline where a dragged tab will land: a stroke and its words, no fill. */
@Composable
fun DropSlot(label: String, modifier: Modifier = Modifier, radius: Dp = ZenSidebar.RowRadius) {
    val ink = sleepy.haven.browser.ui.theme.LocalZenColors.current.ink
    Box(
        modifier.drawBehind {
            drawRoundRect(
                color = ink.copy(alpha = 0.7f),
                cornerRadius = CornerRadius(radius.toPx()),
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                ),
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = ZenSidebar.TabTitle,
            color = ink,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EssentialTile(
    tab: ZenSpaces.ZenTab,
    height: androidx.compose.ui.unit.Dp,
    onOpenUrl: ((String, String?) -> Unit)? = null,
    onRename: (String) -> Unit = {},
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val context = LocalContext.current
    val label = tab.displayTitle
    val renameText = stringResource(R.string.tabs_rename)
    var menuOpen by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    val zen = sleepy.haven.browser.ui.theme.LocalZenColors.current
    val shape = RoundedCornerShape(ZenSidebar.EssentialRadius)
    val source = remember { MutableInteractionSource() }
    val press = rememberTilePress(source, shape)

    Card(
        modifier = Modifier
            .then(press.modifier)
            .fillMaxWidth()
            .height(height)
            .combinedClickable(
                interactionSource = source,
                indication = null,
                onClick = {
                    if (onOpenUrl != null) {
                        onOpenUrl(tab.url, tab.displayTitle)
                    } else {
                        openURLExternally(context, tab.url)
                    }
                },
                onLongClick = null,
            )
            .holdToDrag(
                onHold = { menuOpen = true },
                onStart = onDragStart,
                onDrag = onDrag,
                onEnd = onDragEnd,
                onCancel = onDragCancel,
            )
            .semantics {
                contentDescription = label
                customActions = listOf(CustomAccessibilityAction(renameText) { showRename = true; true })
            },
        shape = press.shape,
        colors = CardDefaults.cardColors(
            // Same lift color as the top-bar cards (iOS: Palette.lift) so all
            // tile backgrounds match across the screen.
            containerColor = zen.lift,
        ),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            ZenTabIcon(tab = tab, size = ZenSidebar.EssentialIcon)
            ZenMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                ZenMenuGroup(index = 0, count = 1) {
                    ZenMenuItem(
                        text = {
                            Text(
                                renameText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            showRename = true
                        },
                        index = 0,
                        count = 1,
                    )
                }
            }
        }
    }

    if (showRename) {
        RenameTabDialog(
            tab = tab,
            onDismiss = { showRename = false },
            onConfirm = { value ->
                showRename = false
                onRename(value)
            },
        )
    }
}
