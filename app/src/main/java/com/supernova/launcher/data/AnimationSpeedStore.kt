package com.supernova.launcher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Custom global animation speed multiplier (percent, 10..500 -> 0.10x..5.00x).
// Kept outside LauncherPrefs so the serialized prefs class stays within the
// JVM/DEX 255-slot constructor limit.
object AnimationSpeedStore {

    private const val PREFS_NAME = "animation_speed"
    private const val KEY_PERCENT = "percent"
    const val MIN_PERCENT = 10
    const val MAX_PERCENT = 500
    const val DEFAULT_PERCENT = 100

    private val version = MutableStateFlow(0)

    // Bumps whenever the custom speed percent changes, so Settings redraws.
    val changes: StateFlow<Int> = version.asStateFlow()

    @Volatile
    var cachedPercent: Int = DEFAULT_PERCENT
        private set

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun init(context: Context) {
        cachedPercent = get(context)
    }

    fun get(context: Context): Int {
        val raw = prefs(context).getInt(KEY_PERCENT, DEFAULT_PERCENT)
        val clamped = raw.coerceIn(MIN_PERCENT, MAX_PERCENT)
        cachedPercent = clamped
        return clamped
    }

    fun set(context: Context, percent: Int) {
        val clamped = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)
        cachedPercent = clamped
        prefs(context).edit().putInt(KEY_PERCENT, clamped).apply()
        version.value++
    }
}
