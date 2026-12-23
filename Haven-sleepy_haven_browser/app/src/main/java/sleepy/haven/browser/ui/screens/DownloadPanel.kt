package sleepy.haven.browser.ui.screens

import kotlin.random.Random
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import sleepy.haven.browser.R
import sleepy.haven.browser.ui.browser.BrowserDownloadCentre
import sleepy.haven.browser.ui.browser.DownloadState
import sleepy.haven.browser.ui.browser.DownloadSummary
import sleepy.haven.browser.ui.browser.DownloadTask
import sleepy.haven.browser.ui.browser.downloadPercent
import sleepy.haven.browser.ui.browser.downloadSummary
import sleepy.haven.browser.ui.theme.LocalZenColors
import sleepy.haven.browser.ui.theme.liftBorder

/**
 * Where the browser's downloads show. A download opens it with the file's name,
 * a progress ring and a button for the downloads list. It stays open for as
 * long as the download lasts; it never folds away. Blue fills the panel from
 * the left as the file arrives.
 */
@Composable
internal fun DownloadPanel(
    tasks: List<DownloadTask>,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val live = downloadSummary(tasks)
    // The panel slides away after the last task goes; this keeps what it shows until then.
    var last by remember { mutableStateOf<DownloadSummary?>(null) }
    LaunchedEffect(live) { if (live != null) last = live }
    val summary = live ?: last ?: return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = LocalZenColors.current.solidLift,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = liftBorder(),
        shadowElevation = 6.dp,
    ) {
        DownloadBody(summary, onOpenDownloads)
    }
}

private val DownloadBlue = Color(0xFF0A6CFF)

private class FlowDot(val x: Float, val y: Float, val radius: Float, val alpha: Float, val speed: Int)

/**
 * The panel's inside: blue fills it as far as the file has arrived, with a
 * rippling edge and dots drifting along. Whatever of the text and icons lies
 * over the blue turns white.
 */
@Composable
private fun DownloadBody(summary: DownloadSummary, onOpenDownloads: () -> Unit) {
    val state = summary.state
    val known = summary.fraction
    // Done is full; failed and waiting are empty; an unknown size fills and only the dots move.
    val target = when {
        state == DownloadState.Saved -> 1f
        state is DownloadState.Failed || state == DownloadState.ChoosingLocation -> 0f
        else -> known ?: 1f
    }
    val fraction = animateFloatAsState(
        target,
        spring(dampingRatio = 0.85f, stiffness = 90f),
        label = "downloadFill",
    )
    val transition = rememberInfiniteTransition(label = "download")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "downloadPhase",
    )
    val moving = state == DownloadState.Downloading

    val drift = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing)),
        label = "downloadDrift",
    )
    // Scattered once, so they hold their places from frame to frame.
    val dots = remember {
        val random = Random(7)
        List(70) {
            FlowDot(
                x = random.nextFloat(),
                y = random.nextFloat(),
                radius = 0.5f + random.nextFloat() * 0.8f,
                alpha = 0.2f + random.nextFloat() * 0.5f,
                // Whole numbers, so every dot is back where it began when the loop restarts.
                speed = 1 + random.nextInt(3),
            )
        }
    }

    // Read only while drawing, so the animation never recomposes the panel.
    // [lead] pushes the edge ahead and [shift] sets a wave apart from the others.
    fun DrawScope.fill(lead: Float = 0f, shift: Float = 0f): Path? {
        val front = size.width * fraction.value.coerceIn(0f, 1f)
        if (front <= 0.5f) return null
        val full = front >= size.width - 0.5f
        val amplitude = if (moving && !full) 7.dp.toPx() else 0f
        val edge = if (full) front else front + lead
        return Path().apply {
            moveTo(0f, 0f)
            val steps = 32
            for (i in 0..steps) {
                val t = i / steps.toFloat()
                // Two waves running against each other, so the edge never repeats a shape.
                val ripple = sin((t * 2.2f + phase.value * 2f + shift) * PI) * 0.7 +
                    sin((t * 4.5f - phase.value * 4f + shift) * PI) * 0.3
                lineTo(edge + ripple.toFloat() * amplitude, size.height * t)
            }
            lineTo(0f, size.height)
            close()
        }
    }

    Box {
        // The liquid: soft swells running ahead of the body. Blur needs Android 12;
        // below that the see-through layers alone keep the edge soft.
        Canvas(Modifier.matchParentSize().blur(7.dp)) {
            val body = fill() ?: return@Canvas
            if (moving) {
                fill(14.dp.toPx(), 0.9f)?.let { drawPath(it, DownloadBlue.copy(alpha = 0.22f)) }
                fill(7.dp.toPx(), 0.45f)?.let { drawPath(it, DownloadBlue.copy(alpha = 0.4f)) }
            }
            drawPath(body, DownloadBlue)
        }
        Canvas(Modifier.matchParentSize()) {
            if (!moving) return@Canvas
            val body = fill() ?: return@Canvas
            clipPath(body) {
                dots.forEach { dot ->
                    val x = (dot.x + drift.value * dot.speed) % 1f
                    drawCircle(
                        Color.White.copy(alpha = dot.alpha),
                        radius = dot.radius.dp.toPx(),
                        center = Offset(x * size.width, dot.y * size.height),
                    )
                }
            }
        }
        Box(
            Modifier
                // Its own layer, so the white lands only on what this draws.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    val body = fill() ?: return@drawWithContent
                    clipPath(body) { drawRect(Color.White, blendMode = BlendMode.SrcAtop) }
                },
        ) {
            ExpandedDownload(summary, onOpenDownloads)
        }
    }
}

