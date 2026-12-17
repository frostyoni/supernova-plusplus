@file:Suppress("MaxLineLength")
@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.supernova.launcher.automation

import com.supernova.launcher.data.AudioOutput
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.LauncherModel
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.data.OutputKind
import com.supernova.launcher.data.Scene
import com.supernova.launcher.data.SceneStateSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationHubTest {

    private class FakeEnv : AutomationHubEnv {
        var state = AutomationState()
        var hysteresis = HysteresisDefaults()
        var groups: List<ConditionGroup> = emptyList()
        var contextsEnabled = false
        var contexts: List<ContextRule> = emptyList()
        var baseline: String? = null
        var baselineSaves = 0
        val events = mutableListOf<AutomationEvent>()
        var snapshot = SceneStateSnapshot(model = LauncherModel(), prefs = LauncherPrefs())
        val snapshotSlots = mutableListOf<String?>()
        var now = 1_700_000_000_000L
        val wakes = mutableListOf<Long?>()
        var onAction: ((String) -> Unit)? = null

        override fun state(): AutomationState = state
        override fun saveState(state: AutomationState) {
            this.state = state
        }
        override fun hysteresis(): HysteresisDefaults = hysteresis
        override fun conditionGroups(): List<ConditionGroup> = groups
        override fun discardLegacyBaseline() = Unit
        override fun baselineSnapshot(): String? = baseline
        override fun saveBaselineSnapshot(raw: String): Boolean {
            baselineSaves++
            baseline = raw
            return true
        }
        override fun clearBaselineSnapshot() {
            baseline = null
        }
        override fun isContextsEnabled(): Boolean = contextsEnabled
        override fun contextRules(): List<ContextRule> = contexts
        override fun appendEvent(event: AutomationEvent) {
            events += event
        }
        override fun nowMs(): Long = now
        override suspend fun captureSnapshot(wallpaperSlot: String?): String? {
            snapshotSlots += wallpaperSlot
            return SceneStateSnapshot.encode(
                snapshot.copy(wallpaper = wallpaperSlot?.let { "$it.jpg" })
            )
        }
        override suspend fun backgroundFacts(conditions: List<ContextCondition>): ContextFacts =
            ContextFacts()
        override suspend fun storedScenes(): List<Scene> = emptyList()
        override fun scheduleWake(nextMs: Long) {
            wakes += nextMs
        }
        override fun cancelWake() {
            wakes += null
        }
        override fun registerProcessReceiver(onAction: (String) -> Unit) {
            this.onAction = onAction
        }
    }

    private class FakeHost(var scenes: List<Scene> = emptyList()) : AutomationHost {
        val appliedScenes = mutableListOf<String>()
        val appliedBaselines = mutableListOf<String>()
        val baselineUnavailable = mutableListOf<BaselineUnavailableReason>()
        var rulesChanged = 0
        var onRulesChanged: () -> Unit = {}
        var uiReady = true

        override fun isUiReady(): Boolean = uiReady
        override fun currentScenes(): List<Scene> = scenes
        override fun applyAutomationScene(sceneId: String, onDone: (Boolean) -> Unit) {
            appliedScenes += sceneId
            onDone(true)
        }
        override fun applyAutomationBaseline(snapshotJson: String, onDone: (Boolean) -> Unit) {
            appliedBaselines += snapshotJson
            onDone(true)
        }
        override fun onAutomationContextRule(rule: ContextRule?) = Unit
        override fun onAutomationChanged() = Unit
        override fun onAutomationEffectiveChanged(sceneKey: String) = Unit
        override fun onAutomationRulesChanged() {
            rulesChanged++
            onRulesChanged()
        }
        override fun onAutomationBaselineUnavailable(reason: BaselineUnavailableReason) {
            baselineUnavailable += reason
        }
        override fun runAutomationMacro(macroId: String, origin: SceneApplySource) = Unit
    }

    private fun runHubTest(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun bluetoothScene() = ContextCondition(ContextTrigger.BLUETOOTH_AUDIO).let { condition ->
        Scene(
            id = "car",
            name = "Car",
            conditions = listOf(condition),
            activationTree = ConditionTrees.leaf(condition)
        )
    }

    private fun bluetoothFacts() = ContextFacts(
        outputs = listOf(AudioOutput(OutputKind.BLUETOOTH, "AA:BB", "Car")),
        mediaKnown = true,
        minute = 12 * 60,
        day = 1
    )

    private fun quietFacts() = ContextFacts(
        mediaKnown = true,
        minute = 12 * 60,
        day = 1
    )

    private fun failedBaselineEvents(env: FakeEnv) =
        env.events.count {
            it.type == AutomationEventType.FAILED &&
                it.title == "baseline" &&
                (it.detail.startsWith("No baseline") || it.detail == "Baseline snapshot was unreadable")
        }

    @Test
    fun missingBaselineWhileSceneAppliedResetsStateKeepsLayoutAndTellsOnce() = runHubTest {
        val env = FakeEnv()
        env.state = AutomationState(effectiveSceneKey = "car", appliedSceneKey = "car")
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        hub.attachHost(host)

        // Conditions stop matching; the baseline snapshot is gone (upgrade).
        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()

        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertEquals(BASELINE_KEY, hub.automationState().effectiveSceneKey)
        assertEquals(BASELINE_KEY, env.state.appliedSceneKey)
        assertTrue("layout must stay untouched", host.appliedBaselines.isEmpty())
        assertEquals(listOf(BaselineUnavailableReason.MISSING), host.baselineUnavailable)
        assertEquals(1, failedBaselineEvents(env))

        // Repeated evaluation does not keep telling the user.
        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(1, host.baselineUnavailable.size)
        assertEquals(1, failedBaselineEvents(env))

        // The next automatic scene captures a fresh baseline from this layout.
        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals(1, env.baselineSaves)
        assertTrue(env.baseline != null)
        assertEquals(listOf("car"), host.appliedScenes)
        assertEquals("car", hub.automationState().appliedSceneKey)
    }

    @Test
    fun unreadableBaselineWhileSceneAppliedResetsStateKeepsLayoutAndTellsOnce() = runHubTest {
        val env = FakeEnv()
        env.state = AutomationState(effectiveSceneKey = "car", appliedSceneKey = "car")
        env.baseline = "{not a readable snapshot"
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        hub.attachHost(host)

        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()

        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertEquals(BASELINE_KEY, env.state.appliedSceneKey)
        assertNull(env.baseline)
        assertTrue("layout must stay untouched", host.appliedBaselines.isEmpty())
        assertEquals(listOf(BaselineUnavailableReason.UNREADABLE), host.baselineUnavailable)
        assertEquals(1, failedBaselineEvents(env))

        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(1, host.baselineUnavailable.size)
        assertEquals(1, failedBaselineEvents(env))

        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals(1, env.baselineSaves)
        assertEquals(listOf("car"), host.appliedScenes)
    }

    @Test
    fun coldStartSceneLoadAndRuleChangesReplanMonitorAndRemovedRuleEndsScene() = runHubTest {
        val env = FakeEnv()
        val hub = AutomationHub(env, this)
        val host = FakeHost()
        var plan = AutomationMonitorPlan.from(hub.conditionSources(), hasScheduledScenes = false)
        assertFalse(plan.hasWork)
        host.onRulesChanged = {
            plan = AutomationMonitorPlan.from(
                hub.conditionSources(),
                hasScheduledScenes = host.scenes.any { it.triggerMinute != null }
            )
        }
        hub.attachHost(host)

        // Cold start: scenes are still empty when onStart plans the monitor.
        assertEquals(0, host.rulesChanged)
        assertFalse(plan.hasWork)

        // Scenes finish loading: the monitor is re-planned and now has work.
        host.scenes = listOf(bluetoothScene())
        hub.setScenes(host.scenes)
        assertEquals(1, host.rulesChanged)
        assertTrue(plan.hasWork)
        assertTrue(plan.audio)

        // Facts arrive from the started monitor and apply the scene.
        val bluetooth = ContextFacts(
            outputs = listOf(AudioOutput(OutputKind.BLUETOOTH, "AA:BB", "Car")),
            mediaKnown = true,
            minute = 12 * 60,
            day = 1
        )
        hub.onFacts(bluetooth, "audio")
        advanceUntilIdle()
        assertEquals(listOf("car"), host.appliedScenes)
        assertEquals("car", hub.automationState().appliedSceneKey)

        // Rule changes (a context rule and a condition group) re-plan too.
        env.contextsEnabled = true
        env.contexts = listOf(
            ContextRule(id = "charge", name = "Charge", trigger = ContextTrigger.NOT_CHARGING, enabled = true)
        )
        hub.reloadConfig()
        assertEquals(2, host.rulesChanged)
        assertTrue(plan.battery)

        // Removing the last rule ends the active scene with one evaluation.
        env.contextsEnabled = false
        host.scenes = emptyList()
        hub.setScenes(emptyList())
        assertEquals(3, host.rulesChanged)
        assertFalse(plan.hasWork)
        assertEquals(1, host.appliedBaselines.size)
        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertNull(env.baseline)
    }
}
