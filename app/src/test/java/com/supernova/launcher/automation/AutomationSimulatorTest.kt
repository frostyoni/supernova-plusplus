package com.supernova.launcher.automation

import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.Scene
import org.junit.Assert.assertEquals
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
}
