@file:Suppress("MaxLineLength", "TooManyFunctions", "ReturnCount", "NestedBlockDepth")

package com.supernova.launcher.automation

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.SceneWallpapers
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// Persistent automation configuration and local runtime state.
//
// Configuration (hysteresis defaults and later widget policies) is backed up.
// Runtime state (hysteresis timers, scheduled latches, manual baseline /
// override, effective scene and context winner) stays local and is never in
// an export.
object AutomationStore {

    // Configuration is its own SharedPreferences file so Android backup can
    // include hysteresis/widget policy/condition groups while excluding the
    // runtime file (timers, manual override and scene latches).
    private const val PREFS_CONFIG = "automation_config"
    private const val PREFS_RUNTIME = "automation_runtime"
    private const val KEY_HYSTERESIS = "hysteresis_v1"
    private const val KEY_ENABLED = "enabled_v1"
    private const val KEY_STATE = "state_v1"
    private const val BASELINE_FILE = "automation_scene_baseline.json"
    private const val APPLIED_FILE = "automation_scene_applied.json"
    private const val LEGACY_BASELINE_FILE = "automation_baseline.json"

    @Serializable
    data class WidgetRefreshPolicy(
        val refreshOnVisibility: Boolean = true,
        val refreshOnSceneChange: Boolean = true,
        val refreshOnSystemEvents: Boolean = true
    )

    const val BACKUP_VERSION = 2

    @Serializable
    data class Backup(
        val version: Int = BACKUP_VERSION,
        val enabled: Boolean = true,
        val hysteresis: HysteresisDefaults = HysteresisDefaults(),
        val widgetRefresh: WidgetRefreshPolicy = WidgetRefreshPolicy(),
        val conditionGroups: List<ConditionGroup> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private const val KEY_WIDGET_POLICY = "widget_refresh_v1"
    private const val KEY_CONDITION_GROUPS = "condition_groups_v1"
    private val groupSerializer = ListSerializer(ConditionGroup.serializer())

    private fun configPrefs(context: Context): SharedPreferences {
        val app = context.applicationContext
        val config = app.getSharedPreferences(PREFS_CONFIG, Context.MODE_PRIVATE)
        val legacy = app.getSharedPreferences(PREFS_RUNTIME, Context.MODE_PRIVATE)
        val legacyKeys = listOf(KEY_HYSTERESIS, KEY_WIDGET_POLICY, KEY_CONDITION_GROUPS)
        if (legacyKeys.any { legacy.contains(it) }) {
            val move = legacyKeys.filter { !config.contains(it) && legacy.contains(it) }
            if (move.isNotEmpty()) {
                val editor = config.edit()
                move.forEach { key -> legacy.getString(key, null)?.let { editor.putString(key, it) } }
                editor.apply()
            }
            legacy.edit().apply {
                legacyKeys.forEach { remove(it) }
            }.apply()
        }
        return config
    }

    private fun runtimePrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_RUNTIME, Context.MODE_PRIVATE)

    // Master switch: off stops automatic evaluation, foreground listeners,
    // background wakeups and process receivers while keeping the configured
    // scenes, contexts, macros and history for when it is turned back on.
    fun isEnabled(context: Context): Boolean =
        synchronized(lock) { configPrefs(context).getBoolean(KEY_ENABLED, true) }

    fun setEnabled(context: Context, enabled: Boolean) {
        synchronized(lock) {
            if (configPrefs(context).getBoolean(KEY_ENABLED, true) == enabled) return
            configPrefs(context).edit { putBoolean(KEY_ENABLED, enabled) }
        }
    }

    fun hysteresis(context: Context): HysteresisDefaults =
        synchronized(lock) {
            configPrefs(context).getString(KEY_HYSTERESIS, null)
                ?.let { raw -> runCatching { json.decodeFromString(HysteresisDefaults.serializer(), raw) }.getOrNull() }
                ?: HysteresisDefaults()
        }

    fun saveHysteresis(context: Context, defaults: HysteresisDefaults) {
        synchronized(lock) {
            configPrefs(context).edit()
                .putString(KEY_HYSTERESIS, json.encodeToString(HysteresisDefaults.serializer(), defaults))
                .apply()
        }
    }

    fun widgetRefreshPolicy(context: Context): WidgetRefreshPolicy =
        synchronized(lock) {
            configPrefs(context).getString(KEY_WIDGET_POLICY, null)
                ?.let { raw -> runCatching { json.decodeFromString(WidgetRefreshPolicy.serializer(), raw) }.getOrNull() }
                ?: WidgetRefreshPolicy()
        }

    fun saveWidgetRefreshPolicy(context: Context, policy: WidgetRefreshPolicy) {
        synchronized(lock) {
            configPrefs(context).edit()
                .putString(KEY_WIDGET_POLICY, json.encodeToString(WidgetRefreshPolicy.serializer(), policy))
                .apply()
        }
    }

    fun conditionGroups(context: Context): List<ConditionGroup> =
        synchronized(lock) {
            configPrefs(context).getString(KEY_CONDITION_GROUPS, null)
                ?.let { raw -> runCatching { json.decodeFromString(groupSerializer, raw) }.getOrNull() }
                ?: emptyList()
        }

