package sleepy.haven.browser.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sleepy.haven.browser.R
import sleepy.haven.browser.data.ReaderBackground
import sleepy.haven.browser.data.ReaderFont
import sleepy.haven.browser.data.ReaderSettings
import sleepy.haven.browser.data.ReaderStyle
import sleepy.haven.browser.ui.browser.ReaderArticle
import sleepy.haven.browser.ui.browser.ReaderBlock
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.SystemFont

/**
 * The colours of the reader's page: the surface, the text on it, and the
 * lifted fill that code blocks and buttons sit on.
 */
internal class ReaderPalette(
    val background: Color,
    val ink: Color,
    val lift: Color,
)

/** The palette for a background choice. [ReaderBackground.AUTO] is the app's own. */
@Composable
internal fun readerPalette(choice: ReaderBackground): ReaderPalette {
    val zen = LocalZenColors.current
    return when (choice) {
        ReaderBackground.AUTO -> ReaderPalette(zen.background, zen.ink, zen.lift)
        ReaderBackground.LIGHT -> ReaderPalette(Color(0xFFFFFFFF), Color(0xFF1B1B1B), Color(0x0F000000))
        ReaderBackground.SEPIA -> ReaderPalette(Color(0xFFF4ECD8), Color(0xFF4B3A2A), Color(0x144B3A2A))
        ReaderBackground.DARK -> ReaderPalette(Color(0xFF232427), Color(0xFFE3E3E6), Color(0x14FFFFFF))
        ReaderBackground.BLACK -> ReaderPalette(Color(0xFF000000), Color(0xFFD6D6D6), Color(0x17FFFFFF))
    }
}

internal fun ReaderFont.family(): FontFamily = when (this) {
    ReaderFont.APP -> SystemFont
    ReaderFont.SERIF -> FontFamily.Serif
    ReaderFont.MONO -> FontFamily.Monospace
}

/**
 * The page as plain text, over the web pane and under the bar (port of iOS
 * `ReaderView`). The page stays loaded underneath, so closing it is instant.
 * How it looks is the reader's own choice, set from the bar's menu while the
 * reader is open.
 */
@Composable
internal fun MiniBrowserReader(
    article: ReaderArticle,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    remember { ReaderSettings.ensureLoaded(context) }
    val style by ReaderSettings.style.collectAsState()
    val palette = readerPalette(style.background)
    val blocks = readerBlocks(article)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
        contentPadding = PaddingValues(horizontal = style.margins.sideDp.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy((16 * style.sizeScale.coerceAtMost(1.4f)).dp),
    ) {
        item(key = "reader-header") {
            ReaderHeader(article = article, style = style, palette = palette, onClose = onClose)
        }
        itemsIndexed(blocks, key = { index, _ -> "reader-$index" }) { _, block ->
            ReaderBlockView(block = block, style = style, palette = palette)
        }
        item(key = "reader-footer") {
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** A text style at [size] sp before scaling, in the reader's font and line spacing. */
private fun readerText(style: ReaderStyle, size: Float, weight: FontWeight): TextStyle {
    val scaled = size * style.sizeScale
    return TextStyle(
        fontFamily = style.font.family(),
        fontWeight = weight,
        fontSize = scaled.sp,
        lineHeight = (scaled * style.spacing.lineHeightFactor).sp,
    )
}

@Composable
private fun ReaderHeader(
    article: ReaderArticle,
    style: ReaderStyle,
    palette: ReaderPalette,
    onClose: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = article.site.ifEmpty { article.title },
                style = readerText(style, 12f, FontWeight.SemiBold),
                color = palette.ink.copy(alpha = 0.45f),
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = onClose,
                shapes = IconButtonDefaults.shapes(shape = CircleShape),
                colors = IconButtonDefaults.iconButtonColors(containerColor = palette.lift),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.common_done),
                    tint = palette.ink.copy(alpha = 0.6f),
                )
            }
        }
        if (article.title.isNotEmpty()) {
            Text(
                text = article.title,
                style = readerText(style, 26f, FontWeight.Bold),
                color = palette.ink,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
        if (article.byline.isNotEmpty()) {
            Text(
                text = article.byline,
                style = readerText(style, 13f, FontWeight.Medium),
                color = palette.ink.copy(alpha = 0.5f),
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun ReaderBlockView(block: ReaderBlock, style: ReaderStyle, palette: ReaderPalette) {
    val ink = palette.ink
    when (block.kind) {
        "h1", "h2" -> Text(
            text = block.text,
            style = readerText(style, 20f, FontWeight.SemiBold),
            color = ink,
        )

        "h3", "h4", "h5", "h6" -> Text(
            text = block.text,
            style = readerText(style, 17f, FontWeight.SemiBold),
            color = ink,
        )

        "blockquote" -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(2.dp)
                    .height(24.dp)
                    .background(ink.copy(alpha = 0.25f)),
            )
            Text(
                text = block.text,
                style = readerText(style, 16f, FontWeight.Normal).copy(fontStyle = FontStyle.Italic),
                color = ink.copy(alpha = 0.7f),
                modifier = Modifier.padding(start = 14.dp),
            )
        }

        // Code stays monospaced whatever font the article is set in.
        "pre" -> Text(
            text = block.text,
            style = readerText(style, 13f, FontWeight.Normal).copy(fontFamily = FontFamily.Monospace),
            color = ink.copy(alpha = 0.85f),
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.lift, RoundedCornerShape(10.dp))
                .padding(12.dp),
        )

        "li" -> Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "•",
                style = readerText(style, 15f, FontWeight.Bold),
                color = ink.copy(alpha = 0.6f),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = block.text,
                style = readerText(style, 17f, FontWeight.Normal),
                color = ink.copy(alpha = 0.9f),
            )
        }

        else -> Text(
            text = block.text,
            style = readerText(style, 17f, FontWeight.Normal),
            color = ink.copy(alpha = 0.9f),
        )
    }
}

/**
 * Drops a leading heading that just repeats the title, so the title is not
 * printed twice (same rule as the iOS reader).
 */
@Composable
private fun readerBlocks(article: ReaderArticle): List<ReaderBlock> {
    var items = article.blocks
    while (items.isNotEmpty()) {
        val first = items.first()
        if (first.kind != "h1" && first.kind != "h2") break
        if (!first.text.equals(article.title, ignoreCase = true)) break
        items = items.drop(1)
    }
    return items
}
