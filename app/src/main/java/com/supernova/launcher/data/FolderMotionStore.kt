package com.supernova.launcher.data

import android.content.Context
import kotlin.math.abs
import kotlin.math.roundToInt

// Nested-folder parent motion: one incoming lane of chips (scale/fade/roll/blur)
// over the stack animation's 0..1. Stored beside the four peak prefs so backups
// and the Flat/Soft/Balanced/Dramatic looks keep working; the timeline is the
// motion, the prefs are the settled look at progress 1.
object FolderMotionStore {

    private const val PREFS = "folder_motion"
    private const val KEY = "spec"

    val channels = listOf(
        CustomTransition.Channel.SCALE,
        CustomTransition.Channel.ALPHA,
        CustomTransition.Channel.ROLL,
        CustomTransition.Channel.BLUR
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun raw(context: Context): String? = prefs(context).getString(KEY, null)

    fun load(context: Context): CustomTransition? = raw(context)?.let(::parse)

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }

    fun save(context: Context, transition: CustomTransition): Boolean {
        val cleaned = parse(CustomTransition.encode(transition)) ?: return false
        prefs(context).edit().putString(KEY, CustomTransition.encode(cleaned)).apply()
        return true
    }

    fun restore(context: Context, raw: String) {
        if (raw.isBlank()) {
            clear(context)
            return
        }
        parse(raw)?.let { prefs(context).edit().putString(KEY, CustomTransition.encode(it)).apply() }
    }

    // Linear chips that land on the four peak prefs at progress 1.
    fun fromPrefs(prefs: LauncherPrefs): CustomTransition {
        val zoom = prefs.nestedFolderZoom.coerceIn(0, ZOOM_MAX)
        val dim = prefs.nestedFolderDim.coerceIn(0, DIM_MAX)
        val tilt = prefs.nestedFolderTilt.coerceIn(0, TILT_MAX)
        val blur = prefs.nestedFolderBlur.coerceIn(0, BLUR_MAX)
        return CustomTransition(
            name = "Nested",
            incoming = listOf(
                CustomTransition.Chip(
                    at = 0f, to = 1f,
                    channel = CustomTransition.Channel.SCALE,
                    from = 1f, value = 1f - zoom / 100f,
                    ease = CustomTransition.Ease.EASE_OUT
                ),
                CustomTransition.Chip(
                    at = 0f, to = 1f,
                    channel = CustomTransition.Channel.ALPHA,
                    from = 1f, value = 1f - dim / 100f,
                    ease = CustomTransition.Ease.EASE_OUT
                ),
                CustomTransition.Chip(
                    at = 0f, to = 1f,
                    channel = CustomTransition.Channel.ROLL,
                    from = 0f, value = tilt.toFloat(),
                    ease = CustomTransition.Ease.EASE_OUT
                ),
                CustomTransition.Chip(
                    at = 0f, to = 1f,
                    channel = CustomTransition.Channel.BLUR,
                    from = 0f, value = blur.toFloat(),
                    ease = CustomTransition.Ease.EASE_OUT
                )
            )
        )
    }

    fun resolve(context: Context, prefs: LauncherPrefs): CustomTransition =
        load(context) ?: fromPrefs(prefs)

    fun peaks(transition: CustomTransition): Peaks {
        val frame = transition.sample(incomingLane = true, progress = 1f)
        return Peaks(
            zoom = ((1f - frame.scale) * 100f).roundToInt().coerceIn(0, ZOOM_MAX),
            dim = ((1f - frame.alpha) * 100f).roundToInt().coerceIn(0, DIM_MAX),
            tilt = abs(frame.roll).roundToInt().coerceIn(0, TILT_MAX),
            blur = frame.blur.roundToInt().coerceIn(0, BLUR_MAX)
        )
    }

    private const val ZOOM_MAX = 20
    private const val DIM_MAX = 60
    private const val TILT_MAX = 30
    private const val BLUR_MAX = 24

    data class Peaks(val zoom: Int, val dim: Int, val tilt: Int, val blur: Int)

    fun parse(raw: String): CustomTransition? {
        val parsed = CustomTransition.parse(raw)?.validated() ?: return null
        if (parsed.outgoing.isNotEmpty()) return null
        if (parsed.incoming.any { it.channel !in channels }) return null
        return parsed.copy(outgoing = emptyList())
    }
}
