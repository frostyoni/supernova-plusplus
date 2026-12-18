@file:Suppress(
    "TooManyFunctions", "CyclomaticComplexMethod", "MaxLineLength", "ReturnCount",
    "MagicNumber", "UnusedPrivateProperty", "LongMethod", "ComplexCondition", "LargeClass"
)

package com.supernova.launcher.automation

import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.Scene
import com.supernova.launcher.data.SceneStateSnapshot
import com.supernova.launcher.data.SceneWallpapers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class BaselineUnavailableReason { MISSING, UNREADABLE, APPLIED_MISSING }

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
    fun applyAutomationBaseline(
        snapshotJson: String,
        appliedSnapshotJson: String?,
        onDone: (Boolean) -> Unit
    )
    // Restore an exact scoped snapshot without merging (scene-end undo).
    fun applyAutomationSnapshot(snapshotJson: String, onDone: (Boolean) -> Unit) {
        onDone(false)
    }
    fun onAutomationContextRule(rule: ContextRule?)
    fun onAutomationChanged()
    fun onAutomationEffectiveChanged(sceneKey: String)
    // An automatic scene finished applying and can be undone from Home.
    fun onAutomationSceneApplied(sceneId: String) {}
    // An automatic scene ended and the baseline was restored; the undo can
    // bring the scene back as a manual hold.
    fun onAutomationSceneEnded(sceneId: String) {}
    // The foreground monitor should re-plan its listeners/ticks from the
    // current scenes and rules (cold-start scene load included).
    fun onAutomationRulesChanged() {}
    // An automatic scene could not return to its baseline because the
    // snapshot was missing or unreadable; the current layout is kept.
    fun onAutomationBaselineUnavailable(reason: BaselineUnavailableReason) {}
    fun runAutomationMacro(macroId: String, origin: SceneApplySource)
}

