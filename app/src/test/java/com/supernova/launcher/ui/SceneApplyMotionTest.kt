package com.supernova.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SceneApplyMotionTest {

    @Test
    fun pageWipesStayAndOtherEffectsCrossFade() {
        assertEquals(ScrollEffect.FADE, SceneApplyMotion.effectFor(ScrollEffect.NONE))
        assertEquals(ScrollEffect.FADE, SceneApplyMotion.effectFor(ScrollEffect.SIMPLE))
        assertEquals(ScrollEffect.FADE, SceneApplyMotion.effectFor(ScrollEffect.CUSTOM))
        assertEquals(ScrollEffect.CUBE, SceneApplyMotion.effectFor(ScrollEffect.CUBE))
        assertEquals(ScrollEffect.ZOOM_FADE, SceneApplyMotion.effectFor(ScrollEffect.ZOOM_FADE))
    }
}
