package com.supernova.launcher.automation

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationBaselineSessionTest {

    private class FakeStore(
        var raw: String? = null,
        var failSave: Boolean = false
    ) : AutomationBaselineSession.Store {
        var clears = 0
        var saves = 0

        override fun read(): String? = raw
        override fun save(raw: String): Boolean {
            saves++
            if (failSave) return false
            this.raw = raw
            return true
        }
        override fun clear() {
            clears++
            raw = null
        }
    }

    @Test
    fun freshSnapshotOnEveryLeaveAndKeptBetweenAutomaticScenes() = runTest {
        val store = FakeStore()
        val session = AutomationBaselineSession(store)
        var currentBaseline = "monday-layout"
        var captures = 0

        // First automatic scene: captures the current baseline.
        val first = session.captureBeforeScene(BASELINE_KEY, "scene-a", null) {
            captures++
            currentBaseline
        }
        assertEquals(AutomationBaselineSession.CaptureResult.Captured("monday-layout"), first)
        assertEquals("monday-layout", store.raw)
        assertEquals(1, captures)

        // Moving between automatic scenes must keep the original baseline.
        val switch = session.captureBeforeScene("scene-a", "scene-b", null) {
            captures++
            "must-not-be-used"
        }
        assertEquals(AutomationBaselineSession.CaptureResult.NotNeeded, switch)
        assertEquals(1, captures)
        assertEquals("monday-layout", store.raw)

        // Ending the scene restores and clears the snapshot.
        assertEquals("monday-layout", session.snapshotToRestore())
        session.restoreSucceeded()
        assertNull(store.raw)

        // The user edits the baseline, then another scene comes and goes: the
        // fresh snapshot captures Tuesday, not Monday.
        currentBaseline = "tuesday-layout"
        val second = session.captureBeforeScene(BASELINE_KEY, "scene-a", null) {
            captures++
            currentBaseline
        }
        assertEquals(AutomationBaselineSession.CaptureResult.Captured("tuesday-layout"), second)
        assertEquals("tuesday-layout", session.snapshotToRestore())
        session.restoreSucceeded()
        assertNull(store.raw)
        assertEquals(2, captures)
    }

    @Test
    fun failedCaptureOrSaveAbortsAndNeverLeavesStaleSnapshot() = runTest {
        val store = FakeStore(raw = "weeks-old-snapshot")
        val session = AutomationBaselineSession(store)

        val captureFailed = session.captureBeforeScene(BASELINE_KEY, "scene-a", null) { null }
        assertEquals(AutomationBaselineSession.CaptureResult.Failed, captureFailed)
        assertNull(store.raw)
        assertTrue(store.clears >= 1)

        store.raw = "weeks-old-snapshot"
        store.failSave = true
        val saveFailed = session.captureBeforeScene(BASELINE_KEY, "scene-a", null) { "fresh" }
        assertEquals(AutomationBaselineSession.CaptureResult.Failed, saveFailed)
        assertNull(store.raw)

        val thrown = session.captureBeforeScene(BASELINE_KEY, "scene-a", null) {
            throw IllegalStateException("disk full")
        }
        assertEquals(AutomationBaselineSession.CaptureResult.Failed, thrown)
        assertNull(store.raw)
    }

    @Test
    fun manualSceneAndFailedRestorePathsKeepBaselineLifecycleHonest() = runTest {
        val store = FakeStore()
        val session = AutomationBaselineSession(store)
        session.captureBeforeScene(BASELINE_KEY, "scene-a", null) { "saved" }

        // A failed restore keeps the snapshot for a later retry.
        assertEquals("saved", session.snapshotToRestore())
        assertEquals("saved", store.raw)

        // Applying a manual scene makes that scene the baseline; the old
        // implicit automatic baseline is discarded.
        session.manualSceneApplied()
        assertNull(store.raw)

        // A manual baseline in state prevents capturing an implicit one.
        val skipped = session.captureBeforeScene(BASELINE_KEY, "scene-a", "manual-scene") { "unused" }
        assertEquals(AutomationBaselineSession.CaptureResult.NotNeeded, skipped)
        assertNull(store.raw)
    }
}
