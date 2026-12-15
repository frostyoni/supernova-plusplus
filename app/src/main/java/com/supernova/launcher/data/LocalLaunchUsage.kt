package com.supernova.launcher.data

import android.content.Context

// Launcher-originated launches counted per app for the current clock hour.
// This is deliberately local and narrow: it is not Android Usage Access and
// says nothing about apps opened outside this launcher. Used by the
// HOURLY_USAGE automation condition; never part of backups.
object LocalLaunchUsage {

    private const val PREFS = "local_launch_usage"
    private const val HOUR_MS = 3_600_000L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun hourId(nowMs: Long): Long = Math.floorDiv(nowMs, HOUR_MS)

    fun record(context: Context, packageName: String, nowMs: Long = System.currentTimeMillis()) {
        if (packageName.isBlank()) return
        val p = prefs(context)
        val hour = hourId(nowMs)
        val prefix = "$hour:"
        val key = prefix + packageName
        val editor = p.edit()
        for (existing in p.all.keys) {
            if (!existing.startsWith(prefix)) editor.remove(existing)
        }
        val count = (p.all[key] as? Int) ?: 0
        editor.putInt(key, count + 1).apply()
    }

    fun counts(context: Context, nowMs: Long = System.currentTimeMillis()): Map<String, Int> {
        val prefix = "${hourId(nowMs)}:"
        return prefs(context).all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix)) return@mapNotNull null
            val packageName = key.removePrefix(prefix)
            val count = (value as? Int) ?: return@mapNotNull null
            if (packageName.isBlank() || count <= 0) null else packageName to count
        }.toMap()
    }
}
