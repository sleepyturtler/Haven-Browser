package sleepy.haven.browser.engine

import androidx.core.view.WindowInsetsCompat
import androidx.core.view.ViewCompat
import android.view.ViewConfiguration
import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import sleepy.haven.browser.ai.AiMode
import sleepy.haven.browser.ai.AiSettings
import sleepy.haven.browser.ai.aiPinch
import sleepy.haven.browser.ai.aiPinchBounds
import sleepy.haven.browser.ai.aiRequest
import sleepy.haven.browser.util.Haptics
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.PanZoomController

/**
 * Shows a [GeckoPage] inside the platform's pull-to-refresh indicator. The
 * texture backend is chosen on purpose: Haven's tab deck scales, moves and
 * fades pages, which a surface backend cannot follow without tearing. Swap
 * in snapshots during long transitions.
 *
 * [pullToRefreshEnabled] is false while something over the page owns the
 * gestures. A pull starts only when the document is at its very top and Gecko
 * says the thing under the finger (a list or chat scrolling inside the page)
 * has nothing above to scroll to and did not take the touch for itself.
 */
@Composable
fun GeckoPageView(
    page: GeckoPage,
    modifier: Modifier = Modifier,
    pullToRefreshEnabled: Boolean = false,
    onRefresh: () -> Unit = {},
    circleColor: Int = 0xFFFFFFFF.toInt(),
    arrowColor: Int = 0xFF000000.toInt(),
    onViewReady: (GeckoView) -> Unit = {},
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            page.open(context)
            val gecko = TouchReportingGeckoView(context).apply {
                setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
                setSession(page.session)
                page.geckoView = this
                onViewReady(this)
            }
            GeckoPullRefresh(context).also { layout ->
                layout.gecko = gecko
                gecko.onTouchStart = layout::touchStarted
                gecko.onTouchAnswer = layout::touchAnswered
                layout.addView(
                    gecko,
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
        },
        update = { layout ->
            val view = layout.gecko
            page.geckoView = view
            if (view.session !== page.session) view.setSession(page.session)
            layout.page = page
            layout.isEnabled = pullToRefreshEnabled
            layout.setRefreshColors(circleColor, arrowColor)
            layout.setOnRefreshListener {
                // A page that never reports back must not keep the spinner going.
                layout.beginRefreshTimeout()
                onRefresh()
            }
            // Reading `loading` here makes this block run again when a load ends.
            if (!page.loading && layout.isRefreshing) layout.finishRefresh()
        },
        onRelease = { layout ->
            if (page.geckoView === layout.gecko) page.geckoView = null
            layout.gecko.releaseSession()
        },
    )
}

/** A GeckoView that says what the page made of each touch. */
internal class TouchReportingGeckoView(context: Context) : GeckoView(context) {
    var onTouchStart: (Long) -> Unit = {}
    var onTouchAnswer: (downTime: Long, mayPull: Boolean) -> Unit = { _, _ -> }

    private var downX = 0f
    private var downY = 0f

    /** False once the touch has swiped, gained a finger, been taken away or began as a back swipe. */
    var stillHold = true
        private set

    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                stillHold = !startsAtBackEdge(event.rawX)
            }
            // Once moved, coming back or resting afterwards does not make it a hold again.
            MotionEvent.ACTION_MOVE ->
                if (kotlin.math.hypot(event.rawX - downX, event.rawY - downY) > slop) stillHold = false
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> stillHold = false
        }
        return super.dispatchTouchEvent(event)
    }

    /** Whether [x] is in the strip where the system's back swipe starts. Empty with button navigation. */
    private fun startsAtBackEdge(x: Float): Boolean {
        val edges = ViewCompat.getRootWindowInsets(this)
            ?.getInsets(WindowInsetsCompat.Type.systemGestures()) ?: return false
        return x < edges.left || x > rootView.width - edges.right
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) return super.onTouchEvent(event)
        val downTime = event.downTime
        onTouchStart(downTime)
        requestFocus()
        onTouchEventForDetailResult(event).accept { detail ->
            if (detail == null) return@accept
            val mayPull = detail.handledResult() != PanZoomController.INPUT_RESULT_HANDLED_CONTENT &&
                detail.scrollableDirections() and PanZoomController.SCROLLABLE_FLAG_TOP == 0 &&
                detail.overscrollDirections() and PanZoomController.OVERSCROLL_FLAG_VERTICAL != 0
            onTouchAnswer(downTime, mayPull)
        }
        return true
    }
}

