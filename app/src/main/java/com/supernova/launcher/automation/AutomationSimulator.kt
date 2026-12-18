@file:Suppress("MagicNumber", "LongParameterList")

package com.supernova.launcher.automation

import com.supernova.launcher.data.AudioOutput
import com.supernova.launcher.data.ChargerFacts
import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.OutputKind
import com.supernova.launcher.data.Scene

// Pure dry-run of the shared evaluator. Nothing is applied, persisted or
// logged: the simulator feeds one invented fact snapshot through the same
// context and scene arbitration used on the launcher.
data class SimulationInput(
    val day: Int = 1,
    val minute: Int = 9 * 60,
    val charging: ChargingCondition = ChargingCondition.NOT_CHARGING,
    val wirelessCharging: Boolean = false,
    val chargerWatts: Float? = 20f,
    val bluetoothAudio: Boolean = false,
    val wiredHeadphones: Boolean = false,
    val audioDeviceNames: Set<String> = emptySet(),
    val mediaPlaying: Boolean = false,
    val calendarMatch: Boolean = false,
    val hourlyUsageMet: Boolean = false
)

data class SimulationResult(
    val facts: AutomationFacts,
    val sceneDecision: SceneDecision,
    val contextDecision: ContextDecision,
    val state: AutomationState = AutomationState()
)

data class SimulationTimelineStep(
    val atMs: Long,
    val input: SimulationInput
)

data class SimulationTimelineEntry(
    val step: SimulationTimelineStep,
    val result: SimulationResult
)

object AutomationSimulator {
    private const val SIMULATED_NOW_MS = 1_700_000_000_000L

    fun simulate(
        scenes: List<Scene>,
        contexts: List<ContextRule>,
        groups: List<ConditionGroup> = emptyList(),
        input: SimulationInput,
        calendarKeywords: Set<String> = emptySet(),
        defaults: HysteresisDefaults = HysteresisDefaults(),
        previous: AutomationState = AutomationState(),
        elapsedMs: Long = 0L
    ): SimulationResult {
        val outputs = buildList {
            if (input.bluetoothAudio) {
                add(AudioOutput(OutputKind.BLUETOOTH, "", "Bluetooth audio"))
            }
            if (input.wiredHeadphones) {
                add(AudioOutput(OutputKind.WIRED, "", "Wired headphones"))
            }
            input.audioDeviceNames.sorted().forEach { name ->
                add(AudioOutput(OutputKind.BLUETOOTH, "", name))
            }
        }
        val charger = if (input.charging == ChargingCondition.NOT_CHARGING) {
            null
        } else {
            ChargerFacts(wireless = input.wirelessCharging, watts = input.chargerWatts)
        }
        val facts = AutomationFacts(
            outputs = outputs,
            mediaPlaying = input.mediaPlaying,
            charger = charger,
            charging = input.charging,
            calendarKeywords = if (input.calendarMatch) calendarKeywords else emptySet(),
            minute = input.minute.coerceIn(0, 23 * 60 + 59),
            day = input.day.coerceIn(1, 7),
            dateKey = 0,
            nowMs = SIMULATED_NOW_MS + elapsedMs.coerceAtLeast(0L),
            launchCounts = if (input.hourlyUsageMet) mapOf("__simulator__" to 999) else emptyMap(),
            mediaKnown = true
        )
        val contextEval = AutomationEngine.evaluateContexts(
            contexts, facts, defaults, previous, groups
        )
        val sceneEval = AutomationEngine.evaluateScenes(
            AutomationEngine.sceneRules(scenes), facts, defaults, contextEval.state, groups
        )
        return SimulationResult(
            facts, sceneEval.decision, contextEval.decision, state = sceneEval.state
        )
    }

    // Feeds each timed snapshot through the real evaluator with the previous
    // decision state kept, so dwell times, hysteresis and manual overrides
    // behave as they do live instead of every step starting clean.
    fun simulateTimeline(
        scenes: List<Scene>,
        contexts: List<ContextRule>,
        groups: List<ConditionGroup> = emptyList(),
        steps: List<SimulationTimelineStep>,
        calendarKeywords: Set<String> = emptySet(),
        defaults: HysteresisDefaults = HysteresisDefaults(),
        initial: AutomationState = AutomationState()
    ): List<SimulationTimelineEntry> {
        var state = initial
        return steps.sortedBy { it.atMs }.map { step ->
            val result = simulate(
                scenes, contexts, groups, step.input, calendarKeywords, defaults,
                previous = state, elapsedMs = step.atMs
            )
            state = result.state
            SimulationTimelineEntry(step, result)
        }
    }

    fun calendarKeywords(
        scenes: List<Scene>,
        contexts: List<ContextRule>,
        groups: List<ConditionGroup>
    ): Set<String> = allConditions(scenes, contexts, groups)
        .filter { it.trigger == ContextTrigger.CALENDAR_KEYWORD }
        .mapNotNull { it.keyword?.trim()?.takeIf(String::isNotEmpty) }
        .toSet()

    fun audioDeviceNames(
        scenes: List<Scene>,
        contexts: List<ContextRule>,
        groups: List<ConditionGroup>
    ): Set<String> = allConditions(scenes, contexts, groups)
        .filter { it.trigger == ContextTrigger.AUDIO_DEVICE }
        .mapNotNull { it.deviceName?.trim()?.takeIf(String::isNotEmpty) }
        .toSet()

    fun usesHourlyUsage(
        scenes: List<Scene>,
        contexts: List<ContextRule>,
        groups: List<ConditionGroup>
    ): Boolean = allConditions(scenes, contexts, groups)
        .any { it.trigger == ContextTrigger.HOURLY_USAGE }

    private fun allConditions(
        scenes: List<Scene>,
        contexts: List<ContextRule>,
        groups: List<ConditionGroup>
    ): List<ContextCondition> {
        val sceneConditions = scenes.flatMap { scene ->
            ConditionTrees.sceneActivationLeaves(scene, groups) +
                ConditionTrees.sceneDeactivationLeaves(scene, groups)
        }
        val contextConditions = contexts.flatMap { ConditionTrees.contextLeaves(it, groups) }
        return sceneConditions + contextConditions
    }
}
