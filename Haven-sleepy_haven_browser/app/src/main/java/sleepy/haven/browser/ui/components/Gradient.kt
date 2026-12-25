package sleepy.haven.browser.ui.components

import sleepy.haven.browser.R
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.composed
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas

/** Simple wrapper pairing an ARGB color with the custom and primary flags from the wire format. */
data class ZenThemeDotColor(
    val color: androidx.compose.ui.graphics.Color,
    val isCustom: Boolean,
    val isPrimary: Boolean = false,
)

/**
 * Port of `GradientDrawerView` (Shared/ZenTheme.swift).
 */
/**
 * Zen's layout of the same layers, measured from a Zen window: colour blobs are
 * placed on a 16:9 window, and the sidebar shows only its left strip. Fitted to
 * a Zen screenshot of a three-colour space (about 6 levels of error).
 *
 * Positions are fractions of the 16:9 window's width and height; the radius is
 * a fraction of its width, to where a blob has faded out.
 */
private const val ZenBlobRadius = 0.69f
private val ZenBlobTopRight = Offset(0.92f, 0.18f)
private val ZenBlobBottom = Offset(0.35f, 1.0f)

/**
 * The layers of a 16:9 window that is [height] tall, to be drawn into a [width]
 * by [height] area at its left edge, so only a strip of the window shows.
 */
private fun zenWindowBrushes(colors: List<Color>, width: Float, height: Float): List<Pair<Brush, BlendMode>> {
    val canvasWidth = maxOf(width, height * 16f / 9f)
    val radius = canvasWidth * ZenBlobRadius
    fun blob(color: Color, at: Offset) = Brush.radialGradient(
        colorStops = arrayOf(0f to color.copy(alpha = 0.90f), 1f to color.copy(alpha = 0f)),
        center = Offset(canvasWidth * at.x, height * at.y),
        radius = radius,
    ) to BlendMode.SrcOver
    val layers = mutableListOf<Pair<Brush, BlendMode>>(
        Brush.linearGradient(listOf(colors[0], colors[0])) to BlendMode.SrcOver,
    )
    if (colors.size > 1) layers += blob(colors[1], ZenBlobTopRight)
    if (colors.size > 2) layers += blob(colors[2], ZenBlobBottom)
    return layers
}

internal fun gradientBrushesFor(
    dots: List<ZenThemeDotColor>,
    width: Float,
    height: Float,
    /**
     * Draws as Zen does: the colours are laid out on a 16:9 window as tall as
     * this area, of which this area shows only the left strip. The colours then
     * change slowly down the strip instead of being squeezed into a tall,
     * narrow screen.
     */
    zenWindow: Boolean = false,
): List<Pair<Brush, BlendMode>> {
    if (dots.isEmpty()) return emptyList()
    val orderedDots = if (dots.any { it.isPrimary } && !dots.first().isPrimary) {
        val primaryIndex = dots.indexOfFirst { it.isPrimary }
        listOf(dots[primaryIndex]) + dots.filterIndexed { i, _ -> i != primaryIndex }
    } else {
        dots
    }

    if (zenWindow) return zenWindowBrushes(orderedDots.map { it.color }, width, height)

    val maxDim = maxOf(width, height)
    return when (orderedDots.size) {
        1 -> listOf(
            Brush.linearGradient(listOf(orderedDots[0].color, orderedDots[0].color)) to BlendMode.SrcOver,
        )
        2 -> {
            val baseColor = orderedDots[0].color
            val accentColor = orderedDots[1].color
            listOf(
                Brush.linearGradient(listOf(baseColor, baseColor)) to BlendMode.SrcOver,
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to accentColor.copy(alpha = 0.90f),
                        0.85f to accentColor.copy(alpha = 0.0f),
                    ),
                    center = Offset(width * 1.0f, height * 0.15f),
                    radius = maxDim * 0.95f,
                ) to BlendMode.SrcOver,
            )
        }
        else -> {
            val baseColor = orderedDots[0].color
            val accent1 = orderedDots[1].color
            val accent2 = orderedDots[2].color
            listOf(
                Brush.linearGradient(listOf(baseColor, baseColor)) to BlendMode.SrcOver,
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to accent1.copy(alpha = 0.90f),
                        0.80f to accent1.copy(alpha = 0.0f),
                    ),
                    center = Offset(width * 1.0f, height * 0.12f),
                    radius = maxDim * 0.85f,
                ) to BlendMode.SrcOver,
                Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to accent2.copy(alpha = 0.90f),
                        0.80f to accent2.copy(alpha = 0.0f),
                    ),
                    center = Offset(width * 0.85f, height * 0.88f),
                    radius = maxDim * 0.85f,
                ) to BlendMode.SrcOver,
            )
        }
    }
}

