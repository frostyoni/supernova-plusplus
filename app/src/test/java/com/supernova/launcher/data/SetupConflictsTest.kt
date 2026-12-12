package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupConflictsTest {

    @Test
    fun scenesAtSameMinuteOnOverlappingDaysConflict() {
        val a = Scene(id = "a", name = "Work", triggerMinute = 9 * 60, days = setOf(1, 2, 3, 4, 5))
        val b = Scene(id = "b", name = "Gym", triggerMinute = 9 * 60, days = setOf(5, 6))
        val hits = SetupConflicts.scenes(listOf(a, b))
        assertEquals(1, hits.size)
        assertTrue(hits.single().subjectIds.containsAll(setOf("a", "b")))
    }

    @Test
    fun identicalContextConditionsConflictWithPriorityNote() {
        val a = ContextRule(id = "1", page = 1, trigger = ContextTrigger.MEDIA_PLAYING, name = "Music")
        val b = ContextRule(id = "2", page = 2, trigger = ContextTrigger.MEDIA_PLAYING, name = "Podcasts")
        val hits = SetupConflicts.contexts(listOf(a, b))
        assertEquals(1, hits.size)
        assertTrue(hits.single().detail.contains("Music"))
    }

    @Test
    fun broaderLowerContextIsFlaggedWhenHigherIsNarrower() {
        val higher = ContextRule(
            id = "h", page = null, trigger = ContextTrigger.TIME_WINDOW,
            name = "Morning", days = setOf(1), fromMinute = 8 * 60, toMinute = 10 * 60
        )
        val lower = ContextRule(
            id = "l", page = null, trigger = ContextTrigger.TIME_WINDOW,
            name = "Weekday", days = emptySet(), fromMinute = 8 * 60, toMinute = 10 * 60
        )
        val hits = SetupConflicts.contexts(listOf(higher, lower))
        assertEquals(1, hits.size)
    }

    @Test
    fun cableAndFastChargingCanCoFire() {
        val cable = ContextRule(id = "c", page = null, trigger = ContextTrigger.CHARGING_CABLE, name = "Desk")
        val fast = ContextRule(id = "f", page = null, trigger = ContextTrigger.CHARGING_FAST, name = "Fast")
        val hits = SetupConflicts.contexts(listOf(cable, fast))
        assertEquals(1, hits.size)
        assertTrue(hits.single().detail.contains("Charging"))
    }

    @Test
    fun cableAndWirelessDoNotConflict() {
        val cable = ContextRule(id = "c", page = null, trigger = ContextTrigger.CHARGING_CABLE, name = "Cable")
        val wireless = ContextRule(id = "w", page = null, trigger = ContextTrigger.CHARGING_WIRELESS, name = "Pad")
        assertTrue(SetupConflicts.contexts(listOf(cable, wireless)).isEmpty())
    }

    @Test
    fun fastAndSlowDoNotConflict() {
        val fast = ContextRule(id = "f", page = null, trigger = ContextTrigger.CHARGING_FAST, name = "Fast")
        val slow = ContextRule(id = "s", page = null, trigger = ContextTrigger.CHARGING_SLOW, name = "Slow")
        assertTrue(SetupConflicts.contexts(listOf(fast, slow)).isEmpty())
    }
}
