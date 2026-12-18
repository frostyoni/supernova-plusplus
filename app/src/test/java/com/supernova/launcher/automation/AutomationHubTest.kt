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
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.data.LauncherModel
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.data.OutputKind
import com.supernova.launcher.data.Scene
import com.supernova.launcher.data.SceneStateMerge
import com.supernova.launcher.data.SceneStateSnapshot
import com.supernova.launcher.data.SceneWallpapers
import com.supernova.launcher.data.WallpaperFingerprint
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
        var appliedSnapshot: String? = null
        var appliedSaves = 0
        val events = mutableListOf<AutomationEvent>()
        var snapshot = SceneStateSnapshot(model = LauncherModel(), prefs = LauncherPrefs())
        val snapshotSlots = mutableListOf<String?>()
        var fingerprintCaptures = 0
        var liveFingerprint = "baseline-fingerprint"
        var sceneEndUndoClears = 0
        var now = 1_700_000_000_000L
        val wakes = mutableListOf<Long?>()
        var automationEnabled = true
        var receiverRegistered = false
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
            appliedSnapshot = null
        }
        override fun appliedSceneSnapshot(): String? = appliedSnapshot
        override fun saveAppliedSceneSnapshot(raw: String): Boolean {
            appliedSaves++
            appliedSnapshot = raw
            return true
        }
        override fun isAutomationEnabled(): Boolean = automationEnabled
        override fun isContextsEnabled(): Boolean = contextsEnabled
        override fun contextRules(): List<ContextRule> = contexts
        override fun appendEvent(event: AutomationEvent) {
            events += event
        }
        override fun nowMs(): Long = now
        override suspend fun captureSnapshot(wallpaperSlot: String?): String? {
            snapshotSlots += wallpaperSlot
            return SceneStateSnapshot.encode(
                snapshot.copy(
                    wallpaper = wallpaperSlot?.let { "$it.jpg" },
                    wallpaperFingerprint = wallpaperSlot?.let { liveFingerprint }
                )
            )
        }

        override suspend fun captureSnapshotFingerprint(): String? {
            fingerprintCaptures++
            return SceneStateSnapshot.encode(
                snapshot.copy(wallpaper = null, wallpaperFingerprint = liveFingerprint)
            )
        }
        override fun clearSceneEndUndoSnapshot() {
            sceneEndUndoClears++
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
            receiverRegistered = true
        }

        override fun unregisterProcessReceiver() {
            onAction = null
            receiverRegistered = false
        }
    }

    private class FakeHost(var scenes: List<Scene> = emptyList()) : AutomationHost {
        val appliedScenes = mutableListOf<String>()
        val endedScenes = mutableListOf<String>()
        val appliedBaselines = mutableListOf<String>()
        val appliedSnapshots = mutableListOf<String?>()
        val restoredSnapshots = mutableListOf<String>()
        val baselineUnavailable = mutableListOf<BaselineUnavailableReason>()
        var rulesChanged = 0
        var onRulesChanged: () -> Unit = {}
        var onApplyScene: ((String) -> Unit)? = null
        var onApplyBaseline: ((String, String?) -> Unit)? = null
        var onApplySnapshot: ((String) -> Unit)? = null
        var uiReady = true

        override fun isUiReady(): Boolean = uiReady
        override fun currentScenes(): List<Scene> = scenes
        override fun applyAutomationScene(sceneId: String, onDone: (Boolean) -> Unit) {
            appliedScenes += sceneId
            onApplyScene?.invoke(sceneId)
            onDone(true)
        }
        override fun applyAutomationBaseline(
            snapshotJson: String,
            appliedSnapshotJson: String?,
            onDone: (Boolean) -> Unit
        ) {
            appliedBaselines += snapshotJson
            appliedSnapshots += appliedSnapshotJson
            onApplyBaseline?.invoke(snapshotJson, appliedSnapshotJson)
            onDone(true)
        }
        override fun applyAutomationSnapshot(snapshotJson: String, onDone: (Boolean) -> Unit) {
            restoredSnapshots += snapshotJson
            onApplySnapshot?.invoke(snapshotJson)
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
        override fun onAutomationSceneEnded(sceneId: String) {
            endedScenes += sceneId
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

    private fun bluetoothScene(wallpaper: String? = null) =
        ContextCondition(ContextTrigger.BLUETOOTH_AUDIO).let { condition ->
            Scene(
                id = "car",
                name = "Car",
                wallpaper = wallpaper,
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
                (
                    it.detail.startsWith("No baseline") ||
                        it.detail == "Baseline snapshot was unreadable" ||
                        it.detail == "Applied scene snapshot was missing; kept current home"
                    )
        }

    @Test
    fun masterSwitchOffStopsEvaluationWakeupsAndProcessReceiver() = runHubTest {
        val env = FakeEnv()
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        hub.attachHost(host)
        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals(listOf("car"), host.appliedScenes)
        assertTrue(env.receiverRegistered)

        env.automationEnabled = false
        hub.onEnabledChanged()
        val eventsBefore = env.events.size
        val wakesBefore = env.wakes.size
        assertTrue(hub.conditionSources().isEmpty())
        hub.onFacts(bluetoothFacts(), "audio")
        var completed = false
        hub.onAlarmOrBroadcast("timer") { completed = true }
        advanceUntilIdle()

        assertFalse(env.receiverRegistered)
        assertNull(env.onAction)
        assertTrue(completed)
        assertTrue("no wake remains scheduled", env.wakes.drop(wakesBefore).all { it == null })
        assertTrue(env.wakes.drop(wakesBefore).isNotEmpty())
        assertEquals(eventsBefore, env.events.size)
        assertEquals(listOf("car"), host.appliedScenes)

        env.automationEnabled = true
        hub.onEnabledChanged()
        advanceUntilIdle()
        assertTrue(env.receiverRegistered)
        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertEquals(1, host.appliedBaselines.size)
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
    fun sceneWithWallpaperCapturesBaselineFileAndAppliedFingerprint() = runHubTest {
        val env = FakeEnv()
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene(wallpaper = "car.jpg")))
        hub.attachHost(host)

        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()

        assertEquals("car", hub.automationState().appliedSceneKey)
        assertEquals(listOf(SceneWallpapers.AUTOMATION_BASELINE_SLOT), env.snapshotSlots)
        assertEquals(1, env.fingerprintCaptures)
        val baseline = SceneStateSnapshot.decode(env.baseline!!)!!
        assertEquals("${SceneWallpapers.AUTOMATION_BASELINE_SLOT}.jpg", baseline.wallpaper)
        assertTrue(baseline.wallpaperFingerprint != null)
        val applied = SceneStateSnapshot.decode(env.appliedSnapshot!!)!!
        assertNull(applied.wallpaper)
        assertTrue(applied.wallpaperFingerprint != null)
    }

    @Test
    fun sceneWithoutWallpaperCapturesBaselineButSkipsAppliedFingerprint() = runHubTest {
        val env = FakeEnv()
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        hub.attachHost(host)

        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()

        assertEquals("car", hub.automationState().appliedSceneKey)
        assertEquals(listOf(SceneWallpapers.AUTOMATION_BASELINE_SLOT, null), env.snapshotSlots)
        assertEquals(0, env.fingerprintCaptures)
        val baseline = SceneStateSnapshot.decode(env.baseline!!)!!
        assertEquals("${SceneWallpapers.AUTOMATION_BASELINE_SLOT}.jpg", baseline.wallpaper)
        assertEquals("baseline-fingerprint", baseline.wallpaperFingerprint)
        val applied = SceneStateSnapshot.decode(env.appliedSnapshot!!)!!
        assertNull(applied.wallpaper)
        assertNull(applied.wallpaperFingerprint)
    }

    @Test
    fun noWallpaperSceneThenWallpaperSceneRestoresOriginalBaselineWallpaper() = runHubTest {
        val env = FakeEnv()
        val originalFp = "original-wallpaper-fp"
        val workFp = "work-wallpaper-fp"
        env.liveFingerprint = originalFp
        val hub = AutomationHub(env, this)
        val carCondition = ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)
        val workCondition = ContextCondition(ContextTrigger.CHARGING_ANY)
        val car = Scene(
            id = "car", name = "Car", priority = 10,
            conditions = listOf(carCondition), activationTree = ConditionTrees.leaf(carCondition)
        )
        val work = Scene(
            id = "work", name = "Work", priority = 20, wallpaper = "work.jpg",
            conditions = listOf(workCondition), activationTree = ConditionTrees.leaf(workCondition)
        )
        val host = FakeHost(scenes = listOf(car, work))
        host.onApplyScene = { sceneId ->
            if (sceneId == "work") env.liveFingerprint = workFp
        }
        host.onApplyBaseline = { baselineRaw, appliedRaw ->
            val baseline = SceneStateSnapshot.decode(baselineRaw)!!
            val applied = appliedRaw?.let(SceneStateSnapshot::decode)
            val baselineFp = baseline.wallpaperFingerprint
            val appliedFp = applied?.wallpaperFingerprint
            val restore = baseline.wallpaper != null && baselineFp != null && appliedFp != null &&
                !WallpaperFingerprint.matches(baselineFp, appliedFp) &&
                WallpaperFingerprint.matches(appliedFp, env.liveFingerprint)
            env.snapshot = env.snapshot.copy(
                wallpaper = baseline.wallpaper.takeIf { restore },
                wallpaperFingerprint = baselineFp.takeIf { restore }
            )
        }
        hub.attachHost(host)

        // Scene A carries no wallpaper, so it does not change the live one.
        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals("car", hub.automationState().appliedSceneKey)

        // Switch to scene B, which applies its own wallpaper.
        hub.onFacts(
            ContextFacts(
                outputs = listOf(AudioOutput(OutputKind.BLUETOOTH, "AA:BB", "Car")),
                charging = com.supernova.launcher.data.ChargingCondition.CHARGING,
                mediaKnown = true,
                minute = 12 * 60,
                day = 1
            ),
            "audio"
        )
        advanceUntilIdle()
        assertEquals("work", hub.automationState().appliedSceneKey)
        val appliedB = SceneStateSnapshot.decode(env.appliedSnapshot!!)!!
        assertEquals(workFp, appliedB.wallpaperFingerprint)

        // Ending B brings back the original home wallpaper.
        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertEquals("${SceneWallpapers.AUTOMATION_BASELINE_SLOT}.jpg", env.snapshot.wallpaper)
        assertEquals(originalFp, env.snapshot.wallpaperFingerprint)
    }

    @Test
    fun sceneSwitchWithMissingCarrySnapshotStillAppliesNextSceneAndLogs() = runHubTest {
        val base = SceneStateSnapshot.encode(SceneStateSnapshot(model = LauncherModel(), prefs = LauncherPrefs()))
        val cases = listOf(
            Triple(null, base, "baseline snapshot was missing"),
            Triple(base, null, "applied scene snapshot was missing")
        )
        for ((baseline, applied, reason) in cases) {
            val env = FakeEnv()
            env.state = AutomationState(effectiveSceneKey = "car", appliedSceneKey = "car")
            env.baseline = baseline
            env.appliedSnapshot = applied
            val hub = AutomationHub(env, this)
            val carCondition = ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)
            val workCondition = ContextCondition(ContextTrigger.CHARGING_ANY)
            val car = Scene(
                id = "car", name = "Car", priority = 10,
                conditions = listOf(carCondition), activationTree = ConditionTrees.leaf(carCondition)
            )
            val work = Scene(
                id = "work", name = "Work", priority = 20,
                conditions = listOf(workCondition), activationTree = ConditionTrees.leaf(workCondition)
            )
            val host = FakeHost(scenes = listOf(car, work))
            hub.attachHost(host)

            hub.onFacts(
                ContextFacts(
                    outputs = listOf(AudioOutput(OutputKind.BLUETOOTH, "AA:BB", "Car")),
                    charging = com.supernova.launcher.data.ChargingCondition.CHARGING,
                    mediaKnown = true,
                    minute = 12 * 60,
                    day = 1
                ),
                "audio"
            )
            advanceUntilIdle()

            assertEquals(listOf("work"), host.appliedScenes)
            assertEquals("work", hub.automationState().appliedSceneKey)
            val logged = env.events.filter {
                it.type == AutomationEventType.FAILED &&
                    it.source == AutomationEventSource.SCENE &&
                    it.title == "carry-forward"
            }
            assertEquals(1, logged.size)
            assertTrue(logged.single().detail.contains(reason))
        }
    }

    @Test
    @Suppress("LongMethod")
    fun missingAppliedSnapshotWhileSceneAppliedKeepsLayoutAndTellsOnce() = runHubTest {
        val env = FakeEnv()
        env.state = AutomationState(effectiveSceneKey = "car", appliedSceneKey = "car")
        env.baseline = SceneStateSnapshot.encode(env.snapshot)
        env.appliedSnapshot = null
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        hub.attachHost(host)

        val before = env.snapshot
        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()

        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertEquals(BASELINE_KEY, hub.automationState().effectiveSceneKey)
        assertEquals(BASELINE_KEY, env.state.appliedSceneKey)
        assertTrue("layout must stay untouched", host.appliedBaselines.isEmpty())
        assertEquals(before, env.snapshot)
        assertNull(env.baseline)
        assertNull(env.appliedSnapshot)
        assertEquals(listOf(BaselineUnavailableReason.APPLIED_MISSING), host.baselineUnavailable)
        assertEquals(1, failedBaselineEvents(env))

        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(1, host.baselineUnavailable.size)
        assertEquals(1, failedBaselineEvents(env))

        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals(1, env.baselineSaves)
        assertTrue(env.baseline != null)
        assertEquals(listOf("car"), host.appliedScenes)
        assertEquals("car", hub.automationState().appliedSceneKey)
    }

    @Test
    fun unreadableAppliedSnapshotKeepsLayoutAndTellsOnce() = runHubTest {
        val env = FakeEnv()
        env.state = AutomationState(effectiveSceneKey = "car", appliedSceneKey = "car")
        env.baseline = SceneStateSnapshot.encode(env.snapshot)
        env.appliedSnapshot = "{not a readable snapshot"
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        hub.attachHost(host)

        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()

        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertTrue("layout must stay untouched", host.appliedBaselines.isEmpty())
        assertNull(env.baseline)
        assertNull(env.appliedSnapshot)
        assertEquals(listOf(BaselineUnavailableReason.APPLIED_MISSING), host.baselineUnavailable)
        assertEquals(1, failedBaselineEvents(env))

        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(1, host.baselineUnavailable.size)
        assertEquals(1, failedBaselineEvents(env))
    }

    private fun appItem(id: String, label: String, col: Int = 0, row: Int = 0) = LauncherItem(
        id = id,
        itemType = ItemType.APP,
        page = 0,
        cellX = col,
        cellY = row,
        label = label,
        packageName = "com.example.$id",
        className = "com.example.$id.Main"
    )

    @Test
    @Suppress("LongMethod")
    fun switchingFromSceneAToSceneBCarriesUserEditsIntoBaseline() = runHubTest {
        val env = FakeEnv()
        val baseModel = LauncherModel(pageCount = 1, items = listOf(appItem("base", "Base", 0, 0)))
        val basePrefs = LauncherPrefs().withDesktop { copy(gridCols = 5) }
        env.snapshot = SceneStateSnapshot(model = baseModel, prefs = basePrefs)
        val hub = AutomationHub(env, this)
        val carCondition = ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)
        val workCondition = ContextCondition(ContextTrigger.CHARGING_ANY)
        val car = Scene(
            id = "car", name = "Car", priority = 10,
            conditions = listOf(carCondition), activationTree = ConditionTrees.leaf(carCondition)
        )
        val work = Scene(
            id = "work", name = "Work", priority = 20,
            conditions = listOf(workCondition), activationTree = ConditionTrees.leaf(workCondition)
        )
        val host = FakeHost(scenes = listOf(car, work))
        host.onApplyScene = { sceneId ->
            when (sceneId) {
                "car" -> env.snapshot = env.snapshot.copy(
                    model = LauncherModel(pageCount = 1, items = listOf(appItem("carItem", "Car", 0, 0))),
                    prefs = env.snapshot.prefs.withDesktop { copy(gridCols = 4) }
                )
                // Settings-only scene: leaves the current layout/hidden apps alone.
                "work" -> env.snapshot = env.snapshot.copy(
                    prefs = env.snapshot.prefs.withDesktop { copy(labelSize = 15) }
                )
            }
        }
        host.onApplyBaseline = { baselineRaw, appliedRaw ->
            val baseline = SceneStateSnapshot.decode(baselineRaw)!!
            val applied = appliedRaw?.let(SceneStateSnapshot::decode)
            env.snapshot = SceneStateMerge.merge(baseline, applied, env.snapshot, env.snapshot.prefs.scenes)
        }
        hub.attachHost(host)
        hub.setScenes(host.scenes)

        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals("car", hub.automationState().appliedSceneKey)

        // User edits while scene A is active.
        env.snapshot = env.snapshot.copy(
            prefs = env.snapshot.prefs.withDrawer { copy(hiddenApps = setOf("com.example.hidden")) }
        )

        // Settings-only scene B takes over.
        hub.onFacts(
            ContextFacts(
                outputs = listOf(AudioOutput(OutputKind.BLUETOOTH, "AA:BB", "Car")),
                charging = com.supernova.launcher.data.ChargingCondition.CHARGING,
                mediaKnown = true,
                minute = 12 * 60,
                day = 1
            ),
            "audio"
        )
        advanceUntilIdle()
        assertEquals("work", hub.automationState().appliedSceneKey)
        val carried = SceneStateSnapshot.decode(env.baseline!!)!!
        assertTrue(carried.prefs.hiddenApps.contains("com.example.hidden"))

        // Ending B keeps the user's hidden app while reverting scene changes.
        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertTrue(env.snapshot.prefs.hiddenApps.contains("com.example.hidden"))
        assertEquals(5, env.snapshot.prefs.gridCols)
        assertEquals(12, env.snapshot.prefs.labelSize)
        assertEquals(listOf("base"), env.snapshot.model.items.map { it.id })
    }

    @Test
    fun baselineRestoreRestoresSceneChangesButKeepsUserEditsMadeDuringScene() = runHubTest {
        val env = FakeEnv()
        val baseModel = LauncherModel(pageCount = 1, items = listOf(appItem("a", "A", 0, 0), appItem("b", "B", 1, 0)))
        val basePrefs = LauncherPrefs().withDesktop { copy(gridCols = 5) }
        env.snapshot = SceneStateSnapshot(model = baseModel, prefs = basePrefs)
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        val sceneModel = LauncherModel(
            pageCount = 1,
            items = listOf(
                appItem("a", "A", 0, 1),
                appItem("sceneOnly", "Scene", 2, 0)
            )
        )
        val scenePrefs = basePrefs.withDesktop { copy(gridCols = 4) }
        host.onApplyScene = {
            env.snapshot = SceneStateSnapshot(model = sceneModel, prefs = scenePrefs)
        }
        host.onApplyBaseline = { baselineRaw, appliedRaw ->
            val baseline = SceneStateSnapshot.decode(baselineRaw)!!
            val applied = appliedRaw?.let(SceneStateSnapshot::decode)
            env.snapshot = SceneStateMerge.merge(baseline, applied, env.snapshot, env.snapshot.prefs.scenes)
        }
        hub.attachHost(host)

        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals("car", hub.automationState().appliedSceneKey)
        assertTrue(env.appliedSnapshot != null)

        // User edits while the scene is active: hides an app and adds a home item.
        env.snapshot = env.snapshot.copy(
            prefs = env.snapshot.prefs.withDrawer { copy(hiddenApps = setOf("com.example.hidden")) },
            model = env.snapshot.model.copy(
                items = env.snapshot.model.items + appItem("userAdded", "Mine", 3, 1)
            )
        )

        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()

        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertEquals(1, host.appliedSnapshots.size)
        assertTrue(host.appliedSnapshots.single() != null)
        val restored = env.snapshot
        assertTrue(restored.prefs.hiddenApps.contains("com.example.hidden"))
        assertEquals(5, restored.prefs.gridCols)
        val items = restored.model.items.associateBy { it.id }
        assertTrue(items.containsKey("a"))
        assertEquals(0, items.getValue("a").cellY)
        assertTrue(items.containsKey("b"))
        assertTrue(items.containsKey("userAdded"))
        assertFalse(items.containsKey("sceneOnly"))
        assertNull(env.baseline)
        assertNull(env.appliedSnapshot)
    }

    @Test
    fun endingSceneUndoRestoresExactSavedScreenWithEditMadeDuringScene() = runHubTest {
        val env = FakeEnv()
        val baseModel = LauncherModel(pageCount = 1, items = listOf(appItem("a", "A", 0, 0)))
        val basePrefs = LauncherPrefs().withDesktop { copy(gridCols = 5) }
        env.snapshot = SceneStateSnapshot(model = baseModel, prefs = basePrefs)
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        val sceneModel = LauncherModel(pageCount = 1, items = listOf(appItem("sceneOnly", "Scene", 0, 1)))
        val scenePrefs = basePrefs.withDesktop { copy(gridCols = 4) }
        host.onApplyScene = {
            env.snapshot = SceneStateSnapshot(model = sceneModel, prefs = scenePrefs)
        }
        host.onApplyBaseline = { baselineRaw, appliedRaw ->
            val baseline = SceneStateSnapshot.decode(baselineRaw)!!
            val applied = appliedRaw?.let(SceneStateSnapshot::decode)
            env.snapshot = SceneStateMerge.merge(baseline, applied, env.snapshot, env.snapshot.prefs.scenes)
        }
        host.onApplySnapshot = { raw -> env.snapshot = SceneStateSnapshot.decode(raw)!! }
        hub.attachHost(host)
        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals("car", hub.automationState().appliedSceneKey)

        // An edit made while the scene was active must survive the end/undo round trip.
        env.snapshot = env.snapshot.copy(
            model = env.snapshot.model.copy(
                items = env.snapshot.model.items + appItem("userAdded", "Mine", 2, 1)
            )
        )
        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertEquals(listOf("car"), host.endedScenes)
        assertTrue(host.restoredSnapshots.isEmpty())

        var undone = false
        hub.undoAutomaticSceneEnd("car") { undone = it }
        advanceUntilIdle()
        assertTrue(undone)
        val restored = env.snapshot
        assertTrue(restored.model.items.any { it.id == "userAdded" })
        assertEquals(4, restored.prefs.gridCols)
        assertEquals("${SceneWallpapers.SCENE_END_UNDO_SLOT}.jpg", restored.wallpaper)
        assertEquals(1, host.restoredSnapshots.size)
        assertEquals(1, env.sceneEndUndoClears)
        assertEquals("car", hub.automationState().appliedSceneKey)
        assertTrue(hub.automationState().manualOverride)
        assertEquals("car", hub.automationState().manualBaselineSceneId)
        assertEquals(listOf("car"), host.appliedScenes)
    }

    @Test
    fun staleSceneApplyUndoCannotUndoAnotherScene() = runHubTest {
        val env = FakeEnv()
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        hub.attachHost(host)
        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        assertEquals("car", hub.automationState().appliedSceneKey)

        var undone = true
        hub.undoAutomaticScene("other") { undone = it }
        advanceUntilIdle()
        assertFalse(undone)
        assertEquals("car", hub.automationState().appliedSceneKey)
        assertEquals(listOf("car"), host.appliedScenes)
        assertTrue(env.baseline != null)
    }

    @Test
    fun expiredSceneEndUndoCardCannotRestoreStaleSnapshot() = runHubTest {
        val env = FakeEnv()
        val hub = AutomationHub(env, this)
        val host = FakeHost(scenes = listOf(bluetoothScene()))
        hub.attachHost(host)
        hub.onFacts(bluetoothFacts(), "audio")
        advanceUntilIdle()
        hub.onFacts(quietFacts(), "audio")
        advanceUntilIdle()
        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertEquals(listOf("car"), host.endedScenes)

        hub.expireSceneEndUndo("car")
        assertTrue(env.sceneEndUndoClears >= 1)
        var undone = true
        hub.undoAutomaticSceneEnd("car") { undone = it }
        advanceUntilIdle()
        assertFalse(undone)
        assertTrue(host.restoredSnapshots.isEmpty())
        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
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
        advanceUntilIdle()
        assertEquals(3, host.rulesChanged)
        assertFalse(plan.hasWork)
        assertEquals(1, host.appliedBaselines.size)
        assertEquals(BASELINE_KEY, hub.automationState().appliedSceneKey)
        assertNull(env.baseline)
    }
}
