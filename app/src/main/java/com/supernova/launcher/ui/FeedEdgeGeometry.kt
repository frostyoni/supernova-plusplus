package com.supernova.launcher.ui

import com.supernova.launcher.data.FeedEdgeSide
import kotlin.math.abs

// Pure edge-swipe geometry for the feed and shortcut panel. The sheet parks
// off its chosen edge, opens inward from that edge, and closes back out.
object FeedEdgeGeometry {

    fun inwardSign(side: FeedEdgeSide): Float = if (side == FeedEdgeSide.RIGHT) -1f else 1f

    fun closedTranslation(width: Int, side: FeedEdgeSide): Float =
        if (side == FeedEdgeSide.RIGHT) width.toFloat() else -width.toFloat()

    fun atEdge(x: Float, width: Int, gutter: Int, side: FeedEdgeSide): Boolean =
        if (side == FeedEdgeSide.RIGHT) x >= width - gutter else x <= gutter

    fun progress(translationX: Float, width: Int): Float =
        (1f - abs(translationX) / width.coerceAtLeast(1)).coerceIn(0f, 1f)

    @Suppress("LongParameterList")
    fun shouldOpen(
        cancelled: Boolean,
        dragOrigin: Float,
        velocityX: Float,
        side: FeedEdgeSide,
        progress: Float,
        minFlingVelocity: Float,
        openThreshold: Float
    ): Boolean {
        if (cancelled) return dragOrigin == 0f
        val towardsOpen = velocityX * inwardSign(side)
        return when {
            towardsOpen > minFlingVelocity -> true
            towardsOpen < -minFlingVelocity -> false
            else -> progress > openThreshold
        }
    }
}
