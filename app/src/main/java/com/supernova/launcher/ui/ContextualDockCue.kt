package com.supernova.launcher.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator

// What a contextual dock page says while its trigger holds: a glow that
// pulses around the dock, and an arrow on the edge the page lies off. It is
// drawn in the dock's overlay, so it takes no touches and moves no icons.
class ContextualDockCue(private val density: Float, var accent: Int) : Drawable() {

    // -1 the page is off the left edge, 1 off the right, 0 no arrow.
    private var side = 0
    private var glow = 0f
    private var pulse: ValueAnimator? = null

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = GLOW_STROKE_DP * density
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = CHEVRON_STROKE_DP * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val rect = RectF()
    private val path = Path()

    fun showSide(side: Int) {
        if (side == this.side) return
        this.side = side
        invalidateSelf()
    }

    // Two soft pulses, then the glow is gone.
    fun pulse() {
        pulse?.cancel()
        pulse = ValueAnimator.ofFloat(0f, 1f, 0f, 1f, 0f).apply {
            duration = PULSE_MS
            interpolator = LinearInterpolator()
            addUpdateListener {
                glow = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    fun cancelPulse() {
        pulse?.cancel()
        pulse = null
        glow = 0f
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (glow > 0f) {
            glowPaint.color = accent
            glowPaint.alpha = (GLOW_ALPHA * glow).toInt()
            val inset = glowPaint.strokeWidth / 2f
            rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset)
            val radius = CORNER_DP * density
            canvas.drawRoundRect(rect, radius, radius, glowPaint)
        }
        if (side != 0) drawArrow(canvas, b.left.toFloat(), b.right.toFloat(), b.exactCenterY())
    }

    private fun drawArrow(canvas: Canvas, left: Float, right: Float, centerY: Float) {
        val width = PILL_WIDTH_DP * density
        val height = PILL_HEIGHT_DP * density
        val edge = if (side < 0) left else right - width
        rect.set(edge, centerY - height / 2f, edge + width, centerY + height / 2f)
        pillPaint.color = accent
        pillPaint.alpha = PILL_ALPHA
        canvas.drawRoundRect(rect, width, width, pillPaint)

        // A chevron pointing toward the page.
        val arm = CHEVRON_ARM_DP * density
        val cx = rect.centerX()
        val tipX = cx + side * arm / 2f
        val tailX = cx - side * arm / 2f
        path.reset()
        path.moveTo(tailX, centerY - arm)
        path.lineTo(tipX, centerY)
        path.lineTo(tailX, centerY + arm)
        canvas.drawPath(path, chevronPaint)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val PULSE_MS = 1600L
        const val GLOW_STROKE_DP = 3f
        const val GLOW_ALPHA = 230
        const val CORNER_DP = 20f
        const val PILL_WIDTH_DP = 14f
        const val PILL_HEIGHT_DP = 40f
        const val PILL_ALPHA = 225
        const val CHEVRON_ARM_DP = 6f
        const val CHEVRON_STROKE_DP = 2f
    }
}
