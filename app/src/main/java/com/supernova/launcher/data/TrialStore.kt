package com.supernova.launcher.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

// Volatile scene / context preview: baseline on disk so Revert still works
// after a process death, cleared on Keep or successful permanent Apply.
object TrialStore {

    enum class Kind { SCENE, CONTEXT }

    @Serializable
    data class Active(
        val kind: Kind,
        val label: String,
        val targetId: String,
        // Scoped baseline snapshot for SCENE trials; unused for CONTEXT.
        val baselineJson: String = "",
        // What the previewed scene put on screen, for the three-way restore.
        val appliedJson: String = "",
        // Dock page before a CONTEXT preview forced a turn.
        val baselineDockPage: Int = 0,
        val startedAt: Long,
        val expiresAt: Long
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun file(context: Context): File = File(context.filesDir, "trial_active.json")

    fun read(context: Context): Active? {
        val f = file(context)
        if (!f.isFile) return null
        return runCatching { json.decodeFromString(Active.serializer(), f.readText()) }.getOrNull()
    }

    fun write(context: Context, active: Active) {
        file(context).writeText(json.encodeToString(Active.serializer(), active))
    }

    fun clear(context: Context) {
        file(context).delete()
    }

    // An expired record (the alarm was lost across a reboot, say) must not
    // lock every later Test behind "preview already running".
    fun isActive(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        val active = read(context)
        val expired = active != null && active.expiresAt <= now
        if (expired) clear(context)
        return active != null && !expired
    }
}
