@file:Suppress("MaxLineLength", "LongParameterList")
@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.supernova.launcher.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherRepositoryRestoreTest {

    private class FakePort(var current: SceneStateSnapshot) : SceneBaselinePort {
        val writes = mutableListOf<Pair<SceneStateSnapshot, LauncherPrefs>>()
        var repinned = 0
        val storedFingerprints = mutableMapOf<String, String>()
        var currentFp: String? = null
        var storedFingerprintCalls = 0
        var currentFingerprintCalls = 0
        var reports = 0

        override suspend fun currentModel(): LauncherModel = current.model
        override suspend fun currentSnapshot(prefs: LauncherPrefs): SceneStateSnapshot =
            current.copy(prefs = prefs)
        override suspend fun writeRestored(snapshot: SceneStateSnapshot, prefs: LauncherPrefs) {
            writes += snapshot to prefs
            current = snapshot.copy(prefs = prefs)
        }
        override fun repin(items: List<LauncherItem>) {
            repinned++
        }
        override fun storedWallpaperFingerprint(name: String?): String? {
            storedFingerprintCalls++
            return name?.let(storedFingerprints::get)
        }
        override fun currentWallpaperFingerprint(): String? {
            currentFingerprintCalls++
            return currentFp
        }
        override fun reportBaselineUnavailable() {
            reports++
        }
    }

    private fun fingerprint(seed: Int, jitter: Int = 0): String {
        val size = WallpaperFingerprint.SIZE
        val pixels = IntArray(size * size) { i ->
            val r = (((i * 37 + seed) and 0xFF) + jitter).coerceIn(0, 255)
            val g = (((i * 71 + seed * 2) and 0xFF) - jitter).coerceIn(0, 255)
            val b = (((i * 113 + seed * 3) and 0xFF) + jitter).coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return WallpaperFingerprint.encode(pixels)!!
    }

    private fun app(
        id: String,
        page: Int = 0,
        cellX: Int = 0,
        cellY: Int = 0,
        container: ContainerType = ContainerType.WORKSPACE,
        folderId: String? = null,
        rank: Int = 0
    ) = LauncherItem(
        id = id,
        itemType = ItemType.APP,
        container = container,
        page = page,
        cellX = cellX,
        cellY = cellY,
        folderId = folderId,
        rank = rank,
        label = id,
        packageName = "com.example.$id",
        className = "com.example.$id.Main"
    )

    private fun folder(id: String, page: Int = 0, cellX: Int = 0, cellY: Int = 0) = LauncherItem(
        id = id,
        itemType = ItemType.FOLDER,
        page = page,
        cellX = cellX,
        cellY = cellY,
        label = id
    )

    private fun snapshot(
        model: LauncherModel,
        prefs: LauncherPrefs = LauncherPrefs()
    ) = SceneStateSnapshot(model = model, prefs = prefs)

    private suspend fun restore(
        port: FakePort,
        baseline: SceneStateSnapshot,
        applied: SceneStateSnapshot?,
        currentPrefs: LauncherPrefs = port.current.prefs
    ): LauncherRepository.ImportResult = restoreRaw(
        port,
        SceneStateSnapshot.encode(baseline),
        applied?.let(SceneStateSnapshot::encode),
        currentPrefs
    )

    private suspend fun restoreRaw(
        port: FakePort,
        baselineRaw: String,
        appliedRaw: String?,
        currentPrefs: LauncherPrefs = port.current.prefs
    ): LauncherRepository.ImportResult {
        val repository = LauncherRepository(port)
        return repository.restoreSceneBaseline(
            baselineRaw,
            currentPrefs,
            appliedRaw,
            isInstalled = { _, _ -> true },
            widgetBound = { _, _ -> false }
        )
    }

    private fun assertUniqueDockRanks(model: LauncherModel) {
        val ranks = model.items.filter { it.container == ContainerType.DOCK }.map { it.rank }
        assertEquals("duplicate dock ranks: $ranks", ranks.size, ranks.toSet().size)
    }

    private fun assertUniqueFolderRanks(model: LauncherModel) {
        val groups = model.items
            .filter { it.container == ContainerType.FOLDER && !it.folderId.isNullOrBlank() }
            .groupBy { it.folderId }
        groups.forEach { (folderId, members) ->
            val ranks = members.map { it.rank }
            assertEquals("duplicate folder ranks in $folderId: $ranks", ranks.size, ranks.toSet().size)
        }
    }

    private fun assertNoWorkspaceOverlap(model: LauncherModel, cols: Int = 5, rows: Int = 6) {
        val workspace = model.items.filter { it.container == ContainerType.WORKSPACE }
        for (i in workspace.indices) {
            val a = workspace[i]
            assertTrue("out of bounds: $a", a.cellX in 0 until cols && a.cellY in 0 until rows)
            assertTrue("bad page: $a", a.page in 0 until model.pageCount)
            for (j in i + 1 until workspace.size) {
                val b = workspace[j]
                if (a.page != b.page) continue
                val overlap = a.cellX < b.cellX + b.spanX && b.cellX < a.cellX + a.spanX &&
                    a.cellY < b.cellY + b.spanY && b.cellY < a.cellY + a.spanY
                assertFalse("overlap: $a and $b", overlap)
            }
        }
    }

    @Test
    fun restoreBaselineResolvesDockRankCollisionAndKeepsUserDockSlot() = runTest {
        val base = LauncherModel(
            pageCount = 1,
            items = listOf(
                app("dock0", container = ContainerType.DOCK, rank = 0),
                app("dock1", container = ContainerType.DOCK, rank = 1),
                app("sceneRemoved", container = ContainerType.DOCK, rank = 2)
            )
        )
        val appliedScene = LauncherModel(
            pageCount = 1,
            items = listOf(
                app("dock0", container = ContainerType.DOCK, rank = 0),
                app("dock1", container = ContainerType.DOCK, rank = 1)
            )
        )
        // While the scene was active the user dropped a new app in the freed slot.
        val current = LauncherModel(
            pageCount = 1,
            items = listOf(
                app("dock0", container = ContainerType.DOCK, rank = 0),
                app("dock1", container = ContainerType.DOCK, rank = 1),
                app("userDock", container = ContainerType.DOCK, rank = 2)
            )
        )
        val port = FakePort(snapshot(current))
        restore(port, snapshot(base), snapshot(appliedScene))
        val restored = port.writes.single().first.model
        val byId = restored.items.associateBy { it.id }
        assertTrue(byId.containsKey("sceneRemoved"))
        assertTrue(byId.containsKey("userDock"))
        assertEquals(2, byId.getValue("userDock").rank)
        assertEquals(ContainerType.DOCK, byId.getValue("sceneRemoved").container)
        assertUniqueDockRanks(restored)
        assertNoWorkspaceOverlap(restored)
    }

    @Test
    fun restoreBaselineResolvesFolderMemberRankCollisionAndKeepsUserOrder() = runTest {
        val base = LauncherModel(
            pageCount = 1,
            items = listOf(
                folder("work", cellX = 0, cellY = 0),
                app("keep", container = ContainerType.FOLDER, folderId = "work", rank = 0),
                app("sceneRemoved", container = ContainerType.FOLDER, folderId = "work", rank = 1),
                app("tail", container = ContainerType.FOLDER, folderId = "work", rank = 2)
            )
        )
        val appliedScene = LauncherModel(
            pageCount = 1,
            items = listOf(
                folder("work", cellX = 0, cellY = 0),
                app("keep", container = ContainerType.FOLDER, folderId = "work", rank = 0),
                app("tail", container = ContainerType.FOLDER, folderId = "work", rank = 2)
            )
        )
        // The user reordered the remaining members while the scene was active.
        val current = LauncherModel(
            pageCount = 1,
            items = listOf(
                folder("work", cellX = 0, cellY = 0),
                app("keep", container = ContainerType.FOLDER, folderId = "work", rank = 0),
                app("tail", container = ContainerType.FOLDER, folderId = "work", rank = 1)
            )
        )
        val port = FakePort(snapshot(current))
        restore(port, snapshot(base), snapshot(appliedScene))
        val restored = port.writes.single().first.model
        val byId = restored.items.associateBy { it.id }
        assertTrue(byId.containsKey("sceneRemoved"))
        assertEquals(ContainerType.FOLDER, byId.getValue("sceneRemoved").container)
        assertEquals(1, byId.getValue("tail").rank)
        assertEquals(2, byId.getValue("sceneRemoved").rank)
        assertUniqueFolderRanks(restored)
        assertNoWorkspaceOverlap(restored)
    }

    @Test
    fun restoreBaselineResolvesOccupiedCellsAndKeepsUserAddedItem() = runTest {
        val base = LauncherModel(pageCount = 1, items = listOf(app("a", cellX = 0, cellY = 0), app("b", cellX = 1, cellY = 0)))
        val appliedScene = LauncherModel(pageCount = 1, items = listOf(app("a", cellX = 0, cellY = 0)))
        // The user put a new icon in the cell the scene had cleared.
        val current = LauncherModel(
            pageCount = 1,
            items = listOf(app("a", cellX = 0, cellY = 0), app("user", cellX = 1, cellY = 0))
        )
        val port = FakePort(snapshot(current))
        val result = restore(port, snapshot(base), snapshot(appliedScene))
        assertEquals(1, port.writes.size)
        val restored = port.writes.single().first.model
        val byId = restored.items.associateBy { it.id }
        assertTrue(result.restored == 3)
        assertEquals(0, byId.getValue("a").cellX)
        assertEquals(1, byId.getValue("user").cellX)
        assertEquals(0, byId.getValue("user").cellY)
        assertTrue(byId.containsKey("b"))
        assertNoWorkspaceOverlap(restored)
    }

    @Test
    fun restoreBaselineKeepsUserItemOnSceneOnlyPageReachable() = runTest {
        val base = LauncherModel(pageCount = 1, items = listOf(app("base", cellX = 0, cellY = 0)))
        val appliedScene = LauncherModel(
            pageCount = 2,
            items = listOf(app("base", cellX = 0, cellY = 0), app("scenePage", page = 1, cellX = 0, cellY = 0))
        )
        val current = LauncherModel(
            pageCount = 2,
            items = listOf(
                app("base", cellX = 0, cellY = 0),
                app("scenePage", page = 1, cellX = 0, cellY = 0),
                app("userPage", page = 1, cellX = 1, cellY = 0)
            )
        )
        val port = FakePort(snapshot(current))
        restore(port, snapshot(base), snapshot(appliedScene))
        val restored = port.writes.single().first.model
        val byId = restored.items.associateBy { it.id }
        assertFalse(byId.containsKey("scenePage"))
        val userPage = byId.getValue("userPage")
        assertTrue(restored.pageCount >= 2)
        assertTrue(userPage.page in 0 until restored.pageCount)
        assertTrue(restored.defaultPage in 0 until restored.pageCount)
        assertNoWorkspaceOverlap(restored)
    }

    @Test
    @Suppress("LongMethod")
    fun restoreBaselineRestoresWallpaperOnlyWhenSceneChangedItAndUserDidNotSince() = runTest {
        val base = LauncherModel(pageCount = 1, items = listOf(app("base", cellX = 0, cellY = 0)))
        val baselineFp = fingerprint(3)
        val appliedFp = fingerprint(40)
        val recompressedFp = fingerprint(40, jitter = 2)
        assertTrue(appliedFp != recompressedFp)
        assertTrue(WallpaperFingerprint.matches(appliedFp, recompressedFp))
        val baseline = snapshot(base).copy(
            wallpaper = "__automation_baseline__.jpg",
            wallpaperFingerprint = baselineFp
        )
        val applied = snapshot(base).copy(wallpaperFingerprint = appliedFp)

        // The scene changed the wallpaper and the live one still matches it up
        // to a recompression-level difference.
        val restorePort = FakePort(snapshot(base))
        restorePort.currentFp = recompressedFp
        restore(restorePort, baseline, applied)
        assertEquals("__automation_baseline__.jpg", restorePort.writes.single().first.wallpaper)
        assertEquals(1, restorePort.currentFingerprintCalls)

        // The user changed the wallpaper during the scene: keep the current one.
        val userChangedPort = FakePort(snapshot(base))
        userChangedPort.currentFp = fingerprint(90)
        restore(userChangedPort, baseline, applied)
        assertEquals(null, userChangedPort.writes.single().first.wallpaper)
        assertEquals(1, userChangedPort.currentFingerprintCalls)

        // The scene did not change the wallpaper: skip the live fingerprint.
        val unchangedPort = FakePort(snapshot(base))
        unchangedPort.currentFp = appliedFp
        restore(unchangedPort, baseline, applied.copy(wallpaperFingerprint = baselineFp))
        assertEquals(null, unchangedPort.writes.single().first.wallpaper)
        assertEquals(0, unchangedPort.currentFingerprintCalls)

        // The scene never touched the wallpaper: skip the check entirely.
        val skippedPort = FakePort(snapshot(base))
        skippedPort.currentFp = appliedFp
        restore(skippedPort, baseline, applied.copy(wallpaperFingerprint = null))
        assertEquals(null, skippedPort.writes.single().first.wallpaper)
        assertEquals(0, skippedPort.storedFingerprintCalls)
        assertEquals(0, skippedPort.currentFingerprintCalls)
    }

    @Test
    fun restoreBaselineUsesStoredFingerprintForLegacySnapshots() = runTest {
        val base = LauncherModel(pageCount = 1, items = listOf(app("base", cellX = 0, cellY = 0)))
        val baselineFp = fingerprint(3)
        val appliedFp = fingerprint(40)
        val port = FakePort(snapshot(base))
        port.storedFingerprints["baseline.jpg"] = baselineFp
        port.storedFingerprints["applied.jpg"] = appliedFp
        port.currentFp = fingerprint(40, jitter = 2)

        val baseline = snapshot(base).copy(wallpaper = "baseline.jpg")
        val applied = snapshot(base).copy(wallpaper = "applied.jpg")
        restore(port, baseline, applied)

        val restored = port.writes.single().first
        assertEquals("baseline.jpg", restored.wallpaper)
        assertNull(restored.wallpaperFingerprint)
        assertEquals(2, port.storedFingerprintCalls)
        assertEquals(1, port.currentFingerprintCalls)
    }

    @Test
    fun restoreBaselineWithoutAppliedSnapshotKeepsCurrentHomeAndReports() = runTest {
        val currentModel = LauncherModel(pageCount = 1, items = listOf(app("current", cellX = 0, cellY = 0)))
        val currentPrefs = LauncherPrefs().withDesktop { copy(gridCols = 4) }
        val current = snapshot(currentModel, currentPrefs)
        val baseline = snapshot(
            LauncherModel(pageCount = 1, items = listOf(app("base", cellX = 2, cellY = 0)))
        )
        val port = FakePort(current)

        val missing = restore(port, baseline, null, currentPrefs)
        assertTrue(missing.baselineUnavailable)
        assertEquals(0, missing.restored)
        assertTrue(port.writes.isEmpty())
        assertEquals(1, port.reports)
        assertEquals(current, port.current)

        val unreadable = restoreRaw(
            port, SceneStateSnapshot.encode(baseline), "{not a readable snapshot", currentPrefs
        )
        assertTrue(unreadable.baselineUnavailable)
        assertEquals(0, unreadable.restored)
        assertTrue(port.writes.isEmpty())
        assertEquals(2, port.reports)
        assertEquals(current, port.current)
    }

    @Test
    fun restoreExactSceneSnapshotRestoresCapturedEditsWallpaperAndPrefs() = runTest {
        val model = LauncherModel(
            pageCount = 1,
            items = listOf(
                app("a", cellX = 0, cellY = 0),
                app("userAdded", cellX = 1, cellY = 0)
            )
        )
        val prefs = LauncherPrefs().withDesktop { copy(gridCols = 4) }
        val snapshot = SceneStateSnapshot(
            model = model,
            prefs = prefs,
            wallpaper = "__scene_end_undo__.jpg",
            wallpaperFingerprint = fingerprint(3)
        )
        val port = FakePort(snapshot(LauncherModel()))
        val repository = LauncherRepository(port)
        val result = repository.restoreSceneSnapshotExact(
            SceneStateSnapshot.encode(snapshot),
            LauncherPrefs(),
            isInstalled = { _, _ -> true },
            widgetBound = { _, _ -> false }
        )
        assertEquals(2, result.restored)
        assertEquals(model.items, port.current.model.items)
        assertEquals(4, port.current.prefs.gridCols)
        assertEquals("__scene_end_undo__.jpg", port.current.wallpaper)
        assertEquals("__scene_end_undo__.jpg", port.writes.single().first.wallpaper)
    }

    @Test
    fun restoreBaselineRescuesUserItemFromMissingSceneOnlyFolder() = runTest {
        val base = LauncherModel(pageCount = 1, items = listOf(app("base", cellX = 0, cellY = 0)))
        val appliedScene = LauncherModel(
            pageCount = 1,
            items = listOf(
                app("base", cellX = 0, cellY = 0),
                folder("sceneFolder", page = 0, cellX = 2, cellY = 0),
                app("sceneMember", container = ContainerType.FOLDER, folderId = "sceneFolder")
            )
        )
        val current = LauncherModel(
            pageCount = 1,
            items = listOf(
                app("base", cellX = 0, cellY = 0),
                folder("sceneFolder", page = 0, cellX = 2, cellY = 0),
                app("sceneMember", container = ContainerType.FOLDER, folderId = "sceneFolder"),
                app("userChild", container = ContainerType.FOLDER, folderId = "sceneFolder")
            )
        )
        val port = FakePort(snapshot(current))
        restore(port, snapshot(base), snapshot(appliedScene))
        val restored = port.writes.single().first.model
        val byId = restored.items.associateBy { it.id }
        assertFalse(byId.containsKey("sceneFolder"))
        assertFalse(byId.containsKey("sceneMember"))
        val userChild = byId.getValue("userChild")
        assertEquals(ContainerType.WORKSPACE, userChild.container)
        assertEquals(null, userChild.folderId)
        assertNoWorkspaceOverlap(restored)
    }
}
