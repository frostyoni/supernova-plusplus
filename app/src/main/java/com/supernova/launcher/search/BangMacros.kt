package com.supernova.launcher.search

import android.content.Context

// Local user aliases: "!work scene:Work" or "!photos folder:Camera".
// Stored in a small prefs file (rides backups only when exported with settings
// that include this file later); no internet, no new permissions.
object BangMacros {
    private const val PREFS = "bang_macros"
    private const val KEY = "lines"

    data class Macro(val token: String, val kind: Kind, val target: String) {
        enum class Kind { SCENE, FOLDER }
    }

    fun raw(context: Context): String =
        prefs(context).getString(KEY, "").orEmpty()

    fun save(context: Context, text: String) {
        prefs(context).edit().putString(KEY, text).apply()
    }

    fun parse(context: Context): List<Macro> = parseLines(raw(context))

    fun parseLines(text: String): List<Macro> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith('#') }
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"), limit = 2)
                if (parts.size < 2) return@mapNotNull null
                val token = parts[0].removePrefix("!").lowercase()
                if (token.isBlank()) return@mapNotNull null
                val action = parts[1]
                val sep = action.indexOf(':')
                if (sep <= 0) return@mapNotNull null
                val kind = when (action.substring(0, sep).lowercase()) {
                    "scene" -> Macro.Kind.SCENE
                    "folder" -> Macro.Kind.FOLDER
                    else -> return@mapNotNull null
                }
                val target = action.substring(sep + 1).trim()
                if (target.isBlank()) return@mapNotNull null
                Macro(token, kind, target)
            }
            .toList()

    fun match(context: Context, query: String): Macro? {
        val text = query.trimStart()
        if (!text.startsWith('!')) return null
        val token = text.drop(1).substringBefore(' ').lowercase()
        if (token.isBlank()) return null
        return parse(context).firstOrNull { it.token == token }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
