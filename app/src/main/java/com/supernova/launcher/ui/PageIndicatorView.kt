package com.supernova.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.animation.doOnCancel
import androidx.core.animation.doOnEnd
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isVisible
import androidx.customview.widget.ExploreByTouchHelper
import androidx.viewpager2.widget.ViewPager2
import com.supernova.launcher.R
import com.supernova.launcher.data.SettingEnumSerializer
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

@kotlinx.serialization.Serializable(with = IndicatorStyle.Names::class)
enum class IndicatorStyle {
    NONE,
    DOTS,
    CIRCLE,
    LINE;

    // Its name in the store and in a backup, read back leniently.
    object Names : SettingEnumSerializer<IndicatorStyle>("IndicatorStyle", entries, LINE)

    companion object {
        fun fromName(name: String): IndicatorStyle = Names.parse(name)
    }
}

// The workspace's page indicator, after Launcher3's WorkspacePageIndicator
// and its dots subclass:
//
// - DOTS: 8dp dots 12dp apart. The current page's dot, in the full color,
//   stretches over the next page as a page is dragged and lets go of the one
//   it left as the page lands, in 150ms half-page steps.
// - CIRCLE: the same dots, the current page's half as big again and gliding
//   with the scroll.
// - LINE: a 1dp line a 1/pages share of the width wide, gliding with the
//   scroll.
//
// With auto-hide, its only behaviour, it is out of sight at rest: it fades
// in as a page starts to move and out again 300ms after the pager comes to
// rest. The fade goes through the paint and never the view's alpha, which the
// drawer, the feed and edit mode use to fade the home screen away - a page
// moving under them must not bring the indicator back.
@Suppress("TooManyFunctions")
class PageIndicatorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val span = FloatArray(2)
    private val density = resources.displayMetrics.density

    private var style = IndicatorStyle.DOTS
    private var pageCount = 1
    private var autoHide = true
    private var color = Color.WHITE
    // The animation-speed factor; 0 with animations off.
    private var motion = 1f
    private var configured = false

    // A tap on a dot jumps to that page; above DOT_LIMIT the whole indicator
    // is a current/total pill that opens the Pages sheet.
    var onPageTap: ((Int) -> Unit)? = null
    var onOpenPages: (() -> Unit)? = null
    private var downX = 0f
    private var downY = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // The pager's position in pages, as it reports it.
    private var scroll = 0f

    // DOTS: where the stretching dot is drawn, walking toward dotTarget.
    private var dotPosition = 0f
    private var dotTarget = 0f
    private var dotWalk: ValueAnimator? = null

    // How far in the indicator is faded, 0 to 1.
    private var shown = 1f
    private var shownTarget = 1f
    private var fade: ValueAnimator? = null
    private var dragging = false
    private val hide = Runnable { fadeTo(0f, FADE_OUT_MS) }
    private val pages = PageHelper()

    // Auto-hide affects only the paint. A reader can still reach every page
    // while the indicator is enabled, even between swipes.
    private inner class PageHelper : ExploreByTouchHelper(this@PageIndicatorView) {
        private fun bounds(id: Int): Rect {
            if (pageCount > DOT_LIMIT) return Rect(0, 0, width, height)
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            return if (style == IndicatorStyle.LINE) {
                val segment = width.toFloat() / pageCount
                val left = (id * segment).roundToInt()
                val right = ((id + 1) * segment).roundToInt()
                Rect(left, 0, right, height)
            } else {
                val radius = dp(DOT_RADIUS_DP)
                val spacing = radius * DOT_SPACING_RADII
                val firstX = (width - (pageCount - 1) * spacing) / 2f
                val center = firstX + id * spacing
                val x = if (rtl) width - center else center
                val left = (x - spacing / 2f).roundToInt()
                val right = (x + spacing / 2f).roundToInt()
                Rect(left, 0, right, height)
            }
        }

        private fun shownNow(): Boolean =
            isVisible && style != IndicatorStyle.NONE && pageCount > 1

        override fun getVirtualViewAt(x: Float, y: Float): Int {
            val shown = shownNow() && y >= 0f && y < height
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val along = if (rtl) width - x else x
            return when {
                !shown -> INVALID_ID
                pageCount > DOT_LIMIT -> 0
                style == IndicatorStyle.LINE ->
                    (along / width.coerceAtLeast(1) * pageCount).toInt().coerceIn(0, pageCount - 1)
                else -> {
                    val radius = dp(DOT_RADIUS_DP)
                    val spacing = radius * DOT_SPACING_RADII
                    val firstX = (width - (pageCount - 1) * spacing) / 2f
                    ((along - firstX) / spacing).roundToInt().coerceIn(0, pageCount - 1)
                }
            }
        }

        override fun getVisibleVirtualViews(ids: MutableList<Int>) {
            if (isVisible && style != IndicatorStyle.NONE && pageCount > 1) {
                if (pageCount > DOT_LIMIT) ids.add(0) else ids.addAll(0 until pageCount)
            }
        }

        override fun onPopulateNodeForVirtualView(id: Int, node: AccessibilityNodeInfoCompat) {
            val current = scroll.roundToInt().coerceIn(0, pageCount - 1)
            if (pageCount > DOT_LIMIT) {
                node.contentDescription = context.getString(R.string.page_pill, current + 1, pageCount)
                @Suppress("DEPRECATION")
                node.setBoundsInParent(Rect(0, 0, width, height))
                node.className = android.widget.Button::class.java.name
                node.isClickable = onOpenPages != null
                if (onOpenPages != null) node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            } else {
                @Suppress("DEPRECATION")
                node.setBoundsInParent(bounds(id))
                node.contentDescription = context.getString(R.string.page_desc, id + 1, pageCount)
                node.className = android.widget.Button::class.java.name
                node.isSelected = id == current
                node.isClickable = onPageTap != null
                if (onPageTap != null) node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            }
        }

        override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            return if (pageCount > DOT_LIMIT) {
                onOpenPages?.let { it(); true } ?: false
            } else {
                onPageTap?.let { it(id.coerceIn(0, pageCount - 1)); true } ?: false
            }
        }
    }

    fun configure(style: IndicatorStyle, pageCount: Int, autoHide: Boolean, color: Int, motion: Float) {
        val count = pageCount.coerceAtLeast(1)
        val restyled = configured && style != this.style
        val changed = restyled || count != this.pageCount
        if (count != this.pageCount) {
            // A page went away under the position: jump to where it now is.
            this.pageCount = count
            scroll = scroll.coerceAtMost((count - 1).toFloat())
            dotWalk?.cancel()
            dotTarget = PageIndicatorMath.dotTarget(scroll, count)
            dotPosition = dotTarget
        }
        this.style = style
        this.color = color
        this.motion = motion
        visibility = if (style == IndicatorStyle.NONE || count <= 1) GONE else VISIBLE
        if (changed) pages.invalidateRoot()
        if (!configured) {
            configured = true
            this.autoHide = autoHide
            shown = if (autoHide) 0f else 1f
            shownTarget = shown
        } else if (autoHide != this.autoHide) {
            this.autoHide = autoHide
            if (autoHide) scheduleHide() else fadeTo(1f, FADE_IN_MS)
        }
        // A style picked in settings shows itself for a moment on the way back.
        if (restyled && visibility == VISIBLE) show()
        invalidate()
    }

    init {
        isClickable = true
        pillTextPaint.textSize = dp(PILL_TEXT_DP)
        pillTextPaint.textAlign = Paint.Align.CENTER
        ViewCompat.setAccessibilityDelegate(this, pages)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        pages.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    // Straight from the pager's onPageScrolled: the page at the viewport's
    // left edge and how far past it the viewport is.
    fun onPageScrolled(page: Int, offset: Float) {
        val previous = scroll
        val scroll = page.coerceIn(0, pageCount - 1) + offset.coerceIn(0f, 1f)
        if (scroll == previous) return
        this.scroll = scroll
        if (previous.roundToInt() != scroll.roundToInt()) pages.invalidateRoot()
        // Whole page to whole page is a jump - a restored page, a recentred
        // loop, a switch with animations off - not a page being moved: the
        // dot goes straight there and nothing wakes.
        val jump = scroll == floor(scroll) && previous == floor(previous)
        if (style == IndicatorStyle.DOTS) {
            val target = PageIndicatorMath.dotTarget(scroll, pageCount)
            if (jump) {
                dotWalk?.cancel()
                dotTarget = target
                dotPosition = target
            } else {
                walkDotTo(target)
            }
        }
        invalidate()
        // Faded out with the rest of the home screen (edit mode, the drawer,
        // the feed): it keeps up with the pages but stays out of sight.
        if (!jump && alpha > 0f && visibility == VISIBLE) show()
    }

    // Straight from the pager's onPageScrollStateChanged: held under a finger
    // it stays in sight, however still the page is.
    fun onScrollStateChanged(state: Int) {
        dragging = state == ViewPager2.SCROLL_STATE_DRAGGING
        if (dragging) removeCallbacks(hide) else scheduleHide()
    }

    private fun show() {
        fadeTo(1f, FADE_IN_MS)
        if (dragging) removeCallbacks(hide) else scheduleHide()
    }

    private fun scheduleHide() {
        removeCallbacks(hide)
        if (autoHide) postDelayed(hide, HIDE_DELAY_MS)
    }

    private fun fadeTo(target: Float, durationMs: Long) {
        if (target == shownTarget && (fade != null || shown == target)) return
        shownTarget = target
        fade?.cancel()
        val duration = (durationMs * motion).toLong()
        if (duration <= 0L) {
            shown = target
            invalidate()
            return
        }
        fade = ValueAnimator.ofFloat(shown, target).apply {
            this.duration = duration
            addUpdateListener {
                shown = it.animatedValue as Float
                invalidate()
            }
            doOnEnd { if (fade === it) fade = null }
            start()
        }
    }

    // Launcher3's animateToPosition: a step at a time toward the latest
    // target, picking the next step up when one ends, so a target that moves
    // mid-step is simply where the walk goes next.
    private fun walkDotTo(target: Float) {
        dotTarget = target
        if (abs(dotPosition - target) < PageIndicatorMath.SETTLE_ZONE) dotPosition = target
        if (dotWalk != null || dotPosition == target) return
        val duration = (DOT_STEP_MS * motion).toLong()
        if (duration <= 0L) {
            dotPosition = target
            return
        }
        var cancelled = false
        dotWalk = ValueAnimator.ofFloat(dotPosition, PageIndicatorMath.nextDotStop(dotPosition, target)).apply {
            this.duration = duration
            addUpdateListener {
                dotPosition = it.animatedValue as Float
                invalidate()
            }
            doOnCancel { cancelled = true }
            doOnEnd {
                if (dotWalk === it) dotWalk = null
                if (!cancelled) walkDotTo(dotTarget)
            }
            start()
        }
    }

    private fun drawPill(canvas: Canvas) {
        val current = scroll.roundToInt().coerceIn(0, pageCount - 1)
        val label = context.getString(R.string.page_pill, current + 1, pageCount)
        val textWidth = pillTextPaint.measureText(label)
        val pillWidth = (textWidth + dp(PILL_TEXT_PADDING_DP) * 2)
            .coerceAtMost((width - dp(PILL_SIDE_MARGIN_DP)).toFloat())
        val pillHeight = dp(PILL_HEIGHT_DP).toFloat()
        val left = (width - pillWidth) / 2f
        val top = (height - pillHeight) / 2f
        val baseAlpha = Color.alpha(color)
        rect.set(left, top, left + pillWidth, top + pillHeight)
        paint.color = color
        paint.alpha = (baseAlpha * PILL_FILL_ALPHA).toInt()
        canvas.drawRoundRect(rect, pillHeight / 2f, pillHeight / 2f, paint)
        pillTextPaint.color = color
        pillTextPaint.alpha = baseAlpha
        val baseline = height / 2f - (pillTextPaint.ascent() + pillTextPaint.descent()) / 2f
        canvas.drawText(label, width / 2f, baseline, pillTextPaint)
    }

    @Suppress("ReturnCount", "ComplexCondition")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (pageCount <= 1 || style == IndicatorStyle.NONE || shown < TOUCH_VISIBLE ||
            (onPageTap == null && onOpenPages == null)
        ) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (abs(event.x - downX) <= touchSlop && abs(event.y - downY) <= touchSlop) {
                    performedTap(event.x)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun performedTap(x: Float) {
        performClick()
        if (pageCount > DOT_LIMIT) {
            onOpenPages?.invoke()
            return
        }
        val index = if (style == IndicatorStyle.LINE) {
            (x / width.coerceAtLeast(1) * (pageCount - 1)).roundToInt()
        } else {
            val radius = dp(DOT_RADIUS_DP)
            val spacing = radius * DOT_SPACING_RADII
            val firstX = (width - (pageCount - 1) * spacing) / 2f
            ((x - firstX) / spacing).roundToInt()
        }
        onPageTap?.invoke(index.coerceIn(0, pageCount - 1))
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hide)
        fade?.cancel()
        dotWalk?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(dp(HEIGHT_DP).toInt(), heightMeasureSpec)
        )
    }

    @Suppress("CyclomaticComplexMethod")
    override fun onDraw(canvas: Canvas) {
        if (pageCount <= 1 || shown <= 0f || style == IndicatorStyle.NONE) return
        // Mid-fade the marks are drawn whole into a layer that fades as one,
        // or the current page's mark would show the dot under it through.
        val layered = shown < 1f
        if (layered) canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (shown * 255).toInt())
        if (pageCount > DOT_LIMIT) {
            drawPill(canvas)
            if (layered) canvas.restore()
            return
        }
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        if (rtl) {
            canvas.save()
            canvas.scale(-1f, 1f, width / 2f, 0f)
        }
        val centerY = height / 2f
        paint.color = color
        val baseAlpha = Color.alpha(color)
        if (style == IndicatorStyle.LINE) {
            val half = dp(LINE_HEIGHT_DP) / 2f
            val left = PageIndicatorMath.lineLeft(scroll, pageCount, width.toFloat())
            rect.set(left, centerY - half, left + width.toFloat() / pageCount, centerY + half)
            paint.alpha = (baseAlpha * LINE_ALPHA).toInt()
            canvas.drawRoundRect(rect, half, half, paint)
        } else {
            val radius = dp(DOT_RADIUS_DP)
            val spacing = radius * DOT_SPACING_RADII
            val firstX = (width - (pageCount - 1) * spacing) / 2f
            // A settled dot hides the one it sits on rather than drawing over it.
            val settled = if (style == IndicatorStyle.DOTS && dotPosition == floor(dotPosition)) {
                dotPosition.toInt()
            } else {
                -1
            }
            paint.alpha = (baseAlpha * INACTIVE_ALPHA).toInt()
            for (i in 0 until pageCount) {
                if (i != settled) canvas.drawCircle(firstX + i * spacing, centerY, radius, paint)
            }
            paint.alpha = baseAlpha
            if (style == IndicatorStyle.DOTS) {
                PageIndicatorMath.dotSpan(dotPosition, radius, spacing, span)
                rect.set(firstX + span[0], centerY - radius, firstX + span[1], centerY + radius)
                canvas.drawRoundRect(rect, radius, radius, paint)
            } else {
                val x = firstX + PageIndicatorMath.wrapped(scroll, pageCount) * spacing
                canvas.drawCircle(x, centerY, radius * CIRCLE_CURRENT_SCALE, paint)
            }
        }
        if (rtl) canvas.restore()
        if (layered) canvas.restore()
    }


    companion object {
        // The indicator's height: the strip the marks centre in.
        const val HEIGHT_DP = 24f
        // The tallest mark drawn, the CIRCLE style's current page, for the
        // room the home screen keeps it.
        const val MARK_HEIGHT_DP = 12f

        private const val DOT_RADIUS_DP = 4f
        // Past this many pages the row is unreadable, so it becomes a pill.
        private const val DOT_LIMIT = 10
        // Launcher3's DOT_GAP_FACTOR: dot centres three radii apart.
        private const val DOT_SPACING_RADII = 3f
        private const val PILL_HEIGHT_DP = 22f
        private const val PILL_TEXT_DP = 11f
        private const val PILL_TEXT_PADDING_DP = 14f
        private const val PILL_SIDE_MARGIN_DP = 16
        private const val PILL_FILL_ALPHA = 0.35f
        // A tap only counts while the indicator is actually on screen.
        private const val TOUCH_VISIBLE = 0.35f
        private const val CIRCLE_CURRENT_SCALE = 1.5f
        private const val LINE_HEIGHT_DP = 1f
        // The line is 70% of its color; Launcher3's resting dots half.
        private const val LINE_ALPHA = 0.7f
        private const val INACTIVE_ALPHA = 0.5f
        private const val DOT_STEP_MS = 150L
        // ViewConfiguration's scroll bar fade and delay.
        private const val FADE_IN_MS = 250L
        private const val FADE_OUT_MS = 250L
        private const val HIDE_DELAY_MS = 300L
    }
}
