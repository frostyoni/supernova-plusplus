package com.supernova.launcher.automation

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.serialization.builtins.ListSerializer

@Serializable
enum class AutomationEventType {
    TRIGGERED,
    EVALUATED,
    QUALIFIED,
    SELECTED,
    APPLIED,
    FAILED,
    SUPPRESSED
}

@Serializable
enum class AutomationEventSource {
    SCENE,
    CONTEXT,
    DOCK,
    WIDGET,
    MACRO,
    SYSTEM
}

@Serializable
data class AutomationEvent(
    val atMs: Long,
    val type: AutomationEventType,
    val source: AutomationEventSource,
    val title: String,
    val detail: String = ""
)

// Pure retention rule: newest 500 events, no older than 7 days.
object HistoryRetention {
    const val MAX_EVENTS = 500
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    fun trim(events: List<AutomationEvent>, nowMs: Long): List<AutomationEvent> {
        val cutoff = nowMs - MAX_AGE_MS
        return events.filter { it.atMs >= cutoff }.sortedBy { it.atMs }.takeLast(MAX_EVENTS)
    }
}

// Local ring buffer, written behind the caller. Never backed up; the user
// can export it explicitly from Diagnostics.
object AutomationHistory {

    private const val FILE = "automation_history.json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(AutomationEvent.serializer())
    private val lock = Any()
    private var cache: MutableList<AutomationEvent>? = null
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "automation-history").apply { isDaemon = true }
    }

    private fun file(context: Context) =
        File(context.applicationContext.filesDir, FILE)

    private fun load(context: Context): MutableList<AutomationEvent> {
        cache?.let { return it }
        val loaded = runCatching {
            val f = file(context)
            if (f.isFile) json.decodeFromString(serializer, f.readText()) else emptyList()
        }.getOrDefault(emptyList()).toMutableList()
        cache = loaded
        return loaded
    }

    fun events(context: Context, nowMs: Long = System.currentTimeMillis()): List<AutomationEvent> =
        synchronized(lock) {
            val trimmed = HistoryRetention.trim(load(context), nowMs)
            if (trimmed.size != cache?.size) {
                cache = trimmed.toMutableList()
            }
            trimmed.toList()
        }

    fun append(context: Context, event: AutomationEvent, nowMs: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        synchronized(lock) {
            val list = load(app)
            list += event
            val trimmed = HistoryRetention.trim(list, nowMs)
            list.clear()
            list += trimmed
            val snapshot = trimmed.toList()
            writer.execute {
                runCatching {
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

    fun clear(context: Context) {
        val app = context.applicationContext
        synchronized(lock) {
            cache = mutableListOf()
            writer.execute { runCatching { file(app).delete() } }
        }
    }

    fun exportText(context: Context): String {
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        return events(context).joinToString("\n") { event ->
            val stamp = format.format(Date(event.atMs))
            val detail = if (event.detail.isBlank()) "" else " — ${event.detail}"
            "$stamp  ${event.type}  ${event.source}  ${event.title}$detail"
        }
    }
}
