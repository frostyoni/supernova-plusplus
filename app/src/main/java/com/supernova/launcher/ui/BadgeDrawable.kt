package com.supernova.launcher.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.supernova.launcher.data.SettingEnumSerializer
import kotlin.math.min

// How a badge renders, in three styles: Dots (Android 8 style, the
// app icon's color unless a color is set), Numeric dots (the count), and
// Dynamic badges (the notification's own picture). The empty pref
// legacy-derives from badgeCounts.
enum class BadgeStyle {
    DOTS,
    NUMERIC,
    DYNAMIC;

    companion object {
        fun fromName(name: String): BadgeStyle? =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

        // Single resolution point for the badgeStyle/badgeCounts compat rule.
        fun effective(prefs: com.supernova.launcher.data.LauncherPrefs): BadgeStyle =
            fromName(prefs.badgeStyle) ?: if (prefs.badgeCounts) NUMERIC else DOTS
    }
}

@kotlinx.serialization.Serializable(with = BadgePosition.Names::class)
enum class BadgePosition {
    TOP_RIGHT,
    TOP_LEFT,
    BOTTOM_RIGHT,
    BOTTOM_LEFT;

    // Its name in the store and in a backup, read back leniently.
    object Names : SettingEnumSerializer<BadgePosition>("BadgePosition", entries, TOP_RIGHT)

    companion object {
        fun fromName(name: String): BadgePosition = Names.parse(name)
    }
}

// How a badge looks, read out of prefs by BadgeLook.
data class BadgeSpec(
    val style: BadgeStyle,
    val color: Int = BadgeDrawable.DEFAULT_BADGE_COLOR,
    val position: BadgePosition = BadgePosition.TOP_RIGHT,
    val scale: Float = 1f,
    val textColor: Int = BadgeDrawable.DEFAULT_TEXT_COLOR,
    // NUMERIC only: 0 = square corners, 1 = fully round.
    val cornerFraction: Float = 1f,
    val outline: Boolean = true,
    // Centred near the icon's corner, half outside it (#250), instead of
    // flush inside the corner.
    val onCorner: Boolean = false,
    // Numeric only: the count came from more than one app/shortcut.
    val multiSource: Boolean = false
)

