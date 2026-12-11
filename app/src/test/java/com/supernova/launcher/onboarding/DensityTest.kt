package com.supernova.launcher.onboarding

import com.supernova.launcher.data.DeviceProfile
import com.supernova.launcher.data.LauncherPreferences
import com.supernova.launcher.data.LauncherPrefs
import kotlin.test.Test
import kotlin.test.assertEquals

class DensityTest {

    @Test
    fun theDockAndDrawerHaveAsManySlotsAsTheGridHasColumns() {
        for (profile in listOf(DeviceProfile.PHONE, DeviceProfile.MEDIUM, DeviceProfile.EXPANDED)) {
            for (density in OnboardingChoices.Density.entries) {
                val prefs = LauncherPreferences.applied(LauncherPrefs(), density.writes(profile))
                assertEquals(prefs.gridCols, prefs.dockCount, "$density on $profile")
                assertEquals(prefs.gridCols, prefs.drawerColumns, "$density on $profile")
                assertEquals(density, OnboardingChoices.Density.of(prefs, profile))
            }
        }
    }

    @Test
    fun roomyIsOneRowAndColumnFewerAtOneAndAFifthBiggerIcons() {
        val profile = DeviceProfile.PHONE
        val prefs = LauncherPreferences.applied(LauncherPrefs(), OnboardingChoices.Density.ROOMY.writes(profile))
        assertEquals(profile.gridCols - 1, prefs.gridCols)
        assertEquals(profile.gridRows - 1, prefs.gridRows)
        assertEquals(profile.iconScale * 1.2f, prefs.iconScale, 0.001f)
        assertEquals(profile.iconScale * 1.2f, prefs.dockIconScale, 0.001f)
    }

    @Test
    fun aPageThatHoldsMoreKeepsTheScreensIconSize() {
        val scales = OnboardingChoices.Density.entries.map {
            LauncherPreferences.applied(LauncherPrefs(), it.writes(DeviceProfile.PHONE)).iconScale
        }
        val (roomy, balanced, packed) = scales
        assert(roomy > balanced)
        assertEquals(balanced, packed, 0.001f)
    }

    @Test
    fun theFirstRunStartsOnRoomy() {
        val writes = OnboardingChoices.start(null, emptyMap(), DeviceProfile.PHONE)
        val prefs = LauncherPreferences.applied(LauncherPrefs(), writes)
        assertEquals(OnboardingChoices.Density.ROOMY, OnboardingChoices.Density.of(prefs, DeviceProfile.PHONE))
    }
}
