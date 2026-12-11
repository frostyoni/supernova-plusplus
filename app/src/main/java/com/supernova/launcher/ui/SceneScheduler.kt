@file:Suppress("MagicNumber", "MaxLineLength", "ReturnCount")

package com.supernova.launcher.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.CalendarContract
import android.content.ContentUris
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.Scene
import java.util.Calendar

class SceneScheduler(
    private val context: Context,
    private val viewModel: LauncherViewModel
) {
    private val handler = Handler(Looper.getMainLooper())
    private val store = context.getSharedPreferences("scene_runtime", Context.MODE_PRIVATE)
    private var running = false
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val retryAfter = ConcurrentHashMap<String, Long>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val working = AtomicBoolean(false)
    private var work: Job? = null

    private val tick = object : Runnable {
        override fun run() {
            requestCheck()
            if (running) handler.postDelayed(this, CHECK_MS)
        }
    }

    fun start() {
        if (running) return
        running = true
        requestCheck()
        handler.postDelayed(tick, CHECK_MS)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
        work?.cancel()
        work = null
        working.set(false)
    }

    private fun requestCheck() {
        if (!working.compareAndSet(false, true)) return
        work = scope.launch {
            try {
                checkDue()
            } catch (_: Throwable) {
                working.set(false)
            }
            // working stays true while applyScene runs; the callback clears it.
        }
    }

    @Suppress("CyclomaticComplexMethod", "ComplexCondition")
    private fun checkDue() {
        if (!viewModel.state.value.loaded) {
            working.set(false)
            return
        }
        val now = Calendar.getInstance()
        val today = now.get(Calendar.YEAR) * 10_000 + (now.get(Calendar.MONTH) + 1) * 100 + now.get(Calendar.DAY_OF_MONTH)
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val day = if (now.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) 7 else now.get(Calendar.DAY_OF_WEEK) - 1
        val nowElapsed = SystemClock.elapsedRealtime()
        val scenes = viewModel.scenes.value
        // Drop last-applied marks for condition-only scenes that no longer
        // match, so a later rematch (plug again) can fire the same day.
        scenes.forEach { scene ->
            if (scene.triggerMinute == null && !conditionsMatch(scene)) {
                store.edit().remove(conditionKey(scene)).apply()
            }
        }
        val due = scenes
            .filter { scene ->
                val trigger = scene.triggerMinute
                if (trigger != null && (trigger > minute || (scene.days.isNotEmpty() && day !in scene.days))) {
                    return@filter false
                }
                if (trigger == null && scene.charging == null && scene.calendarKeyword.isNullOrBlank()) {
                    return@filter false
                }
                conditionsMatch(scene)
            }
            .filter { scene -> !alreadyApplied(scene, today) }
            .filter { scene -> scene.id !in inFlight && (retryAfter[scene.id] ?: 0L) <= nowElapsed }
            .maxByOrNull { it.triggerMinute ?: -1 }
        if (due == null) {
            working.set(false)
            return
        }
        inFlight += due.id
        // Gate stays held until apply finishes so another due scene cannot
        // start a second layout import under the same tick window.
        viewModel.applyScene(due.id, snapshotFirst = false) { applied ->
            inFlight -= due.id
            if (applied) {
                retryAfter -= due.id
                markApplied(due, today)
            } else {
                retryAfter[due.id] = SystemClock.elapsedRealtime() + RETRY_MS
            }
            working.set(false)
            // Another scene may now be due in the same minute.
            if (running) requestCheck()
        }
    }

    // Timed scenes fire once per calendar day. Condition-only scenes
    // (charging / calendar) re-fire when conditions match again after they
    // stopped matching — plug → unplug → plug same day still applies.
    private fun alreadyApplied(scene: Scene, day: Int): Boolean {
        if (scene.triggerMinute != null) {
            return store.getInt(key(scene, day), 0) != 0
        }
        return store.getString(conditionKey(scene), null) == conditionFingerprint(scene)
    }

    private fun markApplied(scene: Scene, day: Int) {
        if (scene.triggerMinute != null) {
            store.edit().putInt(key(scene, day), 1).apply()
            return
        }
        store.edit().putString(conditionKey(scene), conditionFingerprint(scene)).apply()
    }

    private fun conditionFingerprint(scene: Scene): String {
        val charge = scene.charging?.name ?: "-"
        val cal = scene.calendarKeyword?.trim().orEmpty().ifBlank { "-" }
        return "$charge|$cal"
    }

    private fun conditionsMatch(scene: Scene): Boolean {
        scene.charging?.let { wanted ->
            if (chargingState() != wanted) return false
        }
        val keyword = scene.calendarKeyword?.trim().orEmpty()
        if (keyword.isNotEmpty() && !calendarMatches(keyword)) return false
        return true
    }

    private fun chargingState(): ChargingCondition? {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val batteryStatus = status.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        return when {
            !plugged -> ChargingCondition.NOT_CHARGING
            batteryStatus == BatteryManager.BATTERY_STATUS_FULL || percent >= 100 -> ChargingCondition.FULL
            // Charge-limit / wireless idle: plugged but not actively charging
            // still counts as charging for scene conditions.
            plugged -> ChargingCondition.CHARGING
            else -> null
        }
    }

    private fun calendarMatches(keyword: String): Boolean = CalendarKeyword.matchesToday(context, keyword)

    private fun key(scene: Scene, day: Int): String = "${scene.id}:$day"
    private fun conditionKey(scene: Scene): String = "${scene.id}:cond"

    private companion object {
        const val CHECK_MS = 60_000L
        const val RETRY_MS = 5 * 60_000L
    }
}

// Whether a title of today's calendar events holds the keyword. Needs
// READ_CALENDAR; false without it. Blocking: call it off the main thread.
internal object CalendarKeyword {
    fun matchesToday(context: Context, keyword: String): Boolean {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALENDAR) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val begin = today.timeInMillis
        val end = begin + 24 * 60 * 60 * 1000L - 1
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .also { ContentUris.appendId(it, begin); ContentUris.appendId(it, end) }
            .build()
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Instances.TITLE),
                "${CalendarContract.Instances.TITLE} LIKE ?",
                arrayOf("%$keyword%"),
                null
            )?.use { cursor ->
                val title = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                while (cursor.moveToNext()) {
                    if (cursor.getString(title).contains(keyword, ignoreCase = true)) return@runCatching true
                }
                false
            } ?: false
        }.getOrDefault(false)
    }
}
