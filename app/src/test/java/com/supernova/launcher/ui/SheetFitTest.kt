package com.supernova.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SheetFitTest {

    @Test
    fun keepsTheFullListWhenThereIsRoom() {
        assertEquals(
            1600,
            SheetFit.listHeight(available = 2300, chrome = 400, gap = 60, minHeight = 300, maxHeight = 1600)
        )
    }

    @Test
    fun shrinksTheListAboveTheKeyboard() {
        assertEquals(
            880,
            SheetFit.listHeight(available = 1400, chrome = 460, gap = 60, minHeight = 300, maxHeight = 1600)
        )
    }

    @Test
    fun keepsAtLeastTheMinimumList() {
        assertEquals(
            300,
            SheetFit.listHeight(available = 500, chrome = 400, gap = 60, minHeight = 300, maxHeight = 1600)
        )
    }
}
