package com.supernova.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.supernova.launcher.ui.LabelFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// The Android IO side of restoring a scene baseline. Kept behind an internal
// port so the real LauncherRepository.restoreSceneBaseline path can be tested
// with an in-memory store in JVM unit tests.
internal interface SceneBaselinePort {
    suspend fun currentModel(): LauncherModel
    suspend fun currentSnapshot(prefs: LauncherPrefs): SceneStateSnapshot
    suspend fun writeRestored(snapshot: SceneStateSnapshot, prefs: LauncherPrefs)
    fun repin(items: List<LauncherItem>)
    fun wallpapersEqual(first: String?, second: String?): Boolean
    fun currentWallpaperMatches(name: String?): Boolean
    fun reportBaselineUnavailable()
}

internal class AndroidSceneBaselinePort(
    private val repository: LauncherRepository,
    private val context: Context
) : SceneBaselinePort {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun currentModel(): LauncherModel = repository.modelFlow.first()

    override suspend fun currentSnapshot(prefs: LauncherPrefs): SceneStateSnapshot {
        val model = repository.modelFlow.first()
        return SceneStateSnapshot(
            model = model,
            prefs = prefs,
            customFontBase64 = withContext(Dispatchers.IO) { LabelFontStore.exportBase64(context) },
            customTransition = CustomTransitionStore.raw(context) ?: "",
            drawerMotion = DrawerMotionStore.raw(context) ?: "",
            folderOpenMotion = FolderOpenMotionStore.raw(context) ?: "",
            folderMotion = FolderMotionStore.raw(context) ?: "",
            unlockMotionSpec = UnlockMotionStore.raw(context) ?: "",
            folderOpenAnimation = FolderOpenMotionStore.animation(context).name,
            folderOpenOffset = FolderOpenMotionStore.offset(context).name,
            animationSpeedPercent = AnimationSpeedStore.get(context),
            wallpaper = null
        )
    }

    override suspend fun writeRestored(snapshot: SceneStateSnapshot, prefs: LauncherPrefs) {
        val fontPrefs = withFont(snapshot.customFontBase64, prefs)
        context.supernovaStore.edit { target ->
            target[StoreKeys.model] = json.encodeToString(snapshot.model)
            LauncherPreferences.writeAll(target, fontPrefs)
            target.remove(StoreKeys.retiredFolderSortAz)
        }
        snapshot.customTransition?.let { spec ->
            if (spec.isBlank()) CustomTransitionStore.clear(context)
            else CustomTransitionStore.save(context, spec)
        }
        snapshot.drawerMotion?.let { DrawerMotionStore.restore(context, it) }
        snapshot.folderOpenMotion?.let { FolderOpenMotionStore.restore(context, it) }
        snapshot.folderMotion?.let { FolderMotionStore.restore(context, it) }
        snapshot.unlockMotionSpec?.let { UnlockMotionStore.restore(context, it) }
        snapshot.folderOpenAnimation?.let { name ->
            FolderOpenMotionStore.setAnimation(
                context, com.supernova.launcher.ui.FolderOpenAnimation.fromName(name)
            )
        }
        snapshot.folderOpenOffset?.let { name ->
            FolderOpenMotionStore.setOffset(
                context, com.supernova.launcher.ui.FolderOpenOffset.fromName(name)
            )
        }
        snapshot.animationSpeedPercent?.let { AnimationSpeedStore.set(context, it) }
        snapshot.wallpaper?.let { name ->
            if (!SceneWallpapers.apply(context, name)) {
                com.supernova.launcher.Diagnostics.note(
                    "restore automation baseline", "Restored layout, but could not set baseline wallpaper"
                )
            }
        }
    }

    override fun repin(items: List<LauncherItem>) {
        ShortcutPins.repin(context, items)
    }

    override fun wallpapersEqual(first: String?, second: String?): Boolean =
        SceneWallpapers.same(context, first, second)

    override fun currentWallpaperMatches(name: String?): Boolean =
        SceneWallpapers.matchesCurrent(context, name)

    override fun reportBaselineUnavailable() {
        com.supernova.launcher.Diagnostics.note(
            "restore automation baseline",
            "Applied scene snapshot missing or unreadable; kept current home"
        )
    }

    @Suppress("ReturnCount")
    private fun withFont(base64: String?, prefs: LauncherPrefs): LauncherPrefs {
        if (base64 == null) {
            LabelFontStore.clear(context)
            return prefs
        }
        if (base64.isBlank()) {
            LabelFontStore.clear(context)
            return prefs.withDesktop { copy(labelFont = LabelFont.DEFAULT) }
        }
        val stored = LabelFontStore.importBase64(context, base64) == LabelFontStore.Result.STORED
        return if (stored) prefs else prefs.withDesktop { copy(labelFont = LabelFont.DEFAULT) }
    }
}
