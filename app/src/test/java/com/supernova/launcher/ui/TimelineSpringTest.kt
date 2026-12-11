package com.supernova.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineSpringTest {

    @Test
    fun springConvergesToOpenAndClosedTargets() {
        var state = TimelineSpring.State(0f, 1.5f)
        repeat(120) {
            state = TimelineSpring.step(state, target = 1f, dtSec = 1f / 120f)
        }
        assertTrue("Expected settle near 1f, got ${state.value}", TimelineSpring.isSettled(state, 1f))

        var closing = TimelineSpring.State(1f, -2.0f)
        repeat(120) {
            closing = TimelineSpring.step(closing, target = 0f, dtSec = 1f / 120f)
        }
        assertTrue("Expected settle near 0f, got ${closing.value}", TimelineSpring.isSettled(closing, 0f))
    }

    @Test
    fun velocityProjectionDecidesOpenOrCloseCleanly() {
        // Gentle flick upward from 0.25 finishes open.
        assertTrue(TimelineSpring.shouldFinishOpen(progress = 0.25f, velocityPerSec = 2.5f, cancelled = false))
        // Slow drag released at 0.25 settles closed.
        assertFalse(TimelineSpring.shouldFinishOpen(progress = 0.25f, velocityPerSec = 0.2f, cancelled = false))
        // Downward flick from 0.80 settles closed.
        assertFalse(TimelineSpring.shouldFinishOpen(progress = 0.80f, velocityPerSec = -3.0f, cancelled = false))
        // Stationary above halfway finishes open.
        assertTrue(TimelineSpring.shouldFinishOpen(progress = 0.60f, velocityPerSec = 0f, cancelled = false))
        // Cancelled stream always closes regardless of position or velocity.
        assertFalse(TimelineSpring.shouldFinishOpen(progress = 0.90f, velocityPerSec = 5.0f, cancelled = true))
    }

    @Test
    fun midFlightReversalIsContinuousWithoutJump() {
        var state = TimelineSpring.State(0f, 0f)
        repeat(15) {
            state = TimelineSpring.step(state, target = 1f, dtSec = 1f / 120f)
        }
        val midValue = state.value
        assertTrue(midValue > 0.05f && midValue < 0.95f)
        // Reverse target mid-flight from the exact live state.
        val next = TimelineSpring.step(state, target = 0f, dtSec = 1f / 120f)
        assertEquals(midValue, next.value, 0.05f)
        repeat(140) {
            state = TimelineSpring.step(state, target = 0f, dtSec = 1f / 120f)
        }
        assertTrue(TimelineSpring.isSettled(state, 0f))
    }

    @Test
    fun hugeFrameDeltaRemainsFiniteAndStable() {
        val state = TimelineSpring.step(TimelineSpring.State(0.2f, 4f), target = 1f, dtSec = 5f)
        assertTrue(state.value.isFinite())
        assertTrue(state.velocity.isFinite())
        assertTrue(state.value in -0.2f..1.3f)
    }

    @Test
    fun speedScalingAdjustsStiffnessInverselySquared() {
        val normal = TimelineSpring.scaledStiffness(1f)
        val fast = TimelineSpring.scaledStiffness(0.5f)
        val slow = TimelineSpring.scaledStiffness(2f)
        assertTrue(fast > normal)
        assertTrue(slow < normal)
    }
}
