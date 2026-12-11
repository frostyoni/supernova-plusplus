package com.supernova.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.supernova.launcher.ui.FolderOpenAnimation
import com.supernova.launcher.ui.FolderOpenOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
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

    private const val KEY_ANIMATION = "animation"
    private const val KEY_OFFSET = "offset"
    private const val LEGACY_KEY_ANIMATION = "folder_open_animation"
    private const val LEGACY_KEY_OFFSET = "folder_open_offset"

    private val styleVersion = MutableStateFlow(0)

    // Bumps whenever the open animation or offset changes, so Settings redraws.
    val styleChanges: StateFlow<Int> = styleVersion.asStateFlow()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun animation(context: Context): FolderOpenAnimation =
        FolderOpenAnimation.fromName(prefs(context).getString(KEY_ANIMATION, null).orEmpty())

    fun setAnimation(context: Context, value: FolderOpenAnimation) {
        prefs(context).edit().putString(KEY_ANIMATION, value.name).apply()
        styleVersion.value++
    }

    fun offset(context: Context): FolderOpenOffset =
        FolderOpenOffset.fromName(prefs(context).getString(KEY_OFFSET, null).orEmpty())

    fun setOffset(context: Context, value: FolderOpenOffset) {
        prefs(context).edit().putString(KEY_OFFSET, value.name).apply()
        styleVersion.value++
    }

    // These two used to live in the launcher's DataStore as Pref rows. Moves
    // them here once, then removes the old rows.
    suspend fun migrateFromDataStore(context: Context) {
        val store = context.supernovaStore
        val old = store.data.first()
        val oldAnimation = old[stringPreferencesKey(LEGACY_KEY_ANIMATION)]
        val oldOffset = old[stringPreferencesKey(LEGACY_KEY_OFFSET)]
        if (oldAnimation == null && oldOffset == null) return
        val local = prefs(context)
        val editor = local.edit()
        if (oldAnimation != null && !local.contains(KEY_ANIMATION)) {
            editor.putString(KEY_ANIMATION, FolderOpenAnimation.fromName(oldAnimation).name)
        }
        if (oldOffset != null && !local.contains(KEY_OFFSET)) {
            editor.putString(KEY_OFFSET, FolderOpenOffset.fromName(oldOffset).name)
        }
        editor.apply()
        store.edit {
            it.remove(stringPreferencesKey(LEGACY_KEY_ANIMATION))
            it.remove(stringPreferencesKey(LEGACY_KEY_OFFSET))
        }
    }

    @Volatile
    private var cachedSpec: CustomTransition? = null
    @Volatile
    private var cacheLoaded: Boolean = false

    fun raw(context: Context): String? = prefs(context).getString(KEY, null)

    fun load(context: Context): CustomTransition? {
        if (cacheLoaded) return cachedSpec
        val parsed = raw(context)?.let(::parse)
        cachedSpec = parsed
        cacheLoaded = true
        return parsed
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
        cachedSpec = null
        cacheLoaded = true
    }

    fun save(context: Context, transition: CustomTransition): Boolean {
        val cleaned = parse(CustomTransition.encode(transition)) ?: return false
        prefs(context).edit().putString(KEY, CustomTransition.encode(cleaned)).apply()
        cachedSpec = cleaned
        cacheLoaded = true
        return true
    }

    fun restore(context: Context, raw: String) {
        if (raw.isBlank()) {
            clear(context)
            return
        }
        parse(raw)?.let {
            prefs(context).edit().putString(KEY, CustomTransition.encode(it)).apply()
            cachedSpec = it
            cacheLoaded = true
        }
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

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun parse(raw: String): CustomTransition? =
        runCatching { json.decodeFromString(CustomTransition.serializer(), raw) }
            .getOrNull()
            ?.let(::validated)

    @Suppress("ComplexCondition", "ReturnCount")
    private fun validated(spec: CustomTransition): CustomTransition? {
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
                            chip.value !in 0f..CustomTransition.MAX_BLUR_DP)) ||
                    (chip.channel == CustomTransition.Channel.Z &&
                        (chip.from !in -CustomTransition.MAX_Z_DP..CustomTransition.MAX_Z_DP ||
                            chip.value !in -CustomTransition.MAX_Z_DP..CustomTransition.MAX_Z_DP))
            }
        ) {
            return null
        }
        val settled = spec.sample(incomingLane = true, progress = 1f)
        if (!isIdentity(settled)) return null
        return spec.copy(outgoing = emptyList())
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
