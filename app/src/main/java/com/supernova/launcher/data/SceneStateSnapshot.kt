package com.supernova.launcher.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Scoped state that applying an automatic/manual scene or its Test preview can
// change. Kept apart from a full backup so returning from a scene restores
// layout, scene-related preferences and appearance/motion state without
// undoing macros, contexts, condition groups, themes or settings made while
// the scene was active.
@Serializable
data class SceneStateSnapshot(
    val version: Int = 1,
    val model: LauncherModel,
    val prefs: LauncherPrefs,
    val customFontBase64: String? = null,
    val customTransition: String? = null,
    val drawerMotion: String? = null,
    val folderOpenMotion: String? = null,
    val folderMotion: String? = null,
    val unlockMotionSpec: String? = null,
    val folderOpenAnimation: String? = null,
    val folderOpenOffset: String? = null,
    val animationSpeedPercent: Int? = null,
    val wallpaper: String? = null,
    val wallpaperFingerprint: String? = null
) {
    // Scene definitions are edited live and must survive a restore; only the
    // layout/setting payload comes back from the snapshot.
    fun prefsWithScenes(scenes: String): LauncherPrefs =
        prefs.withAppearance { copy(scenes = scenes) }

    companion object {
        private const val VERSION = 1
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun encode(snapshot: SceneStateSnapshot): String =
            json.encodeToString(serializer(), snapshot.copy(version = VERSION))

        fun decode(raw: String): SceneStateSnapshot? = runCatching {
            json.decodeFromString(serializer(), raw)
        }.getOrNull()?.takeIf { it.version == VERSION }

        // Existing scene layout files are full BackupPayload JSONs. Applying a
        // scene only takes its layout, scene settings and label font; the rest
        // of that historical backup (macros, contexts, automation, themes,
        // transition presets, feature stores) is no part of a scene.
        fun layoutFromBackup(raw: String): SceneStateSnapshot? = runCatching {
            val payload = json.decodeFromString(BackupPayload.serializer(), raw)
            SceneStateSnapshot(
                model = payload.model,
                prefs = payload.prefs,
                customFontBase64 = payload.customFontBase64,
                wallpaper = null,
                wallpaperFingerprint = null
            )
        }.getOrNull()
    }
}
