@file:Suppress(
    "MagicNumber", "MaxLineLength", "ReturnCount", "CyclomaticComplexMethod", "LongMethod",
    "LongParameterList", "NestedBlockDepth", "ComplexCondition", "LoopWithTooManyJumpStatements"
)

package com.supernova.launcher.automation

import com.supernova.launcher.data.AudioOutput
import com.supernova.launcher.data.ChargerFacts
import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionNode
import com.supernova.launcher.data.ConditionNodeKind
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextMatcher
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.Scene
import kotlinx.serialization.Serializable

// A launcher automation decision is made from facts, persisted runtime state
// and configuration. Nothing in this file touches Android: the same inputs
// always produce the same decision, which is what makes diagnostics and
// regression tests possible without real Bluetooth devices or chargers.

const val BASELINE_KEY = "@baseline"

enum class SceneApplySource { MANUAL, AUTOMATION, TRIAL }

// ---- Runtime facts ---------------------------------------------------------

data class AutomationFacts(
    val outputs: List<AudioOutput> = emptyList(),
    val mediaPlaying: Boolean = false,
    val charger: ChargerFacts? = null,
    val charging: ChargingCondition? = null,
    val calendarKeywords: Set<String> = emptySet(),
    val minute: Int = 0,
    val day: Int = 1,
    // Local calendar date key (yyyyMMdd); 0 lets tests fall back to [day].
    val dateKey: Int = 0,
    val nowMs: Long = 0L,
    // Launcher-originated launches during the current clock hour, by app.
    // Used by the HOURLY_USAGE condition; never Android Usage Access.
    val launchCounts: Map<String, Int> = emptyMap(),
    // False for a background snapshot that could not observe media sessions.
    val mediaKnown: Boolean = true
) {
    fun toContextFacts(): ContextFacts = ContextFacts(
        outputs = outputs,
        mediaPlaying = mediaPlaying,
        charger = charger,
        calendarKeywords = calendarKeywords,
        minute = minute,
        day = day,
        charging = charging,
        dateKey = dateKey,
        launchCounts = launchCounts,
        mediaKnown = mediaKnown
    )
}

// ---- Hysteresis settings ---------------------------------------------------

enum class HysteresisGroup { BLUETOOTH, CHARGING, OTHER }

@Serializable
data class HysteresisDelays(
    val entryMs: Long = 0L,
    val exitMs: Long = 0L
)

@Serializable
data class HysteresisDefaults(
    val bluetooth: HysteresisDelays = HysteresisDelays(),
    val charging: HysteresisDelays = HysteresisDelays(),
    val other: HysteresisDelays = HysteresisDelays()
) {
    fun forTrigger(trigger: ContextTrigger): HysteresisDelays = when (trigger) {
        ContextTrigger.BLUETOOTH_AUDIO, ContextTrigger.AUDIO_DEVICE -> bluetooth
        ContextTrigger.CHARGING_CABLE, ContextTrigger.CHARGING_WIRELESS,
        ContextTrigger.CHARGING_FAST, ContextTrigger.CHARGING_SLOW,
        ContextTrigger.CHARGING_ANY, ContextTrigger.CHARGING_FULL,
        ContextTrigger.NOT_CHARGING -> charging
        else -> other
    }

    fun group(trigger: ContextTrigger): HysteresisGroup = when (trigger) {
        ContextTrigger.BLUETOOTH_AUDIO, ContextTrigger.AUDIO_DEVICE -> HysteresisGroup.BLUETOOTH
        ContextTrigger.CHARGING_CABLE, ContextTrigger.CHARGING_WIRELESS,
        ContextTrigger.CHARGING_FAST, ContextTrigger.CHARGING_SLOW,
        ContextTrigger.CHARGING_ANY, ContextTrigger.CHARGING_FULL,
        ContextTrigger.NOT_CHARGING -> HysteresisGroup.CHARGING
        else -> HysteresisGroup.OTHER
    }
}

// ---- Persisted runtime state (local only, never in backups) ----------------

@Serializable
data class HysteresisState(
    val raw: Boolean = false,
    val stable: Boolean = false,
    val changedAtMs: Long = 0L
)

