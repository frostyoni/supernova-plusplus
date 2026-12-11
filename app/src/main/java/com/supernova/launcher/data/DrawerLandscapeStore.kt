package com.supernova.launcher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

// The drawer's own landscape grid (#472), 0 = Auto (follows the portrait grid,
// widened to fit). Kept out of LauncherPrefs, which is at its field limit;
// Settings redraws on `changes`.
object DrawerLandscapeStore {
    private const val PREFS = "drawer_landscape"
    private const val KEY_ROWS = "drawer_rows_land"
    private const val KEY_COLUMNS = "drawer_columns_land"

    private val json = Json { ignoreUnknownKeys = true }
    private val map = MapSerializer(String.serializer(), String.serializer())

    private val version = MutableStateFlow(0)

    // Bumps whenever either count changes, so Settings redraws.
    val changes: StateFlow<Int> = version.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun rows(context: Context): Int = prefs(context).getInt(KEY_ROWS, 0)

    fun columns(context: Context): Int = prefs(context).getInt(KEY_COLUMNS, 0)

    fun set(context: Context, rows: Int, columns: Int) {
        val clampedRows = rows.coerceIn(0, GridLimits.DRAWER_ROWS_BIG)
        val clampedCols = columns.coerceIn(0, GridLimits.DRAWER_COLUMNS_BIG)
        prefs(context).edit()
            .putInt(KEY_ROWS, clampedRows)
            .putInt(KEY_COLUMNS, clampedCols)
            .apply()
        version.value++
    }

    fun raw(context: Context): String = json.encodeToString(
        map,
        mapOf(
            KEY_ROWS to rows(context).toString(),
            KEY_COLUMNS to columns(context).toString()
        )
    )

    // Only the values a backup carries change; a backup without them leaves these alone.
    fun restore(context: Context, raw: String) {
        val values = runCatching { json.decodeFromString(map, raw) }.getOrNull() ?: return
        val nextRows = values[KEY_ROWS]?.toIntOrNull() ?: rows(context)
        val nextCols = values[KEY_COLUMNS]?.toIntOrNull() ?: columns(context)
        set(context, nextRows, nextCols)
    }
}
