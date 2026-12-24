package com.supernova.launcher.ui

import com.supernova.launcher.data.CustomTransition
import com.supernova.launcher.data.SceneApplyAnimation
import com.supernova.launcher.data.TransitionPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneApplyMotionTest {

    @Test
    fun autoKeepsPageWipesAndOtherwiseCrossFades() {
        assertEquals(SceneApplyAnimation.FADE, SceneApplyMath.resolve(SceneApplyAnimation.AUTO, ScrollEffect.NONE))
        assertEquals(SceneApplyAnimation.FADE, SceneApplyMath.resolve(SceneApplyAnimation.AUTO, ScrollEffect.SIMPLE))
        assertEquals(SceneApplyAnimation.FADE, SceneApplyMath.resolve(SceneApplyAnimation.AUTO, ScrollEffect.CUSTOM))
        assertEquals(
            SceneApplyAnimation.CUBE,
            SceneApplyMath.resolve(SceneApplyAnimation.AUTO, ScrollEffect.CUBE)
        )
        assertEquals(
            SceneApplyAnimation.CUBE,
            SceneApplyMath.resolve(SceneApplyAnimation.AUTO, ScrollEffect.REVOLVING_DOOR)
        )
        assertEquals(
            SceneApplyAnimation.FLIP_VERTICAL,
            SceneApplyMath.resolve(SceneApplyAnimation.AUTO, ScrollEffect.FLIP_VERTICAL)
        )
        assertEquals(
            SceneApplyAnimation.ZOOM_FADE,
            SceneApplyMath.resolve(SceneApplyAnimation.AUTO, ScrollEffect.ZOOM_FADE)
        )
        assertEquals(
            SceneApplyAnimation.ACCORDION,
            SceneApplyMath.resolve(SceneApplyAnimation.AUTO, ScrollEffect.ACCORDION)
        )
        assertEquals(
            SceneApplyAnimation.FLIP_HORIZONTAL,
            SceneApplyMath.resolve(SceneApplyAnimation.FLIP_HORIZONTAL, ScrollEffect.CUBE)
        )
    }

    @Test
    fun fadeCrossFadesBothHomesInPlace() {
        val start = SceneApplyMath.frames(SceneApplyAnimation.FADE, null, 0f)
        assertEquals(1f, start.outgoing.alpha, 0f)
        assertEquals(0f, start.incoming.alpha, 0f)
        assertEquals(0f, start.outgoing.translationX, 0f)
        assertEquals(0f, start.incoming.translationX, 0f)
        val middle = SceneApplyMath.frames(SceneApplyAnimation.FADE, null, 0.5f)
        assertEquals(0.5f, middle.outgoing.alpha, 0f)
        assertEquals(0.5f, middle.incoming.alpha, 0f)
        val end = SceneApplyMath.frames(SceneApplyAnimation.FADE, null, 1f)
        assertEquals(0f, end.outgoing.alpha, 0f)
        assertEquals(1f, end.incoming.alpha, 0f)
    }

    @Test
    fun horizontalAndVerticalFlipsUseTheirOwnAxesAndSettle() {
        val horizontal = SceneApplyMath.frames(SceneApplyAnimation.FLIP_HORIZONTAL, null, 0.25f)
        assertEquals(-45f, horizontal.outgoing.rotationY, 0.001f)
        assertEquals(0f, horizontal.outgoing.rotationX, 0.001f)
        val vertical = SceneApplyMath.frames(SceneApplyAnimation.FLIP_VERTICAL, null, 0.25f)
        assertEquals(-45f, vertical.outgoing.rotationX, 0.001f)
        assertEquals(0f, vertical.outgoing.rotationY, 0.001f)
        val end = SceneApplyMath.frames(SceneApplyAnimation.FLIP_VERTICAL, null, 1f)
        assertEquals(0f, end.incoming.rotationX, 0.001f)
        assertEquals(1f, end.incoming.alpha, 0f)
        assertEquals(0f, end.outgoing.alpha, 0f)
        val done = SceneApplyMath.frames(SceneApplyAnimation.FLIP_HORIZONTAL, null, 1f)
        assertEquals(0f, done.incoming.rotationY, 0.001f)
        assertEquals(1f, done.incoming.alpha, 0f)
        assertEquals(0f, done.outgoing.alpha, 0f)
    }

    @Test
    fun zoomAndCubeAndAccordionSettleAtIdentity() {
        listOf(
            SceneApplyAnimation.ZOOM_FADE,
            SceneApplyAnimation.CUBE,
            SceneApplyAnimation.ACCORDION
        ).forEach { animation ->
            val end = SceneApplyMath.frames(animation, null, 1f).incoming
            assertEquals("$animation scaleX", 1f, end.scaleX, 0.001f)
            assertEquals("$animation scaleY", 1f, end.scaleY, 0.001f)
            assertEquals("$animation alpha", 1f, end.alpha, 0.001f)
            assertEquals("$animation rotationX", 0f, end.rotationX, 0.001f)
            assertEquals("$animation rotationY", 0f, end.rotationY, 0.001f)
        }
    }

    @Test
    fun customSpecUsesThePageEngineAndLandsAtIdentity() {
        val spec = TransitionPresets.crossfade
        val start = SceneApplyMath.frames(SceneApplyAnimation.CUSTOM, spec, 0f)
        assertEquals(1f, start.outgoing.alpha, 0.001f)
        assertEquals(0f, start.incoming.alpha, 0.001f)
        val end = SceneApplyMath.frames(SceneApplyAnimation.CUSTOM, spec, 1f)
        assertEquals(0f, end.outgoing.alpha, 0.001f)
        assertEquals(1f, end.incoming.alpha, 0.001f)
        assertEquals(0f, end.incoming.translationX, 0.001f)
        assertEquals(1f, end.incoming.scaleX, 0.001f)
        assertEquals(0f, end.incoming.rotationX, 0.001f)
        assertEquals(0f, end.incoming.rotationY, 0.001f)
    }

    @Test
    fun customFlipPresetTurnsOnYawAndFallsBackToFadeWhenMissing() {
        val middle = SceneApplyMath.frames(SceneApplyAnimation.CUSTOM, TransitionPresets.flip, 0.5f)
        assertTrue(kotlin.math.abs(middle.outgoing.rotationY) > 1f)
        val fallback = SceneApplyMath.frames(SceneApplyAnimation.CUSTOM, null, 0.5f)
        val fade = SceneApplyMath.frames(SceneApplyAnimation.FADE, null, 0.5f)
        assertEquals(fade, fallback)
    }
}
