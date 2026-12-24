package com.supernova.launcher.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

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
    CHARGING_ANY,
    CHARGING_FULL,
    NOT_CHARGING,
    CALENDAR_KEYWORD,
    TIME_WINDOW,
    HOURLY_USAGE;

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

// One condition inside a ContextRule. A rule holds its primary condition on
// its own fields (for compatibility with earlier backups) plus any extra
// conditions that must also hold (AND).
@Serializable
data class ContextCondition(
    val trigger: ContextTrigger,
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    val keyword: String? = null,
    val days: Set<Int> = emptySet(),
    val fromMinute: Int = 0,
    val toMinute: Int = 0,
    // Per-condition hysteresis in ms; null uses the global defaults for the
    // trigger's group. Zero means no delay.
    val entryDelayMs: Long? = null,
    val exitDelayMs: Long? = null,
    // HOURLY_USAGE: minimum launcher-originated launches counted in the
    // current clock hour. Never reads Android Usage Access.
    val minLaunches: Int = 1
)

// What the feed does while a context is active: keep the feed setting as it
// is, show the feed even when its master switch is off, or hide it.
@Serializable
enum class ContextFeedMode { LEAVE, SHOW, HIDE }

// One context: conditions that make it active. List order is priority (first
// match wins). An optional dock page is a consumer binding — contexts also
// drive widget auto-surface without a page. name is required in settings;
// blank only appears from older backups until the user names it.
@Serializable
data class ContextRule(
    val id: String,
    // null = no dock page (widgets / presence only). Older backups always had a page.
    val page: Int? = null,
    val trigger: ContextTrigger,
    val enabled: Boolean = true,
    val name: String = "",
    // AUDIO_DEVICE: the paired device; the address wins, the name is the fallback.
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    // CALENDAR_KEYWORD: a word in a title of today's events.
    val keyword: String? = null,
    // TIME_WINDOW: ISO days (1 = Mon .. 7 = Sun), empty for every day, and
    // minutes since midnight. From equal to Until means all day.
    val days: Set<Int> = emptySet(),
    val fromMinute: Int = 0,
    val toMinute: Int = 0,
    // Primary condition hysteresis and hourly-usage threshold, kept beside
    // the legacy primary fields so existing backups decode unchanged.
    val entryDelayMs: Long? = null,
    val exitDelayMs: Long? = null,
    val minLaunches: Int = 1,
    // Additional conditions that must also hold at the same time (AND).
    val extraConditions: List<ContextCondition> = emptyList(),
    // Grouped AND/OR/NOT logic. Null keeps the legacy flat AND list above.
    val conditionTree: ConditionNode? = null,
    // Feed visibility while this context is active.
    val feedMode: ContextFeedMode = ContextFeedMode.LEAVE,
    // Shortcut panel page shown while this context is active; null leaves the
    // panel where the user left it.
    val panelPage: Int? = null
) {
    fun primaryCondition(): ContextCondition =
        ContextCondition(
            trigger = trigger,
            deviceAddress = deviceAddress,
            deviceName = deviceName,
            keyword = keyword,
            days = days,
            fromMinute = fromMinute,
            toMinute = toMinute,
            entryDelayMs = entryDelayMs,
            exitDelayMs = exitDelayMs,
            minLaunches = minLaunches
        )

    fun legacyConditions(): List<ContextCondition> = listOf(primaryCondition()) + extraConditions

    fun allConditions(): List<ContextCondition> =
        conditionTree?.let { ConditionTrees.collectConditions(it) } ?: legacyConditions()

    fun allConditions(groups: List<ConditionGroup>): List<ContextCondition> =
        conditionTree?.let { ConditionTrees.collectConditions(it, groups) } ?: legacyConditions()

    fun withConditions(conditions: List<ContextCondition>): ContextRule {
        val first = conditions.first()
        return copy(
            trigger = first.trigger,
            deviceAddress = first.deviceAddress,
            deviceName = first.deviceName,
            keyword = first.keyword,
            days = first.days,
            fromMinute = first.fromMinute,
            toMinute = first.toMinute,
            entryDelayMs = first.entryDelayMs,
            exitDelayMs = first.exitDelayMs,
            minLaunches = first.minLaunches,
            extraConditions = conditions.drop(1),
            conditionTree = null
        )
    }

    fun withConditionTree(tree: ConditionNode?): ContextRule {
        if (tree == null) return copy(conditionTree = null)
        val leaves = ConditionTrees.collectConditions(tree)
        val first = leaves.firstOrNull() ?: primaryCondition()
        return copy(
            trigger = first.trigger,
            deviceAddress = first.deviceAddress,
            deviceName = first.deviceName,
            keyword = first.keyword,
            days = first.days,
            fromMinute = first.fromMinute,
            toMinute = first.toMinute,
            entryDelayMs = first.entryDelayMs,
            exitDelayMs = first.exitDelayMs,
            minLaunches = first.minLaunches,
            extraConditions = if (leaves.isEmpty()) emptyList() else leaves.drop(1),
            conditionTree = tree
        )
    }
}

