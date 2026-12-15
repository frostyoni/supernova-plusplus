package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageAccessTest {
    private fun model(pages: Int, hidden: List<Int> = emptyList(), default: Int = 0) =
        LauncherModel(pageCount = pages, defaultPage = default, swipeHiddenPages = hidden)

    @Test
    fun visiblePagesSkipHidden() {
        assertEquals(listOf(0, 2), PageAccess.visiblePages(model(3, listOf(1))))
    }

    @Test
    fun nearestVisiblePrefersForward() {
        assertEquals(2, PageAccess.nearestVisible(model(3, listOf(1)), 1, preferForward = true))
        assertEquals(0, PageAccess.nearestVisible(model(3, listOf(1)), 1, preferForward = false))
    }

    @Test
    fun withHiddenRefusesHidingLastVisible() {
        val next = PageAccess.withHidden(model(1), 0, hidden = true)
        assertFalse(PageAccess.isHidden(next, 0))
    }

    @Test
    fun remapAfterRemoveShifts() {
        assertEquals(listOf(1), PageAccess.remapAfterRemove(listOf(0, 2), removed = 0))
        assertEquals(listOf(0), PageAccess.remapAfterRemove(listOf(0, 2), removed = 2))
    }

    @Test
    fun homePageUsesDefaultEvenWhenHidden() {
        assertEquals(1, PageAccess.homePage(model(3, listOf(1), default = 1)))
        assertTrue(PageAccess.isHidden(model(3, listOf(1), default = 1), 1))
    }
}