@Serializable
data class SceneRuntimeState(
    // Calendar date key of the scheduled occurrence currently latched; 0 =
    // not latched. A latch survives day rollover until exit/expiry or a newer
    // scheduled firing wins arbitration.
    val scheduledDateKey: Int = 0,
    val scheduledAtMs: Long = 0L,
    // Occurrence dismissed by exit/expiry, so it does not re-latch in the
    // same occurrence; the next day's occurrence is a different key.
    val dismissedDateKey: Int = 0,
    // Start of the current continuous qualification for a condition-only
    // scene, used for optional expiration.
    val qualifyingSinceMs: Long = 0L,
    val expired: Boolean = false
)

@Serializable
data class AutomationState(
    val hysteresis: Map<String, HysteresisState> = emptyMap(),
    val scenes: Map<String, SceneRuntimeState> = emptyMap(),
    val manualBaselineSceneId: String? = null,
    val manualOverride: Boolean = false,
    // True when a manual override protects the implicit baseline snapshot
    // rather than a scene (for example after undoing an automatic scene).
    val manualBaselineSnapshot: Boolean = false,
    val effectiveSceneKey: String = BASELINE_KEY,
    // What is actually on screen right now (scene id or BASELINE_KEY), so a
    // background decision is applied when the launcher resumes.
    val appliedSceneKey: String = BASELINE_KEY,
    val effectiveSinceMs: Long = 0L,
    val contextWinnerId: String? = null
) {
    fun withManualApply(sceneId: String, nowMs: Long): AutomationState = copy(
        manualBaselineSceneId = sceneId,
        manualOverride = true,
        manualBaselineSnapshot = false,
        effectiveSceneKey = sceneId,
        effectiveSinceMs = nowMs
    )

    fun withManualOverrideReleased(): AutomationState =
        copy(manualOverride = false, manualBaselineSnapshot = false)
}

// ---- Rules -----------------------------------------------------------------

data class SceneRule(
    val id: String,
    val name: String,
    val priority: Int = 0,
    val enabled: Boolean = true,
    val scheduleMinute: Int? = null,
    val days: Set<Int> = emptySet(),
    val activation: List<ContextCondition> = emptyList(),
    val deactivation: List<ContextCondition> = emptyList(),
    val activationTree: ConditionNode? = null,
    val deactivationTree: ConditionNode? = null,
    val expiresAfterMs: Long? = null,
    val minDurationMs: Long = 0L,
    val activateMacroId: String? = null,
    val deactivateMacroId: String? = null,
    val orderIndex: Int = 0
) {
    companion object {
        fun fromScene(scene: Scene, orderIndex: Int): SceneRule {
            val activationRoot = ConditionTrees.sceneActivationRoot(scene)
            val deactivationRoot = ConditionTrees.sceneDeactivationRoot(scene)
            return SceneRule(
                id = scene.id,
                name = scene.name,
                priority = scene.priority,
                scheduleMinute = scene.triggerMinute,
                days = scene.days,
                activation = ConditionTrees.collectConditions(activationRoot),
                deactivation = ConditionTrees.collectConditions(deactivationRoot),
                activationTree = activationRoot,
                deactivationTree = deactivationRoot,
                expiresAfterMs = scene.expiresAfterMinutes?.takeIf { it > 0 }?.times(MINUTE_MS),
                minDurationMs = scene.minDurationMinutes?.takeIf { it > 0 }?.times(MINUTE_MS) ?: 0L,
                activateMacroId = scene.activateMacroId?.takeIf { it.isNotBlank() },
                deactivateMacroId = scene.deactivateMacroId?.takeIf { it.isNotBlank() },
                orderIndex = orderIndex
            )
        }

        private const val MINUTE_MS = 60_000L
    }
}

// ---- Decision / explanation shapes -----------------------------------------

data class ConditionResult(
    val condition: ContextCondition,
    val raw: Boolean,
    val stable: Boolean,
    val entryDelayMs: Long,
    val exitDelayMs: Long,
    val pendingUntilMs: Long?,
    // True when a background snapshot could not observe this condition and
    // the last known state was kept instead.
    val unknown: Boolean = false,
    // False when the result rests on an assumed default rather than a known
    // fact (for example media in a background snapshot with no prior state).
    val certain: Boolean = true,
    val leafId: String = ""
)

// Evaluated expression tree, kept beside the flattened leaf results for
// diagnostics that need to show which side of an OR/NOT matched.
data class EvaluatedCondition(
    val kind: ConditionNodeKind,
    val id: String,
    val stable: Boolean,
    val raw: Boolean,
    val unknown: Boolean = false,
    val certain: Boolean = true,
    val pendingUntilMs: Long? = null,
    val leaf: ConditionResult? = null,
    val children: List<EvaluatedCondition> = emptyList(),
    val groupId: String? = null,
    val groupName: String? = null,
    val missingGroup: Boolean = false,
    val truncated: Boolean = false
) {
    fun leaves(): List<ConditionResult> = buildList {
        fun walk(node: EvaluatedCondition) {
            if (node.leaf != null) {
                add(node.leaf)
            } else {
                node.children.forEach(::walk)
            }
        }
        walk(this@EvaluatedCondition)
    }
}

