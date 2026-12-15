@file:Suppress("MaxLineLength", "TooManyFunctions")

package com.supernova.launcher.automation

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

// Persistent automation configuration and local runtime state.
//
// Configuration (hysteresis defaults and later widget policies) is backed up.
// Runtime state (hysteresis timers, scheduled latches, manual baseline /
// override, effective scene and context winner) stays local and is never in
// an export.
object AutomationStore {

    private const val PREFS = "automation_runtime"
    private const val KEY_HYSTERESIS = "hysteresis_v1"
    private const val KEY_STATE = "state_v1"
    private const val BASELINE_FILE = "automation_baseline.json"

    @Serializable
    data class WidgetRefreshPolicy(
        val refreshOnVisibility: Boolean = true,
        val refreshOnSceneChange: Boolean = true,
        val refreshOnSystemEvents: Boolean = true
    )

    @Serializable
    data class Backup(
        val version: Int = 1,
        val hysteresis: HysteresisDefaults = HysteresisDefaults(),
        val widgetRefresh: WidgetRefreshPolicy = WidgetRefreshPolicy()
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private const val KEY_WIDGET_POLICY = "widget_refresh_v1"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hysteresis(context: Context): HysteresisDefaults =
        synchronized(lock) {
            prefs(context).getString(KEY_HYSTERESIS, null)
                ?.let { raw -> runCatching { json.decodeFromString(HysteresisDefaults.serializer(), raw) }.getOrNull() }
                ?: HysteresisDefaults()
        }

    fun saveHysteresis(context: Context, defaults: HysteresisDefaults) {
        synchronized(lock) {
            prefs(context).edit()
                .putString(KEY_HYSTERESIS, json.encodeToString(HysteresisDefaults.serializer(), defaults))
                .apply()
        }
    }

    fun widgetRefreshPolicy(context: Context): WidgetRefreshPolicy =
        synchronized(lock) {
            prefs(context).getString(KEY_WIDGET_POLICY, null)
                ?.let { raw -> runCatching { json.decodeFromString(WidgetRefreshPolicy.serializer(), raw) }.getOrNull() }
                ?: WidgetRefreshPolicy()
        }

    fun saveWidgetRefreshPolicy(context: Context, policy: WidgetRefreshPolicy) {
        synchronized(lock) {
            prefs(context).edit()
                .putString(KEY_WIDGET_POLICY, json.encodeToString(WidgetRefreshPolicy.serializer(), policy))
                .apply()
        }
    }

    fun state(context: Context): AutomationState =
        synchronized(lock) {
            prefs(context).getString(KEY_STATE, null)
                ?.let { raw -> runCatching { json.decodeFromString(AutomationState.serializer(), raw) }.getOrNull() }
                ?: AutomationState()
        }

    fun saveState(context: Context, state: AutomationState) {
        synchronized(lock) {
            prefs(context).edit()
                .putString(KEY_STATE, json.encodeToString(AutomationState.serializer(), state))
                .apply()
        }
    }

    // The implicit baseline snapshot captured before the first automatic
    // scene takes over when there is no manual scene baseline. Local only.
    fun baselineSnapshot(context: Context): String? {
        val file = File(context.applicationContext.filesDir, BASELINE_FILE)
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun saveBaselineSnapshot(context: Context, raw: String) {
        val file = File(context.applicationContext.filesDir, BASELINE_FILE)
        runCatching {
            val partial = File(file.parentFile, "$BASELINE_FILE.part")
            partial.writeText(raw)
            if (!partial.renameTo(file)) {
                file.writeText(raw)
                partial.delete()
            }
        }
    }

    fun clearBaselineSnapshot(context: Context) {
        runCatching { File(context.applicationContext.filesDir, BASELINE_FILE).delete() }
    }

    // Configuration carried in backups (runtime is deliberately absent).
    fun rawBackup(context: Context): String =
        json.encodeToString(
            Backup.serializer(),
            Backup(hysteresis = hysteresis(context), widgetRefresh = widgetRefreshPolicy(context))
        )

    // Null for unreadable input (leave current configuration alone).
    fun restoreBackup(context: Context, raw: String): Boolean {
        val backup = runCatching { json.decodeFromString(Backup.serializer(), raw) }.getOrNull() ?: return false
        saveHysteresis(context, backup.hysteresis)
        saveWidgetRefreshPolicy(context, backup.widgetRefresh)
        return true
    }
}
