package com.supernova.launcher.data

import android.content.Context

// The recently opened apps in the empty search window (#509). Kept out of
// LauncherPrefs, which is at its field limit.
object SearchRecentsStore {
    private const val PREFS = "search_recents"
    private const val KEY_APPS = "recent_apps"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun showsRecentApps(context: Context): Boolean = prefs(context).getBoolean(KEY_APPS, true)

    fun setShowsRecentApps(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_APPS, on).apply()
    }
}
