@file:Suppress("MaxLineLength")

package com.supernova.launcher.automation

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationStoreTest {

    @Test
    fun performanceStatsSummarizeBoundedSamples() {
        val samples = listOf(
            PerformanceSample(1_000, 100_000, 420),
            PerformanceSample(2_000, 140_000, null),
            PerformanceSample(3_000, 120_000, 380)
        )
        val stats = PerformanceHistory.stats(samples)!!
        assertEquals(3, stats.count)
        assertEquals(120_000, stats.latestPssKb)
        assertEquals(120_000, stats.avgPssKb)
        assertEquals(100_000, stats.minPssKb)
        assertEquals(140_000, stats.maxPssKb)
        assertEquals(380L, stats.latestStartupMs)
        assertEquals(null, PerformanceHistory.validStartupMs(494_885L))
        assertEquals(420L, PerformanceHistory.validStartupMs(420L))
        assertEquals(null, PerformanceHistory.stats(emptyList()))
    }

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
        assertEquals(AutomationStore.BACKUP_VERSION, minimal.version)
        assertTrue(minimal.enabled)
        assertEquals(HysteresisDefaults(), minimal.hysteresis)
        val disabled = AutomationStore.Backup(enabled = false)
        val disabledDecoded = json.decodeFromString(
            AutomationStore.Backup.serializer(),
            json.encodeToString(AutomationStore.Backup.serializer(), disabled)
        )
        assertFalse(disabledDecoded.enabled)
    }

    @Test
    fun newerAutomationAndMacroBackupsAreRejectedWhileOlderVersionsDecode() {
        val futureAutomation = """{"version":3,"hysteresis":{"bluetooth":{"entryMs":9999,"exitMs":9999}}}"""
        assertEquals(null, AutomationStore.decodeBackup(futureAutomation))
        val v1Automation = """{"version":1,"hysteresis":{"bluetooth":{"entryMs":5000,"exitMs":15000}}}"""
        val decoded = AutomationStore.decodeBackup(v1Automation)!!
        assertEquals(5_000L, decoded.hysteresis.bluetooth.entryMs)
        assertEquals(15_000L, decoded.hysteresis.bluetooth.exitMs)
        assertEquals(AutomationStore.BACKUP_VERSION, decoded.version)
        // Missing version in legacy data is treated as v1.
        val noVersion = """{"hysteresis":{"charging":{"entryMs":10000,"exitMs":10000}}}"""
        assertEquals(10_000L, AutomationStore.decodeBackup(noVersion)!!.hysteresis.charging.entryMs)

        val futureMacros = """{"version":3,"macros":[{"id":"m","token":"x"}]}"""
        assertEquals(null, AutomationMacros.decodeBackup(futureMacros))
        val v1Macros = """{"version":1,"macros":[{"id":"m","token":"work","steps":[{"action":"WAIT","number":2}]}]}"""
        val macro = AutomationMacros.decodeBackup(v1Macros)!!.macros.single()
        assertEquals("work", macro.token)
        assertEquals(MacroActionKind.WAIT, macro.steps.single().action)
    }

    @Test
    fun conditionGroupsTravelInAutomationBackupAndOlderBackupsDecodeEmpty() {
        val groups = listOf(
            com.supernova.launcher.data.ConditionGroup(
                id = "car-mode",
                name = "Car mode",
                root = com.supernova.launcher.data.ConditionTrees.anyOf(
                    listOf(
                        com.supernova.launcher.data.ConditionTrees.leaf(
                            com.supernova.launcher.data.ContextCondition(com.supernova.launcher.data.ContextTrigger.AUDIO_DEVICE, deviceName = "Car")
                        ),
                        com.supernova.launcher.data.ConditionTrees.leaf(
                            com.supernova.launcher.data.ContextCondition(com.supernova.launcher.data.ContextTrigger.AUDIO_DEVICE, deviceName = "Android Auto")
                        )
                    )
                )
            )
        )
        val backup = AutomationStore.Backup(conditionGroups = groups)
        val raw = json.encodeToString(AutomationStore.Backup.serializer(), backup)
        assertEquals(groups, json.decodeFromString(AutomationStore.Backup.serializer(), raw).conditionGroups)
        assertEquals(emptyList<com.supernova.launcher.data.ConditionGroup>(), AutomationStore.decodeBackup("""{"version":1}""")!!.conditionGroups)
    }

    @Test
    fun uniqueTokensAvoidReservedNamesAndExistingTokens() {
        assertEquals("morningroutine", AutomationMacros.uniqueToken("Morning routine!", emptySet()))
        assertEquals("morningroutine2", AutomationMacros.uniqueToken("Morning routine", setOf("morningroutine")))
        assertEquals("morningroutine3", AutomationMacros.uniqueToken("Morning routine", setOf("morningroutine", "morningroutine2")))
        assertTrue(AutomationMacros.uniqueToken("scene", emptySet()) !in AutomationMacros.RESERVED)
        assertEquals("macro", AutomationMacros.uniqueToken("!!!", emptySet()))
        assertTrue(AutomationMacros.tokenIsValid("morning"))
        assertTrue(!AutomationMacros.tokenIsValid("settings"))
        assertTrue(!AutomationMacros.tokenIsValid("Bad Token"))
    }

    @Test
    fun backupConfigurationNeverCarriesRuntimeState() {
        fun names(descriptor: kotlinx.serialization.descriptors.SerialDescriptor): Set<String> =
            (0 until descriptor.elementsCount).mapTo(HashSet()) { descriptor.getElementName(it) }
        val backupNames = names(AutomationStore.Backup.serializer().descriptor)
        val payloadNames = names(com.supernova.launcher.data.BackupPayload.serializer().descriptor)
        val forbidden = setOf(
            "state", "hysteresisState", "history", "events", "manualOverride",
            "manualBaselineSceneId", "effectiveSceneKey", "appliedSceneKey", "timer", "timers"
        )
        assertTrue(backupNames.intersect(forbidden).isEmpty())
        assertTrue(payloadNames.intersect(forbidden).isEmpty())
        assertTrue("macros" in payloadNames)
        assertTrue("automation" in payloadNames)
    }

    @Test
    fun decodeBackupRejectsGarbageAndUnknownActionEnum() {
        assertEquals(null, AutomationStore.decodeBackup("not json"))
        val unknownAction = """{"version":1,"macros":[{"id":"m","token":"x","steps":[{"action":"SET_VOLUME"}]}]}"""
        assertEquals(null, AutomationMacros.decodeBackup(unknownAction))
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
