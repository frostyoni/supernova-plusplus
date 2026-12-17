@file:Suppress(
    "TooManyFunctions", "CyclomaticComplexMethod", "MaxLineLength", "ReturnCount",
    "MagicNumber", "UnusedPrivateProperty", "LongMethod", "ComplexCondition"
)

package com.supernova.launcher.automation

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.Scene
import com.supernova.launcher.data.SceneStateSnapshot
import com.supernova.launcher.data.SceneWallpapers
import com.supernova.launcher.data.Scenes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The app's single automation decision maker. Fragments/hosts feed it facts
// and register for context changes; it owns runtime state, history and the
// best-effort wakeup alarm. Every decision and every diagnostic reads the
// same evaluation objects from AutomationEngine.
interface AutomationHost {
    // True while the launcher UI is resumed and the model/icons can apply a
    // scene without racing the first frame.
    fun isUiReady(): Boolean
    fun currentScenes(): List<Scene>
    fun applyAutomationScene(sceneId: String, onDone: (Boolean) -> Unit)
    fun applyAutomationBaseline(snapshotJson: String, onDone: (Boolean) -> Unit)
    fun onAutomationContextRule(rule: ContextRule?)
    fun onAutomationChanged()
    fun onAutomationEffectiveChanged(sceneKey: String)
    // An automatic scene finished applying and can be undone from Home.
    fun onAutomationSceneApplied(sceneId: String) {}
    fun runAutomationMacro(macroId: String, origin: SceneApplySource)
}