enum class OutputKind { WIRED, BLUETOOTH, OTHER }

// One audio output the phone is sending sound to right now.
data class AudioOutput(val kind: OutputKind, val address: String, val name: String)

// A charger, as the battery reports it. watts is the charger's advertised
// maximum, or null when the phone does not report one.
data class ChargerFacts(val wireless: Boolean, val watts: Float?)

// Sticky battery broadcast shared by the monitor and settings (fast/slow need watts).
object ChargerProbe {
    private const val WATTS_DIVISOR = 1_000_000_000_000f
    private const val EXTRA_MAX_CHARGING_CURRENT = "max_charging_current"
    private const val EXTRA_MAX_CHARGING_VOLTAGE = "max_charging_voltage"

    fun peek(context: Context): ChargerFacts? {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        if (plugged == 0) return null
        return ChargerFacts(
            wireless = plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS,
            watts = wattsFrom(status)
        )
    }

    fun wattsFrom(status: Intent): Float? {
        val microAmps = status.getIntExtra(EXTRA_MAX_CHARGING_CURRENT, 0)
        val microVolts = status.getIntExtra(EXTRA_MAX_CHARGING_VOLTAGE, 0)
        return if (microAmps > 0 && microVolts > 0) {
            microAmps.toFloat() * microVolts / WATTS_DIVISOR
        } else {
            null
        }
    }

    fun needsPowerReading(trigger: ContextTrigger): Boolean =
        trigger == ContextTrigger.CHARGING_FAST || trigger == ContextTrigger.CHARGING_SLOW

    // Plugged/charging/full/not-charging, the same split scene conditions use.
    fun chargingState(context: Context): ChargingCondition? {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val batteryStatus = status.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        return when {
            !plugged -> ChargingCondition.NOT_CHARGING
            batteryStatus == BatteryManager.BATTERY_STATUS_FULL || percent >= 100 -> ChargingCondition.FULL
            plugged -> ChargingCondition.CHARGING
            else -> null
        }
    }
}

// Whether the feed should be available with this context active. A null rule
// or LEAVE leaves the user's feed switch alone.
fun ContextRule?.effectiveFeedEnabled(base: Boolean): Boolean = when (this?.feedMode) {
    ContextFeedMode.SHOW -> true
    ContextFeedMode.HIDE -> false
    ContextFeedMode.LEAVE, null -> base
}

// What the phone looks like at one moment, gathered by ContextualDockMonitor.
data class ContextFacts(
    val outputs: List<AudioOutput> = emptyList(),
    val mediaPlaying: Boolean = false,
    val charger: ChargerFacts? = null,
    // The keywords that match a title of today's calendar events.
    val calendarKeywords: Set<String> = emptySet(),
    val minute: Int = 0,
    val day: Int = 1,
    // Full battery/plugged state for the CHARGING_ANY/FULL/NOT_CHARGING
    // triggers; null when the caller didn't report it.
    val charging: ChargingCondition? = null,
    // Local calendar date key (yyyyMMdd); daily occurrence identity for
    // scheduled scenes. 0 lets callers fall back to day-of-week.
    val dateKey: Int = 0,
    // Launcher-originated launches during the current clock hour, by app.
    val launchCounts: Map<String, Int> = emptyMap(),
    // False when the snapshot came from a background wakeup that could not
    // observe media sessions; MEDIA_PLAYING conditions keep their last known
    // state until a foreground evaluation.
    val mediaKnown: Boolean = true
)

object ContextMatcher {
    // The charger power at which "fast" starts.
    const val FAST_WATTS = 15f

    // The first enabled context whose conditions hold (widgets, presence).
    fun active(rules: List<ContextRule>, facts: ContextFacts): ContextRule? =
        rules.firstOrNull { it.enabled && matches(it, facts) }

    // Same as active, but only contexts that bind a dock page the dock has.
    fun activeDock(rules: List<ContextRule>, facts: ContextFacts, pages: Int): ContextRule? =
        rules.firstOrNull {
            it.enabled && it.page != null && it.page in 0 until pages && matches(it, facts)
        }

    private data class NodeMatch(val value: Boolean, val certain: Boolean)

    fun matches(
        rule: ContextRule,
        facts: ContextFacts,
        groups: List<ConditionGroup> = emptyList()
    ): Boolean = matchesNode(ConditionTrees.contextRoot(rule), facts, groups.associateBy { it.id }, emptySet()).value

