package com.supernova.launcher.data

import android.content.Context
import kotlin.math.abs

// Custom folder open animation: single FOLDER lane over 0..1.
// Progress 0 is the first frame on tap; progress 1 MUST be identity (settled
// open folder: scale 1, alpha 1, move/roll/pitch/yaw/blur/z 0). Closing plays
// progress 1 -> 0 in reverse.
object FolderOpenMotionStore {

    private const val PREFS = "folder_open_motion"
    private const val KEY = "spec"

    val channels = listOf(
        CustomTransition.Channel.MOVE_X,
        CustomTransition.Channel.MOVE_Y,
        CustomTransition.Channel.SCALE,
        CustomTransition.Channel.ALPHA,
        CustomTransition.Channel.ROLL,
        CustomTransition.Channel.PITCH,
        CustomTransition.Channel.YAW,
        CustomTransition.Channel.BLUR,
        CustomTransition.Channel.Z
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

    fun resolve(context: Context): CustomTransition = load(context) ?: default()

    fun default(): CustomTransition = pop()

    fun pop(): CustomTransition = CustomTransition(
        name = "Pop",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.SCALE, 0.82f, 1f, CustomTransition.Ease.OVERSHOOT),
            CustomTransition.Chip(0f, 0.7f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun fade(): CustomTransition = CustomTransition(
        name = "Fade",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun slideUp(): CustomTransition = CustomTransition(
        name = "Slide up",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_Y, 0.14f, 0f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun zoom(): CustomTransition = CustomTransition(
        name = "Zoom",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.SCALE, 0.65f, 1f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.75f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun looks(): List<Pair<String, CustomTransition>> = listOf(
        "Pop" to pop(),
        "Fade" to fade(),
        "Slide up" to slideUp(),
        "Zoom" to zoom()
    )

    fun parse(raw: String): CustomTransition? {
        val parsed = CustomTransition.parse(raw)?.validated() ?: return null
        if (parsed.outgoing.isNotEmpty()) return null
        if (parsed.incoming.any { it.channel !in channels }) return null
        val settled = parsed.sample(incomingLane = true, progress = 1f)
        if (!isIdentity(settled)) return null
        return parsed.copy(outgoing = emptyList())
    }

    private fun isIdentity(frame: CustomTransition.Frame): Boolean =
        abs(frame.moveX) < EPS &&
            abs(frame.moveY) < EPS &&
            abs(frame.scale - 1f) < EPS &&
            abs(frame.alpha - 1f) < EPS &&
            abs(frame.roll) < EPS &&
            abs(frame.pitch) < EPS &&
            abs(frame.yaw) < EPS &&
            abs(frame.blur) < EPS &&
            abs(frame.z) < EPS

    private const val EPS = 0.02f
}