    fun saveConditionGroups(context: Context, groups: List<ConditionGroup>) {
        synchronized(lock) {
            configPrefs(context).edit()
                .putString(KEY_CONDITION_GROUPS, json.encodeToString(groupSerializer, groups))
                .apply()
        }
    }

    fun state(context: Context): AutomationState =
        synchronized(lock) {
            runtimePrefs(context).getString(KEY_STATE, null)
                ?.let { raw -> runCatching { json.decodeFromString(AutomationState.serializer(), raw) }.getOrNull() }
                ?: AutomationState()
        }

    fun saveState(context: Context, state: AutomationState) {
        synchronized(lock) {
            runtimePrefs(context).edit {
                putString(KEY_STATE, json.encodeToString(AutomationState.serializer(), state))
            }
        }
    }

    // The implicit baseline snapshot captured fresh whenever the launcher
    // leaves its baseline for an automatic scene. Local only, excluded from
    // backups, cleared after a successful baseline restore.
    fun baselineSnapshot(context: Context): String? {
        val file = File(context.applicationContext.filesDir, BASELINE_FILE)
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun saveBaselineSnapshot(context: Context, raw: String): Boolean {
        val app = context.applicationContext
        // A new baseline invalidates any earlier applied-scene state.
        clearAppliedSceneSnapshot(app)
        return writeAtomic(File(app.filesDir, BASELINE_FILE), raw)
    }

    // State the active automatic scene (or Test preview) actually put on
    // screen. Used as the middle point of the three-way restore merge so
    // edits made during the scene survive. Local only like the baseline.
    fun appliedSceneSnapshot(context: Context): String? {
        val file = File(context.applicationContext.filesDir, APPLIED_FILE)
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun saveAppliedSceneSnapshot(context: Context, raw: String): Boolean {
        val app = context.applicationContext
        val file = File(app.filesDir, APPLIED_FILE)
        val saved = writeAtomic(file, raw)
        if (!saved) {
            // Never leave a stale applied snapshot behind for a later restore.
            runCatching { file.delete() }
            runCatching { File(app.filesDir, "$APPLIED_FILE.part").delete() }
            SceneWallpapers.delete(app, "${SceneWallpapers.SCENE_APPLIED_SLOT}.jpg")
        }
        return saved
    }

    fun clearAppliedSceneSnapshot(context: Context) {
        val app = context.applicationContext
        runCatching { File(app.filesDir, APPLIED_FILE).delete() }
        runCatching { File(app.filesDir, "$APPLIED_FILE.part").delete() }
        SceneWallpapers.delete(app, "${SceneWallpapers.SCENE_APPLIED_SLOT}.jpg")
    }

    private fun writeAtomic(file: File, raw: String): Boolean = runCatching {
        val partial = File(file.parentFile, "${file.name}.part")
        partial.writeText(raw)
        runCatching {
            Files.move(
                partial.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
        }.recoverCatching {
            Files.move(partial.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }.getOrThrow()
    }.isSuccess

    fun clearBaselineSnapshot(context: Context) {
        val app = context.applicationContext
        runCatching { File(app.filesDir, BASELINE_FILE).delete() }
        runCatching { File(app.filesDir, "$BASELINE_FILE.part").delete() }
        clearAppliedSceneSnapshot(app)
        runCatching { File(app.filesDir, LEGACY_BASELINE_FILE).delete() }
        SceneWallpapers.delete(app, "${SceneWallpapers.AUTOMATION_BASELINE_SLOT}.jpg")
    }

    // Pre-v1.1.12 builds left an automation_baseline.json that could hold a
    // weeks-old full backup. Never read it again; remove it on startup.
    fun discardLegacyBaseline(context: Context) {
        runCatching {
            File(context.applicationContext.filesDir, LEGACY_BASELINE_FILE).delete()
        }
    }

    // Configuration carried in backups (runtime is deliberately absent).
    fun rawBackup(context: Context): String =
        json.encodeToString(
            Backup.serializer(),
            Backup(
                version = BACKUP_VERSION,
                enabled = isEnabled(context),
                hysteresis = hysteresis(context),
                widgetRefresh = widgetRefreshPolicy(context),
                conditionGroups = conditionGroups(context)
            )
        )

    // Decode a backup through the version gate. Null covers unreadable JSON
    // and versions newer than this build understands, so a future backup
    // leaves the current configuration alone instead of restoring a partial
    // view of it. Older versions migrate forward from their defaults.
    fun decodeBackup(raw: String): Backup? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val version = root["version"]?.jsonPrimitive?.intOrNull ?: BACKUP_VERSION
        if (version !in 1..BACKUP_VERSION) return null
        val decoded = runCatching { json.decodeFromString(Backup.serializer(), raw) }.getOrNull() ?: return null
        // Versions 1..BACKUP_VERSION step forward here before returning a
        // current Backup; future versions were rejected above.
        return decoded.copy(version = BACKUP_VERSION)
    }

    // False for unreadable or newer input (leave current configuration alone).
    fun restoreBackup(context: Context, raw: String): Boolean {
        val backup = decodeBackup(raw) ?: return false
        setEnabled(context, backup.enabled)
        saveHysteresis(context, backup.hysteresis)
        saveWidgetRefreshPolicy(context, backup.widgetRefresh)
        saveConditionGroups(context, backup.conditionGroups)
        return true
    }
}
