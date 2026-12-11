package com.supernova.launcher.data

import android.graphics.Color
import com.supernova.launcher.ui.GlassBackdrop
import com.supernova.launcher.ui.GlassTone
import kotlin.math.cos
import kotlin.math.sin

// The Glass settings kept as prefs, as PaneGlass reads and edits them: the
// open folder's window (folderGlass, its Frost, Tint and Background blur)
// and the icons (iconGlass, its Frost and Tint). The search bars keep theirs
// in their configs (DesktopSearchBarConfig.glassStored).
object GlassPrefs {

    // The open folder's window, or null while its glass is off.
    fun folder(prefs: LauncherPrefs): PaneGlass? = PaneGlass.of(folderStored(prefs))

    fun folderStored(prefs: LauncherPrefs) =
        PaneGlass.Stored(prefs.folderGlass, prefs.folderGlassFrost, prefs.folderGlassTint)

    // The window's Background blur in percent: none while its glass is off.
    fun folderBlur(prefs: LauncherPrefs): Int = if (folder(prefs) == null) 0 else prefs.folderGlassBlur

    fun folderWrites(stored: PaneGlass.Stored): List<PrefWrite<*>> = listOf(
        PrefWrite(Pref.folderGlass, stored.style),
        PrefWrite(Pref.folderGlassFrost, stored.frost),
        PrefWrite(Pref.folderGlassTint, stored.tint)
    )

    // A change to the window's glass from its settings. Switching it on
    // starts it blurred at half, or fully frosted on a phone that can't
    // blur behind a window (blurs: WindowBlur.isSupported).
    fun folderEditWrites(prefs: LauncherPrefs, stored: PaneGlass.Stored, blurs: Boolean): List<PrefWrite<*>> {
        val turnedOn = prefs.folderGlass == IconGlass.OFF && stored.style != IconGlass.OFF
        return when {
            !turnedOn -> folderWrites(stored)
            blurs -> folderWrites(stored) + PrefWrite(Pref.folderGlassBlur, FOLDER_ON_BLUR)
            else -> folderWrites(stored.copy(frost = PaneGlass.FROST_MAX))
        }
    }

    // The icons' glass, or null while it is off.
    fun icons(prefs: LauncherPrefs): PaneGlass? = PaneGlass.of(iconStored(prefs))

    fun iconStored(prefs: LauncherPrefs) = PaneGlass.Stored(prefs.iconGlass, prefs.iconGlassFrost, prefs.iconGlassTint)

    fun iconWrites(stored: PaneGlass.Stored): List<PrefWrite<*>> = listOf(
        PrefWrite(Pref.iconGlass, stored.style),
        PrefWrite(Pref.iconGlassFrost, stored.frost),
        PrefWrite(Pref.iconGlassTint, stored.tint)
    )

    // Background blur, in percent, as the window's glass is switched on.
    private const val FOLDER_ON_BLUR = 50

    // The dock's Liquid look, from the Liquid glass settings. The dock and its
    // preview both resolve it here, so they cannot drift apart.
    class Resolved(val look: GlassOptics.Look, val backdrop: GlassBackdrop)

    fun resolve(
        prefs: LauncherPrefs,
        night: Boolean,
        radiusPx: Float,
        density: Float
    ): Resolved {
        val tone = when (prefs.glassTone) {
            GlassTone.AUTO -> if (night) IconGlass.SMOKED else IconGlass.FROSTED
            GlassTone.CLEAR -> IconGlass.CLEAR
            GlassTone.FROSTED -> IconGlass.FROSTED
            GlassTone.SMOKED -> IconGlass.SMOKED
        }
        val smoked = tone == IconGlass.SMOKED
        val angle = Math.toRadians(prefs.glassLight.toDouble())
        val look = GlassOptics.Look(
            radiusPx = radiusPx,
            thicknessPx = prefs.glassThickness * density,
            blurPx = prefs.glassBlur * density,
            tint = if (smoked) Color.BLACK else Color.WHITE,
            density = prefs.glassDensity / 100f,
            lightX = (cos(angle) * 0.8).toFloat(),
            lightY = (sin(angle) * 0.8).toFloat(),
            fresnel = prefs.glassFresnel / 100f,
            specular = prefs.glassSpecular / 100f,
            dispersionPx = prefs.glassDispersion * density
        )
        return Resolved(look, prefs.glassBackdrop)
    }
}
