package com.supernova.launcher.data

import android.content.Context
import kotlinx.serialization.json.Json

// Optional cold-open after unlock: one incoming lane of chips over 0..1.
// Progress 0 is the first frame after the keyguard goes; 1 is the settled home
// (identity). Page transitions require identity at 0; unlock is the reverse, so
// parsing here does not use CustomTransition.validated().
// Off unless the user turns it on — many people just want their phone.
object UnlockMotionStore {

    private const val PREFS = "unlock_motion"
    private const val KEY = "spec"

    val channels = listOf(
        CustomTransition.Channel.SCALE,
        CustomTransition.Channel.ALPHA,
        CustomTransition.Channel.MOVE_X,
        CustomTransition.Channel.MOVE_Y,
        CustomTransition.Channel.ROLL,
        CustomTransition.Channel.PITCH,
        CustomTransition.Channel.YAW,
        CustomTransition.Channel.BLUR,
        CustomTransition.Channel.Z
    )

    // Named looks offered in the builder; Soft is also the store default.
    fun looks(): List<Pair<String, CustomTransition>> = listOf(
        "Soft" to default(),
        "Rise" to rise(),
        "Flat" to flat(),
        "Pop" to pop(),
        "Blur" to blurClear(),
        "Drift" to drift(),
        "Settle" to settle(),
        "Lift" to lift()
    )

    fun rise(): CustomTransition = CustomTransition(
        name = "Rise",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.SCALE, 0.88f, 1f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_Y, 0.12f, 0f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun flat(): CustomTransition = CustomTransition(
        name = "Flat",
        incoming = listOf(
            CustomTransition.Chip(0f, 0.55f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.LINEAR)
        )
    )

    fun pop(): CustomTransition = CustomTransition(
        name = "Pop",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.55f, CustomTransition.Channel.SCALE, 0.72f, 1.06f, CustomTransition.Ease.OVERSHOOT),
            CustomTransition.Chip(0.55f, 1f, CustomTransition.Channel.SCALE, 1.06f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun blurClear(): CustomTransition = CustomTransition(
        name = "Blur",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.85f, CustomTransition.Channel.BLUR, 14f, 0f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.SCALE, 1.04f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun drift(): CustomTransition = CustomTransition(
        name = "Drift",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_X, -0.08f, 0f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.SCALE, 0.96f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun settle(): CustomTransition = CustomTransition(
        name = "Settle",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.7f, CustomTransition.Channel.ROLL, -8f, 2f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0.7f, 1f, CustomTransition.Channel.ROLL, 2f, 0f, CustomTransition.Ease.EASE_IN_OUT),
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.SCALE, 0.92f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    fun lift(): CustomTransition = CustomTransition(
        name = "Lift",
        incoming = listOf(
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 0f, 1f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.MOVE_Y, 0.08f, 0f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 0.8f, CustomTransition.Channel.PITCH, 10f, 0f, CustomTransition.Ease.EASE_OUT),
            CustomTransition.Chip(0f, 1f, CustomTransition.Channel.SCALE, 0.9f, 1f, CustomTransition.Ease.EASE_OUT)
        )
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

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

    // Soft fade + slight rise: identity at 1 so the home screen settles clean.
    fun default(): CustomTransition = CustomTransition(
        name = "Unlock",
        incoming = listOf(
            CustomTransition.Chip(
                at = 0f, to = 1f,
                channel = CustomTransition.Channel.ALPHA,
                from = 0f, value = 1f,
                ease = CustomTransition.Ease.EASE_OUT
            ),
            CustomTransition.Chip(
                at = 0f, to = 1f,
                channel = CustomTransition.Channel.SCALE,
                from = 0.94f, value = 1f,
                ease = CustomTransition.Ease.EASE_OUT
            ),
            CustomTransition.Chip(
                at = 0f, to = 0.85f,
                channel = CustomTransition.Channel.MOVE_Y,
                from = 0.04f, value = 0f,
                ease = CustomTransition.Ease.EASE_OUT
            )
        )
    )

    fun resolve(context: Context): CustomTransition = load(context) ?: default()

    fun parse(raw: String): CustomTransition? =
        runCatching { json.decodeFromString(CustomTransition.serializer(), raw) }
            .getOrNull()
            ?.let(::validatedUnlock)

    @Suppress("ComplexCondition", "ReturnCount")
    private fun validatedUnlock(spec: CustomTransition): CustomTransition? {
        if (spec.version != 1 && spec.version != 2) return null
        if (spec.durationMs != 0 && spec.durationMs !in CustomTransition.MIN_DURATION_MS..CustomTransition.MAX_DURATION_MS) {
            return null
        }
        if (spec.outgoing.isNotEmpty()) return null
        if (spec.incoming.size > CustomTransition.MAX_CHIPS) return null
        if (spec.incoming.any { it.channel !in channels }) return null
        if (spec.incoming.any { chip ->
                !chip.at.isFinite() || !chip.to.isFinite() ||
                    !chip.from.isFinite() || !chip.value.isFinite() ||
                    chip.at < 0f || chip.to > 1f || chip.to <= chip.at ||
                    (chip.channel == CustomTransition.Channel.BLUR &&
                        (chip.from !in 0f..CustomTransition.MAX_BLUR_DP ||
                            chip.value !in 0f..CustomTransition.MAX_BLUR_DP))
            }
        ) {
            return null
        }
        // Settled home must be identity at progress 1.
        if (!spec.sample(incomingLane = true, progress = 1f).isIdentity()) return null
        return spec.copy(outgoing = emptyList())
    }
}
