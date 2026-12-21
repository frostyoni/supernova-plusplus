package com.supernova.launcher.ui

import com.supernova.launcher.data.LauncherPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DrawerStyleKeyTest {

    private fun prefs(blur: Int = 0, opacity: Float = 0f): LauncherPrefs =
        LauncherPrefs().withDrawer { copy(drawerBgOpacity = opacity, drawerBgBlur = blur) }

    // Blur alone moving restyles the drawer, opacity held (#628).
    @Test
    fun blurOnlyChangeIsNewStyle() {
        var last = DrawerStyleKey.of(prefs(), 1f)
        for (blur in listOf(100, 50, 0)) {
            val next = DrawerStyleKey.of(prefs(blur = blur), 1f)
            assertNotEquals("blur $blur", last, next)
            last = next
        }
    }

    @Test
    fun opacityOnlyChangeIsNewStyle() {
        assertNotEquals(
            DrawerStyleKey.of(prefs(blur = 50), 1f),
            DrawerStyleKey.of(prefs(blur = 50, opacity = 0.5f), 1f)
        )
    }

    @Test
    fun samePrefsSameStyle() {
        val blurred = prefs(blur = 40)
        assertEquals(DrawerStyleKey.of(blurred, 1f), DrawerStyleKey.of(blurred.copy(), 1f))
    }
}
