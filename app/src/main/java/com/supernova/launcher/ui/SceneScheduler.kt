@file:Suppress("MagicNumber", "MaxLineLength", "ReturnCount")

package com.supernova.launcher.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
                val trigger = scene.triggerMinute ?: return@filter false
                trigger <= minute && (scene.days.isEmpty() || day in scene.days)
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

    private fun key(scene: Scene, day: Int): String = "${scene.id}:$day"

    private companion object {
        const val CHECK_MS = 60_000L
        const val RETRY_MS = 5 * 60_000L
    }
}