enum class SceneInactiveReason {
    DISABLED,
    MANUAL_ONLY,
    CONDITIONS_NOT_MET,
    DEACTIVATED,
    EXPIRED,
    SCHEDULE_NOT_REACHED,
    SCHEDULE_DISMISSED
}

enum class SuppressionReason {
    LOWER_PRIORITY,
    MANUAL_OVERRIDE,
    MIN_DURATION
}

data class SceneStatus(
    val sceneId: String,
    val name: String,
    val priority: Int,
    val enabled: Boolean,
    val scheduled: Boolean,
    val scheduledFired: Boolean,
    val activation: List<ConditionResult>,
    val deactivation: List<ConditionResult>,
    val qualified: Boolean,
    val activationTree: EvaluatedCondition? = null,
    val deactivationTree: EvaluatedCondition? = null,
    val inactiveReason: SceneInactiveReason? = null,
    val expiredAtMs: Long? = null,
    val suppressedBy: String? = null,
    val suppressionReason: SuppressionReason? = null,
    val nextEvaluationMs: Long? = null
)

data class SceneDecision(
    val effectiveKey: String,
    val automaticWinnerId: String?,
    val manualOverride: Boolean,
    val manualBaselineSceneId: String?,
    val scenes: List<SceneStatus>,
    val nextEvaluationMs: Long?,
    val changed: Boolean
)

data class SceneEvaluation(
    val decision: SceneDecision,
    val state: AutomationState
)

data class ContextStatus(
    val ruleId: String,
    val name: String,
    val enabled: Boolean,
    val conditions: List<ConditionResult>,
    val qualified: Boolean,
    val conditionTree: EvaluatedCondition? = null,
    val suppressedByRuleId: String? = null
)

data class ContextDecision(
    val activeRuleId: String?,
    val statuses: List<ContextStatus>,
    val nextEvaluationMs: Long?,
    val changed: Boolean
)

data class ContextEvaluation(
    val decision: ContextDecision,
    val state: AutomationState
)

// ---- Shared condition evaluator -------------------------------------------

