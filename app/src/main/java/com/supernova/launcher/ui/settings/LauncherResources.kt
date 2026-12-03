@file:Suppress("MagicNumber")

package com.supernova.launcher.ui.settings

import android.app.Activity
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R

object LauncherResources {
    fun show(activity: Activity) {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 24f), dp(activity, 8f), dp(activity, 24f), dp(activity, 8f))
        }
        val pss = row(activity, content, R.string.launcher_resources_pss)
        val javaHeap = row(activity, content, R.string.launcher_resources_java)
        val nativeHeap = row(activity, content, R.string.launcher_resources_native)
        val heap = row(activity, content, R.string.launcher_resources_heap)
        val cpu = row(activity, content, R.string.launcher_resources_cpu)
        val handler = Handler(Looper.getMainLooper())
        val info = Debug.MemoryInfo()
        val runtime = Runtime.getRuntime()
        var lastCpu = Process.getElapsedCpuTime()
        var lastWall = SystemClock.elapsedRealtime()
        var first = true
        val update = object : Runnable {
            override fun run() {
                Debug.getMemoryInfo(info)
                pss.text = mb(info.totalPss * 1024L)
                javaHeap.text = mb((info.getMemoryStat("summary.java-heap")?.toLongOrNull() ?: 0L) * 1024L)
                nativeHeap.text = mb((info.getMemoryStat("summary.native-heap")?.toLongOrNull() ?: 0L) * 1024L)
                heap.text = activity.getString(
                    R.string.launcher_resources_heap_value,
                    mb(runtime.totalMemory() - runtime.freeMemory()),
                    mb(runtime.maxMemory())
                )
                val nowCpu = Process.getElapsedCpuTime()
                val nowWall = SystemClock.elapsedRealtime()
                if (!first) {
                    val cpuPercent = if (nowWall > lastWall) {
                        ((nowCpu - lastCpu).toFloat() / (nowWall - lastWall) * 100f).coerceIn(0f, 100f)
                    } else {
                        0f
                    }
                    cpu.text = activity.getString(R.string.launcher_resources_cpu_value, cpuPercent)
                } else {
                    cpu.text = activity.getString(R.string.launcher_resources_measuring)
                    first = false
                }
                lastCpu = nowCpu
                lastWall = nowWall
                handler.postDelayed(this, 1000L)
            }
        }
        val scroll = ScrollView(activity).apply { addView(content) }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.launcher_resources)
            .setView(scroll)
            .setPositiveButton(R.string.ok, null)
            .setOnDismissListener { handler.removeCallbacks(update) }
            .show()
        update.run()
    }

    private fun row(activity: Activity, parent: LinearLayout, title: Int): TextView {
        val label = TextView(activity).apply {
            text = activity.getString(title)
            textSize = 13f
            setPadding(0, dp(activity, 8f), 0, 0)
        }
        val value = TextView(activity).apply {
            textSize = 16f
            setPadding(0, dp(activity, 2f), 0, dp(activity, 4f))
        }
        parent.addView(label)
        parent.addView(value)
        return value
    }

    private fun mb(bytes: Long): String {
        val mb = bytes / 1_048_576.0
        return String.format(java.util.Locale.ROOT, "%.1f MB", mb)
    }

    private fun dp(activity: Activity, value: Float): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
