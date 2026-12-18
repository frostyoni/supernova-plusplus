@file:Suppress("TooManyFunctions", "MagicNumber")

package com.supernova.launcher.automation

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.Scene
import com.supernova.launcher.data.SceneWallpapers
import com.supernova.launcher.data.Scenes

// Everything the hub reads from or writes to the outside world. Production
// wires the app's stores, history, alarm and snapshot capture; tests supply an
// in-memory implementation so host/orchestration rules run on the JVM.
internal interface AutomationHubEnv {
    fun state(): AutomationState
    fun saveState(state: AutomationState)
    fun hysteresis(): HysteresisDefaults
    fun conditionGroups(): List<ConditionGroup>
    fun discardLegacyBaseline()
    fun baselineSnapshot(): String?
    fun saveBaselineSnapshot(raw: String): Boolean
    fun clearBaselineSnapshot()
    fun appliedSceneSnapshot(): String?
    fun saveAppliedSceneSnapshot(raw: String): Boolean
    fun isAutomationEnabled(): Boolean
    fun isContextsEnabled(): Boolean
    fun contextRules(): List<ContextRule>
    fun appendEvent(event: AutomationEvent)
    fun nowMs(): Long
    suspend fun captureSnapshot(wallpaperSlot: String?): String?
    suspend fun captureSnapshotFingerprint(): String?
    fun clearSceneEndUndoSnapshot()
    suspend fun backgroundFacts(conditions: List<ContextCondition>): ContextFacts
    suspend fun storedScenes(): List<Scene>
    fun scheduleWake(nextMs: Long)
    fun cancelWake()
    fun registerProcessReceiver(onAction: (String) -> Unit)
    fun unregisterProcessReceiver() {}
}

internal class AndroidAutomationHubEnv(private val app: SupernovaApp) : AutomationHubEnv {

    override fun state(): AutomationState = AutomationStore.state(app)
    override fun saveState(state: AutomationState) = AutomationStore.saveState(app, state)
    override fun hysteresis(): HysteresisDefaults = AutomationStore.hysteresis(app)
    override fun conditionGroups(): List<ConditionGroup> = AutomationStore.conditionGroups(app)
    override fun discardLegacyBaseline() = AutomationStore.discardLegacyBaseline(app)
    override fun baselineSnapshot(): String? = AutomationStore.baselineSnapshot(app)
    override fun saveBaselineSnapshot(raw: String): Boolean = AutomationStore.saveBaselineSnapshot(app, raw)
    override fun clearBaselineSnapshot() = AutomationStore.clearBaselineSnapshot(app)
    override fun appliedSceneSnapshot(): String? = AutomationStore.appliedSceneSnapshot(app)
    override fun saveAppliedSceneSnapshot(raw: String): Boolean =
        AutomationStore.saveAppliedSceneSnapshot(app, raw)
    override fun isAutomationEnabled(): Boolean = AutomationStore.isEnabled(app)
    override fun isContextsEnabled(): Boolean = ContextualDockStore.isEnabled(app)
    override fun contextRules(): List<ContextRule> = ContextualDockStore.rules(app)
    override fun appendEvent(event: AutomationEvent) = AutomationHistory.append(app, event)
    override fun nowMs(): Long = System.currentTimeMillis()

    override suspend fun captureSnapshot(wallpaperSlot: String?): String? =
        app.graph.repository.exportSceneSnapshot(app.graph.preferences.snapshot(), wallpaperSlot)

    override suspend fun captureSnapshotFingerprint(): String? =
        app.graph.repository.exportSceneSnapshot(
            app.graph.preferences.snapshot(), captureFingerprint = true
        )

    override fun clearSceneEndUndoSnapshot() {
        SceneWallpapers.delete(app, "${SceneWallpapers.SCENE_END_UNDO_SLOT}.jpg")
    }

    override suspend fun backgroundFacts(conditions: List<ContextCondition>): ContextFacts =
        BackgroundFacts.collect(app, conditions)

    override suspend fun storedScenes(): List<Scene> =
        runCatching { Scenes.decode(app.graph.preferences.snapshot().scenes) }.getOrDefault(emptyList())

    override fun scheduleWake(nextMs: Long) {
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val delay = (nextMs - System.currentTimeMillis()).coerceAtLeast(1_000L)
        // Inexact on purpose: no SCHEDULE_EXACT_ALARM; near deadlines are
        // best-effort and re-evaluated on the next event or launcher resume.
        am.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + delay,
            wakeIntent()
        )
    }

    override fun cancelWake() {
        app.getSystemService(AlarmManager::class.java)?.cancel(wakeIntent())
    }

    private fun wakeIntent(): PendingIntent = PendingIntent.getBroadcast(
        app,
        WAKE_REQUEST,
        Intent(app, AutomationReceiver::class.java).setAction(AutomationReceiver.ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    // Power connected/disconnected and date changed are not on Android's
    // implicit-broadcast exception list, so a dead process never gets the
    // manifest receiver's filter for them. While this process is alive these
    // dynamic registrations deliver them immediately instead.
    private var processReceiver: BroadcastReceiver? = null

    override fun registerProcessReceiver(onAction: (String) -> Unit) {
        if (processReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val source = AutomationReceiver.sourceFor(intent?.action) ?: return
                onAction(source)
            }
        }
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_DATE_CHANGED)
            }
            ContextCompat.registerReceiver(
                app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
            )
            processReceiver = receiver
        }
    }

    override fun unregisterProcessReceiver() {
        val receiver = processReceiver ?: return
        processReceiver = null
        runCatching { app.unregisterReceiver(receiver) }
    }

    private companion object {
        const val WAKE_REQUEST = 0x71B1
    }
}
