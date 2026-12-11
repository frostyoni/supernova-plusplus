package com.supernova.launcher.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

// The things a context can wait for. Each names the permission it needs, so
// settings can explain it next to the trigger and the monitor knows when a
// trigger can never fire yet.
enum class ContextNeed { NONE, NEARBY_DEVICES, CALENDAR, NOTIFICATION_ACCESS }

@Serializable
enum class ContextTrigger {
    WIRED_HEADPHONES,
    BLUETOOTH_AUDIO,
    AUDIO_DEVICE,
    MEDIA_PLAYING,
    CHARGING_CABLE,
    CHARGING_WIRELESS,
    CHARGING_FAST,
    CHARGING_SLOW,
    CALENDAR_KEYWORD,
    TIME_WINDOW;

    // Picking a specific device lists paired devices by name. From Android 12
    // that is a runtime permission; before it, the install-time one covers it.
    fun need(sdkInt: Int): ContextNeed = when (this) {
        AUDIO_DEVICE -> if (sdkInt >= ANDROID_12) ContextNeed.NEARBY_DEVICES else ContextNeed.NONE
        MEDIA_PLAYING -> ContextNeed.NOTIFICATION_ACCESS
        CALENDAR_KEYWORD -> ContextNeed.CALENDAR
        else -> ContextNeed.NONE
    }

    private companion object {
        const val ANDROID_12 = 31
    }
}

// One context: the dock page it turns to, and the trigger that turns it.
// Rules are checked in list order and the first one that holds wins, so the
// list order is the user's priority.
@Serializable
data class ContextRule(
    val id: String,
    val page: Int,
    val trigger: ContextTrigger,
    val enabled: Boolean = true,
    // AUDIO_DEVICE: the paired device; the address wins, the name is the fallback.
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    // CALENDAR_KEYWORD: a word in a title of today's events.
    val keyword: String? = null,
    // TIME_WINDOW: ISO days (1 = Mon .. 7 = Sun), empty for every day, and
    // minutes since midnight. From equal to Until means all day.
    val days: Set<Int> = emptySet(),
    val fromMinute: Int = 0,
    val toMinute: Int = 0
)

enum class OutputKind { WIRED, BLUETOOTH, OTHER }

// One audio output the phone is sending sound to right now.
data class AudioOutput(val kind: OutputKind, val address: String, val name: String)

// A charger, as the battery reports it. watts is the charger's advertised
// maximum, or null when the phone does not report one.
data class ChargerFacts(val wireless: Boolean, val watts: Float?)

// What the phone looks like at one moment, gathered by ContextualDockMonitor.
data class ContextFacts(
    val outputs: List<AudioOutput> = emptyList(),
    val mediaPlaying: Boolean = false,
    val charger: ChargerFacts? = null,
    // The keywords that match a title of today's calendar events.
    val calendarKeywords: Set<String> = emptySet(),
    val minute: Int = 0,
    val day: Int = 1
)

object ContextMatcher {
    // The charger power at which "fast" starts.
    const val FAST_WATTS = 15f

    // The first enabled rule that holds and points at a page the dock has.
    fun active(rules: List<ContextRule>, facts: ContextFacts, pages: Int): ContextRule? =
        rules.firstOrNull { it.enabled && it.page in 0 until pages && matches(it, facts) }

    fun matches(rule: ContextRule, facts: ContextFacts): Boolean = when (rule.trigger) {
        ContextTrigger.WIRED_HEADPHONES -> facts.outputs.any { it.kind == OutputKind.WIRED }
        ContextTrigger.BLUETOOTH_AUDIO -> facts.outputs.any { it.kind == OutputKind.BLUETOOTH }
        ContextTrigger.AUDIO_DEVICE -> facts.outputs.any { sameDevice(rule, it) }
        ContextTrigger.MEDIA_PLAYING -> facts.mediaPlaying
        ContextTrigger.CALENDAR_KEYWORD -> rule.keyword?.trim()?.let { it in facts.calendarKeywords } == true
        ContextTrigger.TIME_WINDOW -> timeWindowHolds(rule, facts)
        ContextTrigger.CHARGING_CABLE,
        ContextTrigger.CHARGING_WIRELESS,
        ContextTrigger.CHARGING_FAST,
        ContextTrigger.CHARGING_SLOW -> chargerMatches(rule.trigger, facts.charger)
    }

    private fun chargerMatches(trigger: ContextTrigger, charger: ChargerFacts?): Boolean {
        val watts = charger?.watts
        return when (trigger) {
            ContextTrigger.CHARGING_CABLE -> charger != null && !charger.wireless
            ContextTrigger.CHARGING_WIRELESS -> charger?.wireless == true
            ContextTrigger.CHARGING_FAST -> watts != null && watts >= FAST_WATTS
            ContextTrigger.CHARGING_SLOW -> watts != null && watts < FAST_WATTS
            else -> false
        }
    }

    // The address decides when both sides have one; otherwise the name does.
    private fun sameDevice(rule: ContextRule, output: AudioOutput): Boolean {
        val address = rule.deviceAddress
        if (!address.isNullOrBlank() && output.address.isNotBlank()) {
            return output.address.equals(address, ignoreCase = true)
        }
        val name = rule.deviceName
        return !name.isNullOrBlank() && output.name.equals(name, ignoreCase = true)
    }

    // A window that runs past midnight belongs to the day it started on, so
    // its early-morning part is checked against the previous day's days.
    private fun timeWindowHolds(rule: ContextRule, facts: ContextFacts): Boolean {
        val wrapped = rule.fromMinute > rule.toMinute
        val early = wrapped && facts.minute < rule.toMinute
        val day = if (early) previousDay(facts.day) else facts.day
        return (rule.days.isEmpty() || day in rule.days) &&
            windowContains(rule.fromMinute, rule.toMinute, facts.minute)
    }

    fun windowContains(from: Int, until: Int, minute: Int): Boolean = when {
        from == until -> true
        from < until -> minute in from until until
        else -> minute >= from || minute < until
    }

    fun previousDay(day: Int): Int = if (day <= 1) DAYS_IN_WEEK else day - 1

    const val DAYS_IN_WEEK = 7
}

// The contextual dock's settings as a backup carries them.
@Serializable
data class ContextualDockBackup(
    val enabled: Boolean = false,
    val autoTurn: Boolean = false,
    val rules: List<ContextRule> = emptyList()
)

// Rules and backups as they are kept on disk.
object ContextRules {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(ContextRule.serializer())

    fun parse(raw: String?): List<ContextRule> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }

    fun encode(rules: List<ContextRule>): String = json.encodeToString(serializer, rules)

    fun encodeBackup(backup: ContextualDockBackup): String =
        json.encodeToString(ContextualDockBackup.serializer(), backup)

    fun parseBackup(raw: String): ContextualDockBackup? =
        runCatching { json.decodeFromString(ContextualDockBackup.serializer(), raw) }.getOrNull()
}
