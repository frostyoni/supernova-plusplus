@file:Suppress(
    "MagicNumber", "LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth",
    "LongParameterList", "ReturnCount"
)

package com.supernova.launcher.automation

import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.Scene

data class SimulationConflictExample(
    val day: Int,
    val minute: Int,
    val input: SimulationInput,
    val sceneIds: List<String>
)

data class SimulationConflictReport(
    val tested: Int,
    val capped: Boolean,
    val sampledDays: Set<Int>,
    val neverWin: List<String>,
    val tieCount: Int,
    val ties: List<SimulationConflictExample>,
    val uncoveredCount: Int,
    val uncovered: List<SimulationConflictExample>
)

// Brute-force sweep of the pure scene evaluator over weekdays, clock hours
// and relevant signal combinations. Reports scenes that never win, ties at the
// top rank, and situations where no scene qualifies at all. The sweep stops at
// maxCombinations so a large rule set cannot turn the dry-run into a stall.
object AutomationConflictFinder {
    const val DEFAULT_MAX_COMBINATIONS = 20_000
    private const val DAYS_PER_WEEK = 7
    private const val HOURS_PER_DAY = 24
    private const val MINUTES_PER_HOUR = 60

    fun find(
        scenes: List<Scene>,
        contexts: List<ContextRule>,
        groups: List<ConditionGroup> = emptyList(),
        calendarKeywords: Set<String> = AutomationSimulator.calendarKeywords(scenes, contexts, groups),
        defaults: HysteresisDefaults = HysteresisDefaults(),
        maxExamples: Int = 12,
        maxCombinations: Int = DEFAULT_MAX_COMBINATIONS
    ): SimulationConflictReport {
        val conditions = allConditions(scenes, contexts, groups)
        val triggers = conditions.mapTo(HashSet()) { it.trigger }
        val minutes = sortedSetOf<Int>()
        for (hour in 0 until HOURS_PER_DAY) minutes += hour * MINUTES_PER_HOUR
        scenes.forEach { scene ->
            scene.triggerMinute?.takeIf { it in 0 until HOURS_PER_DAY * MINUTES_PER_HOUR }
                ?.let(minutes::add)
        }
        conditions.filter { it.trigger == ContextTrigger.TIME_WINDOW }.forEach { condition ->
            minutes += condition.fromMinute.coerceIn(0, HOURS_PER_DAY * MINUTES_PER_HOUR - 1)
            minutes += condition.toMinute.coerceIn(0, HOURS_PER_DAY * MINUTES_PER_HOUR - 1)
        }
        val chargingVariants = listOf(
            SimulationInput(charging = ChargingCondition.NOT_CHARGING, chargerWatts = null),
            SimulationInput(charging = ChargingCondition.CHARGING, chargerWatts = 20f),
            SimulationInput(charging = ChargingCondition.CHARGING, chargerWatts = 5f),
            SimulationInput(charging = ChargingCondition.CHARGING, wirelessCharging = true, chargerWatts = 20f),
            SimulationInput(charging = ChargingCondition.CHARGING, wirelessCharging = true, chargerWatts = 5f),
            SimulationInput(charging = ChargingCondition.FULL, chargerWatts = 20f)
        )
        val deviceNames = AutomationSimulator.audioDeviceNames(scenes, contexts, groups).sorted()
        val deviceSubsets = deviceSubsets(deviceNames)
        val activeToggles = buildList {
            if (ContextTrigger.BLUETOOTH_AUDIO in triggers) add(Toggle.BLUETOOTH)
            if (ContextTrigger.WIRED_HEADPHONES in triggers) add(Toggle.WIRED)
            if (ContextTrigger.MEDIA_PLAYING in triggers) add(Toggle.MEDIA)
            if (ContextTrigger.CALENDAR_KEYWORD in triggers) add(Toggle.CALENDAR)
            if (ContextTrigger.HOURLY_USAGE in triggers) add(Toggle.USAGE)
        }
        val winners = HashSet<String>()
        val tieExamples = mutableListOf<SimulationConflictExample>()
        val uncoveredExamples = mutableListOf<SimulationConflictExample>()
        val sampledDays = HashSet<Int>()
        val minutesList = minutes.toList()
        val toggleCount = 1 shl activeToggles.size
        val deviceCount = deviceSubsets.size
        val total = DAYS_PER_WEEK.toLong() * minutesList.size * chargingVariants.size *
            toggleCount * deviceCount
        val limit = maxCombinations.coerceAtLeast(1)
        val capped = total > limit
        val sampleCount = minOf(total, limit.toLong()).toInt()
        val indices = if (!capped) {
            (0L until total).asSequence()
        } else {
            (0 until sampleCount).asSequence().map { i -> (i.toLong() * total) / sampleCount }
        }
        var tested = 0
        var tieCount = 0
        var uncoveredCount = 0
        for (sampleIndex in indices) {
            var rem = sampleIndex
            val deviceIndex = (rem % deviceCount).toInt()
            rem /= deviceCount
            val mask = (rem % toggleCount).toInt()
            rem /= toggleCount
            val chargeIndex = (rem % chargingVariants.size).toInt()
            rem /= chargingVariants.size
            val minuteIndex = (rem % minutesList.size).toInt()
            rem /= minutesList.size
            val day = (rem + 1).toInt()
            val minute = minutesList[minuteIndex]
            val charging = chargingVariants[chargeIndex]
            val devices = deviceSubsets[deviceIndex]
            val toggles = activeToggles.filterIndexed { index, _ ->
                (mask shr index) and 1 == 1
            }.toSet()
            val input = charging.copy(
                day = day,
                minute = minute,
                bluetoothAudio = Toggle.BLUETOOTH in toggles,
                wiredHeadphones = Toggle.WIRED in toggles,
                mediaPlaying = Toggle.MEDIA in toggles,
                calendarMatch = Toggle.CALENDAR in toggles,
                hourlyUsageMet = Toggle.USAGE in toggles,
                audioDeviceNames = devices
            )
            val result = AutomationSimulator.simulate(
                scenes, contexts, groups, input, calendarKeywords, defaults
            )
            tested++
            sampledDays += day
            val winner = result.sceneDecision.automaticWinnerId
            if (winner != null) winners += winner
            val qualified = result.sceneDecision.scenes.filter { it.qualified }
            val tie = topTie(qualified)
            if (tie.size > 1) {
                tieCount++
                if (tieExamples.size < maxExamples) {
                    tieExamples += SimulationConflictExample(
                        day, minute, input, tie.map { it.sceneId }
                    )
                }
            }
            if (winner == null) {
                uncoveredCount++
                if (uncoveredExamples.size < maxExamples) {
                    uncoveredExamples += SimulationConflictExample(
                        day, minute, input, emptyList()
                    )
                }
            }
        }
        val automaticScenes = scenes.filter { scene ->
            val root = ConditionTrees.sceneActivationRoot(scene)
            scene.triggerMinute != null ||
                ConditionTrees.sceneActivationLeaves(scene, groups).isNotEmpty() ||
                ConditionTrees.containsGroupRef(root)
        }
        return SimulationConflictReport(
            tested = tested,
            capped = capped,
            sampledDays = sampledDays,
            neverWin = if (capped) emptyList()
            else automaticScenes.map { it.id }.filter { it !in winners },
            tieCount = tieCount,
            ties = tieExamples,
            uncoveredCount = uncoveredCount,
            uncovered = uncoveredExamples
        )
    }

