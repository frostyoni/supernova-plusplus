package com.supernova.launcher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Toggle for gesture-scrubbed custom timelines: finger pulls drive custom
// drawer/folder motion timelines 1:1 and hand off release velocity into an
// interruptible spring instead of playing a canned non-interactive animation.
object ScrubbedTimelineStore {

    private const val PREFS = "scrubbed_timelines"
    private const val KEY_ENABLED = "enabled"

    private val version = MutableStateFlow(0)
    val changes: StateFlow<Int> = version.asStateFlow()

    @Volatile
    private var cached: Boolean? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean {
        cached?.let { return it }
        return prefs(context).getBoolean(KEY_ENABLED, true).also { cached = it }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        if (cached == enabled) return
        cached = enabled
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        version.value++
    }
}