class AutomationHub(private val app: SupernovaApp) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var state: AutomationState = AutomationStore.state(app)
    private var defaults: HysteresisDefaults = AutomationStore.hysteresis(app)
    private var conditionGroups: List<ConditionGroup> = AutomationStore.conditionGroups(app)
    private var cachedScenes: List<Scene> = emptyList()
    private var lastFacts: AutomationFacts? = null
    private var lastSceneDecision: SceneDecision? = null
    private var lastContextDecision: ContextDecision? = null
    private var lastContextRuleId: String? = null
    private var host: AutomationHost? = null
    private var contextPreview: ContextRule? = null
    private var applying = false
    private var scheduledWakeAtMs: Long? = null
    private var hostReadyNotified = false

    private val baselineSession = AutomationBaselineSession(object : AutomationBaselineSession.Store {
        override fun read(): String? = AutomationStore.baselineSnapshot(app)
        override fun save(raw: String): Boolean = AutomationStore.saveBaselineSnapshot(app, raw)
        override fun clear() = AutomationStore.clearBaselineSnapshot(app)
    })

    // Power connected/disconnected and date changed are not on Android's
    // implicit-broadcast exception list, so a dead process never gets the
    // manifest receiver's filter for them. While this process is alive these
    // dynamic registrations deliver them immediately instead.
    private val processAliveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val source = AutomationReceiver.sourceFor(intent?.action) ?: return
            onAlarmOrBroadcast(source)
        }
    }

    init {
        AutomationStore.discardLegacyBaseline(app)
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_DATE_CHANGED)
            }
            ContextCompat.registerReceiver(
                app, processAliveReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    // ---- Read-only views for Settings/diagnostics -------------------------

    fun automationState(): AutomationState = state
    fun hysteresisDefaults(): HysteresisDefaults = defaults
    fun latestFacts(): AutomationFacts? = lastFacts
    fun latestSceneDecision(): SceneDecision? = lastSceneDecision
    fun latestContextDecision(): ContextDecision? = lastContextDecision
    fun sceneName(sceneId: String?): String {
        val id = sceneId ?: return ""
        return cachedScenes.firstOrNull { it.id == id }?.name ?: id
    }

    fun setScenes(scenes: List<Scene>) {
        val changed = scenes != cachedScenes
        cachedScenes = scenes
        if (changed) lastFacts?.let { evaluateWith(it, "scenes") }
    }

    fun reloadConfig() {
        defaults = AutomationStore.hysteresis(app)
        state = AutomationStore.state(app)
        val groups = AutomationStore.conditionGroups(app)
        val changed = groups != conditionGroups
        conditionGroups = groups
        if (changed) lastFacts?.let { evaluateWith(it, "condition groups") }
    }

    fun conditionSources(): List<ContextCondition> {
        val groups = conditionGroups
        val contextConditions = if (ContextualDockStore.isEnabled(app)) {
            ContextualDockStore.rules(app).filter { it.enabled }.flatMap {
                ConditionTrees.contextLeaves(it, groups)
            }
        } else {
            emptyList()
        }
        // Map every scene through the same tree helpers so legacy charging,
        // calendar fields and reusable condition groups all reach wakeups.
        val sceneConditions = cachedScenes.flatMap { scene ->
            ConditionTrees.sceneActivationLeaves(scene, groups) +
                ConditionTrees.sceneDeactivationLeaves(scene, groups)
        }
        return contextConditions + sceneConditions
    }

    // ---- Host lifecycle ---------------------------------------------------

    fun attachHost(host: AutomationHost) {
        this.host = host
        cachedScenes = host.currentScenes()
        hostReadyNotified = false
        notifyContext(force = true)
        if (host.isUiReady()) onHostReady()
    }

    fun detachHost(host: AutomationHost) {
        if (this.host === host) this.host = null
    }

    fun onHostReady() {
        hostReadyNotified = true
        notifyContext(force = true)
        applyEffective()
        host?.onAutomationChanged()
    }

    fun onHostStateChanged() {
        if (host?.isUiReady() == true && !hostReadyNotified) onHostReady()
        applyEffective()
        notifyContext(force = false)
        host?.onAutomationChanged()
    }

    // ---- Facts evaluation --------------------------------------------------

    fun onFacts(facts: ContextFacts, source: String, scenesOverride: List<Scene>? = null) {
        val newScenes = host?.currentScenes() ?: scenesOverride
        val scenesChanged = newScenes != null && newScenes != cachedScenes
        if (newScenes != null) cachedScenes = newScenes
        val now = System.currentTimeMillis()
        val automationFacts = AutomationFacts(
            outputs = facts.outputs,
            mediaPlaying = facts.mediaPlaying,
            charger = facts.charger,
            charging = facts.charging,
            calendarKeywords = facts.calendarKeywords,
            minute = facts.minute,
            day = facts.day,
            dateKey = facts.dateKey,
            launchCounts = facts.launchCounts,
            mediaKnown = facts.mediaKnown,
            nowMs = now
        )
        val previous = lastFacts
        val nextDue = listOfNotNull(
            lastSceneDecision?.nextEvaluationMs,
            lastContextDecision?.nextEvaluationMs
        ).any { it <= now }
        if (!scenesChanged && previous != null && sameFacts(previous, automationFacts) && !nextDue) {
            // Same inputs and no pending deadline due: nothing can change.
            lastFacts = automationFacts
            return
        }
        evaluateWith(automationFacts, source)
    }

    private fun sameFacts(a: AutomationFacts, b: AutomationFacts): Boolean =
        a.copy(nowMs = 0L) == b.copy(nowMs = 0L)

    private fun evaluateWith(facts: AutomationFacts, source: String) {
        val previousScene = lastSceneDecision
        val previousContext = lastContextDecision
        val contextRules = if (ContextualDockStore.isEnabled(app)) {
            ContextualDockStore.rules(app).filter { it.enabled }
        } else {
            emptyList()
        }
        val contextEval = AutomationEngine.evaluateContexts(
            contextRules, facts, defaults, state, conditionGroups
        )
        val sceneEval = AutomationEngine.evaluateScenes(
            AutomationEngine.sceneRules(cachedScenes), facts, defaults, contextEval.state, conditionGroups
        )
        val nextState = sceneEval.state
        val stateChanged = nextState != state
        state = nextState
        if (stateChanged) AutomationStore.saveState(app, state)
        lastFacts = facts
        lastSceneDecision = sceneEval.decision
        lastContextDecision = contextEval.decision
        // Only meaningful background wakeups are logged as triggers; routine
        // foreground sensor refreshes (tick, battery, audio, media, calendar,
        // scenes reload) would otherwise flood the 500-event history. Their
        // actual scene/context transitions are logged below.
        if (source in BACKGROUND_TRIGGER_SOURCES) {
            logEvent(AutomationEventType.TRIGGERED, AutomationEventSource.SYSTEM, source)
        }
        logSceneChanges(previousScene, sceneEval.decision)
        logContextChanges(previousContext, contextEval.decision)
        if (previousScene != null && previousScene.effectiveKey != sceneEval.decision.effectiveKey) {
            host?.onAutomationEffectiveChanged(sceneEval.decision.effectiveKey)
        }
        val nextWake = AutomationWakePolicy.nextWakeMs(
            listOf(sceneEval.decision.nextEvaluationMs, contextEval.decision.nextEvaluationMs),
            conditionSources(),
            facts.nowMs
        )
        scheduleWake(nextWake)
        notifyContext(force = false)
        host?.onAutomationChanged()
        applyEffective()
    }

    private fun logSceneChanges(previous: SceneDecision?, next: SceneDecision) {
        val before = previous?.scenes?.associateBy { it.sceneId }.orEmpty()
        for (status in next.scenes) {
            val old = before[status.sceneId]
            if (status.qualified && old?.qualified != true) {
                logEvent(
                    AutomationEventType.QUALIFIED, AutomationEventSource.SCENE, status.name,
                    if (status.scheduled) "Scheduled scene qualified" else "Conditions matched"
                )
            }
            if (status.suppressedBy != null && old?.suppressedBy != status.suppressedBy) {
                val reason = when (status.suppressionReason) {
                    SuppressionReason.MANUAL_OVERRIDE -> "manual override"
                    SuppressionReason.MIN_DURATION -> "minimum duration"
                    else -> "lower priority"
                }
                logEvent(
                    AutomationEventType.SUPPRESSED, AutomationEventSource.SCENE, status.name,
                    "Suppressed by ${sceneName(status.suppressedBy)} ($reason)"
                )
            }
            if (status.scheduledFired && old?.scheduledFired != true) {
                logEvent(
                    AutomationEventType.TRIGGERED, AutomationEventSource.SCENE, status.name,
                    "Scheduled trigger fired"
                )
            }
            if (!status.qualified && old?.qualified == true) {
                val why = status.inactiveReason?.name?.lowercase()?.replace('_', ' ') ?: "conditions changed"
                logEvent(
                    AutomationEventType.EVALUATED, AutomationEventSource.SCENE, status.name,
                    "Deactivated: $why"
                )
            }
        }
        if (previous != null && previous.effectiveKey != next.effectiveKey) {
            val target = if (next.effectiveKey == BASELINE_KEY) "baseline" else sceneName(next.effectiveKey)
            val why = when {
                next.manualOverride -> "manual override"
                next.automaticWinnerId == next.effectiveKey -> "highest qualifying priority"
                else -> "no qualifying automatic scene"
            }
            logEvent(
                AutomationEventType.SELECTED, AutomationEventSource.SCENE, target,
                "Effective scene changed ($why)"
            )
        } else if (previous == null && (next.effectiveKey != BASELINE_KEY || next.manualOverride)) {
            val target = if (next.effectiveKey == BASELINE_KEY) "baseline" else sceneName(next.effectiveKey)
            logEvent(
                AutomationEventType.SELECTED, AutomationEventSource.SCENE, target,
                if (next.manualOverride) "Manual override active" else "Initial automatic scene"
            )
        }
    }

    private fun logContextChanges(previous: ContextDecision?, next: ContextDecision) {
        val before = previous?.statuses?.associateBy { it.ruleId }.orEmpty()
        for (status in next.statuses) {
            val old = before[status.ruleId]
            val label = status.name.ifBlank { status.ruleId.take(8) }
            if (status.qualified && old?.qualified != true) {
                logEvent(AutomationEventType.QUALIFIED, AutomationEventSource.CONTEXT, label, "Conditions matched")
            }
            if (status.suppressedByRuleId != null && old?.suppressedByRuleId != status.suppressedByRuleId) {
                val winner = next.statuses.firstOrNull { it.ruleId == status.suppressedByRuleId }
                logEvent(
                    AutomationEventType.SUPPRESSED, AutomationEventSource.CONTEXT, label,
                    "Suppressed by ${winner?.name?.ifBlank { winner.ruleId.take(8) } ?: status.suppressedByRuleId}"
                )
            }
            if (!status.qualified && old?.qualified == true) {
                logEvent(AutomationEventType.EVALUATED, AutomationEventSource.CONTEXT, label, "Deactivated: conditions ended")
            }
        }
        if (previous?.activeRuleId != next.activeRuleId) {
            val label = next.activeRuleId?.let { id ->
                ContextualDockStore.rules(app).firstOrNull { it.id == id }?.name?.ifBlank { id.take(8) } ?: id
            } ?: "none"
            logEvent(
                AutomationEventType.SELECTED, AutomationEventSource.CONTEXT, label,
                if (next.activeRuleId == null) "No active context" else "Context active"
            )
        }
    }

    // ---- Applying the effective scene -------------------------------------

    private fun applyEffective() {
        if (applying) return
        val activeHost = host ?: return
        if (!activeHost.isUiReady()) return
        val target = state.effectiveSceneKey
        if (target == state.appliedSceneKey) return
        applying = true
        if (target == BASELINE_KEY) {
            val snapshot = baselineSession.snapshotToRestore()
            if (snapshot == null) {
                applying = false
                if (state.appliedSceneKey == BASELINE_KEY) return
                logEvent(
                    AutomationEventType.FAILED, AutomationEventSource.SCENE, "baseline",
                    "No baseline snapshot to restore"
                )
                return
            }
            if (SceneStateSnapshot.decode(snapshot) == null) {
                applying = false
                baselineSession.restoreSucceeded()
                logEvent(
                    AutomationEventType.FAILED, AutomationEventSource.SCENE, "baseline",
                    "Baseline snapshot was unreadable"
                )
                return
            }
            activeHost.applyAutomationBaseline(snapshot) { ok ->
                if (ok) baselineSession.restoreSucceeded()
                finishApply(target, ok)
            }
            return
        }
        if (baselineSession.needsFreshBaseline(
                state.appliedSceneKey, target, state.manualBaselineSceneId
            )
        ) {
            scope.launch {
                val outcome = baselineSession.captureBeforeScene(
                    state.appliedSceneKey, target, state.manualBaselineSceneId
                ) {
                    withContext(Dispatchers.IO) {
                        app.graph.repository.exportSceneSnapshot(
                            app.graph.preferences.snapshot(),
                            SceneWallpapers.AUTOMATION_BASELINE_SLOT
                        )
                    }
                }
                if (outcome is AutomationBaselineSession.CaptureResult.Failed) {
                    applying = false
                    logEvent(
                        AutomationEventType.FAILED, AutomationEventSource.SCENE, sceneName(target),
                        "Could not save baseline snapshot; scene not applied"
                    )
                    return@launch
                }
                val currentHost = host
                if (currentHost !== activeHost || !activeHost.isUiReady() ||
                    state.effectiveSceneKey != target || state.appliedSceneKey != BASELINE_KEY ||
                    state.manualOverride || state.manualBaselineSceneId != null
                ) {
                    applying = false
                    if (state.appliedSceneKey == BASELINE_KEY &&
                        state.effectiveSceneKey == BASELINE_KEY
                    ) {
                        baselineSession.restoreSucceeded()
                    }
                    if (currentHost === activeHost && activeHost.isUiReady()) applyEffective()
                    return@launch
                }
                activeHost.applyAutomationScene(target) { ok -> finishApply(target, ok) }
            }
            return
        }
        activeHost.applyAutomationScene(target) { ok -> finishApply(target, ok) }
    }

    private fun finishApply(target: String, ok: Boolean) {
        applying = false
        val previousApplied = state.appliedSceneKey
        if (ok) {
            state = state.copy(appliedSceneKey = target)
            AutomationStore.saveState(app, state)
            val label = if (target == BASELINE_KEY) "baseline" else sceneName(target)
            logEvent(
                AutomationEventType.APPLIED, AutomationEventSource.SCENE, label,
                if (target == BASELINE_KEY) "Baseline restored" else "Scene applied"
            )
            runSceneBoundaryMacros(previousApplied, target)
        } else {
            val label = if (target == BASELINE_KEY) "baseline" else sceneName(target)
            logEvent(AutomationEventType.FAILED, AutomationEventSource.SCENE, label, "Could not apply scene")
        }
        host?.onAutomationChanged()
        if (ok && target != BASELINE_KEY) host?.onAutomationSceneApplied(target)
        if (state.effectiveSceneKey != state.appliedSceneKey && target != BASELINE_KEY) applyEffective()
    }

    private fun runSceneBoundaryMacros(previousKey: String, currentKey: String) {
        val currentHost = host ?: return
        val before = cachedScenes.firstOrNull { it.id == previousKey }
        val after = cachedScenes.firstOrNull { it.id == currentKey }
        before?.deactivateMacroId?.takeIf { it.isNotBlank() }?.let {
            currentHost.runAutomationMacro(it, SceneApplySource.AUTOMATION)
        }
        after?.activateMacroId?.takeIf { it.isNotBlank() }?.let {
            currentHost.runAutomationMacro(it, SceneApplySource.AUTOMATION)
        }
    }

    // ---- Manual baseline / override ---------------------------------------

    // Called after a user-initiated scene apply succeeds.
    fun onManualSceneApplied(sceneId: String) {
        // A manual scene becomes the new baseline; any implicit automatic
        // baseline snapshot belongs to the scene just left behind.
        baselineSession.manualSceneApplied()
        state = state.withManualApply(sceneId, System.currentTimeMillis())
            .copy(appliedSceneKey = sceneId)
        AutomationStore.saveState(app, state)
        val name = sceneName(sceneId)
        logEvent(AutomationEventType.APPLIED, AutomationEventSource.SCENE, name, "Manual scene applied (override active)")
        host?.onAutomationEffectiveChanged(sceneId)
        // Refresh the decision objects immediately so diagnostics/Why read
        // the manual override instead of the previous automatic winner.
        val facts = lastFacts
        if (facts != null) {
            evaluateWith(facts, "manual-apply")
        } else {
            host?.onAutomationChanged()
            notifyContext(force = false)
        }
    }

    // Undo an automatic scene from the Home snackbar: restore the previous
    // baseline (the manual baseline scene when one exists, otherwise the
    // implicit baseline snapshot) and hold automatic scenes there until the
    // user resumes automatic switching.
    fun undoAutomaticScene(onDone: (Boolean) -> Unit = {}) {
        val activeHost = host
        if (applying || activeHost == null || !activeHost.isUiReady() ||
            state.manualOverride || state.appliedSceneKey == BASELINE_KEY
        ) {
            onDone(false)
            return
        }
        val undoneKey = state.appliedSceneKey
        val undoneName = sceneName(undoneKey)
        val now = System.currentTimeMillis()
        val baselineSceneId = state.manualBaselineSceneId?.takeIf { id ->
            cachedScenes.any { it.id == id }
        }
        if (baselineSceneId != null) {
            applying = true
            activeHost.applyAutomationScene(baselineSceneId) { ok ->
                applying = false
                if (!ok) {
                    logEvent(
                        AutomationEventType.FAILED, AutomationEventSource.SCENE,
                        sceneName(baselineSceneId), "Could not undo $undoneName"
                    )
                    onDone(false)
                    return@applyAutomationScene
                }
                state = state.copy(
                    manualOverride = true,
                    manualBaselineSnapshot = false,
                    effectiveSceneKey = baselineSceneId,
                    appliedSceneKey = baselineSceneId,
                    effectiveSinceMs = now
                )
                AutomationStore.saveState(app, state)
                logEvent(
                    AutomationEventType.APPLIED, AutomationEventSource.SCENE,
                    sceneName(baselineSceneId), "Undid automatic scene $undoneName"
                )
                val facts = lastFacts
                if (facts != null) {
                    evaluateWith(facts, "undo")
                } else {
                    host?.onAutomationChanged()
                    host?.onAutomationEffectiveChanged(baselineSceneId)
                }
                onDone(true)
            }
            return
        }
        val snapshot = baselineSession.snapshotToRestore()
        if (snapshot == null || SceneStateSnapshot.decode(snapshot) == null) {
            logEvent(
                AutomationEventType.FAILED, AutomationEventSource.SCENE,
                undoneName, "No baseline snapshot to undo"
            )
            onDone(false)
            return
        }
        applying = true
        activeHost.applyAutomationBaseline(snapshot) { ok ->
            applying = false
            if (!ok) {
                logEvent(
                    AutomationEventType.FAILED, AutomationEventSource.SCENE,
                    undoneName, "Could not undo automatic scene"
                )
                onDone(false)
                return@applyAutomationBaseline
            }
            baselineSession.restoreSucceeded()
            state = state.copy(
                manualOverride = true,
                manualBaselineSceneId = null,
                manualBaselineSnapshot = true,
                effectiveSceneKey = BASELINE_KEY,
                appliedSceneKey = BASELINE_KEY,
                effectiveSinceMs = now
            )
            AutomationStore.saveState(app, state)
            logEvent(
                AutomationEventType.APPLIED, AutomationEventSource.SCENE,
                "baseline", "Undid automatic scene $undoneName"
            )
            val facts = lastFacts
            if (facts != null) {
                evaluateWith(facts, "undo")
            } else {
                host?.onAutomationChanged()
                host?.onAutomationEffectiveChanged(BASELINE_KEY)
            }
            onDone(true)
        }
    }

    fun releaseManualOverride() {
        if (!state.manualOverride) return
        state = state.copy(manualOverride = false, manualBaselineSnapshot = false)
        AutomationStore.saveState(app, state)
        logEvent(AutomationEventType.EVALUATED, AutomationEventSource.SCENE, "Manual override", "Released; automatic arbitration resumed")
        val facts = lastFacts
        if (facts != null) {
            evaluateWith(facts, "manual-release")
        } else {
            // Settings can release the override before the launcher has
            // evaluated in this process: take one background snapshot.
            onAlarmOrBroadcast("manual-release")
        }
        host?.onAutomationChanged()
    }

    // ---- Context preview (Context Test) -----------------------------------

    fun setContextPreview(rule: ContextRule) {
        contextPreview = rule
        notifyContext(force = true)
    }

    fun clearContextPreview() {
        if (contextPreview == null) return
        contextPreview = null
        notifyContext(force = true)
    }

    private fun notifyContext(force: Boolean) {
        val activeHost = host ?: return
        val rule = contextPreview ?: state.contextWinnerId?.let { id ->
            ContextualDockStore.rules(app).firstOrNull { it.id == id }
        }
        if (!force && rule?.id == lastContextRuleId) return
        lastContextRuleId = rule?.id
        activeHost.onAutomationContextRule(rule)
    }

    // ---- History / wakeups -------------------------------------------------

    fun logEvent(type: AutomationEventType, source: AutomationEventSource, title: String, detail: String = "") {
        AutomationHistory.append(
            app, AutomationEvent(System.currentTimeMillis(), type, source, title, detail)
        )
    }

    private fun scheduleWake(nextMs: Long?) {
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            app,
            REQ_WAKE,
            Intent(app, AutomationReceiver::class.java).setAction(AutomationReceiver.ACTION_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (nextMs == null) {
            if (scheduledWakeAtMs != null) {
                am.cancel(pi)
                scheduledWakeAtMs = null
            }
            return
        }
        if (nextMs == scheduledWakeAtMs) return
        scheduledWakeAtMs = nextMs
        val delay = (nextMs - System.currentTimeMillis()).coerceAtLeast(1_000L)
        // Inexact on purpose: no SCHEDULE_EXACT_ALARM; near deadlines are
        // best-effort and re-evaluated on the next event or launcher resume.
        am.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + delay,
            pi
        )
    }

    // Called by AutomationReceiver on the main thread.
    fun onAlarmOrBroadcast(source: String, onComplete: () -> Unit = {}) {
        scheduledWakeAtMs = null
        scope.launch {
            try {
                val facts = withContext(Dispatchers.IO) { BackgroundFacts.collect(app, conditionSources()) }
                val scenes = withContext(Dispatchers.IO) {
                    runCatching { Scenes.decode(app.graph.preferences.snapshot().scenes) }.getOrDefault(emptyList())
                }
                onFacts(facts, source, scenes)
            } finally {
                onComplete()
            }
        }
    }

    private companion object {
        const val REQ_WAKE = 0x71B1
        val BACKGROUND_TRIGGER_SOURCES = setOf(
            "timer",
            "power connected",
            "power disconnected",
            "time changed",
            "timezone changed",
            "date changed",
            "Bluetooth audio changed",
            "Bluetooth headset changed"
        )
    }
}