private class ConditionEvaluator(
    private val facts: AutomationFacts,
    private val defaults: HysteresisDefaults,
    private val hysteresis: MutableMap<String, HysteresisState>,
    private val usedKeys: MutableSet<String>
) {
    private val contextFacts = facts.toContextFacts()
    private val leafOrdinals = mutableMapOf<String, Int>()

    fun evaluateNode(
        node: ConditionNode,
        scope: String,
        groups: Map<String, ConditionGroup>,
        depth: Int = 0,
        visiting: Set<String> = emptySet()
    ): EvaluatedCondition {
        return when (node.kind) {
            ConditionNodeKind.LEAF -> {
                val condition = node.condition
                if (condition == null) {
                    EvaluatedCondition(ConditionNodeKind.LEAF, node.id, false, false, certain = false)
                } else {
                    val result = evaluate(scope, node.id.ifBlank { "leaf" }, condition)
                    EvaluatedCondition(
                        kind = ConditionNodeKind.LEAF,
                        id = node.id,
                        stable = result.stable,
                        raw = result.raw,
                        unknown = result.unknown,
                        certain = result.certain,
                        pendingUntilMs = result.pendingUntilMs,
                        leaf = result
                    )
                }
            }
            ConditionNodeKind.AND, ConditionNodeKind.OR -> {
                if (depth >= ConditionTrees.MAX_EVAL_DEPTH) {
                    EvaluatedCondition(
                        node.kind, node.id, stable = false, raw = false,
                        unknown = true, certain = false, truncated = true
                    )
                } else {
                    val kids = node.children.map { child ->
                        evaluateNode(child, scope, groups, depth + 1, visiting)
                    }
                    val all = node.kind == ConditionNodeKind.AND
                    val stable = if (all) kids.all { it.stable } else kids.any { it.stable }
                    val certain = if (kids.all { it.certain }) {
                        true
                    } else if (all) {
                        kids.any { it.certain && !it.stable }
                    } else {
                        kids.any { it.certain && it.stable }
                    }
                    EvaluatedCondition(
                        kind = node.kind,
                        id = node.id,
                        stable = stable,
                        raw = if (all) kids.all { it.raw } else kids.any { it.raw },
                        unknown = kids.any { it.unknown },
                        certain = certain,
                        pendingUntilMs = kids.mapNotNull { it.pendingUntilMs }.minOrNull(),
                        children = kids
                    )
                }
            }
            ConditionNodeKind.NOT -> {
                val child = node.children.firstOrNull()?.let {
                    evaluateNode(it, scope, groups, depth + 1, visiting)
                }
                val broken = child == null || child.missingGroup || child.truncated
                val usable = if (broken) null else child.takeIf { it.certain }
                EvaluatedCondition(
                    kind = ConditionNodeKind.NOT,
                    id = node.id,
                    stable = usable?.let { !it.stable } ?: false,
                    raw = usable?.let { !it.raw } ?: false,
                    unknown = child?.unknown == true || broken,
                    certain = usable != null,
                    pendingUntilMs = child?.pendingUntilMs,
                    children = listOfNotNull(child)
                )
            }
            ConditionNodeKind.GROUP -> {
                val group = groups[node.groupId]
                if (group == null) {
                    EvaluatedCondition(
                        kind = ConditionNodeKind.GROUP,
                        id = node.id,
                        stable = false,
                        raw = false,
                        unknown = true,
                        certain = false,
                        groupId = node.groupId,
                        missingGroup = true
                    )
                } else if (depth >= ConditionTrees.MAX_EVAL_DEPTH || node.groupId in visiting) {
                    EvaluatedCondition(
                        kind = ConditionNodeKind.GROUP,
                        id = node.id,
                        stable = false,
                        raw = false,
                        unknown = true,
                        certain = false,
                        groupId = node.groupId,
                        groupName = group.name,
                        truncated = true
                    )
                } else {
                    val child = evaluateNode(
                        group.root,
                        scope,
                        groups,
                        depth + 1,
                        visiting + group.id
                    )
                    EvaluatedCondition(
                        kind = ConditionNodeKind.GROUP,
                        id = node.id,
                        stable = child.stable,
                        raw = child.raw,
                        unknown = child.unknown,
                        certain = child.certain,
                        pendingUntilMs = child.pendingUntilMs,
                        children = listOf(child),
                        groupId = group.id,
                        groupName = group.name
                    )
                }
            }
        }
    }

    fun evaluate(scope: String, leafId: String, condition: ContextCondition): ConditionResult {
        // Key hysteresis by rule scope + condition content + occurrence order,
        // never by node IDs or tree paths: text round-trips, ID churn and
        // sibling reordering must not restart entry/exit delays.
        val base = "$scope:${condition.hashCode()}"
        val ordinal = leafOrdinals.merge(base, 1, Int::plus) ?: 1
        val key = "$base:$ordinal"
        usedKeys += key
        val delays = defaults.forTrigger(condition.trigger)
        val entry = condition.entryDelayMs ?: delays.entryMs
        val exit = condition.exitDelayMs ?: delays.exitMs
        val now = facts.nowMs
        val previous = hysteresis[key]
        // Background wakeups cannot read media sessions. Keep the last known
        // state instead of feeding a false "not playing" into hysteresis;
        // the next foreground evaluation sees the real value.
        if (!facts.mediaKnown && condition.trigger == ContextTrigger.MEDIA_PLAYING) {
            return ConditionResult(
                condition = condition,
                raw = previous?.raw ?: false,
                stable = previous?.stable ?: false,
                entryDelayMs = entry,
                exitDelayMs = exit,
                pendingUntilMs = null,
                unknown = true,
                certain = previous != null,
                leafId = leafId
            )
        }
        val raw = ContextMatcher.matchesCondition(condition, contextFacts)
        val next = when {
            previous == null -> HysteresisState(
                raw = raw,
                stable = if (raw) entry <= 0L else false,
                changedAtMs = now
            )
            previous.raw != raw -> HysteresisState(
                raw = raw,
                stable = when {
                    raw && entry <= 0L -> true
                    !raw && exit <= 0L -> false
                    else -> previous.stable
                },
                changedAtMs = now
            )
            previous.stable == raw -> previous
            else -> {
                val delay = if (raw) entry else exit
                val readyAt = previous.changedAtMs + delay
                if (delay <= 0L || now >= readyAt) previous.copy(stable = raw) else previous
            }
        }
        hysteresis[key] = next
        val pending = if (next.stable != next.raw) {
            next.changedAtMs + (if (next.raw) entry else exit)
        } else {
            null
        }
        return ConditionResult(
            condition = condition,
            raw = next.raw,
            stable = next.stable,
            entryDelayMs = entry,
            exitDelayMs = exit,
            pendingUntilMs = pending?.takeIf { it > now },
            leafId = leafId
        )
    }
}

