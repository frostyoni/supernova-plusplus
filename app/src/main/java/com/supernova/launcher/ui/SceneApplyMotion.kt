package com.supernova.launcher.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.view.doOnPreDraw
import androidx.core.view.drawToBitmap
import com.supernova.launcher.data.CustomTransition
import com.supernova.launcher.data.SceneApplyAnimation

data class SceneApplyRequest(
    val animation: SceneApplyAnimation = SceneApplyAnimation.AUTO,
    val custom: CustomTransition? = null
)

// One-shot scene change: the outgoing home is snapshotted and laid over the
// new home, then both surfaces play the chosen transition once the new layout
// has drawn — nothing pops in under an unfinished frame.
object SceneApplyMotion {

    interface Bridge {
        fun cover()
        fun reveal(request: SceneApplyRequest, onEnd: () -> Unit)
        fun reveal(onEnd: () -> Unit) = reveal(SceneApplyRequest(), onEnd)
        fun cancelCover()
    }

    fun bridge(
        root: ViewGroup,
        // The surface snapshotted and moved as the incoming home.
        content: View,
        scrollEffect: () -> ScrollEffect,
        durationMs: (SceneApplyAnimation, CustomTransition?) -> Long,
        // Runs [block] once the new home has bound icons and laid out.
        whenReady: (block: () -> Unit) -> Unit
    ): Bridge = object : Bridge {
        private var cover: ImageView? = null
        private var snapshot: Bitmap? = null
        private var runningAnimator: Animator? = null
        private var suppressEnd = false
        private var contentCanMove = false

        override fun cover() {
            cancelCover()
            if (content.width <= 0 || content.height <= 0) return
            val bitmap = runCatching { content.drawToBitmap() }.getOrNull() ?: return
            snapshot = bitmap
            val host = root.parent as? ViewGroup ?: root
            contentCanMove = host !== root
            val overlay = ImageView(root.context).apply {
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.FIT_XY
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            host.addView(
                overlay,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            overlay.translationZ = COVER_Z
            cover = overlay
        }

        override fun reveal(request: SceneApplyRequest, onEnd: () -> Unit) {
            val overlay = cover
            if (overlay == null) {
                onEnd()
                return
            }
            whenReady {
                content.doOnPreDraw {
                    if (cover !== overlay) {
                        onEnd()
                        return@doOnPreDraw
                    }
                    var animation = SceneApplyMath.resolve(request.animation, scrollEffect())
                    if (animation == SceneApplyAnimation.CUSTOM && request.custom == null) {
                        animation = SceneApplyAnimation.FADE
                    }
                    val custom = request.custom.takeIf { animation == SceneApplyAnimation.CUSTOM }
                    val duration = durationMs(animation, custom)
                    play(overlay, duration, animation, custom) {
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
            resetView(content)
            contentCanMove = false
        }

        private fun play(
            overlay: ImageView,
            duration: Long,
            animation: SceneApplyAnimation,
            custom: CustomTransition?,
            onEnd: () -> Unit
        ) {
            if (duration <= 0L) {
                onEnd()
                return
            }
            val density = overlay.resources.displayMetrics.density
            val width = overlay.width.takeIf { it > 0 } ?: content.width
            val height = overlay.height.takeIf { it > 0 } ?: content.height
            if (width <= 0 || height <= 0) {
                onEnd()
                return
            }
            val moveContent = contentCanMove
            val geometry = Geometry(width, height, density)
            val camera = FLIP_CAMERA * density
            overlay.cameraDistance = camera
            if (moveContent) content.cameraDistance = camera
            val start = SceneApplyMath.frames(animation, custom, 0f)
            applyFrame(overlay, start.outgoing, COVER_Z, geometry)
            if (moveContent) applyFrame(content, start.incoming, 0f, geometry)

            var done = false
            fun finish() {
                if (done) return
                done = true
                removeCover()
                onEnd()
            }
            val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                this.duration = duration
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { valueAnimator ->
                    val progress = valueAnimator.animatedValue as Float
                    val frames = SceneApplyMath.frames(animation, custom, progress)
                    applyFrame(overlay, frames.outgoing, COVER_Z, geometry)
                    if (moveContent) {
                        applyFrame(content, frames.incoming, 0f, geometry)
                    }
                }
            }
            runningAnimator = anim
            anim.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animator: Animator) {
                    if (runningAnimator === animator) runningAnimator = null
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
    }

    private class Geometry(val width: Int, val height: Int, val density: Float)

    private fun applyFrame(
        view: View,
        frame: SceneApplyMath.Frame,
        baseZ: Float,
        geometry: Geometry
    ) {
        view.pivotX = frame.pivotX * geometry.width
        view.pivotY = frame.pivotY * geometry.height
        view.translationX = frame.translationX * geometry.width
        view.translationY = frame.translationY * geometry.height
        view.scaleX = frame.scaleX
        view.scaleY = frame.scaleY
        view.rotation = frame.rotation
        view.rotationX = frame.rotationX
        view.rotationY = frame.rotationY
        view.translationZ = baseZ + frame.translationZDp * geometry.density
        view.alpha = frame.alpha.coerceIn(0f, 1f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val radius = frame.blurDp.coerceIn(0f, CustomTransition.MAX_BLUR_DP) * geometry.density
            runCatching {
                view.setRenderEffect(
                    if (radius > MIN_BLUR_RADIUS) {
                        RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
                    } else {
                        null
                    }
                )
            }
        }
    }

    private fun resetView(view: View) {
        view.translationX = 0f
        view.translationY = 0f
        view.translationZ = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        view.rotation = 0f
        view.rotationX = 0f
        view.rotationY = 0f
        view.alpha = 1f
        view.resetPivot()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { view.setRenderEffect(null) }
        }
    }

    // Keep the page's own wipe when it reads as a deliberate reveal; every
    // other page effect gets the quick cross-fade, so a scene change never
    // flips or tumbles the whole home unless the scene asks for it.
    fun effectFor(prefsEffect: ScrollEffect): ScrollEffect = when (prefsEffect) {
        ScrollEffect.CUBE, ScrollEffect.REVOLVING_DOOR, ScrollEffect.FLIP_VERTICAL,
        ScrollEffect.FADE, ScrollEffect.ZOOM_FADE, ScrollEffect.ACCORDION -> prefsEffect
        else -> ScrollEffect.FADE
    }

    private const val COVER_Z = 10_000f
    private const val FLIP_CAMERA = 12_000f
    private const val MIN_BLUR_RADIUS = 0.01f
}
