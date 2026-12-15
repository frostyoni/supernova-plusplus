@file:Suppress("MagicNumber")

package com.supernova.launcher.automation

import android.content.Context
import android.os.Debug
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

@Serializable
data class PerformanceSample(
    val atMs: Long,
    val pssKb: Int,
    val startupMs: Long? = null
)

// Bounded local history of the launcher process's PSS and last measured
// startup, sampled at most every five minutes on resume. Kept local, never
// in backups; the Performance history dialog shows recent samples.
object PerformanceHistory {

    private const val FILE = "performance_history.json"
    private const val MAX_SAMPLES = 200
    private const val MIN_INTERVAL_MS = 5 * 60_000L
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(PerformanceSample.serializer())
    private val lock = Any()
    private var cache: MutableList<PerformanceSample>? = null
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "performance-history").apply { isDaemon = true }
    }

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    private fun load(context: Context): MutableList<PerformanceSample> {
        cache?.let { return it }
        val loaded = runCatching {
            val f = file(context)
            if (f.isFile) json.decodeFromString(serializer, f.readText()) else emptyList()
        }.getOrDefault(emptyList()).toMutableList()
        cache = loaded
        return loaded
    }

    fun samples(context: Context): List<PerformanceSample> = synchronized(lock) { load(context).toList() }

    fun clear(context: Context) {
        synchronized(lock) { cache = mutableListOf() }
        executor.execute { runCatching { file(context).delete() } }
    }

    // Called from the launcher's resume: records at most one sample per five
    // minutes, off the main thread, with the process PSS.
    fun record(context: Context, startupMs: Long? = null) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        executor.execute {
            runCatching {
                synchronized(lock) {
                    val list = load(app)
                    val last = list.lastOrNull()?.atMs
                    if (last != null && now - last < MIN_INTERVAL_MS) return@runCatching
                    val info = Debug.MemoryInfo()
                    Debug.getMemoryInfo(info)
                    list += PerformanceSample(
                        atMs = now,
                        pssKb = info.totalPss,
                        startupMs = startupMs?.takeIf { it > 0L }
                    )
                    while (list.size > MAX_SAMPLES) list.removeAt(0)
                    val snapshot = list.toList()
                    val target = file(app)
                    val partial = File(target.parentFile, "$FILE.part")
                    partial.writeText(json.encodeToString(serializer, snapshot))
                    if (!partial.renameTo(target)) {
                        target.writeText(json.encodeToString(serializer, snapshot))
                        partial.delete()
                    }
                }
            }
        }
    }

    fun exportText(context: Context): String {
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return samples(context).reversed().joinToString("\n") { sample ->
            val startup = sample.startupMs?.let { " · startup ${it}ms" }.orEmpty()
            "${format.format(Date(sample.atMs))}  PSS ${sample.pssKb} KB$startup"
        }
    }
}
