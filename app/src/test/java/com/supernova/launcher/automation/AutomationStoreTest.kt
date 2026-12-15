@file:Suppress("MaxLineLength")

package com.supernova.launcher.automation

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationStoreTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun legacyBangLinesBecomeStructuredMacrosWithTheSameTokens() {
        val macros = AutomationMacros.fromLegacyLines(
            """
            !work scene:Work
            !photos folder:Camera
            # comment
            """.trimIndent()
        )
        assertEquals(listOf("work", "photos"), macros.map { it.token })
        assertEquals(MacroActionKind.APPLY_SCENE, macros[0].steps.single().action)
        assertEquals("Work", macros[0].steps.single().target)
        assertEquals(MacroActionKind.OPEN_FOLDER, macros[1].steps.single().action)
        assertEquals("Camera", macros[1].steps.single().target)
    }

    @Test
    fun historyKeepsNewest500AndSevenDays() {
        val now = 10_000_000_000L
        val old = AutomationEvent(now - HistoryRetention.MAX_AGE_MS - 1, AutomationEventType.TRIGGERED, AutomationEventSource.SYSTEM, "old")
        val events = listOf(old) + (0 until 600).map { i ->
            AutomationEvent(now - 600_000 + i, AutomationEventType.EVALUATED, AutomationEventSource.SCENE, "e$i")
        }
        val trimmed = HistoryRetention.trim(events, now)
        assertEquals(500, trimmed.size)
        assertTrue(trimmed.none { it.title == "old" })
        assertEquals("e599", trimmed.last().title)
    }

    @Test
    fun automationStateAndBackupRoundTrip() {
        val state = AutomationState(
            hysteresis = mapOf("scene:a:act:0:1" to HysteresisState(raw = true, stable = true, changedAtMs = 5)),
            scenes = mapOf("a" to SceneRuntimeState(scheduledDateKey = 3, scheduledAtMs = 6)),
            manualBaselineSceneId = "home",
            manualOverride = true,
            effectiveSceneKey = "home"
        )
        assertEquals(state, json.decodeFromString(AutomationState.serializer(), json.encodeToString(AutomationState.serializer(), state)))

        val backup = AutomationStore.Backup(
            hysteresis = HysteresisDefaults(
                bluetooth = HysteresisDelays(entryMs = 5_000, exitMs = 15_000),
                charging = HysteresisDelays(entryMs = 10_000, exitMs = 10_000)
            )
        )
        assertEquals(backup, json.decodeFromString(AutomationStore.Backup.serializer(), json.encodeToString(AutomationStore.Backup.serializer(), backup)))
        // Older backup without the new fields still decodes.
        val minimal = json.decodeFromString(AutomationStore.Backup.serializer(), "{}")
        assertEquals(1, minimal.version)
        assertEquals(HysteresisDefaults(), minimal.hysteresis)
    }

    @Test
    fun macroBackupRoundTripsStepsAndConditions() {
        val macro = AutomationMacro(
            id = "m1", token = "driving", name = "Driving",
            steps = listOf(
                MacroStep(MacroActionKind.APPLY_SCENE, "car", onlyIf = MacroCondition(MacroConditionKind.BLUETOOTH_AUDIO)),
                MacroStep(MacroActionKind.WAIT, number = 2),
                MacroStep(MacroActionKind.LAUNCH_APP, "com.example.maps/.MainActivity")
            )
        )
        val backup = MacroBackup(macros = listOf(macro))
        val raw = json.encodeToString(MacroBackup.serializer(), backup)
        assertEquals(backup, json.decodeFromString(MacroBackup.serializer(), raw))
    }
}
