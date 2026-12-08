package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageRemovalTest {

    @Test
    fun uninstallingOneStackedProviderKeepsTheOtherMembers() {
        val stack = LauncherItem(
            id = "stack",
            itemType = ItemType.WIDGET,
            appWidgetId = 1,
            widgetProvider = "gone/.A",
            widgetStack = listOf(
                WidgetStackMember(2, "keep/.B", 0L),
                WidgetStackMember(3, "gone/.C", 0L)
            ),
            widgetStackFront = 1
        )
        val other = LauncherItem(
            id = "alone",
            itemType = ItemType.WIDGET,
            appWidgetId = 9,
            widgetProvider = "keep/.Z"
        )
        val next = PackageRemoval.applied(
            LauncherModel(items = listOf(stack, other)),
            packageName = "gone",
            userSerial = 0L,
            ownUserSerial = 0L
        )
        assertEquals(2, next.items.size)
        val kept = next.items.first { it.id == "stack" }
        assertEquals(2, kept.appWidgetId)
        assertEquals("keep/.B", kept.widgetProvider)
        assertTrue(kept.widgetStack.isEmpty())
        assertEquals(0, kept.widgetStackFront)
        assertEquals(9, next.items.first { it.id == "alone" }.appWidgetId)
    }

    @Test
    fun uninstallingEveryStackedProviderRemovesTheCell() {
        val stack = LauncherItem(
            id = "stack",
            itemType = ItemType.WIDGET,
            appWidgetId = 1,
            widgetProvider = "gone/.A",
            widgetStack = listOf(WidgetStackMember(2, "gone/.B", 0L))
        )
        val next = PackageRemoval.applied(
            LauncherModel(items = listOf(stack)),
            packageName = "gone",
            userSerial = 0L,
            ownUserSerial = 0L
        )
        assertTrue(next.items.none { it.id == "stack" })
    }

    @Test
    fun workProfileUninstallLeavesPersonalWidgets() {
        val widget = LauncherItem(
            id = "w",
            itemType = ItemType.WIDGET,
            appWidgetId = 1,
            widgetProvider = "gone/.A"
        )
        val next = PackageRemoval.applied(
            LauncherModel(items = listOf(widget)),
            packageName = "gone",
            userSerial = 10L,
            ownUserSerial = 0L
        )
        assertEquals(widget, next.items.single())
    }

    @Test
    fun appRemovalDissolvesSparseFolder() {
        val folder = LauncherItem(id = "f", itemType = ItemType.FOLDER, cellX = 1, cellY = 2)
        val gone = LauncherItem(
            id = "a",
            itemType = ItemType.APP,
            packageName = "gone",
            className = ".Main",
            container = ContainerType.FOLDER,
            folderId = "f"
        )
        val stay = LauncherItem(
            id = "b",
            itemType = ItemType.APP,
            packageName = "keep",
            className = ".Main",
            container = ContainerType.FOLDER,
            folderId = "f"
        )
        val next = PackageRemoval.applied(
            LauncherModel(items = listOf(folder, gone, stay)),
            packageName = "gone",
            userSerial = 0L,
            ownUserSerial = 0L
        )
        assertNull(next.items.firstOrNull { it.id == "f" })
        val promoted = next.items.single { it.id == "b" }
        assertEquals(ContainerType.WORKSPACE, promoted.container)
        assertEquals(1, promoted.cellX)
        assertEquals(2, promoted.cellY)
    }
}
