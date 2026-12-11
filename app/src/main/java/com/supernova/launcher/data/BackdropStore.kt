package com.supernova.launcher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

// The wallpaper blur and shade behind the feed page, and the blur behind the
// dock background. Kept out of LauncherPrefs, which is at its field limit;
// Settings redraws on `changes`.
object BackdropStore {
    private const val PREFS = "backdrop"
    private const val KEY_FEED_BLUR = "feed_bg_blur"
    private const val KEY_FEED_SHADE = "feed_shade_color"
    private const val KEY_DOCK_BLUR = "dock_bg_blur"

    private val json = Json { ignoreUnknownKeys = true }
    private val map = MapSerializer(String.serializer(), String.serializer())

    private val version = MutableStateFlow(0)

    // Bumps whenever a value changes, so Settings redraws.
    val changes: StateFlow<Int> = version.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun feedBlur(context: Context): Int = prefs(context).getInt(KEY_FEED_BLUR, 0)

    fun setFeedBlur(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_FEED_BLUR, value).apply()
        version.value++
    }

    fun dockBlur(context: Context): Int = prefs(context).getInt(KEY_DOCK_BLUR, 0)

    fun setDockBlur(context: Context, value: Int) {
        prefs(context).edit().putInt(KEY_DOCK_BLUR, value).apply()
        version.value++
    }

    // An ARGB string; "" is the default, half-opaque black.
    fun feedShade(context: Context): String = prefs(context).getString(KEY_FEED_SHADE, "").orEmpty()

    fun setFeedShade(context: Context, value: String) {
        prefs(context).edit().putString(KEY_FEED_SHADE, value).apply()
        version.value++
    }

    fun raw(context: Context): String = json.encodeToString(
        map,
        mapOf(
            KEY_FEED_BLUR to feedBlur(context).toString(),
            KEY_FEED_SHADE to feedShade(context),
            KEY_DOCK_BLUR to dockBlur(context).toString()
        )
    )

    // Only the values a backup carries change; a backup without them leaves these alone.
    fun restore(context: Context, raw: String) {
        val values = runCatching { json.decodeFromString(map, raw) }.getOrNull() ?: return
        values[KEY_FEED_BLUR]?.toIntOrNull()?.let { setFeedBlur(context, it) }
        values[KEY_FEED_SHADE]?.let { setFeedShade(context, it) }
        values[KEY_DOCK_BLUR]?.toIntOrNull()?.let { setDockBlur(context, it) }
    }
}
