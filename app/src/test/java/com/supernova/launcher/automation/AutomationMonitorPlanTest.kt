package com.supernova.launcher.automation

import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationMonitorPlanTest {
    private fun trigger(trigger: ContextTrigger) = ContextCondition(trigger)

    @Test
    fun nothingConfiguredRegistersNothing() {
        val plan = AutomationMonitorPlan.from(emptyList(), hasScheduledScenes = false)
        assertFalse(plan.hasWork)
        assertFalse(plan.audio)
        assertFalse(plan.battery)
        assertFalse(plan.media)
        assertFalse(plan.calendar)
        assertFalse(plan.usage)
        assertNull(plan.tickMs)
    }

    @Test
    fun eachConditionOnlyStartsTheListenersAndTicksItNeeds() {
        val audioOnly = AutomationMonitorPlan.from(
            listOf(trigger(ContextTrigger.BLUETOOTH_AUDIO)), hasScheduledScenes = false
        )
        assertTrue(audioOnly.audio)
        assertFalse(audioOnly.battery)
        assertNull(audioOnly.tickMs)

        val chargingOnly = AutomationMonitorPlan.from(
            listOf(trigger(ContextTrigger.NOT_CHARGING)), hasScheduledScenes = false
        )
        assertTrue(chargingOnly.battery)
        assertFalse(chargingOnly.audio)
        assertNull(chargingOnly.tickMs)

        val mediaOnly = AutomationMonitorPlan.from(
            listOf(trigger(ContextTrigger.MEDIA_PLAYING)), hasScheduledScenes = false
        )
        assertTrue(mediaOnly.media)
        assertNull(mediaOnly.tickMs)

        val calendarOnly = AutomationMonitorPlan.from(
            listOf(trigger(ContextTrigger.CALENDAR_KEYWORD)), hasScheduledScenes = false
        )
        assertTrue(calendarOnly.calendar)
        assertEquals(AutomationMonitorPlan.CALENDAR_TICK_MS, calendarOnly.tickMs)

        val timeWindow = AutomationMonitorPlan.from(
            listOf(trigger(ContextTrigger.TIME_WINDOW)), hasScheduledScenes = false
        )
        assertEquals(AutomationMonitorPlan.MINUTE_TICK_MS, timeWindow.tickMs)

        val usage = AutomationMonitorPlan.from(
            listOf(trigger(ContextTrigger.HOURLY_USAGE)), hasScheduledScenes = false
        )
        assertTrue(usage.usage)
        assertEquals(AutomationMonitorPlan.MINUTE_TICK_MS, usage.tickMs)

        val scheduled = AutomationMonitorPlan.from(emptyList(), hasScheduledScenes = true)
        assertTrue(scheduled.hasWork)
        assertEquals(AutomationMonitorPlan.MINUTE_TICK_MS, scheduled.tickMs)
    }

    @Test
    fun replanStartsUpdatesAndEvaluatesBeforeStopping() {
        val idle = AutomationMonitorPlan()
        val work = AutomationMonitorPlan(audio = true)
        assertEquals(AutomationMonitorPlan.ReplanAction.IDLE, idle.replanAction(running = false))
        assertEquals(AutomationMonitorPlan.ReplanAction.EVALUATE_THEN_STOP, idle.replanAction(running = true))
        assertEquals(AutomationMonitorPlan.ReplanAction.START, work.replanAction(running = false))
        assertEquals(AutomationMonitorPlan.ReplanAction.UPDATE, work.replanAction(running = true))
    }
}
