package sleepy.haven.browser.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Layout limits shared by the screens. */
object ZenLayout {
    /**
     * The widest the home screen's content and the browser's controls get.
     * On a tablet or an unfolded foldable they keep to a centred column of
     * this width instead of running from edge to edge; only backgrounds reach
     * the edges. Phones are narrower (about 360 to 450dp), so nothing changes
     * there. The same value as iOS's `SpacesLayout.maxWidth`.
     */
    val MaxContentWidth = 560.dp
}

/**
 * The desktop tabs list, drawn like Zen's sidebar, in Zen's proportions.
 *
 * Measured from a Zen window at 150% display scaling, so each base value below
 * is the screenshot's pixels over 1.5, in "Zen pixels": 40px rows are a 36 tall
 * highlight with 2 of space above and below, 24px tab icons are 16, about 29px
 * folder icons are 20, 12px corners are 8, and the sidebar itself is 205 wide.
 *
 * A phone is about twice as wide as that sidebar. Multiplying everything by
 * the full width ratio made a phone's list twice Zen's size (25sp titles, 72dp
 * rows, 40dp folder glyphs) and showed half as many tabs as a person can read
 * and hit. A finger needs more room than a pointer, but not that much, so the
 * sizes grow with the square root of the width ratio (see [scaleForWidth]): a
 * phone lands near 1.4, which is about 17sp titles and 50dp rows.
 */
object ZenSidebar {
    /** The sidebar width the base values were measured at, in Zen pixels. */
    private const val ReferenceWidth = 205f

    /** The most the sizes are multiplied by, so a tablet's list does not balloon. */
    const val MaxScale = 2f

    /**
     * What the base sizes are multiplied by on a screen [widthDp] wide: the
     * square root of its width over Zen's sidebar, never under 1 and never
     * over [MaxScale]. Zen's own proportions at a phone's width would be far
     * too big to read in rows and tap; no growth at all would be too small.
     */
    fun scaleForWidth(widthDp: Int): Float =
        kotlin.math.sqrt(widthDp / ReferenceWidth).coerceIn(1f, MaxScale)

    /** Width over height of an essentials tile: a bit shorter than Zen's 84 by 68. */
    const val EssentialAspect = 84f / 58f

    /** What the base sizes are multiplied by on this screen. */
    val scale: Float
        @Composable get() = scaleForWidth(LocalConfiguration.current.screenWidthDp)

    /** Space between the list's edge and a row's highlight. */
    val RowInset: Dp @Composable get() = 8.dp * scale

    /** Space above and below each row, outside its highlight. */
    val RowGap: Dp @Composable get() = 2.dp * scale

    /** The least height of a row's highlight. */
    val RowMinHeight: Dp @Composable get() = 36.dp * scale

    val RowRadius: Dp @Composable get() = 8.dp * scale

    /** From a row's highlight edge to its icon, and from its text to the other edge. */
    val RowContentStart: Dp @Composable get() = 9.dp * scale
    val RowContentEnd: Dp @Composable get() = 8.dp * scale

    /** A tab's favicon. */
    val TabIcon: Dp @Composable get() = 16.dp * scale

    /** The folder glyph, as drawn. */
    val FolderIcon: Dp @Composable get() = 20.dp * scale

    /** From an icon to the title beside it. */
    val IconGap: Dp @Composable get() = 10.dp * scale

    /** From a row's highlight edge to its title: content start, icon, gap. */
    val TitleStart: Dp @Composable get() = RowContentStart + TabIcon + IconGap

    /** An essentials tile's corners, the space between tiles, and its icon. */
    val EssentialRadius: Dp @Composable get() = 10.dp * scale
    val EssentialGap: Dp @Composable get() = 8.dp * scale
    val EssentialIcon: Dp @Composable get() = 20.dp * scale

    /** The height of an essentials tile when [columns] share a row, so every row's tiles match. */
    @Composable
    fun essentialHeight(columns: Int): Dp {
        val n = columns.coerceAtLeast(1)
        val width = LocalConfiguration.current.screenWidthDp.dp - RowInset * 2 - EssentialGap * (n - 1)
        return width / n / EssentialAspect
    }

    /** A tab's title: 12.5 in Zen pixels, semibold. */
    val TabTitle: TextStyle
        @Composable get() = ZenType.tabTitle.copy(fontFamily = ZenUiFont, fontWeight = FontWeight.SemiBold, fontSize = (12.5f * scale).sp)

    /** A folder's name: the same size, bold. */
    val FolderName: TextStyle
        @Composable get() = ZenType.folderName.copy(fontFamily = ZenUiFont, fontSize = (12.5f * scale).sp)

    /** The space's name over the list: the list's font, bold. */
    val SpaceTitle: TextStyle
        @Composable get() = ZenType.spaceTitle.copy(fontFamily = ZenUiFont)

    /** How far a folder's contents sit in from the folder: 26 in Zen pixels. */
    val NestIndent: Dp @Composable get() = 26.dp * scale
}

/**
 * The colour of titles in the tabs list. Zen tints its text with the space's
 * colour (a pale mint on a green space, not white); null keeps the app's own.
 */
val LocalZenSidebarText = staticCompositionLocalOf { Color.Unspecified }

/** The colour for a tab or folder title in the tabs list. */
@Composable
fun zenSidebarTextColor(): Color =
    LocalZenSidebarText.current.takeIf { it.isSpecified } ?: MaterialTheme.colorScheme.onSurface
