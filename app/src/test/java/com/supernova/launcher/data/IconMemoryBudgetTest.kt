package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IconMemoryBudgetTest {

    @Test
    fun interactiveLevelsDoNotTrim() {
        assertNull(IconMemoryBudget.targetKb(32 * MB, IconMemoryBudget.RUNNING_MODERATE))
        assertNull(IconMemoryBudget.targetKb(32 * MB, IconMemoryBudget.RUNNING_LOW))
    }

    @Test
    fun runningCriticalKeepsHalf() {
        assertEquals(16 * MB, IconMemoryBudget.targetKb(32 * MB, IconMemoryBudget.RUNNING_CRITICAL))
        assertEquals(4 * MB, IconMemoryBudget.targetKb(8 * MB, IconMemoryBudget.RUNNING_CRITICAL))
    }

    @Test
    fun hiddenKeepsQuarter() {
        assertEquals(8 * MB, IconMemoryBudget.targetKb(32 * MB, IconMemoryBudget.UI_HIDDEN))
        assertEquals(16 * MB, IconMemoryBudget.targetKb(64 * MB, IconMemoryBudget.UI_HIDDEN))
        assertEquals(2 * MB, IconMemoryBudget.targetKb(8 * MB, IconMemoryBudget.UI_HIDDEN))
    }

    @Test
    fun backgroundKeepsEighth() {
        assertEquals(4 * MB, IconMemoryBudget.targetKb(32 * MB, IconMemoryBudget.BACKGROUND))
        assertEquals(8 * MB, IconMemoryBudget.targetKb(64 * MB, IconMemoryBudget.BACKGROUND))
        assertEquals(1 * MB, IconMemoryBudget.targetKb(8 * MB, IconMemoryBudget.BACKGROUND))
    }

    @Test
    fun moderateAndCompleteKeepPinnedOnly() {
        assertEquals(0, IconMemoryBudget.targetKb(32 * MB, IconMemoryBudget.MODERATE))
        assertEquals(0, IconMemoryBudget.targetKb(32 * MB, IconMemoryBudget.COMPLETE))
        assertEquals(0, IconMemoryBudget.targetKb(32 * MB, IconMemoryBudget.COMPLETE + 1))
    }

    @Test
    fun targetNeverExceedsCapacity() {
        assertEquals(2 * KB, IconMemoryBudget.targetKb(2 * KB, IconMemoryBudget.UI_HIDDEN))
        assertEquals(0, IconMemoryBudget.targetKb(0, IconMemoryBudget.BACKGROUND))
        assertEquals(1 * MB, IconMemoryBudget.targetKb(1 * MB, IconMemoryBudget.BACKGROUND))
    }

    private companion object {
        const val KB = 1
        const val MB = 1024
    }
}
