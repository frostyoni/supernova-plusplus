package com.supernova.launcher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Contextual dock settings: the master switch, auto-turn, and the contexts
// the user made. Kept apart from LauncherPrefs, which is at its field limit.
object ContextualDockStore {

    private const val PREFS = "contextual_dock"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_AUTO_TURN = "auto_turn"
    private const val KEY_RULES = "rules"

    private val version = MutableStateFlow(0)
    val changes: StateFlow<Int> = version.asStateFlow()

    @Volatile
    private var cachedRules: List<ContextRule>? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        if (isEnabled(context) == enabled) return
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        version.value++
    }

    // Off by default: the dock glows and offers the page; the user swipes.
    fun autoTurn(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO_TURN, false)

    fun setAutoTurn(context: Context, on: Boolean) {
        if (autoTurn(context) == on) return
        prefs(context).edit().putBoolean(KEY_AUTO_TURN, on).apply()
        version.value++
    }

    fun rules(context: Context): List<ContextRule> =
        cachedRules ?: ContextRules.parse(prefs(context).getString(KEY_RULES, null)).also { cachedRules = it }

    fun saveRules(context: Context, rules: List<ContextRule>) {
        cachedRules = rules
        prefs(context).edit().putString(KEY_RULES, ContextRules.encode(rules)).apply()
        version.value++
    }

    // Everything the backup carries: the switches and the contexts.
    fun raw(context: Context): String =
        ContextRules.encodeBackup(
            ContextualDockBackup(
                enabled = isEnabled(context),
                autoTurn = autoTurn(context),
                rules = rules(context)
            )
        )

    // A backup from before this feature (or unreadable) leaves the settings alone.
    fun restore(context: Context, raw: String) {
        val backup = ContextRules.parseBackup(raw) ?: return
        setEnabled(context, backup.enabled)
        setAutoTurn(context, backup.autoTurn)
        saveRules(context, backup.rules)
    }
}
