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
    private val inFlight = mutableSetOf<String>()
    private val retryAfter = mutableMapOf<String, Long>()

    private val tick = object : Runnable {
        override fun run() {
            checkDue()
            if (running) handler.postDelayed(this, CHECK_MS)
        }
    }

    fun start() {
        if (running) return
        running = true
        checkDue()
        handler.postDelayed(tick, CHECK_MS)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
    }

    private fun checkDue() {
        if (!viewModel.state.value.loaded) return
        val now = Calendar.getInstance()
        val today = now.get(Calendar.YEAR) * 10_000 + (now.get(Calendar.MONTH) + 1) * 100 + now.get(Calendar.DAY_OF_MONTH)
        val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val day = if (now.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) 7 else now.get(Calendar.DAY_OF_WEEK) - 1
        val nowElapsed = SystemClock.elapsedRealtime()
        val due = viewModel.scenes.value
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
            .filter { scene -> store.getInt(key(scene, today), 0) == 0 }
            .filter { scene -> scene.id !in inFlight && (retryAfter[scene.id] ?: 0L) <= nowElapsed }
            .maxByOrNull { it.triggerMinute ?: -1 }
            ?: return
        inFlight += due.id
        viewModel.applyScene(due.id) { applied ->
            inFlight -= due.id
            if (applied) {
                retryAfter -= due.id
                store.edit().putInt(key(due, today), 1).apply()
            } else {
                retryAfter[due.id] = SystemClock.elapsedRealtime() + RETRY_MS
            }
        }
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
            batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING -> ChargingCondition.CHARGING
            else -> ChargingCondition.NOT_CHARGING
        }
    }

    private fun calendarMatches(keyword: String): Boolean {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALENDAR) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .also { ContentUris.appendId(it, now); ContentUris.appendId(it, now) }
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
                cursor.moveToFirst() && cursor.getString(title).contains(keyword, ignoreCase = true)
            } ?: false
        }.getOrDefault(false)
    }

    private fun key(scene: Scene, day: Int): String = "${scene.id}:$day"

    private companion object {
        const val CHECK_MS = 60_000L
        const val RETRY_MS = 5 * 60_000L
    }
}
