@file:Suppress("MaxLineLength")

package com.supernova.launcher.automation

import com.supernova.launcher.data.ChargingCondition
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroRuntimeTest {

    private class FakeHost : MacroHost {
        val logs = mutableListOf<Pair<AutomationEventType, String>>()
        val detailLogs = mutableListOf<String>()
        val actions = mutableListOf<String>()
        var sceneGate: CompletableDeferred<Boolean>? = null
        var facts: AutomationFacts? = null
        var activeScene: String? = null
        var overrideActive = false

        override fun applyMacroScene(target: String, origin: SceneApplySource, onDone: (Boolean) -> Unit) {
            actions += "scene:$target"
            val gate = sceneGate
            if (gate == null) {
                onDone(true)
            } else {
                gate.invokeOnCompletion { onDone(gate.getCompleted()) }
            }
        }

        override fun releaseManualOverride() {
            actions += "release"
        }

        override fun launchMacroApp(target: String): Boolean {
            actions += "app:$target"
            return true
        }

        override fun showMacroPopupWidget(target: String): Boolean {
            actions += "popup:$target"
            return true
        }

        override fun selectMacroStackMember(target: String, number: Int?): Boolean {
            actions += "stack:$target:$number"
            return true
        }

        override fun navigateMacroPage(number: Int?): Boolean {
            actions += "page:$number"
            return true
        }

        override fun navigateMacroWidget(target: String): Boolean {
            actions += "widget:$target"
            return true
        }

        override fun openMacroFolder(target: String): Boolean {
            actions += "folder:$target"
            return true
        }

        override suspend fun macroFacts(): AutomationFacts? = facts
        override suspend fun sceneActive(target: String): Boolean = target == activeScene
        override fun manualOverrideActive(): Boolean = overrideActive

        override fun logMacro(type: AutomationEventType, title: String, detail: String) {
            logs += type to detail
            detailLogs += detail
        }
    }

    private fun macro(id: String, steps: List<MacroStep>) =
        AutomationMacro(id = id, token = id, name = id, steps = steps)

    private fun runMacroTest(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun reentrantRunIsSuppressedWhileFirstRuns() = runMacroTest {
        val host = FakeHost()
        val gate = CompletableDeferred<Boolean>()
        host.sceneGate = gate
        val m = macro("reentrant", listOf(MacroStep(MacroActionKind.APPLY_SCENE, "car")))
        var first: Boolean? = null
        var second: Boolean? = null
        MacroRuntime.runMacro(m, SceneApplySource.MANUAL, host, onDone = { first = it })
        MacroRuntime.runMacro(m, SceneApplySource.MANUAL, host, onDone = { second = it })
        assertEquals(false, second)
        assertTrue(host.detailLogs.any { it.contains("already running") })
        assertEquals(1, host.actions.count { it == "scene:car" })
        gate.complete(true)
        advanceUntilIdle()
        assertEquals(true, first)
        assertTrue(host.logs.any { it.first == AutomationEventType.APPLIED })
    }

    @Test
    fun nestedMacroCycleTerminatesAndIsLoggeed() = runMacroTest {
        val a = macro("cycleA", listOf(MacroStep(MacroActionKind.RUN_MACRO, "cycleB")))
        val b = macro("cycleB", listOf(MacroStep(MacroActionKind.RUN_MACRO, "cycleA")))
        val resolver = mapOf("cycleA" to a, "cycleB" to b)
        val host = FakeHost()
        var result: Boolean? = null
        MacroRuntime.runMacro(a, SceneApplySource.AUTOMATION, host, { resolver[it] }) { result = it }
        advanceUntilIdle()
        assertEquals(false, result)
        assertTrue(host.detailLogs.any { it.contains("already running") })
        assertTrue(host.logs.any { it.first == AutomationEventType.FAILED })
    }

    @Test
    fun cooldownSuppressesImmediateRerun() = runMacroTest {
        val host = FakeHost()
        val m = macro("cooldown", listOf(MacroStep(MacroActionKind.RELEASE_MANUAL_OVERRIDE)))
        var first: Boolean? = null
        var second: Boolean? = null
        MacroRuntime.runMacro(m, SceneApplySource.MANUAL, host, onDone = { first = it })
        advanceUntilIdle()
        MacroRuntime.runMacro(m, SceneApplySource.MANUAL, host, onDone = { second = it })
        advanceUntilIdle()
        assertEquals(true, first)
        assertEquals(false, second)
        assertTrue(host.detailLogs.any { it.contains("Cooldown") })
        assertEquals(1, host.actions.count { it == "release" })
    }

    @Test
    fun stepBoundsClipAndWaitClampAndTimeoutFails() = runMacroTest {
        val host = FakeHost()
        val many = macro("many", List(65) { MacroStep(MacroActionKind.RELEASE_MANUAL_OVERRIDE) })
        var done: Boolean? = null
        MacroRuntime.runMacro(many, SceneApplySource.MANUAL, host, onDone = { done = it })
        advanceUntilIdle()
        assertEquals(true, done)
        assertEquals(64, host.actions.size)

        val waitHost = FakeHost()
        val wait = macro("wait", listOf(MacroStep(MacroActionKind.WAIT, number = 999)))
        var waited: Boolean? = null
        MacroRuntime.runMacro(wait, SceneApplySource.MANUAL, waitHost, onDone = { waited = it })
        advanceTimeBy(30_000)
        runCurrent()
        advanceUntilIdle()
        assertEquals(true, waited)

        val timeoutHost = FakeHost()
        val slow = macro(
            "slow",
            List(3) { MacroStep(MacroActionKind.WAIT, number = 30) }
        )
        var timedOut: Boolean? = null
        MacroRuntime.runMacro(slow, SceneApplySource.MANUAL, timeoutHost, onDone = { timedOut = it })
        advanceTimeBy(60_001)
        runCurrent()
        advanceUntilIdle()
        assertEquals(false, timedOut)
        assertTrue(timeoutHost.detailLogs.any { it.contains("timed out") })
    }

    @Test
    fun conditionsGateStepsWithoutFailingThem() = runMacroTest {
        val host = FakeHost()
        host.facts = AutomationFacts(charging = ChargingCondition.NOT_CHARGING)
        val gated = macro(
            "gated",
            listOf(
                MacroStep(
                    MacroActionKind.RELEASE_MANUAL_OVERRIDE,
                    onlyIf = MacroCondition(MacroConditionKind.CHARGING_ANY)
                ),
                MacroStep(MacroActionKind.RELEASE_MANUAL_OVERRIDE)
            )
        )
        var result: Boolean? = null
        MacroRuntime.runMacro(gated, SceneApplySource.MANUAL, host, onDone = { result = it })
        advanceUntilIdle()
        assertEquals(true, result)
        assertEquals(1, host.actions.count { it == "release" })

        val empty = macro("empty", emptyList())
        var emptyResult: Boolean? = null
        MacroRuntime.runMacro(empty, SceneApplySource.MANUAL, FakeHost(), onDone = { emptyResult = it })
        advanceUntilIdle()
        assertEquals(false, emptyResult)
    }

    @Test
    fun parametersSubstituteTargetsAndNumbers() = runMacroTest {
        val host = FakeHost()
        val param = macro(
            "go",
            listOf(
                MacroStep(MacroActionKind.APPLY_SCENE, "{1}"),
                MacroStep(MacroActionKind.NAVIGATE_PAGE, numberArg = 2)
            )
        )
        var result: Boolean? = null
        MacroRuntime.runMacro(param, SceneApplySource.MANUAL, host, args = listOf("car", "4"), onDone = { result = it })
        advanceUntilIdle()
        assertEquals(true, result)
        assertEquals(listOf("scene:car", "page:4"), host.actions)

        val missingHost = FakeHost()
        var missing: Boolean? = null
        val missingParam = macro("go-missing", param.steps)
        MacroRuntime.runMacro(missingParam, SceneApplySource.MANUAL, missingHost, args = listOf("car"), onDone = { missing = it })
        advanceUntilIdle()
        assertEquals(false, missing)
        assertTrue(missingHost.detailLogs.any { it.contains("Missing or invalid macro argument") })
        // The first step ran; execution stopped before the step with the missing argument.
        assertEquals(listOf("scene:car"), missingHost.actions)
    }

    @Test
    fun parameterizedStackMemberArgumentIsOneBasedMemberNumber() = runMacroTest {
        val host = FakeHost()
        val param = macro(
            "stack",
            listOf(MacroStep(MacroActionKind.SELECT_WIDGET_STACK_MEMBER, "stack-item", numberArg = 1))
        )
        var result: Boolean? = null
        MacroRuntime.runMacro(param, SceneApplySource.MANUAL, host, args = listOf("2"), onDone = { result = it })
        advanceUntilIdle()
        assertEquals(true, result)
        assertEquals(listOf("stack:stack-item:1"), host.actions)
    }

    @Test
    fun cancelAllCancelsRunningMacroAndLogs() = runMacroTest {
        val host = FakeHost()
        val gate = CompletableDeferred<Boolean>()
        host.sceneGate = gate
        val m = macro("cancel", listOf(MacroStep(MacroActionKind.APPLY_SCENE, "car")))
        var result: Boolean? = null
        MacroRuntime.runMacro(m, SceneApplySource.MANUAL, host, onDone = { result = it })
        assertTrue(MacroRuntime.isRunning("cancel"))
        MacroRuntime.cancelAll()
        advanceUntilIdle()
        assertFalse(MacroRuntime.isRunning("cancel"))
        assertEquals(false, result)
        assertTrue(host.detailLogs.any { it.contains("cancelled") })
    }
}