// Wraps an icon and stamps a notification badge on a corner, the way
// launchers render unread badges:
// - DOTS: a plain dot;
// - NUMERIC: the count, on a pill whose corners run from square to round;
// - DYNAMIC: the notification's own picture (see BadgeFace) in a circle,
//   or a dot when there is no picture yet.
class BadgeDrawable(
    private val icon: Drawable,
    private val count: Int,
    private val spec: BadgeSpec,
    private val density: Float,
    // DYNAMIC only: the square picture to show in the circle.
    face: Bitmap? = null
) : Drawable() {

    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.color }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = OUTLINE_COLOR }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = spec.textColor
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
    }
    private val face: Bitmap? = face.takeIf { spec.style == BadgeStyle.DYNAMIC }
    private val faceMatrix = Matrix()
    private val faceShader: BitmapShader? = this.face?.let {
        BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = faceShader }

    // draw() runs per frame; the label and metrics holder never change.
    private val label = if (count > MAX_COUNT) "$MAX_COUNT+" else count.toString()
    private val star = if (spec.multiSource && spec.style == BadgeStyle.NUMERIC) "*" else ""
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = spec.textColor
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
    }
    private val metrics = Paint.FontMetrics()
    private val pill = RectF()
    private var cornerX = 0f
    private var cornerY = 0f

    private val onRight = spec.position == BadgePosition.TOP_RIGHT || spec.position == BadgePosition.BOTTOM_RIGHT
    private val onTop = spec.position == BadgePosition.TOP_RIGHT || spec.position == BadgePosition.TOP_LEFT

    override fun draw(canvas: Canvas) {
        icon.bounds = bounds
        icon.draw(canvas)
        if (count <= 0) return
        val ratio = when (spec.style) {
            BadgeStyle.DOTS -> BADGE_RADIUS_DOT
            BadgeStyle.NUMERIC -> BADGE_RADIUS_COUNT
            BadgeStyle.DYNAMIC -> if (face != null) BADGE_RADIUS_FACE else BADGE_RADIUS_DOT
        }
        val radius = min(bounds.width(), bounds.height()) * ratio * spec.scale
        val ring = if (spec.outline) OUTLINE_WIDTH_DP * density else 0f
        // Where a corner badge is centred: a little inside the icon's
        // corner, so it straddles the edge of a square or rounded icon and
        // still touches a round one.
        val insetX = bounds.width() * CORNER_INSET
        val insetY = bounds.height() * CORNER_INSET
        cornerX = if (onRight) bounds.right - insetX else bounds.left + insetX
        cornerY = if (onTop) bounds.top + insetY else bounds.bottom - insetY
        if (spec.style == BadgeStyle.NUMERIC) drawCount(canvas, radius, ring) else drawCircle(canvas, radius, ring)
    }

    // A dot, or the notification's picture cut to a circle; flush in its
    // corner, or centred on it.
    private fun drawCircle(canvas: Canvas, radius: Float, ring: Float) {
        val cx = when {
            spec.onCorner -> cornerX
            onRight -> bounds.right - radius
            else -> bounds.left + radius
        }
        val cy = when {
            spec.onCorner -> cornerY
            onTop -> bounds.top + radius
            else -> bounds.bottom - radius
        }
        if (ring > 0f) canvas.drawCircle(cx, cy, radius + ring, outlinePaint)
        val picture = face
        if (picture == null || faceShader == null) {
            canvas.drawCircle(cx, cy, radius, badgePaint)
            return
        }
        val side = radius * 2f
        faceMatrix.setScale(side / picture.width, side / picture.height)
        faceMatrix.postTranslate(cx - radius, cy - radius)
        faceShader.setLocalMatrix(faceMatrix)
        canvas.drawCircle(cx, cy, radius, facePaint)
    }

    // A pill as tall as the old count circle, widening for 2+ digits, its
    // corners from square to round; it sits flush in its corner.
    private fun drawCount(canvas: Canvas, radius: Float, ring: Float) {
        textPaint.textSize = radius * TEXT_SIZE_RATIO
        starPaint.textSize = textPaint.textSize * STAR_SIZE_RATIO
        val countWidth = textPaint.measureText(label)
        val starWidth = if (star.isNotEmpty()) starPaint.measureText(star) * STAR_SPACING else 0f
        val contentWidth = countWidth + starWidth
        val height = radius * 2f
        val width = maxOf(height, contentWidth + radius)
        val left = when {
            spec.onCorner -> cornerX - width / 2f
            onRight -> bounds.right - width
            else -> bounds.left.toFloat()
        }
        val top = when {
            spec.onCorner -> cornerY - height / 2f
            onTop -> bounds.top.toFloat()
            else -> bounds.bottom - height
        }
        pill.set(left, top, left + width, top + height)
        val corner = radius * spec.cornerFraction.coerceIn(0f, 1f)
        if (ring > 0f) {
            pill.inset(-ring, -ring)
            canvas.drawRoundRect(pill, corner + ring, corner + ring, outlinePaint)
            pill.inset(ring, ring)
        }
        canvas.drawRoundRect(pill, corner, corner, badgePaint)
        textPaint.getFontMetrics(metrics)
        val baseline = pill.centerY() - (metrics.ascent + metrics.descent) / 2f
        val textLeft = pill.centerX() - contentWidth / 2f
        canvas.drawText(label, textLeft, baseline, textPaint)
        if (star.isNotEmpty()) {
            canvas.drawText(
                star,
                textLeft + countWidth + (starWidth - starPaint.measureText(star)) / 2f,
                baseline - textPaint.textSize * STAR_RAISE,
                starPaint
            )
        }
    }

    override fun getIntrinsicWidth(): Int = icon.intrinsicWidth

    override fun getIntrinsicHeight(): Int = icon.intrinsicHeight

    override fun setAlpha(alpha: Int) {
        icon.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        icon.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun onBoundsChange(bounds: Rect) {
        icon.bounds = bounds
    }

    companion object {
        // The notification count a shown icon's badge stands for, 0 with
        // none: what a screen reader says with its name (IconDescriptions).
        fun countOf(icon: Drawable?): Int = ((icon as? BadgeDrawable)?.count ?: 0).coerceAtLeast(0)

        const val DEFAULT_BADGE_COLOR = 0xFFE53935.toInt()
        const val DEFAULT_TEXT_COLOR = 0xFFFFFFFF.toInt()
        private const val OUTLINE_COLOR = 0xFF101418.toInt()
        private const val BADGE_RADIUS_DOT = 0.14f
        private const val BADGE_RADIUS_COUNT = 0.22f
        private const val BADGE_RADIUS_FACE = 0.2f
        private const val OUTLINE_WIDTH_DP = 1.5f
        private const val TEXT_SIZE_RATIO = 1.25f
        private const val STAR_SIZE_RATIO = 0.65f
        private const val STAR_RAISE = 0.35f
        private const val STAR_SPACING = 1.05f
        private const val MAX_COUNT = 99
        private const val CORNER_INSET = 0.06f
    }
}