    private fun matchesNode(
        node: ConditionNode,
        facts: ContextFacts,
        groups: Map<String, ConditionGroup>,
        visiting: Set<String>
    ): NodeMatch = when (node.kind) {
        ConditionNodeKind.LEAF -> NodeMatch(
            node.condition?.let { matchesCondition(it, facts) } ?: false,
            certain = node.condition != null
        )
        ConditionNodeKind.AND -> andMatch(node.children.map { matchesNode(it, facts, groups, visiting) })
        ConditionNodeKind.OR -> orMatch(node.children.map { matchesNode(it, facts, groups, visiting) })
        ConditionNodeKind.NOT -> {
            val child = node.children.firstOrNull()?.let { matchesNode(it, facts, groups, visiting) }
            if (child == null || !child.certain) NodeMatch(false, false)
            else NodeMatch(!child.value, true)
        }
        ConditionNodeKind.GROUP -> {
            val group = groups[node.groupId]
            if (group == null || node.groupId in visiting) NodeMatch(false, false)
            else matchesNode(group.root, facts, groups, visiting + node.groupId)
        }
    }

    private fun andMatch(kids: List<NodeMatch>): NodeMatch = NodeMatch(
        kids.all { it.value },
        kids.all { it.certain } || kids.any { it.certain && !it.value }
    )

    private fun orMatch(kids: List<NodeMatch>): NodeMatch = NodeMatch(
        kids.any { it.value },
        kids.all { it.certain } || kids.any { it.certain && it.value }
    )

    fun matchesCondition(condition: ContextCondition, facts: ContextFacts): Boolean = when (condition.trigger) {
        ContextTrigger.WIRED_HEADPHONES -> facts.outputs.any { it.kind == OutputKind.WIRED }
        ContextTrigger.BLUETOOTH_AUDIO -> facts.outputs.any { it.kind == OutputKind.BLUETOOTH }
        ContextTrigger.AUDIO_DEVICE -> facts.outputs.any { sameDevice(condition, it) }
        ContextTrigger.MEDIA_PLAYING -> facts.mediaPlaying
        ContextTrigger.CALENDAR_KEYWORD -> condition.keyword?.trim()?.let { it in facts.calendarKeywords } == true
        ContextTrigger.TIME_WINDOW -> timeWindowHolds(condition, facts)
        ContextTrigger.CHARGING_CABLE,
        ContextTrigger.CHARGING_WIRELESS,
        ContextTrigger.CHARGING_FAST,
        ContextTrigger.CHARGING_SLOW -> chargerMatches(condition.trigger, facts.charger)
        ContextTrigger.CHARGING_ANY -> facts.charging == ChargingCondition.CHARGING
        ContextTrigger.CHARGING_FULL -> facts.charging == ChargingCondition.FULL
        ContextTrigger.NOT_CHARGING -> facts.charging == ChargingCondition.NOT_CHARGING
        ContextTrigger.HOURLY_USAGE ->
            facts.launchCounts.values.sum() >= condition.minLaunches.coerceAtLeast(1)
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
    private fun sameDevice(condition: ContextCondition, output: AudioOutput): Boolean {
        val address = condition.deviceAddress
        if (!address.isNullOrBlank() && output.address.isNotBlank()) {
            return output.address.equals(address, ignoreCase = true)
        }
        val name = condition.deviceName
        return !name.isNullOrBlank() && output.name.equals(name, ignoreCase = true)
    }

    // A window that runs past midnight belongs to the day it started on, so
    // its early-morning part is checked against the previous day's days.
    private fun timeWindowHolds(condition: ContextCondition, facts: ContextFacts): Boolean {
        val wrapped = condition.fromMinute > condition.toMinute
        val early = wrapped && facts.minute < condition.toMinute
        val day = if (early) previousDay(facts.day) else facts.day
        return (condition.days.isEmpty() || day in condition.days) &&
            windowContains(condition.fromMinute, condition.toMinute, facts.minute)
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
    val version: Int = ContextRules.BACKUP_VERSION,
    val enabled: Boolean = false,
    val autoTurn: Boolean = false,
    val rules: List<ContextRule> = emptyList()
)

// Rules and backups as they are kept on disk.
object ContextRules {
    const val BACKUP_VERSION = 2
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(ContextRule.serializer())

    fun parse(raw: String?): List<ContextRule> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }

    fun encode(rules: List<ContextRule>): String = json.encodeToString(serializer, rules)

    fun encodeBackup(backup: ContextualDockBackup): String =
        json.encodeToString(
            ContextualDockBackup.serializer(),
            backup.copy(version = BACKUP_VERSION)
        )

    // Version-gated decode: older/versionless backups migrate from defaults;
    // newer versions are rejected so a future backup leaves current rules
    // alone rather than restoring a partial copy.
    fun parseBackup(raw: String): ContextualDockBackup? {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val version = root["version"]?.jsonPrimitive?.intOrNull ?: BACKUP_VERSION
        if (version !in 1..BACKUP_VERSION) return null
        return runCatching { json.decodeFromString(ContextualDockBackup.serializer(), raw) }
            .getOrNull()?.copy(version = BACKUP_VERSION)
    }
}
