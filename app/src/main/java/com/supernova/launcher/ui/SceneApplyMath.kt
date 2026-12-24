package com.supernova.launcher.ui

import com.supernova.launcher.data.CustomTransition
import com.supernova.launcher.data.SceneApplyAnimation
import com.supernova.launcher.data.TransitionMath

// Pure per-frame math for a scene change. The old home is the outgoing
// surface covering the screen at progress 0; the new home sits underneath and
// is fully settled at progress 1. X/Y moves are fractions of the view size so
// the same numbers work on the live home and in unit tests.
object SceneApplyMath {

    data class Frame(
        val translationX: Float = 0f,
        val translationY: Float = 0f,
        val scaleX: Float = 1f,
        val scaleY: Float = 1f,
        val alpha: Float = 1f,
        val rotation: Float = 0f,
        val rotationX: Float = 0f,
        val rotationY: Float = 0f,
        val translationZDp: Float = 0f,
        val blurDp: Float = 0f,
        val pivotX: Float = 0.5f,
        val pivotY: Float = 0.5f
    )

    data class Frames(val outgoing: Frame, val incoming: Frame)

    // AUTO keeps the earlier behavior: keep a deliberate page wipe, otherwise
    // cross-fade. The explicit choices map straight through.
    fun resolve(animation: SceneApplyAnimation, scrollEffect: ScrollEffect): SceneApplyAnimation {
        if (animation != SceneApplyAnimation.AUTO) return animation
        return when (SceneApplyMotion.effectFor(scrollEffect)) {
            ScrollEffect.CUBE, ScrollEffect.REVOLVING_DOOR -> SceneApplyAnimation.CUBE
            ScrollEffect.FLIP_VERTICAL -> SceneApplyAnimation.FLIP_VERTICAL
            ScrollEffect.ZOOM_FADE -> SceneApplyAnimation.ZOOM_FADE
            ScrollEffect.ACCORDION -> SceneApplyAnimation.ACCORDION
            ScrollEffect.FADE -> SceneApplyAnimation.FADE
            else -> SceneApplyAnimation.FADE
        }
    }

    fun frames(
        animation: SceneApplyAnimation,
        custom: CustomTransition?,
        progress: Float
    ): Frames {
        val p = progress.coerceIn(0f, 1f)
        return when (animation) {
            SceneApplyAnimation.FADE, SceneApplyAnimation.AUTO -> fade(p)
            SceneApplyAnimation.FLIP_HORIZONTAL -> flip(p, horizontal = true)
            SceneApplyAnimation.FLIP_VERTICAL -> flip(p, horizontal = false)
            SceneApplyAnimation.ZOOM_FADE -> zoomFade(p)
            SceneApplyAnimation.CUBE -> cube(p)
            SceneApplyAnimation.ACCORDION -> accordion(p)
            SceneApplyAnimation.CUSTOM -> custom?.let { customFrames(it, p) } ?: fade(p)
        }
    }

    private fun fade(p: Float): Frames =
        Frames(Frame(alpha = 1f - p), Frame(alpha = p))

    private const val HALF = 0.5f
    private const val QUARTER_TURN = 90f
    private const val HALF_TURN = 180f
    private const val ACCORDION_SQUEEZE = 0.95f

    private fun flip(p: Float, horizontal: Boolean): Frames {
        val firstHalf = p < HALF
        val outAngle = if (firstHalf) -HALF_TURN * p else -QUARTER_TURN
        val inAngle = if (firstHalf) QUARTER_TURN else HALF_TURN * (1f - p)
        val outgoing = if (horizontal) {
            Frame(alpha = if (firstHalf) 1f else 0f, rotationY = outAngle)
        } else {
            Frame(alpha = if (firstHalf) 1f else 0f, rotationX = outAngle)
        }
        val incoming = if (horizontal) {
            Frame(alpha = if (firstHalf) 0f else 1f, rotationY = inAngle)
        } else {
            Frame(alpha = if (firstHalf) 0f else 1f, rotationX = inAngle)
        }
        return Frames(outgoing, incoming)
    }

    private const val ZOOM_GROW = 0.12f
    private const val ZOOM_IN_START = 0.88f

    private fun zoomFade(p: Float): Frames {
        val outScale = 1f + ZOOM_GROW * p
        val inScale = ZOOM_IN_START + ZOOM_GROW * p
        return Frames(
            outgoing = Frame(scaleX = outScale, scaleY = outScale, alpha = 1f - p),
            incoming = Frame(scaleX = inScale, scaleY = inScale, alpha = p)
        )
    }

    private fun cube(p: Float): Frames = Frames(
        outgoing = Frame(rotationY = -QUARTER_TURN * p, pivotX = 1f),
        incoming = Frame(rotationY = QUARTER_TURN * (1f - p), pivotX = 0f)
    )

    private fun accordion(p: Float): Frames = Frames(
        outgoing = Frame(scaleX = 1f - ACCORDION_SQUEEZE * p, alpha = 1f - p, pivotX = 1f),
        incoming = Frame(alpha = p)
    )

    // Same pager-forward mapping as PageTransformers/TransitionMath: the old
    // home is the outgoing page at position -p and the new home is the
    // incoming page at position 1-p, so a spec previewed in the builder plays
    // the same way on the home screen.
    private fun customFrames(spec: CustomTransition, p: Float): Frames {
        val out = TransitionMath.apply(spec, -p, arriving = false)
        val incoming = TransitionMath.apply(spec, 1f - p, arriving = true)
        return Frames(
            outgoing = Frame(
                translationX = -p + out.moveX,
                translationY = out.moveY,
                scaleX = out.scale,
                scaleY = out.scale,
                alpha = out.alpha,
                rotation = out.roll,
                rotationX = out.pitch,
                rotationY = out.yaw,
                translationZDp = out.zDp,
                blurDp = out.blurDp
            ),
            incoming = Frame(
                translationX = (1f - p) + incoming.moveX,
                translationY = incoming.moveY,
                scaleX = incoming.scale,
                scaleY = incoming.scale,
                alpha = incoming.alpha,
                rotation = incoming.roll,
                rotationX = incoming.pitch,
                rotationY = incoming.yaw,
                translationZDp = incoming.zDp,
                blurDp = incoming.blurDp
            )
        )
    }
}
