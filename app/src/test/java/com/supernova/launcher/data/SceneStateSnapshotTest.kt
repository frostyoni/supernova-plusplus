package com.supernova.launcher.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SceneStateSnapshotTest {

    private fun prefs(scenes: String = "old-scenes", rows: Int = 6) =
        LauncherPrefs().withDesktop { copy(gridRows = rows) }.withAppearance { copy(scenes = scenes) }

    @Test
    fun encodeDecodeRoundTripsScopedFieldsAndPreservesCurrentScenes() {
        val snapshot = SceneStateSnapshot(
            model = LauncherModel(pageCount = 3, defaultPage = 1),
            prefs = prefs("old-scenes", rows = 5),
            customFontBase64 = "Zm9udA==",
            customTransition = """{"name":"move"}""",
            drawerMotion = "",
            folderOpenMotion = """{"name":"f"}""",
            folderMotion = "",
            unlockMotionSpec = "",
            folderOpenAnimation = "POP",
            folderOpenOffset = "ABOVE",
            animationSpeedPercent = 140,
            wallpaper = "__automation_baseline__.jpg",
            wallpaperFingerprint = "abcdef"
        )
        val raw = SceneStateSnapshot.encode(snapshot)
        val decoded = SceneStateSnapshot.decode(raw)
        assertNotNull(decoded)
        assertEquals(snapshot.copy(version = 1), decoded)

        val live = decoded!!.prefsWithScenes("live-scenes-edited-during-scene")
        assertEquals("live-scenes-edited-during-scene", live.scenes)
        assertEquals(5, live.gridRows)
        assertFalse(live.scenes == "old-scenes")
    }

    @Test
    fun layoutFromBackupTakesOnlyLayoutSettingsAndFont() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val payload = BackupPayload(
            exportedAtEpochMs = 1,
            model = LauncherModel(pageCount = 2),
            prefs = prefs("nested-scenes", rows = 7),
            customFontBase64 = "Zm9udA==",
            customTransition = """{"name":"old-transition"}""",
            bangMacros = "!work scene:Work",
            macros = """{"version":2,"macros":[]}""",
            automation = """{"version":2}""",
            contextualDock = """{"version":2}""",
            savedThemes = "[]",
            drawerMotionSpec = """{"name":"drawer"}""",
            folderMotion = """{"name":"folder"}""",
            animationSpeedPercent = 200
        )
        val snapshot = SceneStateSnapshot.layoutFromBackup(json.encodeToString(payload))
        assertNotNull(snapshot)
        assertEquals(2, snapshot!!.model.pageCount)
        assertEquals(7, snapshot.prefs.gridRows)
        assertEquals("Zm9udA==", snapshot.customFontBase64)
        assertNull(snapshot.customTransition)
        assertNull(snapshot.drawerMotion)
        assertNull(snapshot.folderMotion)
        assertNull(snapshot.animationSpeedPercent)
        assertNull(snapshot.wallpaper)
        assertNull(snapshot.wallpaperFingerprint)
    }

    @Test
    fun futureVersionAndGarbageAreRejected() {
        val raw = SceneStateSnapshot.encode(SceneStateSnapshot(model = LauncherModel(), prefs = prefs()))
        assertNull(SceneStateSnapshot.decode("{not json"))
        assertNull(SceneStateSnapshot.decode(raw.replace("\"version\":1", "\"version\":2")))
    }
}