object AutomationEngine {

    private const val SCENE_PREFIX = "scene:"
    private const val CONTEXT_PREFIX = "ctx:"
    private const val DAY_MINUTES = 24 * 60
    private const val MINUTE_MS = 60_000L

    fun sceneRules(scenes: List<Scene>): List<SceneRule> =
        scenes.mapIndexed { index, scene -> SceneRule.fromScene(scene, index) }

    fun evaluateScenes(
        rules: List<SceneRule>,
        facts: AutomationFacts,
        defaults: HysteresisDefaults = HysteresisDefaults(),
        previous: AutomationState = AutomationState(),
        groups: List<ConditionGroup> = emptyList()
    ): SceneEvaluation {
        val now = facts.nowMs
        val hysteresis = previous.hysteresis.toMutableMap()
        val usedKeys = mutableSetOf<String>()
        val evaluator = ConditionEvaluator(facts, defaults, hysteresis, usedKeys)
        val groupMap = groups.associateBy { it.id }
        val sceneStates = previous.scenes.toMutableMap()
        val examined = ArrayList<Examined>(rules.size)
        val pending = ArrayList<Long>()

        // A manual baseline that vanished (scene deleted) is no baseline.
        val baselineId = previous.manualBaselineSceneId?.takeIf { id -> rules.any { it.id == id } }
        for (rule in rules) {
            val activationRoot = rule.activationTree
                ?: ConditionTrees.fromConditions(rule.activation, ConditionNodeKind.AND)
            val deactivationRoot = rule.deactivationTree
                ?: ConditionTrees.fromConditions(rule.deactivation, ConditionNodeKind.OR)
            val activationEval = evaluator.evaluateNode(
                activationRoot, "${SCENE_PREFIX}${rule.id}:act", groupMap
            )
            val deactivationEval = evaluator.evaluateNode(
                deactivationRoot, "${SCENE_PREFIX}${rule.id}:exit", groupMap
            )
            val activation = activationEval.leaves()
            val deactivation = deactivationEval.leaves()
            activation.mapNotNullTo(pending) { it.pendingUntilMs }
            deactivation.mapNotNullTo(pending) { it.pendingUntilMs }
            (activation + deactivation).forEach { cond ->
                nextConditionBoundaryWake(cond.condition, facts)?.let { if (it > now) pending += it }
            }
            val allActive = activationEval.stable
            val anyExit = deactivationEval.stable
            val hasActivation = activation.isNotEmpty() || ConditionTrees.containsGroupRef(activationRoot)
            var rt = sceneStates[rule.id] ?: SceneRuntimeState()
            var qualified = false
            var inactive: SceneInactiveReason? = null
            var expiredAt: Long? = null
            var scheduledFired = false

            if (!rule.enabled) {
                inactive = SceneInactiveReason.DISABLED
            } else if (rule.scheduleMinute != null) {
                // A scheduled scene latches when its minute arrives on a
                // selected day. The latch persists across day rollover until
                // exit, expiry, or a newer scheduled/priority winner; each
                // day's occurrence refreshes the latch / expiry clock.
                val dateKey = facts.dateKey.takeIf { it != 0 } ?: facts.day
                val allowedDay = rule.days.isEmpty() || facts.day in rule.days
                val reached = allowedDay && facts.minute >= rule.scheduleMinute
                var latched = rt.scheduledDateKey != 0
                val newOccurrence = reached && rt.scheduledDateKey != dateKey &&
                    rt.dismissedDateKey != dateKey
                if (newOccurrence && allActive) {
                    rt = rt.copy(
                        scheduledDateKey = dateKey,
                        scheduledAtMs = now,
                        qualifyingSinceMs = now
                    )
                    latched = true
                } else if (!latched) {
                    inactive = when {
                        rt.dismissedDateKey == dateKey -> SceneInactiveReason.SCHEDULE_DISMISSED
                        !reached -> SceneInactiveReason.SCHEDULE_NOT_REACHED
                        else -> SceneInactiveReason.CONDITIONS_NOT_MET
                    }
                }
                val expiresAt = rule.expiresAfterMs?.takeIf { it > 0L }?.let { rt.scheduledAtMs + it }
                if (latched) {
                    scheduledFired = true
                    when {
                        anyExit -> {
                            rt = rt.copy(
                                dismissedDateKey = rt.scheduledDateKey,
                                scheduledDateKey = 0,
                                scheduledAtMs = 0L
                            )
                            inactive = SceneInactiveReason.DEACTIVATED
                        }
                        expiresAt != null && now >= expiresAt -> {
                            rt = rt.copy(
                                dismissedDateKey = rt.scheduledDateKey,
                                scheduledDateKey = 0,
                                scheduledAtMs = 0L
                            )
                            inactive = SceneInactiveReason.EXPIRED
                            expiredAt = expiresAt
                        }
                        else -> {
                            qualified = true
                            if (expiresAt != null) pending += expiresAt
                        }
                    }
                }
                nextScheduleWake(rule, facts)?.let { if (it > now) pending += it }
            } else {
                // Manual-only scenes (no schedule and no activation
                // conditions) never qualify automatically; applying them is
                // a user action. Condition-only scenes qualify while every
                // activation condition is stable true.
                if (!hasActivation) {
                    rt = rt.copy(qualifyingSinceMs = 0L, expired = false)
                    inactive = SceneInactiveReason.MANUAL_ONLY
                } else if (!allActive) {
                    rt = rt.copy(qualifyingSinceMs = 0L, expired = false)
                    inactive = SceneInactiveReason.CONDITIONS_NOT_MET
                } else if (anyExit) {
                    rt = rt.copy(qualifyingSinceMs = 0L, expired = false)
                    inactive = SceneInactiveReason.DEACTIVATED
                } else {
                    val since = rt.qualifyingSinceMs.takeIf { it > 0L } ?: now
                    val expiresAt = rule.expiresAfterMs?.takeIf { it > 0L }?.let { since + it }
                    when {
                        rt.expired -> {
                            rt = rt.copy(qualifyingSinceMs = since)
                            inactive = SceneInactiveReason.EXPIRED
                            expiredAt = expiresAt
                        }
                        expiresAt != null && now >= expiresAt -> {
                            rt = rt.copy(qualifyingSinceMs = since, expired = true)
                            inactive = SceneInactiveReason.EXPIRED
                            expiredAt = expiresAt
                        }
                        else -> {
                            rt = rt.copy(qualifyingSinceMs = since)
                            qualified = true
                            if (expiresAt != null) pending += expiresAt
                        }
                    }
                }
            }
            sceneStates[rule.id] = rt
            examined += Examined(
                rule = rule,
                activation = activation,
                deactivation = deactivation,
                activationTree = activationEval,
                deactivationTree = deactivationEval,
                scheduledFired = scheduledFired,
                qualified = qualified,
                inactive = inactive,
                expiredAt = expiredAt,
                activatedAtMs = if (rule.scheduleMinute != null) rt.scheduledAtMs else 0L
            )
        }

        val candidates = examined.filter { it.qualified }
        val winner = candidates.sortedWith(SCENE_ORDER).firstOrNull()
        // A deleted manual baseline cannot keep the override stuck on an
        // empty scene: drop the override and resume automatic arbitration.
        // A baseline-snapshot override (after Undo) has no scene id and is
        // still valid.
        val snapshotOverride = previous.manualOverride && previous.manualBaselineSnapshot
        val overrideActive = previous.manualOverride && (snapshotOverride || baselineId != null)
        var effectiveKey = when {
            overrideActive -> baselineId ?: BASELINE_KEY
            else -> winner?.rule?.id ?: baselineId ?: BASELINE_KEY
        }
        var heldByMin: String? = null
        if (!overrideActive && previous.effectiveSceneKey != BASELINE_KEY &&
            previous.effectiveSceneKey != effectiveKey
        ) {
            val prevRule = rules.firstOrNull { it.id == previous.effectiveSceneKey }
            val prevCandidate = candidates.firstOrNull { it.rule.id == previous.effectiveSceneKey }
            if (prevRule != null && prevCandidate != null &&
                prevRule.minDurationMs > 0L &&
                now - previous.effectiveSinceMs < prevRule.minDurationMs
            ) {
                effectiveKey = prevRule.id
                heldByMin = prevRule.id
                pending += previous.effectiveSinceMs + prevRule.minDurationMs
            }
        }
        if (heldByMin != null) {
            // The held scene stays effective; its own expiry still applies
            // next evaluation, while the pending switch waits for the hold.
        }
        val statuses = examined.map { item ->
            val rule = item.rule
            val suppressedBy: String?
            val suppression: SuppressionReason?
            when {
                !item.qualified -> {
                    suppressedBy = null
                    suppression = null
                }
                rule.id == effectiveKey -> {
                    suppressedBy = null
                    suppression = null
                }
                overrideActive -> {
                    suppressedBy = effectiveKey
                    suppression = SuppressionReason.MANUAL_OVERRIDE
                }
                heldByMin != null -> {
                    suppressedBy = effectiveKey
                    suppression = if (winner?.rule?.id == rule.id) {
                        SuppressionReason.MIN_DURATION
                    } else {
                        SuppressionReason.LOWER_PRIORITY
                    }
                }
                else -> {
                    suppressedBy = winner?.rule?.id
                    suppression = SuppressionReason.LOWER_PRIORITY
                }
            }
            SceneStatus(
                sceneId = rule.id,
                name = rule.name,
                priority = rule.priority,
                enabled = rule.enabled,
                scheduled = rule.scheduleMinute != null,
                scheduledFired = item.scheduledFired,
                activation = item.activation,
                deactivation = item.deactivation,
                qualified = item.qualified,
                activationTree = item.activationTree,
                deactivationTree = item.deactivationTree,
                inactiveReason = item.inactive,
                expiredAtMs = item.expiredAt,
                suppressedBy = suppressedBy,
                suppressionReason = suppression,
                nextEvaluationMs = listOfNotNull(
                    item.activationTree.pendingUntilMs,
                    item.deactivationTree.pendingUntilMs
                ).minOrNull()
            )
        }
        val nextEvaluation = pending.filter { it > now }.minOrNull()
        val changed = effectiveKey != previous.effectiveSceneKey
        val effectiveSince = if (changed) now else previous.effectiveSinceMs
        val cleanHysteresis = hysteresis.filterKeys { it in usedKeys || it.startsWith(CONTEXT_PREFIX) }
        val decision = SceneDecision(
            effectiveKey = effectiveKey,
            automaticWinnerId = winner?.rule?.id,
            manualOverride = overrideActive,
            manualBaselineSceneId = baselineId,
            scenes = statuses,
            nextEvaluationMs = nextEvaluation,
            changed = changed
        )
        val state = previous.copy(
            hysteresis = cleanHysteresis,
            scenes = sceneStates.filterKeys { id -> rules.any { it.id == id } },
            manualBaselineSceneId = baselineId,
            manualOverride = overrideActive,
            manualBaselineSnapshot = overrideActive && snapshotOverride,
            effectiveSceneKey = effectiveKey,
            effectiveSinceMs = effectiveSince
        )
        return SceneEvaluation(decision, state)
    }

