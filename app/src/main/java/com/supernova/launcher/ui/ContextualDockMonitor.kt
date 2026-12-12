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
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.supernova.launcher.data.AudioOutput
import com.supernova.launcher.data.ChargerFacts
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextMatcher
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.OutputKind
import com.supernova.launcher.notification.SupernovaNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

// Watches what the contextual dock's rules ask about and reports the context
// that holds. It runs only while the launcher is started, and each source
// is registered only when some rule can use it: audio outputs and the
// battery are free; media needs the notification access the user already
// gave; calendar is read at most every few minutes and only with its
// permission; time is checked once a minute.
@Suppress("TooManyFunctions")
class ContextualDockMonitor(
    context: Context,
    private val onActive: (ContextRule?) -> Unit
) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val listenerName = ComponentName(app, SupernovaNotificationListener::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var running = false
    private var rules: List<ContextRule> = emptyList()
    private var pages = 0

    private var mediaManager: MediaSessionManager? = null
    private var controllers: List<MediaController> = emptyList()

    private var calendarHits: Set<String> = emptySet()
    private var calendarReadAt: Long? = null
    private var calendarBusy = false
    private var calendarJob: Job? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = evaluate()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = evaluate()
    }

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = evaluate()
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { sessions ->
        attachControllers(sessions.orEmpty().filterNotNull())
        evaluate()
    }

    private val playback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = evaluate()
        override fun onSessionDestroyed() = evaluate()
    }

    private val tick = object : Runnable {
        override fun run() {
            evaluate()
            if (running) handler.postDelayed(this, TICK_MS)
        }
    }

    fun start(pageCount: Int) {
        if (running) return
        running = true
        pages = pageCount
        rules = ContextualDockStore.rules(app).filter { it.enabled }
        runCatching { audio.registerAudioDeviceCallback(deviceCallback, handler) }
        ContextCompat.registerReceiver(
            app, battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        startMedia()
        handler.postDelayed(tick, TICK_MS)
        evaluate()
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacks(tick)
        runCatching { audio.unregisterAudioDeviceCallback(deviceCallback) }
        runCatching { app.unregisterReceiver(battery) }
        stopMedia()
        calendarJob?.cancel()
        calendarJob = null
        calendarBusy = false
        calendarReadAt = null
    }

    private fun evaluate() {
        if (!running) return
        refreshCalendar()
        val now = Calendar.getInstance()
        val facts = ContextFacts(
            outputs = outputs(),
            mediaPlaying = controllers.any { controller ->
                runCatching { controller.playbackState?.state }.getOrNull() == PlaybackState.STATE_PLAYING
            },
            charger = charger(),
            calendarKeywords = calendarHits,
            minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
            day = isoDay(now)
        )
        // Presence for widgets; dock page filtering happens in LauncherActivity.
        onActive(ContextMatcher.active(rules, facts))
    }

    private fun outputs(): List<AudioOutput> {
        val devices = runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }
            .getOrDefault(emptyArray())
        return devices.mapNotNull { device ->
            val kind = when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET -> OutputKind.WIRED
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> OutputKind.BLUETOOTH
                else -> if (isBleAudio(device.type)) OutputKind.BLUETOOTH else null
            } ?: return@mapNotNull null
            AudioOutput(kind, device.address.orEmpty(), device.productName?.toString().orEmpty())
        }
    }

    private fun isBleAudio(type: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)

    private fun charger(): ChargerFacts? {
        val status = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return if (status == null || plugged == 0) {
            null
        } else {
            ChargerFacts(wireless = plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS, watts = chargerWatts(status))
        }
    }

    // The charger's advertised maximum, in microamps and microvolts. The
    // framework keys are hidden from the SDK; a phone that does not send them
    // reads 0 and gets no power figure.
    private fun chargerWatts(status: Intent): Float? {
        val microAmps = status.getIntExtra(EXTRA_MAX_CHARGING_CURRENT, 0)
        val microVolts = status.getIntExtra(EXTRA_MAX_CHARGING_VOLTAGE, 0)
        return if (microAmps > 0 && microVolts > 0) microAmps.toFloat() * microVolts / WATTS_DIVISOR else null
    }

    // Reads the calendar off the main thread, at most every few minutes, and
    // only for the keywords the rules use.
    private fun refreshCalendar() {
        val keywords = rules
            .flatMap { it.allConditions() }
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
                    evaluate()
                }
            }
        }
    }

    private fun startMedia() {
        val wanted = rules.any { r -> r.allConditions().any { it.trigger == ContextTrigger.MEDIA_PLAYING } } &&
            SupernovaNotificationListener.isEnabled(app)
        val manager = app.getSystemService(MediaSessionManager::class.java)
        if (!wanted || manager == null) return
        try {
            manager.addOnActiveSessionsChangedListener(sessionsChanged, listenerName, handler)
            mediaManager = manager
            attachControllers(manager.getActiveSessions(listenerName).orEmpty().filterNotNull())
        } catch (_: SecurityException) {
            // Access was revoked since the check: the trigger simply stays off.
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
        return if (day == Calendar.SUNDAY) ContextMatcher.DAYS_IN_WEEK else day - 1
    }

    private companion object {
        const val TICK_MS = 60_000L
        const val CALENDAR_MS = 5 * 60_000L
        const val WATTS_DIVISOR = 1_000_000_000_000f
        const val EXTRA_MAX_CHARGING_CURRENT = "max_charging_current"
        const val EXTRA_MAX_CHARGING_VOLTAGE = "max_charging_voltage"
    }
}
