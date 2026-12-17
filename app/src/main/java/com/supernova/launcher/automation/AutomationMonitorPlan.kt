package com.supernova.launcher.automation

import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextTrigger

// Which live listeners/tick the foreground launcher monitor actually needs
// for the configured automation rules. Nothing is registered when there is
// nothing to automate, and a rule that needs no clock/listener gets none.
data class AutomationMonitorPlan(
    val audio: Boolean = false,
    val battery: Boolean = false,
    val media: Boolean = false,
    val calendar: Boolean = false,
    val usage: Boolean = false,
    val tickMs: Long? = null
) {
    val hasWork: Boolean get() = audio || battery || media || calendar || usage || tickMs != null

    // What a monitor that currently has/lacks work should do when re-planned.
    enum class ReplanAction { IDLE, START, UPDATE, EVALUATE_THEN_STOP }

    fun replanAction(running: Boolean): ReplanAction = when {
        !hasWork && running -> ReplanAction.EVALUATE_THEN_STOP
        !hasWork -> ReplanAction.IDLE
        !running -> ReplanAction.START
        else -> ReplanAction.UPDATE
    }

    companion object {
        const val MINUTE_TICK_MS = 60_000L
        const val CALENDAR_TICK_MS = 5 * 60_000L

        private val AUDIO_TRIGGERS = setOf(
            ContextTrigger.WIRED_HEADPHONES,
            ContextTrigger.BLUETOOTH_AUDIO,
            ContextTrigger.AUDIO_DEVICE
        )
        private val CHARGING_TRIGGERS = setOf(
            ContextTrigger.CHARGING_CABLE,
            ContextTrigger.CHARGING_WIRELESS,
            ContextTrigger.CHARGING_FAST,
            ContextTrigger.CHARGING_SLOW,
            ContextTrigger.CHARGING_ANY,
            ContextTrigger.CHARGING_FULL,
            ContextTrigger.NOT_CHARGING
        )

        fun from(
            conditions: List<ContextCondition>,
            hasScheduledScenes: Boolean
        ): AutomationMonitorPlan {
            val triggers = conditions.mapTo(HashSet()) { it.trigger }
            val audio = triggers.any { it in AUDIO_TRIGGERS }
            val battery = triggers.any { it in CHARGING_TRIGGERS }
            val media = ContextTrigger.MEDIA_PLAYING in triggers
            val calendar = ContextTrigger.CALENDAR_KEYWORD in triggers
            val usage = ContextTrigger.HOURLY_USAGE in triggers
            val needsMinute = hasScheduledScenes ||
                ContextTrigger.TIME_WINDOW in triggers ||
                usage
            val tickMs = when {
                needsMinute -> MINUTE_TICK_MS
                calendar -> CALENDAR_TICK_MS
                else -> null
            }
            return AutomationMonitorPlan(
                audio = audio,
                battery = battery,
                media = media,
                calendar = calendar,
                usage = usage,
                tickMs = tickMs
            )
        }
    }
}
