package com.supernova.launcher.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.doOnPreDraw
import androidx.core.view.drawToBitmap

// One-shot wipe when a scene applies: the outgoing home is snapshotted and
// covers the swap, then flips or fades away once the new layout is drawn —
// nothing pops in under an unfinished frame.
object SceneApplyMotion {

    interface Bridge {
        fun cover()
        fun reveal(onEnd: () -> Unit)
        fun cancelCover()
    }

    fun bridge(
        root: ViewGroup,
        // The surface snapshotted (workspace + dock), not chrome that must stay.
        content: View,
        durationMs: () -> Long,
        effect: () -> ScrollEffect,
        // Runs [block] once the new home has bound icons and laid out.
        whenReady: (block: () -> Unit) -> Unit
    ): Bridge = object : Bridge {
        private var cover: ImageView? = null
        private var snapshot: Bitmap? = null
        private var runningAnimator: Animator? = null
        private var suppressEnd = false

        override fun cover() {
            cancelCover()
            if (content.width <= 0 || content.height <= 0) return
            val bitmap = runCatching { content.drawToBitmap() }.getOrNull() ?: return
            snapshot = bitmap
            val overlay = ImageView(root.context).apply {
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.FIT_XY
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            root.addView(
                overlay,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            overlay.translationZ = COVER_Z
            cover = overlay
        }

        override fun reveal(onEnd: () -> Unit) {
            val overlay = cover
            if (overlay == null) {
                onEnd()
                return
            }
            whenReady {
                content.doOnPreDraw {
                    play(overlay, durationMs(), effect()) {
                        removeCover()
                        onEnd()
                    }
                }
            }
        }

        override fun cancelCover() {
            val anim = runningAnimator
            runningAnimator = null
            if (anim != null) {
                // Cancel without letting the listener's end callback run:
                // the caller already knows the cover is going away.
                suppressEnd = true
                anim.cancel()
                suppressEnd = false
            }
            removeCover()
        }

        private fun removeCover() {
            cover?.let { view ->
                (view.parent as? ViewGroup)?.removeView(view)
            }
            cover = null
            snapshot?.recycle()
            snapshot = null
        }

        private fun play(overlay: View, duration: Long, effect: ScrollEffect, onEnd: () -> Unit) {
            if (duration <= 0L) {
                onEnd()
                return
            }
            overlay.cameraDistance = FLIP_CAMERA * overlay.resources.displayMetrics.density
            overlay.pivotX = overlay.width / 2f
            overlay.pivotY = overlay.height / 2f
            val anim = when (effect) {
                ScrollEffect.CUBE, ScrollEffect.REVOLVING_DOOR -> cubeOut(overlay, duration)
                ScrollEffect.FLIP_VERTICAL -> flipVerticalOut(overlay, duration)
                ScrollEffect.FADE, ScrollEffect.ZOOM_FADE -> fadeOut(overlay, duration)
                ScrollEffect.ACCORDION -> accordionOut(overlay, duration)
                else -> flipOut(overlay, duration)
            }
            var done = false
            fun finish() {
                if (done) return
                done = true
                removeCover()
                onEnd()
            }
            runningAnimator = anim
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (runningAnimator === animation) runningAnimator = null
                    if (suppressEnd) {
                        if (!done) {
                            done = true
                            removeCover()
                        }
                    } else {
                        // onAnimationCancel is also followed by
                        // onAnimationEnd: finish once, not twice.
                        finish()
                    }
                }
            })
            anim.start()
        }

        private fun flipOut(view: View, duration: Long): Animator =
            AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(view, View.ROTATION_Y, 0f, 90f),
                    ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0f)
                )
                this.duration = duration
            }

        private fun flipVerticalOut(view: View, duration: Long): Animator =
            AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(view, View.ROTATION_X, 0f, -90f),
                    ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0f)
                )
                this.duration = duration
            }

        private fun cubeOut(view: View, duration: Long): Animator {
            view.pivotX = view.width.toFloat()
            return AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(view, View.ROTATION_Y, 0f, 90f),
                    ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0.2f)
                )
                this.duration = duration
            }
        }

        private fun accordionOut(view: View, duration: Long): Animator {
            view.pivotX = view.width.toFloat()
            return AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, 0.05f),
                    ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0f)
                )
                this.duration = duration
            }
        }

        private fun fadeOut(view: View, duration: Long): Animator =
            ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0f).setDuration(duration)
    }

    // Prefer the home scroll effect when it is a wipe-like one; else Flip.
    fun effectFor(prefsEffect: ScrollEffect): ScrollEffect = when (prefsEffect) {
        ScrollEffect.NONE, ScrollEffect.CUSTOM, ScrollEffect.SIMPLE, ScrollEffect.PARALLAX,
        ScrollEffect.PUSH, ScrollEffect.TABLET, ScrollEffect.CARD_STACK, ScrollEffect.DEPTH,
        ScrollEffect.GLASS, ScrollEffect.THROW, ScrollEffect.WIPE, ScrollEffect.IN_AND_OUT,
        ScrollEffect.SWING, ScrollEffect.ZOOM -> ScrollEffect.FLIP
        else -> prefsEffect
    }

    private const val COVER_Z = 10_000f
    private const val FLIP_CAMERA = 12_000f
}