/**
 * Zero-cost tiled noise texture (port of `ZenNoiseImageCache`): 64x64 random
 * grayscale with per-pixel alpha `round(v * 0.25)`.
 */
object ZenNoiseTexture {
    @Volatile
    private var cached: Bitmap? = null

    fun bitmap(): Bitmap {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val size = 64
            val pixels = IntArray(size * size)
            val rng = java.util.Random()
            for (i in pixels.indices) {
                val v = rng.nextInt(256)
                val a = Math.round(v * 0.25).toInt().coerceIn(0, 255)
                pixels[i] = (a shl 24) or (v shl 16) or (v shl 8) or v
            }
            val bmp = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
            cached = bmp
            return bmp
        }
    }
}

/**
 * Tiled overlay pass on top of content — port of `ZenNoiseOverlay`
 * (`Image(resizable:.tile).opacity(o).blendMode(.overlay)`).
 */
fun Modifier.zenNoise(opacity: Float): Modifier = drawWithCache {
    val shader = BitmapShader(ZenNoiseTexture.bitmap(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = shader
        alpha = (opacity.coerceIn(0f, 1f) * 255).toInt()
        xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
    }
    val rect = android.graphics.RectF(0f, 0f, size.width, size.height)
    onDrawWithContent {
        drawContent()
        if (opacity > 0f && size.width > 0f) {
            drawContext.canvas.nativeCanvas.apply { drawRect(rect, paint) }
        }
    }
}

/**
 * Zen's own theme textures, at Zen's tile sizes and strengths. The tile is pinned to the
 * screen, so it stays still while the background under it moves.
 */
fun Modifier.zenTexture(type: String?, amount: Float): Modifier = composed {
    if (type == "none" || amount <= 0f) return@composed Modifier
    // resource, tile size in CSS pixels (dp here), alpha at full strength
    val (res, tile, fullAlpha) = when (type) {
        "sand" -> Triple(R.drawable.zen_sand, 100, 0.3f)
        "denim" -> Triple(R.drawable.zen_denim, 100, 0.85f)
        "tweed" -> Triple(R.drawable.zen_tweed, 100, 0.85f)
        else -> Triple(R.drawable.zen_grain, 155, 0.7f)
    }
    val bitmap = ImageBitmap.imageResource(res).asAndroidBitmap()
    var position by remember { mutableStateOf(Offset.Zero) }
    Modifier
        .onGloballyPositioned { position = it.positionInRoot() }
        .drawWithCache {
            val tiles = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            val scale = tile * density / bitmap.width
            val matrix = android.graphics.Matrix()
            val paint = android.graphics.Paint().apply {
                this.shader = tiles
                this.alpha = (amount.coerceAtMost(1f) * fullAlpha * 255).toInt()
                // Zen draws grain and sand pixelated, the woven ones smoothed.
                isFilterBitmap = type == "denim" || type == "tweed"
            }
            onDrawBehind {
                matrix.setScale(scale, scale)
                matrix.postTranslate(-position.x, -position.y)
                tiles.setLocalMatrix(matrix)
                drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
            }
        }
}
