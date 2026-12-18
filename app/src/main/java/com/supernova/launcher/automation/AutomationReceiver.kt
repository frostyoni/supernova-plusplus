@file:Suppress("MagicNumber")

package com.supernova.launcher.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.data.AudioOutputs
import com.supernova.launcher.data.ChargerProbe
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.ui.CalendarKeyword
import java.util.Calendar

// Manifest receiver for the events Android allows a non-foreground process to
// receive without a permanent service: the explicit inexact deadline alarm
// plus the exempt time/timezone/Bluetooth broadcasts. Power connected and
// date changed are not implicit-broadcast exceptions: the hub listens for
// them dynamically while the process is alive, and inexact alarms cover date
// rollover and a low-frequency charger fallback when the process is dead.
// Best-effort by design: Android may defer or drop wakeups, and the launcher
// reevaluates on its next resume.
class AutomationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? SupernovaApp
        val action = intent?.action
        if (app == null || action == null || !AutomationStore.isEnabled(context)) return
        val source = sourceFor(action) ?: action
        val pending = goAsync()
        app.automation.onAlarmOrBroadcast(source) { pending.finish() }
    }

    companion object {
        const val ACTION_TICK = "com.supernova.launcher.automation.TICK"

        fun sourceFor(action: String?): String? = when (action) {
            ACTION_TICK -> "timer"
            Intent.ACTION_POWER_CONNECTED -> "power connected"
            Intent.ACTION_POWER_DISCONNECTED -> "power disconnected"
            Intent.ACTION_TIME_CHANGED -> "time changed"
            Intent.ACTION_TIMEZONE_CHANGED -> "timezone changed"
            Intent.ACTION_DATE_CHANGED -> "date changed"
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" -> "Bluetooth audio changed"
            "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED" -> "Bluetooth headset changed"
            else -> null
        }
    }
}

// One-shot facts acquisition for a background wakeup: battery/charging, audio
// outputs, time and calendar keywords. Sources that need a live callback
// (media sessions, audio-device hotplug) are refreshed on the next foreground
// evaluation.
object BackgroundFacts {
    fun collect(context: Context, conditions: List<ContextCondition>): ContextFacts {
        val now = Calendar.getInstance()
        val triggers = conditions.mapTo(HashSet()) { it.trigger }
        val needsAudio = triggers.any {
            it == ContextTrigger.WIRED_HEADPHONES ||
                it == ContextTrigger.BLUETOOTH_AUDIO ||
                it == ContextTrigger.AUDIO_DEVICE
        }
        val needsCharger = AutomationWakePolicy.hasChargerDependency(conditions)
        val keywords = conditions
            .filter { it.trigger == ContextTrigger.CALENDAR_KEYWORD }
            .mapNotNull { it.keyword?.trim()?.takeIf(String::isNotEmpty) }
            .toSet()
        val calendarHits = if (keywords.isEmpty()) {
            emptySet()
        } else {
            keywords.filter { CalendarKeyword.matchesToday(context, it) }.toSet()
        }
        return ContextFacts(
            outputs = if (needsAudio) AudioOutputs.current(context) else emptyList(),
            mediaPlaying = false,
            mediaKnown = false,
            charger = if (needsCharger) ChargerProbe.peek(context) else null,
            calendarKeywords = calendarHits,
            minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
            day = isoDay(now),
            charging = if (needsCharger) ChargerProbe.chargingState(context) else null,
            dateKey = now.get(Calendar.YEAR) * 10000 + (now.get(Calendar.MONTH) + 1) * 100 +
                now.get(Calendar.DAY_OF_MONTH),
            launchCounts = if (ContextTrigger.HOURLY_USAGE in triggers) {
                com.supernova.launcher.data.LocalLaunchUsage.counts(context)
            } else {
                emptyMap()
            }
        )
    }

    private fun isoDay(now: Calendar): Int {
        val day = now.get(Calendar.DAY_OF_WEEK)
        return if (day == Calendar.SUNDAY) 7 else day - 1
    }
}
