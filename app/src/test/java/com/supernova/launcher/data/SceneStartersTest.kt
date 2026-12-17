package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneStartersTest {
    @Test
    fun carStarterTriggersOnBluetoothAudio() {
        val scene = SceneStarters.apply(Scene(id = "s", name = "Car"), SceneStarterKind.CAR, nowMs = 42)
        assertNull(scene.triggerMinute)
        assertTrue(scene.days.isEmpty())
        assertEquals(listOf(ContextTrigger.BLUETOOTH_AUDIO), scene.conditions.map { it.trigger })
        assertEquals(ConditionNodeKind.LEAF, scene.activationTree?.kind)
        assertEquals(42L, scene.updatedAt)
    }

    @Test
    fun workStarterRunsWeekdaysAtNine() {
        val scene = SceneStarters.apply(Scene(id = "s", name = "Work"), SceneStarterKind.WORK, nowMs = 1)
        assertEquals(9 * 60, scene.triggerMinute)
        assertEquals(setOf(1, 2, 3, 4, 5), scene.days)
        assertNull(scene.activationTree)
        assertTrue(scene.conditions.isEmpty())
    }

    @Test
    fun nightStarterRunsDailyAt2230() {
        val scene = SceneStarters.apply(
            Scene(
                id = "s", name = "Night",
                charging = ChargingCondition.CHARGING,
                calendarKeyword = "old",
                deactivateOn = listOf(ContextCondition(ContextTrigger.NOT_CHARGING))
            ),
            SceneStarterKind.NIGHT,
            nowMs = 2
        )
        assertEquals(22 * 60 + 30, scene.triggerMinute)
        assertTrue(scene.days.isEmpty())
        assertNull(scene.charging)
        assertNull(scene.calendarKeyword)
        assertTrue(scene.deactivateOn.isEmpty())
        assertNull(scene.deactivationTree)
    }
}
