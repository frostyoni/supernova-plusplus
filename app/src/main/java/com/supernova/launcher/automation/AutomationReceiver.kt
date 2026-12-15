@file:Suppress("MagicNumber")

package com.supernova.launcher.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.data.AudioOutput
import com.supernova.launcher.data.ChargerProbe
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextFacts
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.OutputKind
import com.supernova.launcher.ui.CalendarKeyword
import java.util.Calendar

// Manifest receiver for the events Android allows a non-foreground process to
// receive without a permanent service (power, time, and our inexact wakeup).
// It wakes the process, takes one facts snapshot and asks the hub to
// reevaluate. Best-effort by design: Android may defer or drop wakeups, and
// the launcher reevaluates on its next resume.
class AutomationReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? SupernovaApp ?: return
        val action = intent?.action ?: return
        val source = when (action) {
            ACTION_TICK -> "timer"
            Intent.ACTION_POWER_CONNECTED -> "power connected"
            Intent.ACTION_POWER_DISCONNECTED -> "power disconnected"
            Intent.ACTION_TIME_CHANGED -> "time changed"
            Intent.ACTION_TIMEZONE_CHANGED -> "timezone changed"
            Intent.ACTION_DATE_CHANGED -> "date changed"
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" -> "Bluetooth audio changed"
            "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED" -> "Bluetooth headset changed"
            else -> action
        }
        val pending = goAsync()
        app.automation.onAlarmOrBroadcast(source) { pending.finish() }
    }

    companion object {
        const val ACTION_TICK = "com.supernova.launcher.automation.TICK"
    }
}

// One-shot facts acquisition for a background wakeup: battery/charging, audio
// outputs, time and calendar keywords. Sources that need a live callback
// (media sessions, audio-device hotplug) are refreshed on the next foreground
// evaluation.
object BackgroundFacts {
    fun collect(context: Context, conditions: List<ContextCondition>): ContextFacts {
        val now = Calendar.getInstance()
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
            outputs = audioOutputs(context),
            mediaPlaying = false,
            charger = ChargerProbe.peek(context),
            calendarKeywords = calendarHits,
            minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
            day = isoDay(now),
            charging = ChargerProbe.chargingState(context),
            dateKey = now.get(Calendar.YEAR) * 10000 + (now.get(Calendar.MONTH) + 1) * 100 +
                now.get(Calendar.DAY_OF_MONTH),
            launchCounts = com.supernova.launcher.data.LocalLaunchUsage.counts(context)
        )
    }

    private fun audioOutputs(context: Context): List<AudioOutput> {
        val audio = context.getSystemService(AudioManager::class.java) ?: return emptyList()
        val devices = runCatching { audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }
            .getOrDefault(emptyArray())
        return devices.mapNotNull { device ->
            val kind = when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET -> OutputKind.WIRED
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> OutputKind.BLUETOOTH
                else -> null
            } ?: return@mapNotNull null
            AudioOutput(kind, device.address.orEmpty(), device.productName?.toString().orEmpty())
        }
    }

    private fun isoDay(now: Calendar): Int {
        val day = now.get(Calendar.DAY_OF_WEEK)
        return if (day == Calendar.SUNDAY) 7 else day - 1
    }
}
