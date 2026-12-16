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

    @Test
    fun contextTreesUsingSavedGroupsParticipateInConflicts() {
        val weekend = ConditionGroup(
            id = "weekend",
            name = "Weekend",
            root = ConditionTrees.leaf(
                ContextCondition(ContextTrigger.TIME_WINDOW, days = setOf(6, 7), fromMinute = 0, toMinute = 0),
                "weekend-leaf"
            )
        )
        val wired = ConditionGroup(
            id = "wired",
            name = "Wired",
            root = ConditionTrees.leaf(ContextCondition(ContextTrigger.WIRED_HEADPHONES), "wired-leaf")
        )
        val satA = ContextRule(
            id = "a", page = 1, trigger = ContextTrigger.MEDIA_PLAYING, name = "Saturday A",
            conditionTree = ConditionTrees.ref("weekend")
        )
        val satB = ContextRule(
            id = "b", page = 2, trigger = ContextTrigger.MEDIA_PLAYING, name = "Saturday B",
            conditionTree = ConditionTrees.ref("weekend")
        )
        val wiredC = ContextRule(
            id = "c", page = 2, trigger = ContextTrigger.MEDIA_PLAYING, name = "Wired C",
            conditionTree = ConditionTrees.ref("wired")
        )
        val same = SetupConflicts.contexts(listOf(satA, satB), listOf(weekend, wired))
        assertEquals(1, same.size)
        assertTrue(same.single().detail.contains("Identical conditions"))
        // Empty resolved leaves must not falsely look identical.
        assertTrue(SetupConflicts.contexts(listOf(satA, wiredC), listOf(weekend, wired)).isEmpty())
    }

    @Test
    fun sceneActivationTreesUsingSavedGroupsParticipateInConflicts() {
        val charge = ConditionGroup(
            id = "charge",
            name = "Charging",
            root = ConditionTrees.leaf(ContextCondition(ContextTrigger.CHARGING_ANY), "charge-leaf")
        )
        val a = Scene(id = "a", name = "A", activationTree = ConditionTrees.ref("charge"))
        val b = Scene(id = "b", name = "B", activationTree = ConditionTrees.ref("charge"))
        val hits = SetupConflicts.scenes(listOf(a, b), listOf(charge))
        assertEquals(1, hits.size)
        assertTrue(hits.single().detail.contains("Same activation conditions"))
    }
}
