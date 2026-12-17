@file:Suppress("MagicNumber")

package com.supernova.launcher.data

// One-tap scene starters: each captures the current home and attaches the
// trigger most people want for that moment. Everything stays editable after
// saving through the normal scene menu.
enum class SceneStarterKind {
    CAR,
    WORK,
    NIGHT
}

object SceneStarters {
    data class Config(
        val triggerMinute: Int? = null,
        val days: Set<Int> = emptySet(),
        val condition: ContextCondition? = null
    )

    fun config(kind: SceneStarterKind): Config = when (kind) {
        // Car: when Bluetooth audio connects.
        SceneStarterKind.CAR -> Config(
            condition = ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)
        )
        // Work: weekdays at 09:00.
        SceneStarterKind.WORK -> Config(
            triggerMinute = 9 * 60,
            days = setOf(1, 2, 3, 4, 5)
        )
        // Night: every day at 22:30.
        SceneStarterKind.NIGHT -> Config(triggerMinute = 22 * 60 + 30)
    }

    fun apply(scene: Scene, kind: SceneStarterKind, nowMs: Long = System.currentTimeMillis()): Scene {
        val config = config(kind)
        val condition = config.condition
        return scene.copy(
            triggerMinute = config.triggerMinute,
            days = config.days,
            charging = null,
            calendarKeyword = null,
            conditions = listOfNotNull(condition),
            activationTree = condition?.let(ConditionTrees::leaf),
            deactivateOn = emptyList(),
            deactivationTree = null,
            updatedAt = nowMs
        )
    }
}
