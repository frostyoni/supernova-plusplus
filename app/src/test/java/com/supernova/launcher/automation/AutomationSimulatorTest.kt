package com.supernova.launcher.automation

import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationSimulatorTest {

    private fun scene(
        id: String,
        priority: Int = 0,
        triggerMinute: Int? = null,
        days: Set<Int> = emptySet(),
        conditions: List<ContextCondition> = emptyList()
    ) = Scene(
        id = id,
        name = id,
        priority = priority,
        triggerMinute = triggerMinute,
        days = days,
        conditions = conditions
    )

    @Test
    fun sceneSimulationMatchesTriggersWithoutTouchingState() {
        val car = scene(
            "car", priority = 20,
            conditions = listOf(ContextCondition(ContextTrigger.BLUETOOTH_AUDIO))
        )
        val work = scene("work", priority = 10, triggerMinute = 9 * 60, days = setOf(1, 2, 3, 4, 5))

        val bluetooth = AutomationSimulator.simulate(
            listOf(car, work),
            emptyList(),
            input = SimulationInput(day = 1, minute = 10 * 60, bluetoothAudio = true)
        )
        assertEquals("car", bluetooth.sceneDecision.effectiveKey)
        assertEquals("car", bluetooth.sceneDecision.automaticWinnerId)

        val weekdayMorning = AutomationSimulator.simulate(
            listOf(car, work),
            emptyList(),
            input = SimulationInput(day = 1, minute = 9 * 60 + 1)
        )
        assertEquals("work", weekdayMorning.sceneDecision.effectiveKey)

        val weekendMorning = AutomationSimulator.simulate(
            listOf(car, work),
            emptyList(),
            input = SimulationInput(day = 7, minute = 9 * 60 + 1)
        )
        assertEquals(BASELINE_KEY, weekendMorning.sceneDecision.effectiveKey)
    }

    @Test
    fun contextAndChargingVariantsAreSimulated() {
        val contexts = listOf(
            ContextRule(
                id = "weekday",
                trigger = ContextTrigger.TIME_WINDOW,
                name = "Weekday work",
                days = setOf(1, 2, 3, 4, 5),
                fromMinute = 9 * 60,
                toMinute = 17 * 60,
                extraConditions = listOf(ContextCondition(ContextTrigger.CHARGING_FAST))
            )
        )
        val weekdayFast = AutomationSimulator.simulate(
            emptyList(), contexts,
            input = SimulationInput(
                day = 2, minute = 10 * 60,
                charging = ChargingCondition.CHARGING,
                wirelessCharging = false,
                chargerWatts = 20f
            )
        )
        assertEquals("weekday", weekdayFast.contextDecision.activeRuleId)

        val weekdaySlow = AutomationSimulator.simulate(
            emptyList(), contexts,
            input = SimulationInput(
                day = 2, minute = 10 * 60,
                charging = ChargingCondition.CHARGING,
                wirelessCharging = false,
                chargerWatts = 5f
            )
        )
        assertNull(weekdaySlow.contextDecision.activeRuleId)

        val wireless = AutomationSimulator.simulate(
            emptyList(), contexts,
            input = SimulationInput(
                day = 2, minute = 10 * 60,
                charging = ChargingCondition.CHARGING,
                wirelessCharging = true,
                chargerWatts = 5f
            )
        )
        assertNull(wireless.contextDecision.activeRuleId)
    }

    @Test
    fun calendarDeviceAndUsageInputsFeedTheEvaluator() {
        val calendar = scene(
            "calendar",
            conditions = listOf(ContextCondition(ContextTrigger.CALENDAR_KEYWORD, keyword = "Birthday"))
        )
        val usageRule = scene(
            "usage",
            priority = 10,
            conditions = listOf(ContextCondition(ContextTrigger.HOURLY_USAGE, minLaunches = 5))
        )
        val device = scene(
            "car-audio",
            priority = 30,
            conditions = listOf(ContextCondition(ContextTrigger.AUDIO_DEVICE, deviceName = "Car"))
        )
        val scenes = listOf(calendar, usageRule, device)

        assertEquals(
            setOf("Birthday"),
            AutomationSimulator.calendarKeywords(scenes, emptyList(), emptyList())
        )
        assertEquals(
            setOf("Car"),
            AutomationSimulator.audioDeviceNames(scenes, emptyList(), emptyList())
        )
        assertTrue(AutomationSimulator.usesHourlyUsage(scenes, emptyList(), emptyList()))

        val matched = AutomationSimulator.simulate(
            scenes, emptyList(),
            input = SimulationInput(
                calendarMatch = true,
                hourlyUsageMet = true,
                audioDeviceNames = setOf("Car")
            ),
            calendarKeywords = setOf("Birthday")
        )
        assertEquals("car-audio", matched.sceneDecision.effectiveKey)
        assertTrue(
            matched.sceneDecision.scenes.first { it.sceneId == "calendar" }.qualified
        )
        assertTrue(
            matched.sceneDecision.scenes.first { it.sceneId == "usage" }.qualified
        )
    }

    @Test
    fun simulationExplainsConditionsAndWhyOtherScenesLost() {
        val bluetooth = ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)
        val car = scene("car", priority = 20, conditions = listOf(bluetooth))
        val work = scene("work", priority = 10, conditions = listOf(bluetooth))
        val matched = AutomationSimulator.simulate(
            listOf(car, work), emptyList(), input = SimulationInput(bluetoothAudio = true)
        )
        val winner = matched.sceneDecision.scenes.first { it.sceneId == "car" }
        assertTrue(winner.qualified)
        assertTrue(winner.activation.single().stable)
        val loser = matched.sceneDecision.scenes.first { it.sceneId == "work" }
        assertTrue(loser.qualified)
        assertEquals("car", loser.suppressedBy)
        assertEquals(SuppressionReason.LOWER_PRIORITY, loser.suppressionReason)

        val quiet = AutomationSimulator.simulate(
            listOf(car, work), emptyList(), input = SimulationInput(bluetoothAudio = false)
        )
        val inactive = quiet.sceneDecision.scenes.first { it.sceneId == "car" }
        assertFalse(inactive.activation.single().stable)
        assertEquals(SceneInactiveReason.CONDITIONS_NOT_MET, inactive.inactiveReason)
    }

    @Test
    fun timelineCarriesHysteresisStateAcrossTimedSnapshots() {
        val car = scene(
            "car",
            conditions = listOf(ContextCondition(ContextTrigger.BLUETOOTH_AUDIO))
        )
        val delays = HysteresisDefaults(
            bluetooth = HysteresisDelays(entryMs = 10_000L, exitMs = 10_000L)
        )
        val steps = listOf(
            SimulationTimelineStep(0L, SimulationInput(bluetoothAudio = true)),
            SimulationTimelineStep(5_000L, SimulationInput(bluetoothAudio = true)),
            SimulationTimelineStep(10_000L, SimulationInput(bluetoothAudio = true)),
            SimulationTimelineStep(20_000L, SimulationInput(bluetoothAudio = false)),
            SimulationTimelineStep(25_000L, SimulationInput(bluetoothAudio = false)),
            SimulationTimelineStep(30_000L, SimulationInput(bluetoothAudio = false))
        )
        val timeline = AutomationSimulator.simulateTimeline(
            listOf(car), emptyList(), steps = steps, defaults = delays
        )
        assertEquals(
            listOf(
                BASELINE_KEY, BASELINE_KEY, "car", "car", "car", BASELINE_KEY
            ),
            timeline.map { it.result.sceneDecision.effectiveKey }
        )
        assertTrue(timeline[2].result.state.hysteresis.isNotEmpty())
    }

    @Test
    fun timelineStartsFromManualOverrideState() {
        val car = scene(
            "car",
            conditions = listOf(ContextCondition(ContextTrigger.BLUETOOTH_AUDIO))
        )
        val initial = AutomationState(
            manualOverride = true,
            manualBaselineSnapshot = true,
            effectiveSceneKey = BASELINE_KEY
        )
        val timeline = AutomationSimulator.simulateTimeline(
            listOf(car), emptyList(),
            steps = listOf(
                SimulationTimelineStep(0L, SimulationInput(bluetoothAudio = true))
            ),
            initial = initial
        )
        assertEquals(BASELINE_KEY, timeline.single().result.sceneDecision.effectiveKey)
        assertTrue(timeline.single().result.sceneDecision.manualOverride)
    }

    @Test
    fun conflictFinderReportsNeverWinningTiesAndGaps() {
        val charging = ContextCondition(ContextTrigger.CHARGING_ANY)
        val always = scene("always", priority = 5, conditions = listOf(charging))
        val shadowed = scene("shadowed", priority = 1, conditions = listOf(charging))
        val twin = scene("twin", priority = 5, conditions = listOf(charging))
        val report = AutomationConflictFinder.find(
            scenes = listOf(always, shadowed, twin),
            contexts = emptyList()
        )
        assertTrue(report.tested > 0)
        assertTrue("shadowed" in report.neverWin)
        assertFalse("always" in report.neverWin)
        assertTrue(report.tieCount > 0)
        assertTrue(report.ties.isNotEmpty())
        assertTrue(report.ties.first().sceneIds.containsAll(listOf("always", "twin")))
        assertTrue(report.uncoveredCount > 0)
        assertTrue(report.uncovered.isNotEmpty())
        assertFalse(report.capped)
    }

    @Test
    fun conflictFinderCapsLargeSweepsAndMarksTheReportPartial() {
        val charging = ContextCondition(ContextTrigger.CHARGING_ANY)
        val report = AutomationConflictFinder.find(
            scenes = listOf(scene("car", conditions = listOf(charging))),
            contexts = emptyList(),
            maxCombinations = 20
        )
        assertEquals(20, report.tested)
        assertTrue(report.capped)
        assertTrue(report.neverWin.isEmpty())
    }

    @Test
    fun cappedConflictFinderSpreadsAcrossAllDaysAndSkipsNeverWins() {
        val weekday = scene(
            "weekday",
            conditions = listOf(
                ContextCondition(
                    ContextTrigger.TIME_WINDOW,
                    days = setOf(1, 2, 3, 4, 5), fromMinute = 0, toMinute = 1439
                )
            )
        )
        val weekend = scene(
            "weekend",
            priority = 5,
            conditions = listOf(
                ContextCondition(
                    ContextTrigger.TIME_WINDOW,
                    days = setOf(6, 7), fromMinute = 0, toMinute = 1439
                )
            )
        )
        val report = AutomationConflictFinder.find(
            scenes = listOf(weekday, weekend),
            contexts = emptyList(),
            maxCombinations = 14
        )
        assertTrue(report.capped)
        assertEquals(14, report.tested)
        assertEquals((1..7).toSet(), report.sampledDays)
        assertTrue("capped sweep must not claim neverWin", report.neverWin.isEmpty())
    }
}