    private enum class Toggle { BLUETOOTH, WIRED, MEDIA, CALENDAR, USAGE }

    private fun topTie(qualified: List<SceneStatus>): List<SceneStatus> {
        if (qualified.size < 2) return emptyList()
        val bestPriority = qualified.maxOf { it.priority }
        val top = qualified.filter { it.priority == bestPriority }
        val bestSpecificity = top.maxOf { it.activation.size }
        return top.filter { it.activation.size == bestSpecificity }
    }

    private fun deviceSubsets(names: List<String>): List<Set<String>> {
        if (names.isEmpty()) return listOf(emptySet())
        if (names.size <= 4) {
            return (0 until (1 shl names.size)).map { mask ->
                names.filterIndexed { index, _ -> (mask shr index) and 1 == 1 }.toSet()
            }
        }
        val subsets = mutableListOf(emptySet<String>())
        names.forEach { subsets += setOf(it) }
        subsets += names.toSet()
        return subsets
    }

    private fun allConditions(
        scenes: List<Scene>,
        contexts: List<ContextRule>,
        groups: List<ConditionGroup>
    ) = scenes.flatMap { scene ->
        ConditionTrees.sceneActivationLeaves(scene, groups) +
            ConditionTrees.sceneDeactivationLeaves(scene, groups)
    } + contexts.flatMap { ConditionTrees.contextLeaves(it, groups) }
}
