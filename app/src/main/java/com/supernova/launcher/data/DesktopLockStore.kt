package com.supernova.launcher.data

import android.content.Context

// Whether an unlocked layout locks again after the next app launch or screen
// off (#539). Kept out of LauncherPrefs, which is at its field limit.
object DesktopLockStore {
    private const val PREFS = "desktop_lock"
    private const val KEY_AUTO_RELOCK = "auto_relock"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun autoRelock(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO_RELOCK, true)

    fun setAutoRelock(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_RELOCK, on).apply()
    }
}