/** The page's GeckoView inside the pull-to-refresh indicator. */
internal class GeckoPullRefresh(context: Context) : SwipeRefreshLayout(context) {
    lateinit var gecko: GeckoView
    var page: GeckoPage? = null

    private var startedAtTop = false
    private var atTouchDown = false
    private var touch = 0L
    private var pageAllowsPull = false

    fun touchStarted(downTime: Long) {
        touch = downTime
        pageAllowsPull = false
    }

    fun touchAnswered(downTime: Long, mayPull: Boolean) {
        if (downTime == touch) pageAllowsPull = mayPull
    }

    private var pinch = 1f
    private val pinches = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            pinch = 1f
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val before = pinch
            pinch *= detector.scaleFactor
            // A firm pinch only, once per gesture, so ordinary zooming is left alone.
            if (before >= PINCH && pinch < PINCH) openAi()
            return true
        }
    })

    /** Summarize if that is on, otherwise Ask. With both off the pinch does nothing. */
    private fun openAi() {
        val ai = AiSettings(context)
        val mode = when {
            ai.enabled(AiMode.SUMMARIZE) -> AiMode.SUMMARIZE
            ai.enabled(AiMode.ASK) -> AiMode.ASK
            else -> return
        }
        if (aiRequest.value != null) return
        // The click lands the moment the pinch is firm, before the picture of the page is taken.
        Haptics.perform(this, Haptics.Kind.CONFIRM)
        val at = IntArray(2)
        gecko.getLocationOnScreen(at)
        val bounds = androidx.compose.ui.geometry.Rect(
            at[0].toFloat(),
            at[1].toFloat(),
            (at[0] + gecko.width).toFloat(),
            (at[1] + gecko.height).toFloat(),
        )
        gecko.capturePixels().accept { shot ->
            if (shot != null) {
                aiPinchBounds.value = bounds
                aiPinch.value = shot
                aiRequest.value = mode
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        pinches.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    private val endRefresh = Runnable { isRefreshing = false }
    private var circleColor: Int? = null
    private var arrowColor: Int? = null

    init {
        // True means "the page can still scroll up": the pull waits.
        setOnChildScrollUpCallback { _, _ ->
            !startedAtTop || gecko.canScrollVertically(-1) || (page?.scrollY ?: 0) > 0 ||
                // The first touch must get through for a pull to be tracked at all;
                // after that it waits until the page has answered.
                (!atTouchDown && !pageAllowsPull)
        }
    }

    fun beginRefreshTimeout() {
        removeCallbacks(endRefresh)
        postDelayed(endRefresh, REFRESH_TIMEOUT_MS)
    }

    fun finishRefresh() {
        removeCallbacks(endRefresh)
        if (isRefreshing) isRefreshing = false
    }

    fun setRefreshColors(circle: Int, arrow: Int) {
        if (circle == circleColor && arrow == arrowColor) return
        circleColor = circle
        arrowColor = arrow
        setProgressBackgroundColorSchemeColor(circle)
        setColorSchemeColors(arrow)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        atTouchDown = ev.actionMasked == MotionEvent.ACTION_DOWN
        if (atTouchDown) {
            startedAtTop = !gecko.canScrollVertically(-1) && (page?.scrollY ?: 0) == 0
            pageAllowsPull = false
        }
        val intercepted = super.onInterceptTouchEvent(ev)
        atTouchDown = false
        return intercepted
    }

    // Back from another app or a sheet, the texture can be left black until a scroll.
    // Waking the session again makes Gecko draw it.
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) return
        val session = gecko.session ?: return
        if (page?.wantsActive == false) return
        session.setActive(false)
        post { session.setActive(true) }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(endRefresh)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val REFRESH_TIMEOUT_MS = 10_000L
        const val PINCH = 0.65f
    }
}
