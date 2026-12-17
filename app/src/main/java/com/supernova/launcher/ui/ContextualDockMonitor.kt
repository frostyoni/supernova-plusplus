package com.supernova.launcher.ui

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.supernova.launcher.automation.AutomationMonitorPlan
import com.supernova.launcher.data.AudioOutput
import com.supernova.launcher.data.ChargerFacts
import com.supernova.launcher.data.ChargerProbe
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.notification.SupernovaNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

// Watches what automation conditions ask about and hands a fresh facts
// snapshot to the automation hub. It runs while the launcher is started,
// registering only the sources some condition can use; audio outputs and the
// battery are free, media needs notification access, calendar is queried at
// most every few minutes. Background wakeups come through AutomationReceiver.
@Suppress("TooManyFunctions")
class ContextualDockMonitor(
    context: Context,
    private val conditions: () -> List<ContextCondition>,
    private val hasScheduledScenes: () -> Boolean = { false },
    private val onFacts: (ContextFacts, String) -> Unit
) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val listenerName = ComponentName(app, SupernovaNotificationListener::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var running = false
    private var plan = AutomationMonitorPlan()
    private var audioRegistered = false
    private var batteryRegistered = false
    private var tickScheduled = false

    private var mediaManager: MediaSessionManager? = null
    private var controllers: List<MediaController> = emptyList()

    private var calendarHits: Set<String> = emptySet()
    private var calendarReadAt: Long? = null
    private var calendarBusy = false
    private var calendarJob: Job? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = evaluate("audio")
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = evaluate("audio")
    }

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = evaluate("battery")
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { sessions ->
        attachControllers(sessions.orEmpty().filterNotNull())
        evaluate("media")
    }

    private val playback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = evaluate("media")
        override fun onSessionDestroyed() = evaluate("media")
    }

    private val tick = object : Runnable {
        override fun run() {
            tickScheduled = false
            if (!running) return
            evaluate("tick")
            scheduleTick()
        }
    }

    fun start() {
        if (running) return
        replan()
    }

    // Recomputes listeners/ticks from the current scenes and rules. Called
    // when scene rules load after onStart and whenever rules change. When the
    // last rule goes away, evaluate once more before stopping so an active
    // scene can end.
    fun replan() {
        val nextPlan = AutomationMonitorPlan.from(conditions(), hasScheduledScenes())
        when (nextPlan.replanAction(running)) {
            AutomationMonitorPlan.ReplanAction.IDLE -> Unit
            AutomationMonitorPlan.ReplanAction.EVALUATE_THEN_STOP -> {
                evaluate("rules changed")
                stop()
            }
            AutomationMonitorPlan.ReplanAction.START -> {
                running = true
                plan = nextPlan
                syncListeners()
                evaluate("start")
            }
            AutomationMonitorPlan.ReplanAction.UPDATE -> {
                plan = nextPlan
                syncListeners()
                evaluate("rules changed")
            }
        }
    }

    fun stop() {
        if (!running) return
        running = false
        stopListeners()
    }

    private fun syncListeners() {
        if (plan.audio && !audioRegistered) {
            runCatching { audio.registerAudioDeviceCallback(deviceCallback, handler) }
            audioRegistered = true
        } else if (!plan.audio && audioRegistered) {
            runCatching { audio.unregisterAudioDeviceCallback(deviceCallback) }
            audioRegistered = false
        }
        if (plan.battery && !batteryRegistered) {
            ContextCompat.registerReceiver(
                app, battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
            )
            batteryRegistered = true
        } else if (!plan.battery && batteryRegistered) {
            runCatching { app.unregisterReceiver(battery) }
            batteryRegistered = false
        }
        if (plan.media && mediaManager == null) startMedia()
        if (!plan.media && mediaManager != null) stopMedia()
        if (plan.calendar) refreshCalendar() else {
            calendarHits = emptySet()
            calendarJob?.cancel()
            calendarJob = null
            calendarBusy = false
        }
        scheduleTick()
    }

    private fun scheduleTick() {
        val delay = plan.tickMs ?: return
        if (!running || tickScheduled) return
        tickScheduled = true
        handler.postDelayed(tick, delay)
    }

    private fun stopListeners() {
        tickScheduled = false
        handler.removeCallbacks(tick)
        if (audioRegistered) {
            runCatching { audio.unregisterAudioDeviceCallback(deviceCallback) }
            audioRegistered = false
        }
        if (batteryRegistered) {
            runCatching { app.unregisterReceiver(battery) }
            batteryRegistered = false
        }
        stopMedia()
        calendarJob?.cancel()
        calendarJob = null
        calendarBusy = false
        calendarReadAt = null
    }

    private fun evaluate(source: String) {
        if (!running) return
        if (plan.calendar) refreshCalendar()
        val now = Calendar.getInstance()
        val facts = ContextFacts(
            outputs = if (plan.audio) outputs() else emptyList(),
            mediaPlaying = controllers.any { controller ->
                runCatching { controller.playbackState?.state }.getOrNull() == PlaybackState.STATE_PLAYING
            },
            charger = if (plan.battery) charger() else null,
            calendarKeywords = if (plan.calendar) calendarHits else emptySet(),
            minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
            day = isoDay(now),
            charging = if (plan.battery) ChargerProbe.chargingState(app) else null,
            dateKey = now.get(Calendar.YEAR) * 10000 + (now.get(Calendar.MONTH) + 1) * 100 +
                now.get(Calendar.DAY_OF_MONTH),
            launchCounts = if (plan.usage) {
                com.supernova.launcher.data.LocalLaunchUsage.counts(app)
            } else {
                emptyMap()
            },
            mediaKnown = mediaManager != null
        )
        onFacts(facts, source)
    }

    private fun outputs(): List<AudioOutput> =
        com.supernova.launcher.data.AudioOutputs.current(app)

    private fun charger(): ChargerFacts? = ChargerProbe.peek(app)

    // Reads the calendar off the main thread, at most every few minutes, and
    // only for the keywords some scene or context actually uses.
    @Suppress("ReturnCount")
    private fun refreshCalendar() {
        if (!running || !plan.calendar) return
        val keywords = conditions()
            .filter { it.trigger == ContextTrigger.CALENDAR_KEYWORD }
            .mapNotNull { it.keyword?.trim()?.takeIf(String::isNotEmpty) }
            .toSet()
        if (keywords.isEmpty()) {
            calendarHits = emptySet()
            return
        }
        val last = calendarReadAt
        if (calendarBusy || (last != null && SystemClock.elapsedRealtime() - last < CALENDAR_MS)) return
        calendarBusy = true
        calendarJob = scope.launch {
            val hits = keywords.filter { CalendarKeyword.matchesToday(app, it) }.toSet()
            handler.post {
                calendarBusy = false
                calendarReadAt = SystemClock.elapsedRealtime()
                if (running && hits != calendarHits) {
                    calendarHits = hits
                    evaluate("calendar")
                }
            }
        }
    }

    private fun startMedia() {
        if (SupernovaNotificationListener.isEnabled(app).not()) return
        val manager = app.getSystemService(MediaSessionManager::class.java) ?: return
        try {
            manager.addOnActiveSessionsChangedListener(sessionsChanged, listenerName, handler)
            mediaManager = manager
            attachControllers(manager.getActiveSessions(listenerName).orEmpty().filterNotNull())
        } catch (_: SecurityException) {
            stopMedia()
        }
    }

    private fun stopMedia() {
        mediaManager?.let { runCatching { it.removeOnActiveSessionsChangedListener(sessionsChanged) } }
        mediaManager = null
        attachControllers(emptyList())
    }

    private fun attachControllers(next: List<MediaController>) {
        controllers.forEach { runCatching { it.unregisterCallback(playback) } }
        controllers = next
        next.forEach { runCatching { it.registerCallback(playback, handler) } }
    }

    private fun isoDay(now: Calendar): Int {
        val day = now.get(Calendar.DAY_OF_WEEK)
        return if (day == Calendar.SUNDAY) 7 else day - 1
    }

    private companion object {
        const val CALENDAR_MS = 5 * 60_000L
    }
}
