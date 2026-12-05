@file:Suppress("MagicNumber")

package com.supernova.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.supernova.launcher.R
import com.supernova.launcher.ui.theme.CustomAccent
import kotlin.math.cos
import kotlin.math.sin

class RotationDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.5f
        color = context.getColor(R.color.textSecondary)
    }
    private val accent = CustomAccent.of(this)
    private var angle = 0
    private var startX = 0f
    private var startAngle = 0
    var onAngleChanged: ((Int) -> Unit)? = null

    init {
        isClickable = true
    }

    fun setAngle(value: Int) {
        if (angle == value) return
        angle = value
        invalidate()
    }

    @Suppress("ReturnCount")
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startAngle = angle
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val next = (startAngle + (event.x - startX) / width.coerceAtLeast(1) * 90f)
                    .toInt().coerceIn(-45, 45)
                if (next != angle) {
                    angle = next
                    invalidate()
                    onAngleChanged?.invoke(next)
                }
                return true
            }
            android.view.MotionEvent.ACTION_UP -> {
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - paint.strokeWidth * 2
        paint.color = context.getColor(R.color.textSecondary)
        canvas.drawCircle(cx, cy, r, paint)
        val radians = Math.toRadians(angle.toDouble())
        val ex = cx + (r * 0.78f * sin(radians)).toFloat()
        val ey = cy - (r * 0.78f * cos(radians)).toFloat()
        paint.color = accent
        paint.strokeWidth = resources.displayMetrics.density * 2.5f
        canvas.drawLine(cx, cy, ex, ey, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(ex, ey, paint.strokeWidth * 1.4f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = resources.displayMetrics.density * 1.5f
    }
}
