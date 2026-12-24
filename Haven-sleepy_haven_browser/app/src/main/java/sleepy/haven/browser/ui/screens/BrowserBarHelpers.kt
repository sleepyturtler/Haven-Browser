package sleepy.haven.browser.ui.screens

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Whether the page inside the pull layout can still scroll up.
 *
 * The layout asks this before it looks at the event itself, and an answer of
 * true drops the touch before the pointer is recorded. [isDownEvent] is the
 * event that starts a touch: the page's `touchstart` listener has not answered
 * yet, so only the document's own position may keep the layout from recording
 * the touch. Every event after it follows the page's permission: a pull starts
 * only at the document's top ([scrollY] is 0) and only when the page allowed
 * the touch.
 */
internal fun childCanScrollUp(
    isDownEvent: Boolean,
    scrollY: Int,
    pageAllowsPull: Boolean,
): Boolean = if (isDownEvent) {
    scrollY > 0
} else {
    !(pageAllowsPull && scrollY == 0)
}

/**
 * The colour at the page's top edge, the way Safari picks its tint:
 * `theme-color` is ignored, since a site's brand colour often has nothing to
 * do with what the page shows. Three points along the top edge are sampled,
 * each walking up to the first element with a solid background; when two
 * agree, that is the colour. Otherwise the body's or the document's own
 * background, else the page's canvas colour, which follows its own
 * `color-scheme`. Every CSS colour form is read through a one-pixel canvas.
 * Null while the page is still loading.
 *
 * iOS port: `MiniBrowserWebDriver.pageColorScript` in `Browser/MiniBrowserWebDriver.swift`.
 */
internal val PAGE_COLOR_SCRIPT = """
    (function() {
        var pixel = document.createElement('canvas');
        pixel.width = 1;
        pixel.height = 1;
        var ctx = pixel.getContext('2d', { willReadFrequently: true });
        function solid(c) {
            if (!c || !ctx) return null;
            ctx.clearRect(0, 0, 1, 1);
            ctx.fillStyle = 'rgba(0, 0, 0, 0)';
            ctx.fillStyle = c;
            ctx.fillRect(0, 0, 1, 1);
            var d = ctx.getImageData(0, 0, 1, 1).data;
            if (d[3] < 230) return null;
            return 'rgb(' + d[0] + ', ' + d[1] + ', ' + d[2] + ')';
        }
        function backgroundOf(el) {
            for (; el && el.nodeType === 1; el = el.parentElement) {
                var c = solid(window.getComputedStyle(el).backgroundColor);
                if (c) return c;
            }
            return null;
        }
        if (!document.body) return null;
        var w = window.innerWidth;
        var xs = [w * 0.1, w * 0.5, w * 0.9];
        var seen = {};
        for (var i = 0; i < xs.length; i++) {
            var c = backgroundOf(document.elementFromPoint(xs[i], 1));
            if (c) {
                seen[c] = (seen[c] || 0) + 1;
                if (seen[c] >= 2) return c;
            }
        }
        var page = solid(window.getComputedStyle(document.body).backgroundColor)
            || solid(window.getComputedStyle(document.documentElement).backgroundColor);
        if (page) return page;
        if (document.readyState === 'loading') return null;
        var probe = document.createElement('zc-canvas-probe');
        probe.style.cssText = 'position:absolute!important;width:0!important;height:0!important;'
            + 'background:none!important;background-color:Canvas!important';
        document.documentElement.appendChild(probe);
        var canvas = solid(window.getComputedStyle(probe).backgroundColor);
        probe.remove();
        return canvas;
    })()
""".trimIndent()

/** What one scroll event does to the browser bar. */
internal enum class BarScrollDecision { KEEP, SHOW, HIDE }

/** A bar decision, with the downward travel to carry into the next event. */
internal data class BarScrollStep(val decision: BarScrollDecision, val downRun: Int)

/**
 * The bar's hide-on-scroll rule.
 *
 * Only the reader's own scrolling may tuck the bar away: a back or a forward
 * puts the previous page back at its old offset without a finger, and that
 * move must leave the bar alone. A move without a finger only becomes the new
 * baseline.
 *
 * iOS port: `MiniBrowserBarScroll.decision` in `Browser/MiniBrowserModel.swift`.
 */
internal fun barScrollStep(
    delta: Int,
    scrollY: Int,
    downRun: Int,
    userDriven: Boolean,
): BarScrollStep {
    if (!userDriven) return BarScrollStep(BarScrollDecision.KEEP, 0)
    // A short page, or the top of a long one, always keeps the bar.
    if (scrollY <= 40) return BarScrollStep(BarScrollDecision.SHOW, 0)
    if (delta > 0) {
        val run = downRun + delta
        return if (run > 24 && scrollY > 80) {
            BarScrollStep(BarScrollDecision.HIDE, run)
        } else {
            BarScrollStep(BarScrollDecision.KEEP, run)
        }
    }
    if (delta < -2) return BarScrollStep(BarScrollDecision.SHOW, 0)
    return BarScrollStep(BarScrollDecision.KEEP, downRun)
}

/**
 * The pull-to-refresh spinner's tint over a page of [pageColor]: dark on a
 * light page, light on a dark one, and a mid grey when the page's own colour
 * is not known, so it stays visible on white and on black.
 *
 * iOS port: `MiniBrowserRefresh.spinnerTint(pageIsDark:)` in
 * `Browser/MiniBrowserModel.swift`.
 */
internal fun pullRefreshTint(pageColor: Color?): Color = when {
    pageColor == null -> Color(0.55f, 0.55f, 0.55f)
    pageColor.luminance() < 0.5f -> Color(0.92f, 0.92f, 0.92f)
    else -> Color(0.22f, 0.22f, 0.22f)
}

internal fun addressDisplay(url: String): String {
    val host = runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull()
    return if (!host.isNullOrEmpty()) host else url
}

@Suppress("DEPRECATION")
internal fun resolveHandlerPackage(context: Context, uri: Uri): String? =
    context.packageManager
        .resolveActivity(Intent(Intent.ACTION_VIEW, uri), PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo
        ?.packageName

@Suppress("DEPRECATION")
internal fun browserPackages(context: Context): Set<String> {
    val packageManager = context.packageManager
    val packages = packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER),
        0,
    ).mapTo(mutableSetOf()) { it.activityInfo.packageName }
    packageManager
        .resolveActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(BROWSER_PROBE_URL)),
            PackageManager.MATCH_DEFAULT_ONLY,
        )
        ?.activityInfo
        ?.packageName
        ?.let(packages::add)
    return packages
}

private const val BROWSER_PROBE_URL = "https://example.com"
