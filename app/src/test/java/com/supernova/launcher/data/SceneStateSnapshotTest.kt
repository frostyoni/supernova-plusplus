package com.supernova.launcher.data

import com.supernova.launcher.feed.FeedCard
import com.supernova.launcher.ui.BadgePosition
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun layoutFromBackupCarriesFullHomeLayoutAndAppearance() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val folder = LauncherItem(
            id = "folder", itemType = ItemType.FOLDER, container = ContainerType.WORKSPACE,
            page = 2, cellX = 1, cellY = 1, label = "Run", swipeAction = "com.run/.Start",
            popupWidget = WidgetStackMember(7, "com.widget/.Provider"), folderIconRotation = 15
        )
        val member = LauncherItem(
            id = "member", itemType = ItemType.APP, container = ContainerType.FOLDER, folderId = "folder",
            rank = 3, label = "Music", packageName = "com.music", className = "com.music.Main",
            swipeActionDown = "com.music/.Play"
        )
        val overrides = mapOf("0/com.music/com.music.Main" to AppOverride(customLabel = "Run music"))
        val model = LauncherModel(
            items = listOf(folder, member), pageCount = 3, defaultPage = 2,
            appOverrides = overrides, feedCards = listOf(FeedCard("card", name = "Fleet")),
            feedOrder = listOf("media", "card"), swipeHiddenPages = listOf(1)
        )
        val prefs = prefs("nested", rows = 7)
            .withDesktop { copy(gridCols = 4, subgrid = true, gestureBindings = setOf("SWIPE_UP:OPEN_SEARCH")) }
            .withAppearance { copy(badgePosition = BadgePosition.TOP_LEFT) }
        val payload = BackupPayload(exportedAtEpochMs = 1, model = model, prefs = prefs)
        val snapshot = SceneStateSnapshot.layoutFromBackup(json.encodeToString(payload))!!
        assertEquals(model, snapshot.model)
        assertEquals(4, snapshot.prefs.gridCols)
        assertEquals(7, snapshot.prefs.gridRows)
        assertTrue(snapshot.prefs.subgrid)
        assertEquals(setOf("SWIPE_UP:OPEN_SEARCH"), snapshot.prefs.gestureBindings)
        assertEquals(BadgePosition.TOP_LEFT, snapshot.prefs.badgePosition)
    }

    @Test
    fun futureVersionAndGarbageAreRejected() {
        val raw = SceneStateSnapshot.encode(SceneStateSnapshot(model = LauncherModel(), prefs = prefs()))
        assertNull(SceneStateSnapshot.decode("{not json"))
        assertNull(SceneStateSnapshot.decode(raw.replace("\"version\":1", "\"version\":2")))
    }
}
