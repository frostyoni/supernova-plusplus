@file:Suppress("ReturnCount", "MaxLineLength")

package com.supernova.launcher.automation

import android.content.Context
import com.supernova.launcher.search.BangMacros
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
enum class MacroActionKind {
    APPLY_SCENE,
    RELEASE_MANUAL_OVERRIDE,
    LAUNCH_APP,
    SHOW_POPUP_WIDGET,
    SELECT_WIDGET_STACK_MEMBER,
    NAVIGATE_PAGE,
    NAVIGATE_WIDGET,
    OPEN_FOLDER,
    WAIT,
    RUN_MACRO
}

@Serializable
enum class MacroConditionKind {
    CHARGING_ANY,
    NOT_CHARGING,
    BLUETOOTH_AUDIO,
    WIRED_HEADPHONES,
    MEDIA_PLAYING,
    SCENE_ACTIVE,
    MANUAL_OVERRIDE
}

@Serializable
data class MacroCondition(
    val kind: MacroConditionKind,
    val value: String = ""
)

@Serializable
data class MacroStep(
    val action: MacroActionKind,
    // Scene/folder/item id or name, app component, or macro token/id.
    val target: String = "",
    // Page number (NAVIGATE_PAGE), stack member index, wait seconds.
    val number: Int? = null,
    val onlyIf: MacroCondition? = null
)

@Serializable
data class AutomationMacro(
    val id: String,
    val token: String,
    val name: String = "",
    val steps: List<MacroStep> = emptyList()
)

@Serializable
data class MacroBackup(
    val version: Int = 1,
    val macros: List<AutomationMacro> = emptyList()
)

// Structured macros replace the old single-line scene/folder aliases while
// still reading them for backups and in-place upgrades. No scripting language
// is parsed: every step is one of the bounded MacroActionKind values.
object AutomationMacros {

    private const val PREFS = "automation_macros"
    private const val KEY_JSON = "macros_v1"
    private const val KEY_MIGRATED = "legacy_migrated"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(context: Context): List<AutomationMacro> {
        val raw = prefs(context).getString(KEY_JSON, null)
        if (raw != null) {
            return runCatching {
                json.decodeFromString(MacroBackup.serializer(), raw).macros
            }.getOrDefault(emptyList())
        }
        // First read after upgrade: convert legacy !token scene:/folder:.
        val legacy = BangMacros.raw(context)
        val migrated = fromLegacyLines(legacy)
        if (legacy.isNotBlank() || prefs(context).getBoolean(KEY_MIGRATED, false)) {
            save(context, migrated)
            prefs(context).edit().putBoolean(KEY_MIGRATED, true).apply()
        }
        return migrated
    }

    fun save(context: Context, macros: List<AutomationMacro>) {
        prefs(context).edit()
            .putString(KEY_JSON, json.encodeToString(MacroBackup.serializer(), MacroBackup(macros = macros)))
            .putBoolean(KEY_MIGRATED, true)
            .apply()
    }

    fun raw(context: Context): String =
        json.encodeToString(MacroBackup.serializer(), MacroBackup(macros = list(context)))

    fun restore(context: Context, raw: String): Boolean {
        val backup = runCatching { json.decodeFromString(MacroBackup.serializer(), raw) }.getOrNull() ?: return false
        save(context, backup.macros)
        return true
    }

    fun newMacro(token: String, name: String, steps: List<MacroStep>): AutomationMacro =
        AutomationMacro(id = UUID.randomUUID().toString(), token = token.trim().removePrefix("!").lowercase(), name = name, steps = steps)

    fun findByToken(context: Context, token: String): AutomationMacro? {
        val clean = token.trim().removePrefix("!").lowercase()
        return list(context).firstOrNull { it.token.equals(clean, ignoreCase = true) }
    }

    fun match(context: Context, query: String): AutomationMacro? {
        val text = query.trimStart()
        if (!text.startsWith('!')) return null
        val token = text.drop(1).substringBefore(' ').lowercase()
        if (token.isBlank()) return null
        return findByToken(context, token)
    }

    // Legacy lines are only scene/folder aliases; they become one-step
    // macros with the same tokens, so existing !work and !photos keep working.
    fun fromLegacyLines(text: String): List<AutomationMacro> =
        BangMacros.parseLines(text).map { macro ->
            val step = when (macro.kind) {
                BangMacros.Macro.Kind.SCENE -> MacroStep(MacroActionKind.APPLY_SCENE, macro.target)
                BangMacros.Macro.Kind.FOLDER -> MacroStep(MacroActionKind.OPEN_FOLDER, macro.target)
            }
            AutomationMacro(
                id = "legacy-${macro.token}",
                token = macro.token,
                name = macro.target,
                steps = listOf(step)
            )
        }.distinctBy { it.token }
}
