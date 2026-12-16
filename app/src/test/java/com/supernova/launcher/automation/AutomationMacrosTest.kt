package com.supernova.launcher.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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

    @Test
    fun argumentsParseWithQuotesAndSubstituteIntoSteps() {
        assertEquals(listOf("4"), AutomationMacros.parseArguments("4"))
        assertEquals(
            listOf("two words", "car", "it's"),
            AutomationMacros.parseArguments("\"two words\" car 'it\\'s'")
        )
        val param = macro(
            MacroStep(MacroActionKind.APPLY_SCENE, "{1}"),
            MacroStep(MacroActionKind.NAVIGATE_PAGE, numberArg = 2),
            MacroStep(MacroActionKind.WAIT, numberArg = 3)
        )
        assertEquals(3, AutomationMacros.requiredArguments(param))
        assertEquals("car", AutomationMacros.substitute("{1}", listOf("car")))
        assertEquals("go car", AutomationMacros.substitute("go {1}", listOf("car")))
        assertEquals(null, AutomationMacros.substitute("{2}", listOf("car")))
        assertEquals(4, AutomationMacros.resolveNumber(param.steps[1], listOf("car", "4", "10")))
        assertEquals(10, AutomationMacros.resolveNumber(param.steps[2], listOf("car", "4", "10")))
        assertEquals(1, AutomationMacros.argumentIndex("{1}"))
        assertEquals(null, AutomationMacros.argumentIndex("{0}"))
        assertEquals(null, AutomationMacros.argumentIndex("car"))
        assertEquals("4", AutomationMacros.argumentText("!go 4"))
        assertTrue(AutomationMacros.runnableWithoutArguments(macro(MacroStep(MacroActionKind.WAIT, number = 1))))
        assertEquals(false, AutomationMacros.runnableWithoutArguments(param))
        assertEquals(emptyList<String>(), AutomationMacros.parseArguments("   "))
        assertEquals(listOf("a b"), AutomationMacros.parseArguments("'a b"))
    }
}
