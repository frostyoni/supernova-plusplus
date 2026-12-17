package com.supernova.launcher.automation

import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationWakePolicyTest {

    private fun condition(trigger: ContextTrigger) = ContextCondition(trigger)

    @Test
    fun chargerRulesGetBoundedFallbackWakeWhileOthersKeepTheirDeadline() {
        val now = 100_000L
        val later = now + 60 * 60_000L
        val wired = listOf(condition(ContextTrigger.WIRED_HEADPHONES))
        assertFalse(AutomationWakePolicy.hasChargerDependency(wired))
        assertEquals(later, AutomationWakePolicy.nextWakeMs(listOf(later), wired, now))
        assertNull(AutomationWakePolicy.nextWakeMs(listOf(null), wired, now))
        // Past deadlines are ignored.
        assertNull(AutomationWakePolicy.nextWakeMs(listOf(now - 1), wired, now))

        val charger = listOf(condition(ContextTrigger.NOT_CHARGING))
        assertTrue(AutomationWakePolicy.hasChargerDependency(charger))
        assertEquals(
            now + AutomationWakePolicy.CHARGER_FALLBACK_MS,
            AutomationWakePolicy.nextWakeMs(listOf(later), charger, now)
        )
        assertEquals(
            now + AutomationWakePolicy.CHARGER_FALLBACK_MS,
            AutomationWakePolicy.nextWakeMs(emptyList(), charger, now)
        )
        // A real deadline sooner than the fallback wins.
        val sooner = now + 60_000L
        assertEquals(sooner, AutomationWakePolicy.nextWakeMs(listOf(sooner, later), charger, now))
    }
}