    fun evaluateContexts(
        rules: List<ContextRule>,
        facts: AutomationFacts,
        defaults: HysteresisDefaults = HysteresisDefaults(),
        previous: AutomationState = AutomationState(),
        groups: List<ConditionGroup> = emptyList()
    ): ContextEvaluation {
        val hysteresis = previous.hysteresis.toMutableMap()
        val usedKeys = mutableSetOf<String>()
        val evaluator = ConditionEvaluator(facts, defaults, hysteresis, usedKeys)
        val groupMap = groups.associateBy { it.id }
        val statuses = ArrayList<ContextStatus>(rules.size)
        val pending = ArrayList<Long>()
        for (rule in rules) {
            val root = ConditionTrees.contextRoot(rule)
            val evaluated = evaluator.evaluateNode(root, "${CONTEXT_PREFIX}${rule.id}:cond", groupMap)
            val conditions = evaluated.leaves()
            conditions.mapNotNullTo(pending) { it.pendingUntilMs }
            conditions.forEach { cond ->
                nextConditionBoundaryWake(cond.condition, facts)?.let { if (it > facts.nowMs) pending += it }
            }
            statuses += ContextStatus(
                ruleId = rule.id,
                name = rule.name,
                enabled = rule.enabled,
                conditions = conditions,
                qualified = rule.enabled && evaluated.stable,
                conditionTree = evaluated
            )
        }
        val winner = statuses.firstOrNull { it.qualified }
        val explained = statuses.map { status ->
            if (status.qualified && status.ruleId != winner?.ruleId) {
                status.copy(suppressedByRuleId = winner?.ruleId)
            } else {
                status
            }
        }
        val now = facts.nowMs
        val cleanHysteresis = hysteresis.filterKeys { it in usedKeys || it.startsWith(SCENE_PREFIX) }
        val decision = ContextDecision(
            activeRuleId = winner?.ruleId,
            statuses = explained,
            nextEvaluationMs = pending.filter { it > now }.minOrNull(),
            changed = winner?.ruleId != previous.contextWinnerId
        )
        val state = previous.copy(
            hysteresis = cleanHysteresis,
            contextWinnerId = winner?.ruleId
        )
        return ContextEvaluation(decision, state)
    }