class AutomationHub internal constructor(
    private val env: AutomationHubEnv,
    private val scope: CoroutineScope
) {
    constructor(app: SupernovaApp) : this(
        AndroidAutomationHubEnv(app),
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    )

    private var state: AutomationState = env.state()
    private var defaults: HysteresisDefaults = env.hysteresis()
    private var conditionGroups: List<ConditionGroup> = env.conditionGroups()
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
    private data class SceneEndUndo(val sceneId: String, val snapshotRaw: String)
    private var sceneEndUndo: SceneEndUndo? = null

    private val baselineSession = AutomationBaselineSession(object : AutomationBaselineSession.Store {
        override fun read(): String? = env.baselineSnapshot()
        override fun save(raw: String): Boolean = env.saveBaselineSnapshot(raw)
        override fun clear() = env.clearBaselineSnapshot()
    })

    init {
        env.discardLegacyBaseline()
        if (env.isAutomationEnabled()) {
            env.registerProcessReceiver(::onAlarmOrBroadcast)
        } else {
            // A master switch turned off in an earlier process may have left
            // an alarm behind; make sure nothing wakes this one.
            env.cancelWake()
        }
    }

    // Called after the Settings master switch changes. Turning off cancels
    // the scheduled wake, unregisters the process receiver and drops the
    // active context; turning on restores the receiver and evaluates fresh
    // facts so deadlines and background wakeups resume.
    fun onEnabledChanged() {
        if (env.isAutomationEnabled()) {
            env.registerProcessReceiver(::onAlarmOrBroadcast)
            defaults = env.hysteresis()
            state = env.state()
            conditionGroups = env.conditionGroups()
            lastFacts = null
            lastSceneDecision = null
            lastContextDecision = null
            lastContextRuleId = null
            val activeHost = host
            if (activeHost != null && activeHost.isUiReady()) {
                hostReadyNotified = false
                onHostReady()
            } else {
                onAlarmOrBroadcast("enabled")
            }
            host?.onAutomationRulesChanged()
            return
        }
        scheduledWakeAtMs = null
        env.cancelWake()
        env.unregisterProcessReceiver()
        contextPreview = null
        lastFacts = null
        notifyContext(force = true)
        host?.onAutomationRulesChanged()
        host?.onAutomationChanged()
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

    private fun sceneUsesWallpaper(sceneId: String): Boolean =
        cachedScenes.any { it.id == sceneId && !it.wallpaper.isNullOrBlank() }

    fun setScenes(scenes: List<Scene>) {
        val changed = scenes != cachedScenes
        cachedScenes = scenes
        if (!changed) return
        if (env.isAutomationEnabled()) lastFacts?.let { evaluateWith(it, "scenes") }
        host?.onAutomationRulesChanged()
    }

    fun reloadConfig() {
        defaults = env.hysteresis()
        state = env.state()
        conditionGroups = env.conditionGroups()
        if (env.isAutomationEnabled()) lastFacts?.let { evaluateWith(it, "rules") }
        host?.onAutomationRulesChanged()
    }

    fun conditionSources(): List<ContextCondition> {
        if (!env.isAutomationEnabled()) return emptyList()
        val groups = conditionGroups
        val contextConditions = if (env.isContextsEnabled()) {
            env.contextRules().filter { it.enabled }.flatMap {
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
        if (env.isAutomationEnabled() && host.isUiReady()) onHostReady()
    }

    fun detachHost(host: AutomationHost) {
        if (this.host === host) this.host = null
    }

    fun onHostReady() {
        if (!env.isAutomationEnabled()) return
        hostReadyNotified = true
        notifyContext(force = true)
        applyEffective()
        host?.onAutomationChanged()
    }

    fun onHostStateChanged() {
        if (!env.isAutomationEnabled()) return
        if (host?.isUiReady() == true && !hostReadyNotified) onHostReady()
        applyEffective()
        notifyContext(force = false)
        host?.onAutomationChanged()
    }

    // ---- Facts evaluation --------------------------------------------------

    fun onFacts(facts: ContextFacts, source: String, scenesOverride: List<Scene>? = null) {
        if (!env.isAutomationEnabled()) return
        val newScenes = host?.currentScenes() ?: scenesOverride
        val scenesChanged = newScenes != null && newScenes != cachedScenes
        if (newScenes != null) cachedScenes = newScenes
        val now = env.nowMs()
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
        if (!env.isAutomationEnabled()) return
        val previousScene = lastSceneDecision
        val previousContext = lastContextDecision
        val contextRules = if (env.isContextsEnabled()) {
            env.contextRules().filter { it.enabled }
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
        if (stateChanged) env.saveState(state)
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
                env.contextRules().firstOrNull { it.id == id }?.name?.ifBlank { id.take(8) } ?: id
            } ?: "none"
            logEvent(
                AutomationEventType.SELECTED, AutomationEventSource.CONTEXT, label,
                if (next.activeRuleId == null) "No active context" else "Context active"
            )
        }
    }

    // ---- Applying the effective scene -------------------------------------

    private fun applyEffective() {
        if (applying || !env.isAutomationEnabled()) return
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
                baselineSession.restoreSucceeded()
                resetToBaselineWithoutSnapshot(BaselineUnavailableReason.MISSING)
                return
            }
            if (SceneStateSnapshot.decode(snapshot) == null) {
                applying = false
                baselineSession.restoreSucceeded()
                if (state.appliedSceneKey == BASELINE_KEY) return
                resetToBaselineWithoutSnapshot(BaselineUnavailableReason.UNREADABLE)
                return
            }
            val appliedSnapshot = env.appliedSceneSnapshot()
            if (appliedSnapshot == null || SceneStateSnapshot.decode(appliedSnapshot) == null) {
                applying = false
                baselineSession.restoreSucceeded()
                if (state.appliedSceneKey == BASELINE_KEY) return
                resetToBaselineWithoutSnapshot(BaselineUnavailableReason.APPLIED_MISSING)
                return
            }
            val endingScene = state.appliedSceneKey
            scope.launch {
                val undoRaw = runCatching { env.captureSnapshot(SceneWallpapers.SCENE_END_UNDO_SLOT) }
                    .getOrNull()?.takeIf { saved -> SceneStateSnapshot.decode(saved) != null }
                val currentHost = host
                if (currentHost !== activeHost || !activeHost.isUiReady() ||
                    state.effectiveSceneKey != BASELINE_KEY ||
                    state.appliedSceneKey != endingScene || state.manualOverride
                ) {
                    applying = false
                    if (currentHost === activeHost && activeHost.isUiReady()) applyEffective()
                    return@launch
                }
                if (undoRaw != null) {
                    sceneEndUndo = SceneEndUndo(endingScene, undoRaw)
                } else {
                    clearSceneEndUndo()
                }
                activeHost.applyAutomationBaseline(snapshot, appliedSnapshot) { ok ->
                    if (ok) baselineSession.restoreSucceeded() else clearSceneEndUndo()
                    finishApply(target, ok)
                }
            }
            return
        }
        if (target != BASELINE_KEY && state.appliedSceneKey != BASELINE_KEY &&
            state.manualBaselineSceneId == null
        ) {
            // Scene -> scene: carry the edits made while the previous scene
            // was active into the baseline first, so the next scene's applied
            // snapshot does not record those user edits as its own changes.
            scope.launch {
                carryUserEditsIntoBaseline(target)
                val currentHost = host
                if (currentHost !== activeHost || !activeHost.isUiReady() ||
                    state.effectiveSceneKey != target || state.appliedSceneKey == target ||
                    state.appliedSceneKey == BASELINE_KEY || state.manualOverride ||
                    state.manualBaselineSceneId != null
                ) {
                    applying = false
                    if (currentHost === activeHost && activeHost.isUiReady()) applyEffective()
                    return@launch
                }
                activeHost.applyAutomationScene(target) { ok -> finishApply(target, ok) }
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
                    env.captureSnapshot(SceneWallpapers.AUTOMATION_BASELINE_SLOT)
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

    // Carry edits made during the active scene into the stored baseline
    // before another scene takes over. The baseline keeps its own scene
    // changes reverted, while changes made since the scene was applied win.
    @Suppress("ReturnCount")
    private suspend fun carryUserEditsIntoBaseline(target: String) {
        val baselineRaw = env.baselineSnapshot()
        if (baselineRaw.isNullOrBlank()) {
            logCarryForwardSkipped(target, "baseline snapshot was missing")
            return
        }
        val appliedRaw = env.appliedSceneSnapshot()
        if (appliedRaw.isNullOrBlank()) {
            logCarryForwardSkipped(target, "applied scene snapshot was missing")
            return
        }
        val currentRaw = runCatching { env.captureSnapshot(null) }.getOrNull()
        if (currentRaw.isNullOrBlank()) {
            logCarryForwardSkipped(target, "current snapshot could not be captured")
            return
        }
        val baseline = SceneStateSnapshot.decode(baselineRaw)
        if (baseline == null) {
            logCarryForwardSkipped(target, "baseline snapshot was unreadable")
            return
        }
        val applied = SceneStateSnapshot.decode(appliedRaw)
        if (applied == null) {
            logCarryForwardSkipped(target, "applied scene snapshot was unreadable")
            return
        }
        val current = SceneStateSnapshot.decode(currentRaw)
        if (current == null) {
            logCarryForwardSkipped(target, "current snapshot was unreadable")
            return
        }
        val carried = com.supernova.launcher.data.SceneStateMerge.merge(
            baseline, applied, current, current.prefs.scenes, restoreWallpaper = true
        )
        val resolved = com.supernova.launcher.data.SceneLayoutResolve.resolve(
            carried.model, baseline.model, applied.model, current.model,
            current.prefs.gridCols, current.prefs.gridRows,
            dockSlots = current.prefs.dockCount * current.prefs.dockPages.coerceAtLeast(1)
        )
        if (!env.saveBaselineSnapshot(SceneStateSnapshot.encode(carried.copy(model = resolved)))) {
            logCarryForwardSkipped(target, "carried baseline could not be saved")
        }
    }

    private fun logCarryForwardSkipped(target: String, reason: String) {
        logEvent(
            AutomationEventType.FAILED, AutomationEventSource.SCENE, "carry-forward",
            "$reason; ${sceneName(target)} applied without carrying edits"
        )
    }

    // The upgrade removed the old baseline, or the snapshot can no longer be
    // read. Keep the layout on screen, mark the state as baseline so a later
    // automatic scene captures a fresh snapshot, and tell the user once.
    private fun resetToBaselineWithoutSnapshot(reason: BaselineUnavailableReason) {
        clearSceneEndUndo()
        state = state.copy(
            appliedSceneKey = BASELINE_KEY,
            effectiveSceneKey = BASELINE_KEY
        )
        env.saveState(state)
        val detail = when (reason) {
            BaselineUnavailableReason.MISSING -> "No baseline snapshot to restore"
            BaselineUnavailableReason.UNREADABLE -> "Baseline snapshot was unreadable"
            BaselineUnavailableReason.APPLIED_MISSING -> "Applied scene snapshot was missing; kept current home"
        }
        logEvent(AutomationEventType.FAILED, AutomationEventSource.SCENE, "baseline", detail)
        host?.onAutomationBaselineUnavailable(reason)
        host?.onAutomationChanged()
    }

    private fun finishApply(target: String, ok: Boolean) {
        if (ok && target != BASELINE_KEY) {
            // Capture what the scene actually put on screen while its baseline
            // is still stored. Restoring the baseline later uses this as the
            // middle point of the merge, so edits made during the scene stay.
            scope.launch {
                val appliedRaw = runCatching {
                    if (sceneUsesWallpaper(target)) env.captureSnapshotFingerprint()
                    else env.captureSnapshot(null)
                }.getOrNull()
                if (!appliedRaw.isNullOrBlank()) env.saveAppliedSceneSnapshot(appliedRaw)
                completeApply(target, true)
            }
            return
        }
        completeApply(target, ok)
    }

    private fun completeApply(target: String, ok: Boolean) {
        applying = false
        val previousApplied = state.appliedSceneKey
        if (ok) {
            if (target != BASELINE_KEY) clearSceneEndUndo()
            state = state.copy(appliedSceneKey = target)
            env.saveState(state)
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
        if (ok && target == BASELINE_KEY && previousApplied != BASELINE_KEY &&
            sceneEndUndo?.sceneId == previousApplied
        ) {
            host?.onAutomationSceneEnded(previousApplied)
        }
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
        if (!env.isAutomationEnabled()) return
        // A manual scene becomes the new baseline; any implicit automatic
        // baseline snapshot belongs to the scene just left behind.
        clearSceneEndUndo()
        baselineSession.manualSceneApplied()
        state = state.withManualApply(sceneId, env.nowMs())
            .copy(appliedSceneKey = sceneId)
        env.saveState(state)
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
    fun undoAutomaticScene(
        expectedSceneId: String? = null,
        onDone: (Boolean) -> Unit = {}
    ) {
        val activeHost = host
        if (applying || activeHost == null || !activeHost.isUiReady() ||
            state.manualOverride || state.appliedSceneKey == BASELINE_KEY ||
            (expectedSceneId != null && state.appliedSceneKey != expectedSceneId)
        ) {
            onDone(false)
            return
        }
        val undoneKey = state.appliedSceneKey
        val undoneName = sceneName(undoneKey)
        val now = env.nowMs()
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
                env.saveState(state)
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
        val appliedSnapshot = env.appliedSceneSnapshot()
        if (snapshot == null || SceneStateSnapshot.decode(snapshot) == null ||
            appliedSnapshot == null || SceneStateSnapshot.decode(appliedSnapshot) == null
        ) {
            logEvent(
                AutomationEventType.FAILED, AutomationEventSource.SCENE,
                undoneName, "No complete baseline snapshot to undo"
            )
            onDone(false)
            return
        }
        applying = true
        activeHost.applyAutomationBaseline(snapshot, appliedSnapshot) { ok ->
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
            env.saveState(state)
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

    // Undo an automatic scene end: restore the exact snapshot saved before
    // the baseline restore, then hold the scene manually so it does not end
    // again on the next evaluation.
    fun undoAutomaticSceneEnd(sceneId: String, onDone: (Boolean) -> Unit = {}) {
        val activeHost = host
        val undo = sceneEndUndo?.takeIf { it.sceneId == sceneId }
        if (applying || activeHost == null || !activeHost.isUiReady() ||
            state.appliedSceneKey != BASELINE_KEY || state.effectiveSceneKey != BASELINE_KEY ||
            cachedScenes.none { it.id == sceneId } || state.manualOverride ||
            undo == null || SceneStateSnapshot.decode(undo.snapshotRaw) == null
        ) {
            onDone(false)
            return
        }
        sceneEndUndo = null
        applying = true
        activeHost.applyAutomationSnapshot(undo.snapshotRaw) { ok ->
            applying = false
            runCatching { env.clearSceneEndUndoSnapshot() }
            if (!ok) {
                logEvent(
                    AutomationEventType.FAILED, AutomationEventSource.SCENE,
                    sceneName(sceneId), "Could not undo scene end"
                )
                onDone(false)
                return@applyAutomationSnapshot
            }
            val now = env.nowMs()
            state = state.copy(
                manualOverride = true,
                manualBaselineSceneId = sceneId,
                manualBaselineSnapshot = false,
                effectiveSceneKey = sceneId,
                appliedSceneKey = sceneId,
                effectiveSinceMs = now
            )
            env.saveState(state)
            logEvent(
                AutomationEventType.APPLIED, AutomationEventSource.SCENE,
                sceneName(sceneId), "Undid scene end; restored saved screen"
            )
            val facts = lastFacts
            if (facts != null) {
                evaluateWith(facts, "undo-end")
            } else {
                host?.onAutomationChanged()
                host?.onAutomationEffectiveChanged(sceneId)
            }
            onDone(true)
        }
    }

    fun expireSceneEndUndo(sceneId: String) {
        if (sceneEndUndo?.sceneId != sceneId) return
        clearSceneEndUndo()
    }

    private fun clearSceneEndUndo() {
        if (sceneEndUndo == null) return
        sceneEndUndo = null
        runCatching { env.clearSceneEndUndoSnapshot() }
    }

    fun releaseManualOverride() {
        if (!state.manualOverride) return
        state = state.copy(manualOverride = false, manualBaselineSnapshot = false)
        env.saveState(state)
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
        val rule = contextPreview ?: if (!env.isAutomationEnabled()) {
            null
        } else {
            state.contextWinnerId?.let { id ->
                env.contextRules().firstOrNull { it.id == id }
            }
        }
        if (!force && rule?.id == lastContextRuleId) return
        lastContextRuleId = rule?.id
        activeHost.onAutomationContextRule(rule)
    }

    // ---- History / wakeups -------------------------------------------------

    fun logEvent(type: AutomationEventType, source: AutomationEventSource, title: String, detail: String = "") {
        env.appendEvent(AutomationEvent(env.nowMs(), type, source, title, detail))
    }

    private fun scheduleWake(nextMs: Long?) {
        if (!env.isAutomationEnabled()) {
            if (scheduledWakeAtMs != null) {
                env.cancelWake()
                scheduledWakeAtMs = null
            }
            return
        }
        if (nextMs == null) {
            if (scheduledWakeAtMs != null) {
                env.cancelWake()
                scheduledWakeAtMs = null
            }
            return
        }
        if (nextMs == scheduledWakeAtMs) return
        scheduledWakeAtMs = nextMs
        env.scheduleWake(nextMs)
    }

    // Called by AutomationReceiver on the main thread.
    fun onAlarmOrBroadcast(source: String, onComplete: () -> Unit = {}) {
        if (!env.isAutomationEnabled()) {
            scheduledWakeAtMs = null
            env.cancelWake()
            onComplete()
            return
        }
        scheduledWakeAtMs = null
        scope.launch {
            try {
                val facts = withContext(Dispatchers.IO) { env.backgroundFacts(conditionSources()) }
                val scenes = withContext(Dispatchers.IO) { env.storedScenes() }
                onFacts(facts, source, scenes)
            } finally {
                onComplete()
            }
        }
    }

    private companion object {
        val BACKGROUND_TRIGGER_SOURCES = setOf(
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
