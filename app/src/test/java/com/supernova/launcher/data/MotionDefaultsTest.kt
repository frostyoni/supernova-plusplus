package com.supernova.launcher.data

import com.supernova.launcher.ui.AnimationSpeed
import com.supernova.launcher.ui.DrawerTransition
import com.supernova.launcher.ui.FolderOpenAnimation
import com.supernova.launcher.ui.FolderOpenOffset
import com.supernova.launcher.ui.LaunchAnimation
import com.supernova.launcher.ui.ScrollEffect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionDefaultsTest {
    @Test
    fun defaultLauncherPrefsMatchTheBalancedMotion() {
        assertTrue(MotionDefaults.matches(LauncherPrefs()))
    }

    @Test
    fun anyCustomMotionChoiceLeavesTheDefaultStyle() {
        assertFalse(
            MotionDefaults.matches(LauncherPrefs().withDesktop { copy(scrollEffect = ScrollEffect.ZOOM) })
        )
        assertFalse(
            MotionDefaults.matches(
                LauncherPrefs().withAppearance { copy(launchAnimation = LaunchAnimation.SLIDE_UP) }
            )
        )
        assertFalse(
            MotionDefaults.matches(LauncherPrefs().withDrawer { copy(drawerTransition = DrawerTransition.ZOOM) })
        )
        assertFalse(
            MotionDefaults.matches(LauncherPrefs().withAppearance { copy(animationSpeed = AnimationSpeed.FAST) })
        )
        assertFalse(
            MotionDefaults.matches(LauncherPrefs().withAppearance { copy(disableAnimations = true) })
        )
        assertFalse(
            MotionDefaults.matches(
                LauncherPrefs(),
                folderOpenAnimation = FolderOpenAnimation.POP
            )
        )
        assertFalse(
            MotionDefaults.matches(
                LauncherPrefs(),
                folderOpenOffset = FolderOpenOffset.ABOVE
            )
        )
        assertFalse(MotionDefaults.matches(LauncherPrefs(), animationSpeedPercent = 150))
        assertFalse(MotionDefaults.matches(LauncherPrefs(), scrubbedTimelines = false))
    }
}
