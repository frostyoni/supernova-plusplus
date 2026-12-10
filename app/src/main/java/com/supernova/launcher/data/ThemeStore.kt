package com.supernova.launcher.data

import android.content.Context
import com.supernova.launcher.ui.theme.AccentColor
import com.supernova.launcher.ui.theme.PaletteSourceMode
import com.supernova.launcher.ui.theme.ThemeMode
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// A named snapshot of the launcher's visual style: palette, dark/light mode,
// accent, all per-surface StyleConfig overrides, and surface-adjacent colors.
// Deliberately excludes layout, grid, icon packs, gestures, and animations so
// switching a theme never disturbs the user's setup.
@Serializable
data class SavedTheme(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val themeMode: String = ThemeMode.SYSTEM.name,
    val paletteSource: String = PaletteSourceMode.SYSTEM.name,
    val paletteSeed: String = "",
    val accentColor: String = AccentColor.BLUE.name,
    val styleConfig: String = "",
    val labelColor: String = "",
    val pageIndicatorColor: String = "",
    val folderShadowColor: String = "",
    val folderBorderColor: String = "",
    val subfolderShadowColor: String = "",
    val subfolderBorderColor: String = "",
    val iconGlass: String = IconGlass.OFF.name,
    val themedIcons: Boolean = false
) {
    fun toPrefWrites(): List<PrefWrite<*>> = listOf(
        PrefWrite(Pref.themeMode, ThemeMode.entries.firstOrNull { it.name == themeMode } ?: ThemeMode.SYSTEM),
        PrefWrite(Pref.paletteSource, PaletteSourceMode.entries.firstOrNull { it.name == paletteSource } ?: PaletteSourceMode.SYSTEM),
        PrefWrite(Pref.paletteSeed, paletteSeed),
        PrefWrite(Pref.accentColor, AccentColor.entries.firstOrNull { it.name == accentColor } ?: AccentColor.BLUE),
        PrefWrite(Pref.styleConfig, styleConfig),
        PrefWrite(Pref.labelColor, labelColor),
        PrefWrite(Pref.pageIndicatorColor, pageIndicatorColor),
        PrefWrite(Pref.folderShadowColor, folderShadowColor),
        PrefWrite(Pref.folderBorderColor, folderBorderColor),
        PrefWrite(Pref.subfolderShadowColor, subfolderShadowColor),
        PrefWrite(Pref.subfolderBorderColor, subfolderBorderColor),
        PrefWrite(Pref.iconGlass, IconGlass.entries.firstOrNull { it.name == iconGlass } ?: IconGlass.OFF),
        PrefWrite(Pref.themedIcons, themedIcons)
    )

    companion object {
        fun capture(name: String, prefs: LauncherPrefs, id: String = UUID.randomUUID().toString()): SavedTheme =
            SavedTheme(
                id = id,
                name = name.trim().ifEmpty { "Theme" },
                themeMode = prefs.themeMode.name,
                paletteSource = prefs.paletteSource.name,
                paletteSeed = prefs.paletteSeed,
                accentColor = prefs.accentColor.name,
                styleConfig = prefs.styleConfig,
                labelColor = prefs.labelColor,
                pageIndicatorColor = prefs.pageIndicatorColor,
                folderShadowColor = prefs.folderShadowColor,
                folderBorderColor = prefs.folderBorderColor,
                subfolderShadowColor = prefs.subfolderShadowColor,
                subfolderBorderColor = prefs.subfolderBorderColor,
                iconGlass = prefs.iconGlass.name,
                themedIcons = prefs.themedIcons
            )
    }
}

object ThemeStore {
    private const val PREFS = "saved_themes"
    private const val KEY = "themes"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun raw(context: Context): String? = prefs(context).getString(KEY, null)

    fun list(context: Context): List<SavedTheme> {
        val text = raw(context) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SavedTheme>>(text) }.getOrDefault(emptyList())
    }

    fun builtIns(): List<SavedTheme> = listOf(
        SavedTheme(
            id = "builtin:oled_pitch",
            name = "OLED Pitch",
            themeMode = ThemeMode.DARK.name,
            paletteSource = PaletteSourceMode.CUSTOM.name,
            paletteSeed = "#1A1A1A",
            accentColor = AccentColor.TEAL.name,
            labelColor = "#FFFFFFFF",
            pageIndicatorColor = "#CCFFFFFF",
            folderShadowColor = "#FF000000",
            folderBorderColor = "#33FFFFFF"
        ),
        SavedTheme(
            id = "builtin:frosted_glass",
            name = "Frosted Glass",
            themeMode = ThemeMode.SYSTEM.name,
            paletteSource = PaletteSourceMode.SYSTEM.name,
            accentColor = AccentColor.BLUE.name,
            iconGlass = IconGlass.FROSTED.name
        ),
        SavedTheme(
            id = "builtin:warm_paper",
            name = "Warm Paper",
            themeMode = ThemeMode.LIGHT.name,
            paletteSource = PaletteSourceMode.CUSTOM.name,
            paletteSeed = "#D4A373",
            accentColor = AccentColor.ORANGE.name,
            labelColor = "#FF2B2118"
        ),
        SavedTheme(
            id = "builtin:monochrome",
            name = "Monochrome",
            themeMode = ThemeMode.DARK.name,
            paletteSource = PaletteSourceMode.CUSTOM.name,
            paletteSeed = "#7A7A7A",
            accentColor = AccentColor.BLUE.name,
            themedIcons = true
        )
    )

    fun isBuiltIn(id: String): Boolean = id.startsWith("builtin:")

    fun all(context: Context): List<SavedTheme> = list(context) + builtIns()

    fun findById(context: Context, id: String): SavedTheme? =
        all(context).firstOrNull { it.id == id }

    private fun writeAll(context: Context, themes: List<SavedTheme>) {
        prefs(context).edit().putString(KEY, json.encodeToString(themes)).apply()
    }

    fun save(context: Context, theme: SavedTheme) {
        val current = list(context).toMutableList()
        val index = current.indexOfFirst { it.id == theme.id }
        if (index >= 0) current[index] = theme else current.add(0, theme)
        writeAll(context, current)
    }

    fun rename(context: Context, id: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val updated = list(context).map { if (it.id == id) it.copy(name = clean) else it }
        writeAll(context, updated)
    }

    fun delete(context: Context, id: String) {
        writeAll(context, list(context).filterNot { it.id == id })
    }

    fun encodeOne(theme: SavedTheme): String = json.encodeToString(theme)

    fun decodeOne(raw: String): SavedTheme? =
        runCatching {
            val parsed = json.decodeFromString<SavedTheme>(raw.trim())
            parsed.copy(
                id = UUID.randomUUID().toString(),
                name = parsed.name.trim().ifEmpty { "Imported theme" }
            )
        }.getOrNull()

    fun restore(context: Context, raw: String) {
        if (raw.isBlank()) {
            prefs(context).edit().remove(KEY).apply()
            return
        }
        val parsed = runCatching { json.decodeFromString<List<SavedTheme>>(raw) }.getOrNull() ?: return
        writeAll(context, parsed)
    }
}
