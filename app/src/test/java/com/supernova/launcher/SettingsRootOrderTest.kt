package com.supernova.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRootOrderTest {

    @Test
    fun appCardEndsWithAdvancedLanguageRestartAbout() {
        assertEquals(
            listOf(
                R.string.settings_advanced,
                R.string.app_language,
                R.string.restart_link,
                R.string.about
            ),
            SettingsRootOrder.APP_CARD
        )
    }
}
