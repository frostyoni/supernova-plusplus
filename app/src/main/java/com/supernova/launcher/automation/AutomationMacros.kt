@file:Suppress("ReturnCount", "MaxLineLength", "TooManyFunctions", "MagicNumber")

package com.supernova.launcher.automation

import android.content.Context
import com.supernova.launcher.search.BangMacros
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
    // May contain {1}, {2} … placeholders supplied when the shortcut runs.
    val target: String = "",
    // Page number (NAVIGATE_PAGE), stack member index, wait seconds.
    val number: Int? = null,
    // 1-based argument used for the numeric field instead of `number`.
    val numberArg: Int? = null,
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
    val version: Int = AutomationMacros.BACKUP_VERSION,
    val macros: List<AutomationMacro> = emptyList()
)

// Structured macros replace the old single-line scene/folder aliases while
// still reading them for backups and in-place upgrades. No scripting language
// is parsed: every step is one of the bounded MacroActionKind values.
object AutomationMacros {

    private const val PREFS = "automation_macros"
    private const val KEY_JSON = "macros_v1"
    private const val KEY_MIGRATED = "legacy_migrated"
    const val BACKUP_VERSION = 2
    private val ARG_PATTERN = Regex("\\{([1-9][0-9]*)\\}")

    // Tokens that belong to built-in bangs and cannot be used by macros.
    val RESERVED = setOf(
        "a", "apps", "f", "fol", "folder", "folders", "c", "con", "contact", "contacts",
        "s", "shortcut", "shortcuts", "card", "cards", "calc", "calculator",
        "settings", "scene", "scenes", "p", "page", "w", "widget"
    )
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
            .putString(KEY_JSON, json.encodeToString(MacroBackup.serializer(), MacroBackup(version = BACKUP_VERSION, macros = macros)))
            .putBoolean(KEY_MIGRATED, true)
            .apply()
    }

    fun raw(context: Context): String =
        json.encodeToString(
            MacroBackup.serializer(),
            MacroBackup(version = BACKUP_VERSION, macros = list(context))
        )

    // Version-gated decode: versions 1..BACKUP_VERSION are accepted and
    // returned as the current version; newer backups are rejected rather than
    // restoring steps/actions this build cannot run.
    fun decodeBackup(raw: String): MacroBackup? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val version = root["version"]?.jsonPrimitive?.intOrNull ?: BACKUP_VERSION
        if (version !in 1..BACKUP_VERSION) return null
        return runCatching { json.decodeFromString(MacroBackup.serializer(), raw) }.getOrNull()
            ?.copy(version = BACKUP_VERSION)
    }

    fun restore(context: Context, raw: String): Boolean {
        val backup = decodeBackup(raw) ?: return false
        save(context, backup.macros)
        return true
    }

    fun tokenIsValid(token: String): Boolean =
        token.matches(Regex("[a-z0-9_-]{1,24}")) && token !in RESERVED

    // Derive a friendly, unique !token from a human name for the shortcut
    // wizard. Existing tokens and reserved bangs get a numeric suffix.
    fun uniqueToken(desiredName: String, taken: Set<String>): String {
        val base = desiredName.trim().lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "")
            .replace(Regex("^[-_]+|[-_]+$"), "")
            .take(24)
            .ifBlank { "macro" }
            .let { if (it in RESERVED) (it.take(18) + "macro") else it }
        val lowerTaken = taken.mapTo(HashSet()) { it.lowercase() }
        if (base !in RESERVED && base !in lowerTaken) return base
        var n = 2
        while (true) {
            val suffix = n.toString()
            val stem = base.take((24 - suffix.length).coerceAtLeast(1))
            val candidate = stem + suffix
            if (candidate !in RESERVED && candidate !in lowerTaken) return candidate
            n++
        }
    }

    fun newMacro(token: String, name: String, steps: List<MacroStep>): AutomationMacro =
        AutomationMacro(id = UUID.randomUUID().toString(), token = token.trim().removePrefix("!").lowercase(), name = name, steps = steps)

    // Moves one step by delta places, clamping at the ends. Returns the same
    // macro when the move would not change anything.
    fun moveStep(macro: AutomationMacro, index: Int, delta: Int): AutomationMacro {
        if (index !in macro.steps.indices || delta == 0) return macro
        val target = (index + delta).coerceIn(0, macro.steps.lastIndex)
        if (target == index) return macro
        val steps = macro.steps.toMutableList()
        val step = steps.removeAt(index)
        steps.add(target, step)
        return macro.copy(steps = steps)
    }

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

    // The text after the !token, parsed as space-separated arguments with
    // simple single/double quoting. A parameterized macro shows an inline
    // command row and runs on Enter/tap instead of firing while the token is
    // being typed.
    fun argumentText(query: String): String {
        val text = query.trimStart()
        if (!text.startsWith('!')) return ""
        val separator = text.indexOf(' ')
        return if (separator < 0) "" else text.substring(separator + 1).trim()
    }

    fun parseArguments(raw: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        for (ch in raw) {
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' -> escaped = true
                quote != null -> if (ch == quote) quote = null else current.append(ch)
                ch == '"' || ch == '\'' -> quote = ch
                ch.isWhitespace() -> if (current.isNotEmpty()) {
                    out += current.toString()
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        if (escaped) current.append('\\')
        if (current.isNotEmpty()) out += current.toString()
        return out
    }

    fun argumentIndex(raw: String): Int? =
        Regex("^\\{([1-9][0-9]*)\\}$").matchEntire(raw.trim())?.groupValues?.get(1)?.toIntOrNull()

    fun requiredArguments(macro: AutomationMacro): Int = macro.steps.maxOfOrNull { step ->
        val targetMax = ARG_PATTERN.findAll(step.target)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull() ?: 0
        maxOf(targetMax, step.numberArg ?: 0)
    } ?: 0

    // Returns null when a placeholder refers to an argument that was not
    // supplied. Text with no placeholders comes back unchanged.
    fun substitute(text: String, args: List<String>): String? {
        var missing = false
        val result = ARG_PATTERN.replace(text) { match ->
            val index = match.groupValues[1].toIntOrNull()
            val value = index?.let { args.getOrNull(it - 1) }
            if (value == null) {
                missing = true
                match.value
            } else {
                value
            }
        }
        return if (missing) null else result
    }

    fun resolveNumber(step: MacroStep, args: List<String>): Int? {
        val argIndex = step.numberArg ?: return step.number
        return args.getOrNull(argIndex - 1)?.trim()?.toIntOrNull()
    }

    // True when the macro can run without user-supplied arguments (safe for
    // scene activate/deactivate macros and nested steps with no argument UI).
    fun runnableWithoutArguments(macro: AutomationMacro): Boolean =
        requiredArguments(macro) == 0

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
