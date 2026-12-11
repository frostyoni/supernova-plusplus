package com.supernova.launcher.data

import android.content.Context

// Custom global animation speed multiplier (percent, 10..500 -> 0.10x..5.00x).
// Kept outside LauncherPrefs so the serialized prefs class stays within the
// JVM/DEX 255-slot constructor limit.
object AnimationSpeedStore {

    private const val PREFS_NAME = "animation_speed"
    private const val KEY_PERCENT = "percent"
    const val MIN_PERCENT = 10
    const val MAX_PERCENT = 500
    const val DEFAULT_PERCENT = 100

    @Volatile
    var cachedPercent: Int = DEFAULT_PERCENT
        private set

    fun init(context: Context) {
        cachedPercent = get(context)
    }

    fun get(context: Context): Int {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_PERCENT, DEFAULT_PERCENT)
        val clamped = raw.coerceIn(MIN_PERCENT, MAX_PERCENT)
        cachedPercent = clamped
        return clamped
    }

    fun set(context: Context, percent: Int) {
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        cachedPercent = clamped
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_PERCENT, clamped)
            .apply()
    }
}
