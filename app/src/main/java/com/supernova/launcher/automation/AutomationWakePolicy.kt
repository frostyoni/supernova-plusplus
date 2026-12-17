package com.supernova.launcher.automation

import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextTrigger

// Android does not deliver the non-exempt power/date implicit broadcasts to a
// dead process. Date/time boundaries are covered by engine deadlines, while
// power-dependent rules get a low-frequency inexact fallback wake so plugging
// or unplugging is still noticed (within the fallback interval) when the
// launcher process is not alive.
object AutomationWakePolicy {
    const val CHARGER_FALLBACK_MS = 15 * 60_000L

    private val CHARGER_TRIGGERS = setOf(
        ContextTrigger.CHARGING_CABLE,
        ContextTrigger.CHARGING_WIRELESS,
        ContextTrigger.CHARGING_FAST,
        ContextTrigger.CHARGING_SLOW,
        ContextTrigger.CHARGING_ANY,
        ContextTrigger.CHARGING_FULL,
        ContextTrigger.NOT_CHARGING
    )

    fun hasChargerDependency(conditions: List<ContextCondition>): Boolean =
        conditions.any { it.trigger in CHARGER_TRIGGERS }

    fun nextWakeMs(
        deadlines: List<Long?>,
        conditions: List<ContextCondition>,
        nowMs: Long
    ): Long? {
        val earliest = deadlines.filterNotNull().filter { it > nowMs }.minOrNull()
        if (!hasChargerDependency(conditions)) return earliest
        val fallback = nowMs + CHARGER_FALLBACK_MS
        return if (earliest == null || fallback < earliest) fallback else earliest
    }
}
