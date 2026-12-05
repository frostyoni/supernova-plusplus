package com.supernova.launcher.data

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class RotatedIconDrawable(
    private val base: Drawable,
    private val degrees: Int,
    resizeToFit: Boolean = false
) : Drawable() {
    private val fit = if (resizeToFit) {
        val radians = Math.toRadians(degrees.toDouble())
        1f / (abs(cos(radians)) + abs(sin(radians))).toFloat()
    } else {
        1f
    }

    override fun getIntrinsicWidth(): Int = base.intrinsicWidth
    override fun getIntrinsicHeight(): Int = base.intrinsicHeight

    override fun draw(canvas: Canvas) {
        val b = bounds
        val side = minOf(b.width(), b.height()) * fit
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val saved = canvas.save()
        canvas.rotate(degrees.toFloat(), cx, cy)
        base.setBounds(
            (cx - side / 2f).toInt(),
            (cy - side / 2f).toInt(),
            (cx + side / 2f).toInt(),
            (cy + side / 2f).toInt()
        )
        base.draw(canvas)
        canvas.restoreToCount(saved)
    }

    override fun setBounds(left: Int, top: Int, right: Int, bottom: Int) {
        super.setBounds(left, top, right, bottom)
        base.setBounds(left, top, right, bottom)
    }

    override fun setAlpha(alpha: Int) {
        base.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        base.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getConstantState(): ConstantState? = base.constantState
}
