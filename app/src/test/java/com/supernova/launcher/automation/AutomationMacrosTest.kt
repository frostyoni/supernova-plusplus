package com.supernova.launcher.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class AutomationMacrosTest {

    private fun macro(vararg steps: MacroStep) = AutomationMacro(
        id = "m",
        token = "test",
        name = "Test",
        steps = steps.toList()
    )

    @Test
    fun moveStepMovesUpAndDown() {
        val a = MacroStep(MacroActionKind.NAVIGATE_PAGE, number = 1)
        val b = MacroStep(MacroActionKind.WAIT, number = 2)
        val c = MacroStep(MacroActionKind.RELEASE_MANUAL_OVERRIDE)
        val original = macro(a, b, c)

        assertEquals(listOf(b, a, c), AutomationMacros.moveStep(original, 1, -1).steps)
        assertEquals(listOf(a, c, b), AutomationMacros.moveStep(original, 1, 1).steps)
        assertEquals(listOf(a, b, c), original.steps)
    }

    @Test
    fun moveStepClampsAtEndsAndIgnoresInvalidIndex() {
        val a = MacroStep(MacroActionKind.WAIT, number = 1)
        val b = MacroStep(MacroActionKind.WAIT, number = 2)
        val original = macro(a, b)

        assertEquals(listOf(a, b), AutomationMacros.moveStep(original, 0, -1).steps)
        assertEquals(listOf(a, b), AutomationMacros.moveStep(original, 1, 1).steps)
        assertSame(original, AutomationMacros.moveStep(original, 5, 1))
        assertSame(original, AutomationMacros.moveStep(original, 0, 0))
    }
}