    // Priority desc, then most specific activation (more conditions), then
    // most recently fired scheduled occurrence (so the later scheduled scene
    // wins when priorities tie), then user list order, then id: deterministic
    // and visible in the Why? panel.
    private val SCENE_ORDER: Comparator<Examined> =
        compareByDescending<Examined> { it.rule.priority }
            .thenByDescending { it.activation.size }
            .thenByDescending { it.activatedAtMs }
            .thenBy { it.rule.orderIndex }
            .thenBy { it.rule.id }

    private class Examined(
        val rule: SceneRule,
        val activation: List<ConditionResult>,
        val deactivation: List<ConditionResult>,
        val activationTree: EvaluatedCondition,
        val deactivationTree: EvaluatedCondition,
        val scheduledFired: Boolean,
        val qualified: Boolean,
        val inactive: SceneInactiveReason?,
        val expiredAt: Long?,
        val activatedAtMs: Long
    )

    // Next boundary of a condition whose truth changes with the clock: a
    // time window's From/Until or the next clock hour for HOURLY_USAGE, so an
    // inexact background alarm can evaluate it without continuous polling.
    private fun nextConditionBoundaryWake(condition: ContextCondition, facts: AutomationFacts): Long? {
        val minuteOfDay = facts.minute.coerceIn(0, DAY_MINUTES - 1)
        fun nextMidnight(): Long =
            facts.nowMs + (DAY_MINUTES - minuteOfDay).toLong() * MINUTE_MS
        if (condition.trigger == ContextTrigger.HOURLY_USAGE) {
            val minutesToNextHour = (60 - (minuteOfDay % 60)).coerceAtLeast(1)
            return facts.nowMs + minutesToNextHour * MINUTE_MS
        }
        // A calendar keyword means today's events, so the next date boundary
        // needs a wake even though nothing else about it is time-based.
        if (condition.trigger == ContextTrigger.CALENDAR_KEYWORD) return nextMidnight()
        if (condition.trigger != ContextTrigger.TIME_WINDOW) return null
        val from = condition.fromMinute.coerceIn(0, DAY_MINUTES - 1)
        val until = condition.toMinute.coerceIn(0, DAY_MINUTES - 1)
        if (from == until) {
            // All-day windows only change at midnight when limited to days.
            return if (condition.days.isNotEmpty() && condition.days.size < 7) nextMidnight() else null
        }
        var best: Long? = null
        fun consider(deltaMinutes: Int): Unit {
            if (deltaMinutes <= 0) return
            val at = facts.nowMs + deltaMinutes * MINUTE_MS
            if (best == null || at < best!!) best = at
        }
        val wraps = from > until
        for (offset in 0..7) {
            val isoDay = ((facts.day - 1 + offset).mod(7)) + 1
            if (condition.days.isNotEmpty() && isoDay !in condition.days) continue
            consider(offset * DAY_MINUTES + from - facts.minute)
            val endOffset = offset + if (wraps) 1 else 0
            consider(endOffset * DAY_MINUTES + until - facts.minute)
        }
        return best
    }

    // Wall-clock estimate of the next scheduled activation, used only to arm
    // a best-effort wakeup and to show "Next evaluation" in diagnostics.
    private fun nextScheduleWake(rule: SceneRule, facts: AutomationFacts): Long? {
        val trigger = rule.scheduleMinute ?: return null
        if (trigger !in 0 until DAY_MINUTES) return null
        for (offset in 0..7) {
            val isoDay = ((facts.day - 1 + offset).mod(7)) + 1
            if (rule.days.isNotEmpty() && isoDay !in rule.days) continue
            val deltaMinutes = if (offset == 0) {
                trigger - facts.minute
            } else {
                offset * DAY_MINUTES + trigger - facts.minute
            }
            if (deltaMinutes <= 0) continue
            return facts.nowMs + deltaMinutes * MINUTE_MS
        }
        return null
    }
}
