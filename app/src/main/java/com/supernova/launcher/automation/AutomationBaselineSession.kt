package com.supernova.launcher.automation

// Baseline snapshot lifecycle for automatic scenes. Extracted from the hub so
// its rules are testable without Android:
//  - capture a fresh snapshot every time the launcher leaves the baseline
//    (never reuse a snapshot left over from an earlier scene or install);
//  - abort the scene application when capturing or saving fails, clearing any
//    old snapshot so a failed save can never fall back to stale state;
//  - keep the snapshot while moving between automatic scenes;
//  - clear it only after a successful baseline restore, or when a manual scene
//    replaces the automatic baseline.
class AutomationBaselineSession(private val store: Store) {

    interface Store {
        fun read(): String?
        fun save(raw: String): Boolean
        fun clear()
    }

    sealed interface CaptureResult {
        data class Captured(val snapshot: String) : CaptureResult
        data object NotNeeded : CaptureResult
        data object Failed : CaptureResult
    }

    fun needsFreshBaseline(
        appliedSceneKey: String,
        targetKey: String,
        manualBaselineSceneId: String?
    ): Boolean = appliedSceneKey == BASELINE_KEY &&
        targetKey != BASELINE_KEY &&
        manualBaselineSceneId == null

    @Suppress("ReturnCount")
    suspend fun captureBeforeScene(
        appliedSceneKey: String,
        targetKey: String,
        manualBaselineSceneId: String?,
        capture: suspend () -> String?
    ): CaptureResult {
        if (!needsFreshBaseline(appliedSceneKey, targetKey, manualBaselineSceneId)) {
            return CaptureResult.NotNeeded
        }
        // Drop any earlier snapshot first: a failed capture/save must abort
        // the scene rather than leave stale state available later.
        store.clear()
        val snapshot = runCatching { capture() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return CaptureResult.Failed
        val saved = runCatching { store.save(snapshot) }.getOrDefault(false)
        if (!saved) {
            store.clear()
            return CaptureResult.Failed
        }
        return CaptureResult.Captured(snapshot)
    }

    fun snapshotToRestore(): String? =
        runCatching { store.read() }.getOrNull()?.takeIf { it.isNotBlank() }

    fun restoreSucceeded() {
        store.clear()
    }

    fun manualSceneApplied() {
        store.clear()
    }
}
