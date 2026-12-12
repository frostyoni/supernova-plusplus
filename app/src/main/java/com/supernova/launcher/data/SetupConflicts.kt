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

    fun scenes(scenes: List<Scene>): List<Item> {
        val out = mutableListOf<Item>()
        for (i in scenes.indices) {
            for (j in i + 1 until scenes.size) {
                val a = scenes[i]
                val b = scenes[j]
                overlapScenes(a, b)?.let { detail ->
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

    fun contexts(rules: List<ContextRule>): List<Item> {
        val out = mutableListOf<Item>()
        val enabled = rules.filter { it.enabled }
        for (i in enabled.indices) {
            for (j in i + 1 until enabled.size) {
                val higher = enabled[i]
                val lower = enabled[j]
                overlapContexts(higher, lower)?.let { detail ->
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

    private fun overlapScenes(a: Scene, b: Scene): String? {
        val aTimed = a.triggerMinute != null
        val bTimed = b.triggerMinute != null
        if (aTimed && bTimed && a.triggerMinute == b.triggerMinute && daysOverlap(a.days, b.days)) {
            val sameCharge = a.charging == b.charging
            val sameCal = norm(a.calendarKeyword) == norm(b.calendarKeyword)
            return if (sameCharge && sameCal) {
                "Same time and days; both can be due. The later-listed timed scene with that minute wins among due scenes."
            } else {
                "Same schedule time on overlapping days. If both conditions match, one apply wins."
            }
        }
        if (!aTimed && !bTimed) {
            val aHas = a.charging != null || !norm(a.calendarKeyword).isNullOrEmpty()
            val bHas = b.charging != null || !norm(b.calendarKeyword).isNullOrEmpty()
            if (aHas && bHas && a.charging == b.charging && norm(a.calendarKeyword) == norm(b.calendarKeyword)) {
                return "Same condition-only triggers. Whichever is due first that day applies; the other waits."
            }
        }
        return null
    }

    private fun overlapContexts(higher: ContextRule, lower: ContextRule): String? {
        val a = higher.allConditions()
        val b = lower.allConditions()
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
        if (sameFamily(higher.primaryCondition(), lower.primaryCondition())) {
            return "Similar primary triggers. List order decides: “${label(higher)}” wins when both match."
        }
        // Cable/wireless vs fast/slow can all be true together (e.g. cable + 25 W).
        if (chargingCanCoFire(chargingOf(higher), chargingOf(lower))) {
            return "Charging conditions can be true at the same time. List order decides: “${label(higher)}” wins when both match."
        }
        return null
    }

    private fun chargingOf(rule: ContextRule): Set<ContextTrigger> =
        rule.allConditions().map { it.trigger }.filter { it in CHARGING }.toSet()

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
