@file:Suppress("TooManyFunctions", "ComplexCondition", "ReturnCount", "MaxLineLength", "MagicNumber")

package com.supernova.launcher.data

// Quiet setup lint: overlapping scenes or contexts. Never disables anything;
// settings show a warning and a dialog can list every conflict for an item.
object SetupConflicts {

    data class Item(
        val id: String,
        val title: String,
        val detail: String,
        val subjectIds: Set<String>
    )

    fun scenes(
        scenes: List<Scene>,
        groups: List<ConditionGroup> = emptyList()
    ): List<Item> {
        val out = mutableListOf<Item>()
        for (i in scenes.indices) {
            for (j in i + 1 until scenes.size) {
                val a = scenes[i]
                val b = scenes[j]
                overlapScenes(a, b, groups)?.let { detail ->
                    out += Item(
                        id = "scene:${a.id}:${b.id}",
                        title = "${a.name} ↔ ${b.name}",
                        detail = detail,
                        subjectIds = setOf(a.id, b.id)
                    )
                }
            }
        }
        return out
    }

    fun contexts(
        rules: List<ContextRule>,
        groups: List<ConditionGroup> = emptyList()
    ): List<Item> {
        val out = mutableListOf<Item>()
        val enabled = rules.filter { it.enabled }
        for (i in enabled.indices) {
            for (j in i + 1 until enabled.size) {
                val higher = enabled[i]
                val lower = enabled[j]
                overlapContexts(higher, lower, groups)?.let { detail ->
                    out += Item(
                        id = "ctx:${higher.id}:${lower.id}",
                        title = "${label(higher)} ↔ ${label(lower)}",
                        detail = detail,
                        subjectIds = setOf(higher.id, lower.id)
                    )
                }
            }
        }
        return out
    }

    fun involving(subjectId: String, all: List<Item>): List<Item> =
        all.filter { subjectId in it.subjectIds }

    private fun label(rule: ContextRule): String =
        rule.name.trim().ifEmpty { "context ${rule.id.take(8)}" }

    private fun overlapScenes(
        a: Scene,
        b: Scene,
        groups: List<ConditionGroup>
    ): String? {
        val aTimed = a.triggerMinute != null
        val bTimed = b.triggerMinute != null
        if (aTimed && bTimed && a.triggerMinute == b.triggerMinute && daysOverlap(a.days, b.days)) {
            val sameConditions = activationOf(a, groups) == activationOf(b, groups)
            return if (sameConditions) {
                "Same time, days and conditions; both can qualify. Priority, then more conditions, newest schedule and list order decide."
            } else {
                "Same schedule time on overlapping days. If both qualify, priority decides; ties prefer more conditions, then newest schedule and list order."
            }
        }
        if (!aTimed && !bTimed) {
            val aConds = activationOf(a, groups)
            val bConds = activationOf(b, groups)
            if (aConds.isNotEmpty() && aConds == bConds) {
                return "Same activation conditions. Priority, then more conditions and list order decide."
            }
            if (aConds.isNotEmpty() && bConds.isNotEmpty() && aConds.any { it in bConds }) {
                return "Overlapping activation conditions. When both qualify, priority decides."
            }
        }
        return null
    }

    // Legacy charging/calendar fields, extra activation list and grouped tree
    // leaves, expanded through saved groups the same way the evaluator does.
    private fun activationOf(scene: Scene, groups: List<ConditionGroup>): List<ContextCondition> =
        ConditionTrees.sceneActivationLeaves(scene, groups)

    private fun overlapContexts(
        higher: ContextRule,
        lower: ContextRule,
        groups: List<ConditionGroup>
    ): String? {
        val a = higher.allConditions(groups)
        val b = lower.allConditions(groups)
        if (a == b) {
            return "Identical conditions. “${label(higher)}” is higher in the list, so it wins whenever both would match."
        }
        if (covers(a, b)) {
            return "When “${label(lower)}” matches, “${label(higher)}” also matches and is higher priority, so the lower one never wins."
        }
        if (covers(b, a)) {
            return "“${label(lower)}” is broader than “${label(higher)}”. When both match, the higher list entry still wins."
        }
        // Same primary trigger family with same key params — likely to co-fire.
        val higherPrimary = a.firstOrNull() ?: higher.primaryCondition()
        val lowerPrimary = b.firstOrNull() ?: lower.primaryCondition()
        if (sameFamily(higherPrimary, lowerPrimary)) {
            return "Similar primary triggers. List order decides: “${label(higher)}” wins when both match."
        }
        // Cable/wireless vs fast/slow can all be true together (e.g. cable + 25 W).
        if (chargingCanCoFire(chargingOf(higher, groups), chargingOf(lower, groups))) {
            return "Charging conditions can be true at the same time. List order decides: “${label(higher)}” wins when both match."
        }
        return null
    }

    private fun chargingOf(rule: ContextRule, groups: List<ConditionGroup>): Set<ContextTrigger> =
        rule.allConditions(groups).map { it.trigger }.filter { it in CHARGING }.toSet()

    // True when some plugged state can satisfy both charging sets (not cable↔wireless or fast↔slow).
    private fun chargingCanCoFire(a: Set<ContextTrigger>, b: Set<ContextTrigger>): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (exclusiveAcross(a, b, ContextTrigger.CHARGING_CABLE, ContextTrigger.CHARGING_WIRELESS)) return false
        if (exclusiveAcross(a, b, ContextTrigger.CHARGING_FAST, ContextTrigger.CHARGING_SLOW)) return false
        return true
    }

    private fun exclusiveAcross(a: Set<ContextTrigger>, b: Set<ContextTrigger>, x: ContextTrigger, y: ContextTrigger): Boolean =
        (x in a && y in b) || (y in a && x in b)

    // Every condition in needle is present in haystack (order-insensitive).
    private fun covers(haystack: List<ContextCondition>, needle: List<ContextCondition>): Boolean =
        needle.all { n -> haystack.any { it == n } }

    private fun sameFamily(a: ContextCondition, b: ContextCondition): Boolean {
        if (a.trigger != b.trigger) return false
        return when (a.trigger) {
            ContextTrigger.AUDIO_DEVICE ->
                a.deviceAddress.equals(b.deviceAddress, true) ||
                    (!a.deviceName.isNullOrBlank() && a.deviceName.equals(b.deviceName, true))
            ContextTrigger.CALENDAR_KEYWORD ->
                norm(a.keyword) == norm(b.keyword)
            ContextTrigger.TIME_WINDOW ->
                a.fromMinute == b.fromMinute && a.toMinute == b.toMinute && daysOverlap(a.days, b.days)
            else -> true
        }
    }

    private fun daysOverlap(a: Set<Int>, b: Set<Int>): Boolean =
        a.isEmpty() || b.isEmpty() || a.any { it in b }

    private fun norm(s: String?): String? = s?.trim()?.lowercase()?.ifEmpty { null }

    private val CHARGING = setOf(
        ContextTrigger.CHARGING_CABLE,
        ContextTrigger.CHARGING_WIRELESS,
        ContextTrigger.CHARGING_FAST,
        ContextTrigger.CHARGING_SLOW
    )
}
