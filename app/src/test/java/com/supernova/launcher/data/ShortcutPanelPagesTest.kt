package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutPanelPagesTest {

    private val a = "0/com.a/com.a.Main"
    private val b = "0/com.b/com.b.Main"
    private val c = "0/com.c/com.c.Main"

    @Test
    fun absentAssignmentsStayOnTheFirstPage() {
        assertEquals(0, ShortcutPanelPages.pageOf(a, emptySet()))
        assertEquals(setOf(a, b), ShortcutPanelPages.appsOnPage(setOf(a, b), emptySet(), 0))
        assertTrue(ShortcutPanelPages.appsOnPage(setOf(a, b), emptySet(), 1).isEmpty())
        assertEquals(setOf(b), ShortcutPanelPages.appsOnPage(setOf(a, b), setOf("1|$b"), 1))
    }

    @Test
    fun replacingOnePageMovesAndRemovesWithoutTouchingOthers() {
        val (apps0, map0) = ShortcutPanelPages.replacePage(emptySet(), emptySet(), 0, setOf(a, b))
        val (apps1, map1) = ShortcutPanelPages.replacePage(apps0, map0, 1, setOf(c))
        assertEquals(setOf(a, b), ShortcutPanelPages.appsOnPage(apps1, map1, 0))
        assertEquals(setOf(c), ShortcutPanelPages.appsOnPage(apps1, map1, 1))

        // Selecting a from page 0's checklist moves it to page 1.
        val (apps2, map2) = ShortcutPanelPages.replacePage(apps1, map1, 1, setOf(a))
        assertEquals(setOf(b), ShortcutPanelPages.appsOnPage(apps2, map2, 0))
        assertEquals(setOf(a), ShortcutPanelPages.appsOnPage(apps2, map2, 1))
        assertEquals(1, ShortcutPanelPages.pageOf(a, map2))
        assertTrue(c !in apps2)

        // Clearing page 1 leaves page 0 alone.
        val (apps3, map3) = ShortcutPanelPages.replacePage(apps2, map2, 1, emptySet())
        assertEquals(setOf(b), ShortcutPanelPages.appsOnPage(apps3, map3, 0))
        assertTrue(ShortcutPanelPages.appsOnPage(apps3, map3, 1).isEmpty())
    }

    @Test
    fun movingToFirstPageClearsTheOverrideAndRemovingCleansUp() {
        val (apps, map) = ShortcutPanelPages.replacePage(emptySet(), emptySet(), 2, setOf(a))
        val (moved, movedMap) = ShortcutPanelPages.moveApp(apps, map, a, 0)
        assertEquals(0, ShortcutPanelPages.pageOf(a, movedMap))
        assertTrue(movedMap.isEmpty())

        val (removed, removedMap) = ShortcutPanelPages.removeApp(moved, setOf("1|$a"), a)
        assertTrue(a !in removed)
        assertTrue(removedMap.isEmpty())
    }

    @Test
    fun malformedEntriesAreIgnored() {
        val entries = setOf("bad", "|$a", "x|$a", "3|", "-1|$b")
        assertEquals(0, ShortcutPanelPages.pageOf(a, entries))
        assertEquals(0, ShortcutPanelPages.pageOf(b, entries))
        assertEquals(0, ShortcutPanelPages.assignments(entries).size)
    }
}