@Composable
private fun ExpandedDownload(summary: DownloadSummary, onOpenDownloads: () -> Unit) {
    val zen = LocalZenColors.current
    val failed = summary.state is DownloadState.Failed
    val title = when {
        failed && summary.count > 1 -> stringResource(R.string.browser_download_failed_many, summary.count)
        failed -> stringResource(R.string.browser_download_failed, summary.name)
        summary.count > 1 -> stringResource(R.string.browser_download_panel_files, summary.count)
        else -> summary.name
    }
    val subtitle = when {
        failed -> null
        summary.state == DownloadState.Saved -> stringResource(R.string.browser_download_panel_saved)
        summary.state == DownloadState.ChoosingLocation -> stringResource(R.string.browser_download_panel_choose)
        else -> downloadPercent(summary.fraction)?.let { "$it%" }
            ?: stringResource(R.string.browser_download_panel_starting)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProgressRing(summary, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = zen.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = zen.ink,
                    maxLines = 1,
                )
            }
        }
        if (summary.state == DownloadState.Downloading) {
            IconButton(onClick = { summary.ids.forEach(BrowserDownloadCentre::cancel) }) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.common_cancel),
                    tint = zen.ink,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        TextButton(onClick = onOpenDownloads) {
            Text(
                stringResource(R.string.browser_download_panel_open),
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** The tracker: a ring that fills as the file arrives, with what state it is in at its centre. */
@Composable
private fun ProgressRing(summary: DownloadSummary, size: Dp) {
    val zen = LocalZenColors.current
    val scheme = MaterialTheme.colorScheme
    val state = summary.state
    val fraction = summary.fraction
    val shown by animateFloatAsState(fraction ?: 0f, tween(250), label = "downloadRing")
    // See-through, so it stays fainter than the arc when both turn white over the blue.
    val track = zen.ink.copy(alpha = 0.2f)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            state is DownloadState.Failed -> {
                Ring(1f, scheme.error, Modifier.fillMaxSize(), track)
                CenterIcon(Icons.Outlined.ErrorOutline, scheme.error)
            }
            state == DownloadState.Saved -> {
                Ring(1f, scheme.primary, Modifier.fillMaxSize(), track)
                CenterIcon(Icons.Outlined.Check, scheme.primary)
            }
            state == DownloadState.Downloading && fraction == null -> {
                CircularProgressIndicator(
                    modifier = Modifier.fillMaxSize(),
                    color = zen.ink,
                    trackColor = track,
                    strokeWidth = 3.dp,
                )
                CenterIcon(Icons.Outlined.ArrowDownward, zen.ink)
            }
            else -> {
                Ring(if (state == DownloadState.Downloading) shown else 0f, zen.ink, Modifier.fillMaxSize(), track)
                CenterIcon(Icons.Outlined.ArrowDownward, zen.ink)
            }
        }
    }
}

@Composable
private fun Ring(progress: Float, color: androidx.compose.ui.graphics.Color, modifier: Modifier, track: androidx.compose.ui.graphics.Color) {
    CircularProgressIndicator(
        progress = { progress },
        modifier = modifier,
        color = color,
        trackColor = track,
        strokeWidth = 3.dp,
    )
}

@Composable
private fun CenterIcon(icon: ImageVector, tint: androidx.compose.ui.graphics.Color) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
}
