@file:Suppress("MaxLineLength", "LongParameterList", "LargeClass")

package com.supernova.launcher.automation

import com.supernova.launcher.data.AudioOutput
import com.supernova.launcher.data.ChargerFacts
import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionNode
import com.supernova.launcher.data.ConditionNodeKind
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.OutputKind
import com.supernova.launcher.data.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationEngineTest {

    private val buds = AudioOutput(OutputKind.BLUETOOTH, "AA:BB:CC:DD:EE:01", "Buds")

    private fun facts(
        nowMs: Long = 0L,
        minute: Int = 12 * 60,
        day: Int = 1,
        dateKey: Int = 0,
        outputs: List<AudioOutput> = emptyList(),
        media: Boolean = false,
        charger: ChargerFacts? = null,
        charging: ChargingCondition? = null,
        keywords: Set<String> = emptySet(),
        launchCounts: Map<String, Int> = emptyMap(),
        mediaKnown: Boolean = true
    ) = AutomationFacts(
        outputs = outputs,
        mediaPlaying = media,
        charger = charger,
        charging = charging,
        calendarKeywords = keywords,
        minute = minute,
        day = day,
        dateKey = dateKey,
        nowMs = nowMs,
        launchCounts = launchCounts,
        mediaKnown = mediaKnown
    )

    private fun rule(
        id: String,
        priority: Int = 0,
        activation: List<ContextCondition> = emptyList(),
        deactivation: List<ContextCondition> = emptyList(),
        scheduleMinute: Int? = null,
        days: Set<Int> = emptySet(),
        expiresAfterMs: Long? = null,
        minDurationMs: Long = 0L,
        order: Int = 0,
        enabled: Boolean = true,
        activationTree: ConditionNode? = null,
        deactivationTree: ConditionNode? = null
    ) = SceneRule(
        id = id,
        name = id,
        priority = priority,
        enabled = enabled,
        scheduleMinute = scheduleMinute,
        days = days,
        activation = activation,
        deactivation = deactivation,
        activationTree = activationTree,
        deactivationTree = deactivationTree,
        expiresAfterMs = expiresAfterMs,
        minDurationMs = minDurationMs,
        orderIndex = order
    )

    private fun bt() = ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)
    private fun charging() = ContextCondition(ContextTrigger.CHARGING_ANY)

    private fun evaluate(
        rules: List<SceneRule>,
        facts: AutomationFacts,
        state: AutomationState = AutomationState(),
        defaults: HysteresisDefaults = HysteresisDefaults()
    ) = AutomationEngine.evaluateScenes(rules, facts, defaults, state)

    @Test
    fun ordinaryScenesWithoutAutomaticTriggerNeverQualify() {
        val home = rule("home", priority = 100)
        val work = rule("work", priority = 50)
        val result = evaluate(listOf(home, work), facts(outputs = listOf(buds), charging = ChargingCondition.CHARGING))
        assertEquals(BASELINE_KEY, result.decision.effectiveKey)
        assertNull(result.decision.automaticWinnerId)
        assertEquals(
            SceneInactiveReason.MANUAL_ONLY,
            result.decision.scenes.first { it.sceneId == "home" }.inactiveReason
        )
        // A manual apply still works and releases back to baseline.
        val manual = AutomationEngine.evaluateScenes(
            listOf(home, work), facts(), HysteresisDefaults(), AutomationState().withManualApply("home", 500)
        )
        assertEquals("home", manual.decision.effectiveKey)
        val released = AutomationEngine.evaluateScenes(
            listOf(home, work), facts(), HysteresisDefaults(), manual.state.copy(manualOverride = false)
        )
        // The last manually applied scene stays the manual baseline.
        assertEquals("home", released.decision.effectiveKey)
    }

    @Test
    fun backgroundMediaUnknownKeepsLastKnownStateAndForegroundCorrectsIt() {
        val media = ContextCondition(ContextTrigger.MEDIA_PLAYING)
        val rules = listOf(rule("media", priority = 10, activation = listOf(media)))
        val playing = facts(nowMs = 1_000, media = true, mediaKnown = true)
        val active = evaluate(rules, playing)
        assertEquals("media", active.decision.effectiveKey)
        // A background snapshot cannot see media sessions: stay qualified.
        val background = facts(nowMs = 2_000, media = false, mediaKnown = false)
        val preserved = evaluate(rules, background, active.state)
        assertEquals("media", preserved.decision.effectiveKey)
        assertTrue(preserved.decision.scenes.first().activation.single().unknown)
        // On foreground resume the real stopped state deactivates it.
        val stopped = facts(nowMs = 3_000, media = false, mediaKnown = true)
        val ended = evaluate(rules, stopped, preserved.state)
        assertEquals(BASELINE_KEY, ended.decision.effectiveKey)
        // With no prior state, an unknown background snapshot must not qualify.
        val firstBackground = evaluate(rules, background)
        assertEquals(BASELINE_KEY, firstBackground.decision.effectiveKey)
        assertFalse(firstBackground.decision.scenes.first().qualified)
    }

    @Test
    fun higherPriorityWinsAndLowerIsSuppressed() {
        val high = rule("high", priority = 100, activation = listOf(bt()))
        val low = rule("low", priority = 10, activation = listOf(charging()))
        val result = evaluate(listOf(high, low), facts(outputs = listOf(buds), charging = ChargingCondition.CHARGING))
        assertEquals("high", result.decision.effectiveKey)
        val lowStatus = result.decision.scenes.first { it.sceneId == "low" }
        assertEquals("high", lowStatus.suppressedBy)
        assertEquals(SuppressionReason.LOWER_PRIORITY, lowStatus.suppressionReason)
        assertNull(result.decision.scenes.first { it.sceneId == "high" }.suppressedBy)
    }

    @Test
    fun tieBreakersAreDeterministic() {
        val first = rule("a", priority = 5, activation = listOf(bt()), order = 0)
        val second = rule("b", priority = 5, activation = listOf(bt(), charging()), order = 1)
        val qualified = facts(outputs = listOf(buds), charging = ChargingCondition.CHARGING)
        // More specific activation conditions beat list order at equal priority.
        assertEquals("b", evaluate(listOf(first, second), qualified).decision.effectiveKey)
        // Same specificity falls back to order.
        val third = rule("c", priority = 5, activation = listOf(bt()), order = 1)
        assertEquals("a", evaluate(listOf(first, third), qualified).decision.effectiveKey)
        // Same inputs and state produce the same decision.
        val state = AutomationState()
        val one = evaluate(listOf(first, third), qualified, state)
        assertEquals(one.decision, evaluate(listOf(first, third), qualified, state).decision)
    }

    @Test
    fun manualOverrideKeepsBaselineAndReleaseResumesAutomaticWinner() {
        val car = rule("car", priority = 50, activation = listOf(bt()))
        val baseline = rule("home", priority = 0)
        val facts = facts(nowMs = 1_000, outputs = listOf(buds))
        val state = AutomationState().withManualApply("home", 500)
        val overridden = AutomationEngine.evaluateScenes(
            listOf(car, baseline), facts, HysteresisDefaults(), state
        )
        assertEquals("home", overridden.decision.effectiveKey)
        assertTrue(overridden.decision.manualOverride)
        val carStatus = overridden.decision.scenes.first { it.sceneId == "car" }
        assertEquals(SuppressionReason.MANUAL_OVERRIDE, carStatus.suppressionReason)

        val released = overridden.state.withManualOverrideReleased()
        val resumed = AutomationEngine.evaluateScenes(
            listOf(car, baseline), facts, HysteresisDefaults(), released
        )
        assertEquals("car", resumed.decision.effectiveKey)
        assertFalse(resumed.decision.manualOverride)
    }

    @Test
    fun withoutABaselineSceneTheImplicitBaselineIsEffective() {
        val car = rule("car", priority = 50, activation = listOf(bt()))
        val result = evaluate(listOf(car), facts(outputs = listOf(buds)))
        assertEquals("car", result.decision.effectiveKey)
        val none = evaluate(listOf(car), facts())
        assertEquals(BASELINE_KEY, none.decision.effectiveKey)
        assertNull(none.decision.automaticWinnerId)
    }

    @Test
    fun hysteresisEntryAndExitHoldTheStableCondition() {
        val rules = listOf(rule("car", priority = 10, activation = listOf(bt())))
        val defaults = HysteresisDefaults(bluetooth = HysteresisDelays(entryMs = 5_000, exitMs = 15_000))
        val t0 = 100_000L
        val on0 = facts(nowMs = t0, outputs = listOf(buds))
        val first = AutomationEngine.evaluateScenes(rules, on0, defaults)
        assertFalse(first.decision.scenes.first().qualified)
        assertEquals(t0 + 5_000, first.decision.nextEvaluationMs)
        val on4 = facts(nowMs = t0 + 4_000, outputs = listOf(buds))
        assertFalse(AutomationEngine.evaluateScenes(rules, on4, defaults, first.state).decision.scenes.first().qualified)
        val on5 = facts(nowMs = t0 + 5_000, outputs = listOf(buds))
        val active = AutomationEngine.evaluateScenes(rules, on5, defaults, first.state)
        assertTrue(active.decision.scenes.first().qualified)
        assertEquals("car", active.decision.effectiveKey)

        // Unplug: stays stable for the 15 s exit delay.
        val off10 = facts(nowMs = t0 + 10_000)
        val still = AutomationEngine.evaluateScenes(rules, off10, defaults, active.state)
        assertTrue(still.decision.scenes.first().qualified)
        assertEquals(t0 + 10_000 + 15_000, still.decision.nextEvaluationMs)
        val off25 = facts(nowMs = t0 + 25_000)
        val gone = AutomationEngine.evaluateScenes(rules, off25, defaults, still.state)
        assertFalse(gone.decision.scenes.first().qualified)
        assertEquals(BASELINE_KEY, gone.decision.effectiveKey)
    }

    @Test
    fun perConditionDelaysOverrideGlobalDefaults() {
        val custom = ContextCondition(ContextTrigger.BLUETOOTH_AUDIO, entryDelayMs = 0L, exitDelayMs = 0L)
        val rules = listOf(rule("car", priority = 10, activation = listOf(custom)))
        val defaults = HysteresisDefaults(bluetooth = HysteresisDelays(entryMs = 5_000, exitMs = 15_000))
        val result = AutomationEngine.evaluateScenes(
            rules, facts(nowMs = 1_000, outputs = listOf(buds)), defaults
        )
        assertTrue(result.decision.scenes.first().qualified)
        assertEquals("car", result.decision.effectiveKey)
    }

    @Test
    fun deactivationConditionEndsAConditionScene() {
        val rules = listOf(
            rule("car", priority = 10, activation = listOf(bt()), deactivation = listOf(charging()))
        )
        val state = evaluate(rules, facts(nowMs = 1_000, outputs = listOf(buds))).state
        val exited = evaluate(
            rules,
            facts(nowMs = 2_000, outputs = listOf(buds), charging = ChargingCondition.CHARGING),
            state
        )
        assertFalse(exited.decision.scenes.first().qualified)
        assertEquals(SceneInactiveReason.DEACTIVATED, exited.decision.scenes.first().inactiveReason)
    }

    @Test
    fun conditionOnlySceneExpiresAndWaitsForARequalification() {
        val rules = listOf(rule("car", priority = 10, activation = listOf(bt()), expiresAfterMs = 60_000))
        val start = evaluate(rules, facts(nowMs = 10_000, outputs = listOf(buds)))
        assertTrue(start.decision.scenes.first().qualified)
        val expired = evaluate(rules, facts(nowMs = 70_000, outputs = listOf(buds)), start.state)
        assertFalse(expired.decision.scenes.first().qualified)
        assertEquals(SceneInactiveReason.EXPIRED, expired.decision.scenes.first().inactiveReason)
        // Still matching after expiry stays expired until conditions drop.
        val still = evaluate(rules, facts(nowMs = 80_000, outputs = listOf(buds)), expired.state)
        assertFalse(still.decision.scenes.first().qualified)
        // Drop conditions, then rematch: a fresh activation window starts.
        val off = evaluate(rules, facts(nowMs = 90_000), still.state)
        val again = evaluate(rules, facts(nowMs = 100_000, outputs = listOf(buds)), off.state)
        assertTrue(again.decision.scenes.first().qualified)
    }

    @Test
    fun scheduledSceneLatchesAtItsTimeAndIsDismissedAfterExitForThatDay() {
        val rules = listOf(
            rule(
                "bedtime", priority = 50, scheduleMinute = 22 * 60, days = setOf(1, 2, 3, 4, 5, 6, 7),
                activation = listOf(charging()), deactivation = listOf(bt())
            )
        )
        val before = evaluate(rules, facts(nowMs = 1_000, minute = 21 * 60 + 59, charging = ChargingCondition.CHARGING))
        assertFalse(before.decision.scenes.first().qualified)
        assertEquals(SceneInactiveReason.SCHEDULE_NOT_REACHED, before.decision.scenes.first().inactiveReason)
        assertEquals(1_000L + 60_000L, before.decision.nextEvaluationMs)

        val at = evaluate(rules, facts(nowMs = 2_000, minute = 22 * 60, charging = ChargingCondition.CHARGING), before.state)
        assertTrue(at.decision.scenes.first().qualified)
        assertTrue(at.decision.scenes.first().scheduledFired)
        assertEquals("bedtime", at.decision.effectiveKey)

        // Exit condition ends it and prevents an immediate same-day re-latch.
        val exited = evaluate(
            rules,
            facts(nowMs = 3_000, minute = 22 * 60 + 1, outputs = listOf(buds), charging = ChargingCondition.CHARGING),
            at.state
        )
        assertFalse(exited.decision.scenes.first().qualified)
        val sameDay = evaluate(
            rules,
            facts(nowMs = 4_000, minute = 23 * 60, charging = ChargingCondition.CHARGING),
            exited.state
        )
        assertFalse(sameDay.decision.scenes.first().qualified)

        // Next day it can latch again.
        val nextDay = evaluate(
            rules,
            facts(nowMs = 5_000, day = 2, minute = 22 * 60, charging = ChargingCondition.CHARGING),
            sameDay.state
        )
        assertTrue(nextDay.decision.scenes.first().qualified)
    }

    @Test
    fun scheduledSceneStaysOvernightAndNewerScheduledOccurrenceWinsAtTie() {
        val bedtime = rule("bedtime", scheduleMinute = 22 * 60, order = 0)
        val morning = rule("morning", scheduleMinute = 7 * 60, order = 1)
        val rules = listOf(bedtime, morning)
        val atNight = evaluate(rules, facts(nowMs = 1_000, day = 1, dateKey = 20261215, minute = 22 * 60))
        assertEquals("bedtime", atNight.decision.effectiveKey)
        // Just after midnight bedtime is still effective (no day-rollover revert).
        val overnight = evaluate(
            rules, facts(nowMs = 2_000, day = 2, dateKey = 20261216, minute = 30), atNight.state
        )
        assertEquals("bedtime", overnight.decision.effectiveKey)
        // Morning fires at 07:00 and, same priority, the newer occurrence wins.
        val nextMorning = evaluate(
            rules, facts(nowMs = 3_000, day = 2, dateKey = 20261216, minute = 7 * 60), overnight.state
        )
        assertEquals("morning", nextMorning.decision.effectiveKey)
        // Bedtime fires again that night and takes over again.
        val nextNight = evaluate(
            rules, facts(nowMs = 4_000, day = 2, dateKey = 20261216, minute = 22 * 60), nextMorning.state
        )
        assertEquals("bedtime", nextNight.decision.effectiveKey)
    }

    @Test
    fun scheduledSceneExpires() {
        val rules = listOf(rule("bedtime", scheduleMinute = 22 * 60, expiresAfterMs = 600_000))
        val at = evaluate(rules, facts(nowMs = 10_000, minute = 22 * 60))
        assertTrue(at.decision.scenes.first().qualified)
        val expired = evaluate(rules, facts(nowMs = 610_000, minute = 22 * 10), at.state)
        assertFalse(expired.decision.scenes.first().qualified)
        assertEquals(SceneInactiveReason.EXPIRED, expired.decision.scenes.first().inactiveReason)
    }

    @Test
    fun minimumDurationHoldsTheCurrentSceneBeforeSwitching() {
        val low = rule("low", priority = 10, activation = listOf(bt()), minDurationMs = 60_000)
        val high = rule("high", priority = 50, activation = listOf(charging()))
        val start = evaluate(listOf(low, high), facts(nowMs = 10_000, outputs = listOf(buds)))
        assertEquals("low", start.decision.effectiveKey)
        val both = facts(nowMs = 20_000, outputs = listOf(buds), charging = ChargingCondition.CHARGING)
        val held = evaluate(listOf(low, high), both, start.state)
        assertEquals("low", held.decision.effectiveKey)
        assertEquals(SuppressionReason.MIN_DURATION, held.decision.scenes.first { it.sceneId == "high" }.suppressionReason)
        assertEquals(10_000L + 60_000L, held.decision.nextEvaluationMs)
        val after = evaluate(listOf(low, high), both.copy(nowMs = 70_000), held.state)
        assertEquals("high", after.decision.effectiveKey)
    }

    @Test
    fun legacySceneChargingAndCalendarBecomeActivationConditions() {
        val scene = Scene(
            id = "work", name = "Work", charging = ChargingCondition.CHARGING,
            calendarKeyword = "Standup", priority = 20
        )
        val rule = SceneRule.fromScene(scene, 0)
        assertEquals(2, rule.activation.size)
        assertEquals(ContextTrigger.CHARGING_ANY, rule.activation[0].trigger)
        assertEquals(ContextTrigger.CALENDAR_KEYWORD, rule.activation[1].trigger)
        assertEquals(20, rule.priority)
    }

    @Test
    fun contextHysteresisAndFirstMatchOrdering() {
        val rules = listOf(
            ContextRule(
                id = "first", page = 1, trigger = ContextTrigger.BLUETOOTH_AUDIO, name = "First"
            ).copy(extraConditions = listOf(ContextCondition(ContextTrigger.CHARGING_ANY))),
            ContextRule(id = "second", page = 2, trigger = ContextTrigger.BLUETOOTH_AUDIO, name = "Second")
        )
        val defaults = HysteresisDefaults(bluetooth = HysteresisDelays(entryMs = 5_000))
        val t0 = 1_000L
        val on = facts(nowMs = t0, outputs = listOf(buds), charging = ChargingCondition.CHARGING)
        val first = AutomationEngine.evaluateContexts(rules, on, defaults)
        assertNull(first.decision.activeRuleId)
        assertEquals(t0 + 5_000, first.decision.nextEvaluationMs)
        val at = facts(nowMs = t0 + 5_000, outputs = listOf(buds), charging = ChargingCondition.CHARGING)
        val active = AutomationEngine.evaluateContexts(rules, at, defaults, first.state)
        assertEquals("first", active.decision.activeRuleId)
        assertEquals("first", active.decision.statuses.first { it.ruleId == "second" }.suppressedByRuleId)
        assertTrue(active.decision.changed)
        val again = AutomationEngine.evaluateContexts(rules, at, defaults, active.state)
        assertFalse(again.decision.changed)
    }

    @Test
    fun hourlyUsageConditionSchedulesNextClockHourAndMatchesThreshold() {
        val rule = rule(
            "busy", activation = listOf(ContextCondition(ContextTrigger.HOURLY_USAGE, minLaunches = 3))
        )
        val before = facts(nowMs = 1_000, minute = 10 * 60 + 25, launchCounts = mapOf("a" to 2))
        val first = evaluate(listOf(rule), before)
        assertEquals(BASELINE_KEY, first.decision.effectiveKey)
        assertEquals(1_000L + 35 * 60_000L, first.decision.nextEvaluationMs)
        val enough = facts(nowMs = 2_000, minute = 10 * 60 + 30, launchCounts = mapOf("a" to 2, "b" to 1))
        val second = evaluate(listOf(rule), enough, first.state)
        assertEquals("busy", second.decision.effectiveKey)
    }

    @Test
    fun timeWindowBoundaryIsScheduledForNextEvaluation() {
        val rule = ContextRule(
            id = "work", page = 1, trigger = ContextTrigger.TIME_WINDOW,
            days = emptySet(), fromMinute = 9 * 60, toMinute = 17 * 60
        )
        val nowFacts = facts(nowMs = 1_000, minute = 8 * 60 + 30)
        val eval = AutomationEngine.evaluateContexts(listOf(rule), nowFacts)
        assertNull(eval.decision.activeRuleId)
        // 09:00 is 30 minutes away.
        assertEquals(1_000L + 30 * 60_000L, eval.decision.nextEvaluationMs)
        val open = AutomationEngine.evaluateContexts(
            listOf(rule), facts(nowMs = 5_000, minute = 10 * 60), previous = eval.state
        )
        assertEquals("work", open.decision.activeRuleId)
        // 17:00 is 7 hours away.
        assertEquals(5_000L + 7 * 60 * 60_000L, open.decision.nextEvaluationMs)
    }

    @Test
    fun specificDeviceCanMatchByMacOrNameAndToleratesSameNames() {
        val sameNameOtherMac = AudioOutput(OutputKind.BLUETOOTH, "11:22:33:44:55:66", "Buds")
        val byMac = ContextCondition(
            ContextTrigger.AUDIO_DEVICE, deviceAddress = "AA:BB:CC:DD:EE:01", deviceName = "Buds"
        )
        val byName = ContextCondition(ContextTrigger.AUDIO_DEVICE, deviceName = "Buds")
        val macFacts = facts(outputs = listOf(buds))
        val otherFacts = facts(outputs = listOf(sameNameOtherMac))
        assertTrue(ContextConditionMatcher.matches(byMac, macFacts))
        assertFalse(ContextConditionMatcher.matches(byMac, otherFacts))
        assertTrue(ContextConditionMatcher.matches(byName, otherFacts))
    }

    @Test
    fun winnerDeactivationFallsBackToNextQualifyingSceneThenBaseline() {
        val car = rule("car", priority = 100, activation = listOf(bt()))
        val chargingRule = rule("charging", priority = 30, activation = listOf(charging()))
        val rules = listOf(car, chargingRule)
        val both = evaluate(rules, facts(nowMs = 1_000, outputs = listOf(buds), charging = ChargingCondition.CHARGING))
        assertEquals("car", both.decision.effectiveKey)
        val carEnds = evaluate(
            rules,
            facts(nowMs = 2_000, outputs = emptyList(), charging = ChargingCondition.CHARGING),
            both.state
        )
        assertEquals("charging", carEnds.decision.effectiveKey)
        val chargingEnds = evaluate(
            rules,
            facts(nowMs = 3_000, outputs = emptyList(), charging = ChargingCondition.NOT_CHARGING),
            carEnds.state
        )
        assertEquals(BASELINE_KEY, chargingEnds.decision.effectiveKey)
        assertNull(chargingEnds.decision.automaticWinnerId)
    }

    @Test
    fun minDurationDoesNotHoldADeactivatedScene() {
        val slow = rule("slow", priority = 10, activation = listOf(bt()), minDurationMs = 60_000)
        val high = rule("high", priority = 50, activation = listOf(charging()))
        val t0 = evaluate(listOf(slow, high), facts(nowMs = 1_000, outputs = listOf(buds)))
        assertEquals("slow", t0.decision.effectiveKey)
        val t1 = evaluate(
            listOf(slow, high),
            facts(nowMs = 5_000, outputs = emptyList(), charging = ChargingCondition.CHARGING),
            t0.state
        )
        assertEquals("high", t1.decision.effectiveKey)
        assertNull(t1.decision.scenes.first { it.sceneId == "slow" }.suppressedBy)
    }

    @Test
    fun heldSceneExpiryBeatsMinimumDuration() {
        val slow = rule(
            "slow", priority = 10, activation = listOf(bt()),
            minDurationMs = 600_000, expiresAfterMs = 1_000
        )
        val high = rule("high", priority = 50, activation = listOf(charging()))
        val t0 = evaluate(listOf(slow, high), facts(nowMs = 1_000, outputs = listOf(buds)))
        assertEquals("slow", t0.decision.effectiveKey)
        val t1 = evaluate(
            listOf(slow, high),
            facts(nowMs = 3_000, outputs = listOf(buds), charging = ChargingCondition.CHARGING),
            t0.state
        )
        assertEquals("high", t1.decision.effectiveKey)
        assertEquals(SceneInactiveReason.EXPIRED, t1.decision.scenes.first { it.sceneId == "slow" }.inactiveReason)
    }

    @Test
    fun baselineSnapshotManualOverrideHoldsBaselineUntilReleased() {
        val car = rule("car", priority = 50, activation = listOf(bt()))
        val facts = facts(nowMs = 1_000, outputs = listOf(buds))
        val undone = AutomationState(
            manualOverride = true,
            manualBaselineSnapshot = true,
            effectiveSceneKey = BASELINE_KEY,
            appliedSceneKey = BASELINE_KEY
        )
        val held = AutomationEngine.evaluateScenes(
            listOf(car), facts, HysteresisDefaults(), undone
        )
        assertEquals(BASELINE_KEY, held.decision.effectiveKey)
        assertTrue(held.decision.manualOverride)
        val carStatus = held.decision.scenes.first { it.sceneId == "car" }
        assertEquals(SuppressionReason.MANUAL_OVERRIDE, carStatus.suppressionReason)
        assertEquals(BASELINE_KEY, carStatus.suppressedBy)
        assertTrue(held.state.manualBaselineSnapshot)
        assertNull(held.state.manualBaselineSceneId)

        val resumed = AutomationEngine.evaluateScenes(
            listOf(car), facts, HysteresisDefaults(), held.state.withManualOverrideReleased()
        )
        assertEquals("car", resumed.decision.effectiveKey)
        assertFalse(resumed.decision.manualOverride)
        assertFalse(resumed.state.manualBaselineSnapshot)
    }

    @Test
    fun deletedManualBaselineReleasesOverrideAndResumesAutomaticArbitration() {
        val car = rule("car", priority = 50, activation = listOf(bt()))
        val stale = AutomationState(
            manualBaselineSceneId = "deleted-scene",
            manualOverride = true,
            effectiveSceneKey = "deleted-scene"
        )
        val result = evaluate(listOf(car), facts(outputs = listOf(buds)), stale)
        assertEquals("car", result.decision.effectiveKey)
        assertFalse(result.decision.manualOverride)
        assertNull(result.decision.manualBaselineSceneId)
        assertFalse(result.state.manualOverride)
    }

    @Test
    fun groupedConditionsSupportNestedAndOrNotAndReusableGroups() {
        val car = ContextCondition(ContextTrigger.AUDIO_DEVICE, deviceName = "Car")
        val auto = ContextCondition(ContextTrigger.AUDIO_DEVICE, deviceName = "Android Auto")
        val weekend = ContextCondition(
            ContextTrigger.TIME_WINDOW, days = setOf(6, 7), fromMinute = 0, toMinute = 0
        )
        val wireless = ContextCondition(ContextTrigger.CHARGING_WIRELESS)
        val group = ConditionGroup(
            id = "car-audio",
            name = "Car audio",
            root = ConditionTrees.anyOf(
                listOf(ConditionTrees.leaf(car), ConditionTrees.leaf(auto))
            )
        )
        val root = ConditionTrees.allOf(
            listOf(
                ConditionTrees.ref(group.id),
                ConditionTrees.anyOf(
                    listOf(
                        ConditionTrees.leaf(ContextCondition(ContextTrigger.TIME_WINDOW, fromMinute = 0, toMinute = 0)),
                        ConditionTrees.leaf(weekend)
                    )
                ),
                ConditionTrees.not(ConditionTrees.leaf(wireless))
            )
        )
        val scene = Scene(
            id = "car-mode",
            name = "Car mode",
            priority = 10,
            conditions = ConditionTrees.collectConditions(root),
            activationTree = root
        )
        val rule = SceneRule.fromScene(scene, 0)
        val carFacts = facts(nowMs = 1_000, outputs = listOf(AudioOutput(OutputKind.BLUETOOTH, "AA:01", "Car")), charger = ChargerFacts(false, 25f), charging = ChargingCondition.CHARGING)
        val active = AutomationEngine.evaluateScenes(listOf(rule), carFacts, groups = listOf(group))
        assertEquals("car-mode", active.decision.effectiveKey)
        assertNotNull(active.decision.scenes.first().activationTree)
        val autoFacts = facts(nowMs = 2_000, outputs = listOf(AudioOutput(OutputKind.BLUETOOTH, "AA:02", "Android Auto")), charger = ChargerFacts(false, 25f), charging = ChargingCondition.CHARGING)
        assertEquals("car-mode", AutomationEngine.evaluateScenes(listOf(rule), autoFacts, groups = listOf(group), previous = active.state).decision.effectiveKey)
        // Wireless charging makes NOT(wireless) false, so the rule stops matching.
        val wirelessFacts = facts(nowMs = 3_000, outputs = listOf(AudioOutput(OutputKind.BLUETOOTH, "AA:02", "Android Auto")), charger = ChargerFacts(true, 10f), charging = ChargingCondition.CHARGING)
        val inactive = AutomationEngine.evaluateScenes(listOf(rule), wirelessFacts, groups = listOf(group), previous = active.state)
        assertTrue(inactive.decision.effectiveKey != "car-mode")
        // Missing group references never match silently.
        val missing = AutomationEngine.evaluateScenes(listOf(rule), carFacts, groups = emptyList())
        assertEquals(BASELINE_KEY, missing.decision.effectiveKey)
        assertTrue(missing.decision.scenes.first().activationTree!!.children.any { it.missingGroup || it.children.any { c -> c.missingGroup } })
    }

    @Test
    fun groupedContextTreeEvaluatesRuleAndNotCondition() {
        val group = ConditionGroup(
            id = "weekend",
            name = "Weekend",
            root = ConditionTrees.anyOf(
                listOf(
                    ConditionTrees.leaf(ContextCondition(ContextTrigger.TIME_WINDOW, days = setOf(6), fromMinute = 0, toMinute = 0)),
                    ConditionTrees.leaf(ContextCondition(ContextTrigger.TIME_WINDOW, days = setOf(7), fromMinute = 0, toMinute = 0))
                )
            )
        )
        val rule = ContextRule(
            id = "weekend-rule",
            page = 1,
            trigger = ContextTrigger.WIRED_HEADPHONES,
            name = "Weekend",
            conditionTree = ConditionTrees.allOf(
                listOf(
                    ConditionTrees.ref("weekend"),
                    ConditionTrees.not(ConditionTrees.leaf(ContextCondition(ContextTrigger.CHARGING_ANY)))
                )
            )
        )
        val sat = facts(nowMs = 1_000, day = 6, charging = ChargingCondition.NOT_CHARGING)
        val active = AutomationEngine.evaluateContexts(listOf(rule), sat, groups = listOf(group))
        assertEquals("weekend-rule", active.decision.activeRuleId)
        val weekday = facts(nowMs = 2_000, day = 3, charging = ChargingCondition.NOT_CHARGING)
        assertNull(AutomationEngine.evaluateContexts(listOf(rule), weekday, groups = listOf(group)).decision.activeRuleId)
    }

    @Test
    fun missingGroupsAndCyclesNeverMatchEvenInsideNot() {
        val cycleA = ConditionGroup(id = "a", name = "A", root = ConditionTrees.ref("b"))
        val cycleB = ConditionGroup(id = "b", name = "B", root = ConditionTrees.ref("a"))
        val cycleRule = rule(
            "cycle",
            priority = 10,
            activationTree = ConditionTrees.not(ConditionTrees.ref("a"), "not-cycle")
        )
        val cycleResult = AutomationEngine.evaluateScenes(
            listOf(cycleRule), facts(nowMs = 1_000), groups = listOf(cycleA, cycleB)
        )
        assertEquals(BASELINE_KEY, cycleResult.decision.effectiveKey)
        val cycleTree = cycleResult.decision.scenes.single().activationTree!!
        assertEquals(ConditionNodeKind.NOT, cycleTree.kind)
        assertFalse(cycleTree.stable)
        assertTrue(cycleTree.unknown)
        assertTrue(cycleTree.children.single().leaves().isEmpty())

        val missingRule = rule(
            "missing",
            priority = 10,
            activationTree = ConditionTrees.not(ConditionTrees.ref("gone"), "not-missing")
        )
        val missingResult = AutomationEngine.evaluateScenes(
            listOf(missingRule), facts(nowMs = 1_000), groups = listOf(cycleA, cycleB)
        )
        assertEquals(BASELINE_KEY, missingResult.decision.effectiveKey)
        val missingTree = missingResult.decision.scenes.single().activationTree!!
        assertFalse(missingTree.stable)
        assertTrue(missingTree.children.single().missingGroup)
    }

    @Test
    fun deepSavedGroupChainEvaluatesWhenAllowed() {
        val leaf = ConditionTrees.leaf(ContextCondition(ContextTrigger.CHARGING_ANY), "leaf")
        val groups = mutableListOf<ConditionGroup>()
        var childId: String? = null
        for (depth in 8 downTo 1) {
            val id = "g$depth"
            val root = if (childId == null) leaf else ConditionTrees.ref(childId)
            groups += ConditionGroup(id = id, name = "Group $depth", root = root)
            childId = id
        }
        val sceneRule = rule("grouped", priority = 10, activationTree = ConditionTrees.ref("g1"))
        val result = AutomationEngine.evaluateScenes(
            listOf(sceneRule),
            facts(nowMs = 1_000, charging = ChargingCondition.CHARGING),
            groups = groups
        )
        assertEquals("grouped", result.decision.effectiveKey)
        assertTrue(result.decision.scenes.single().qualified)
    }

    @Test
    fun notMediaIsNotTrueOnUnknownBackgroundWithoutPriorState() {
        val mediaLeaf = ContextCondition(ContextTrigger.MEDIA_PLAYING)
        val notMedia = ConditionTrees.not(ConditionTrees.leaf(mediaLeaf, "not-media"), "not")
        val rules = listOf(rule("x", priority = 10, activationTree = notMedia))
        val background = facts(nowMs = 1_000, media = false, mediaKnown = false)
        val first = AutomationEngine.evaluateScenes(rules, background)
        assertEquals(BASELINE_KEY, first.decision.effectiveKey)
        val eval = first.decision.scenes.single().activationTree!!
        assertFalse(eval.stable)
        assertFalse(eval.certain)
        assertTrue(eval.unknown)

        // With a previous known "not playing" state, NOT media keeps that
        // last known state during a background snapshot.
        val mediaRule = rule(
            "x",
            priority = 10,
            activationTree = ConditionTrees.leaf(mediaLeaf, "m")
        )
        val known = AutomationEngine.evaluateScenes(
            listOf(mediaRule),
            facts(nowMs = 1_000, media = false, mediaKnown = true)
        )
        val preserved = AutomationEngine.evaluateScenes(
            rules,
            facts(nowMs = 2_000, media = false, mediaKnown = false),
            previous = known.state
        )
        assertTrue(preserved.decision.scenes.single().qualified)
        assertTrue(preserved.decision.scenes.single().activationTree!!.stable)
    }

    @Test
    fun hysteresisDelaysSurviveNodeIdChangesAndSiblingReordering() {
        val chargingLeaf = ContextCondition(ContextTrigger.CHARGING_ANY)
        val wiredLeaf = ContextCondition(ContextTrigger.WIRED_HEADPHONES)
        val wiredOutput = AudioOutput(OutputKind.WIRED, "", "Wired")
        val defaults = HysteresisDefaults(charging = HysteresisDelays(entryMs = 5_000, exitMs = 5_000))
        val firstTree = ConditionTrees.allOf(
            listOf(
                ConditionTrees.leaf(chargingLeaf, "old-charge"),
                ConditionTrees.leaf(wiredLeaf, "old-wired")
            ),
            "old-root"
        )
        val firstRule = rule("stable", priority = 10, activationTree = firstTree)
        val first = AutomationEngine.evaluateScenes(
            listOf(firstRule),
            facts(nowMs = 1_000, charging = ChargingCondition.CHARGING, outputs = listOf(wiredOutput)),
            defaults
        )
        assertFalse(first.decision.scenes.single().qualified)
        assertEquals(6_000L, first.decision.scenes.single().nextEvaluationMs)

        // Reordered siblings and fresh node IDs still refer to the same
        // condition, so the pending entry delay continues from 1_000 ms.
        val nextTree = ConditionTrees.allOf(
            listOf(
                ConditionTrees.leaf(wiredLeaf, "new-wired"),
                ConditionTrees.leaf(chargingLeaf, "new-charge")
            ),
            "new-root"
        )
        val nextRule = rule("stable", priority = 10, activationTree = nextTree)
        val mid = AutomationEngine.evaluateScenes(
            listOf(nextRule),
            facts(nowMs = 2_000, charging = ChargingCondition.CHARGING, outputs = listOf(wiredOutput)),
            defaults,
            first.state
        )
        assertFalse(mid.decision.scenes.single().qualified)
        assertEquals(6_000L, mid.decision.scenes.single().nextEvaluationMs)
        val ready = AutomationEngine.evaluateScenes(
            listOf(nextRule),
            facts(nowMs = 6_000, charging = ChargingCondition.CHARGING, outputs = listOf(wiredOutput)),
            defaults,
            mid.state
        )
        assertTrue(ready.decision.scenes.single().qualified)
    }

    @Test
    fun calendarKeywordAndAllDayDayRulesWakeAtNextMidnight() {
        val noon = 12 * 60
        val midnightMs = 12 * 60 * 60_000L
        val keywordRule = rule(
            "keyword",
            priority = 10,
            activation = listOf(ContextCondition(ContextTrigger.CALENDAR_KEYWORD, keyword = "Gym"))
        )
        val keywordEval = evaluate(
            listOf(keywordRule),
            facts(nowMs = 1_000, minute = noon, day = 3, keywords = emptySet())
        )
        assertEquals(1_000L + midnightMs, keywordEval.decision.nextEvaluationMs)

        val weekendContext = ContextRule(
            id = "weekend", page = 1, trigger = ContextTrigger.TIME_WINDOW,
            days = setOf(6, 7), fromMinute = 0, toMinute = 0
        )
        val contextEval = AutomationEngine.evaluateContexts(
            listOf(weekendContext),
            facts(nowMs = 2_000, minute = noon, day = 3)
        )
        assertEquals(2_000L + midnightMs, contextEval.decision.nextEvaluationMs)

        // Every-day all-day windows never change, so they need no midnight wake.
        val allDay = ContextRule(
            id = "always", page = 1, trigger = ContextTrigger.TIME_WINDOW,
            days = emptySet(), fromMinute = 0, toMinute = 0
        )
        val alwaysEval = AutomationEngine.evaluateContexts(
            listOf(allDay),
            facts(nowMs = 2_000, minute = noon, day = 3)
        )
        assertNull(alwaysEval.decision.nextEvaluationMs)
    }

    @Test
    fun unchangedFactsProduceEqualStateSoNoPersistIsNeeded() {
        val rules = listOf(rule("car", priority = 10, activation = listOf(bt())))
        val facts = facts(nowMs = 2_000, outputs = listOf(buds))
        val first = AutomationEngine.evaluateScenes(rules, facts)
        val second = AutomationEngine.evaluateScenes(rules, facts, previous = first.state)
        // The runtime state is unchanged, so AutomationHub can skip the
        // SharedPreferences write; only the one-shot decision.changed differs.
        assertEquals(first.state, second.state)
    }

    @Test
    fun hysteresisStateSurvivesInterleavedSceneAndContextEvaluations() {
        val wired = AudioOutput(OutputKind.WIRED, "", "Wired")
        val defaults = HysteresisDefaults(bluetooth = HysteresisDelays(entryMs = 5_000))
        val car = rule("car", activation = listOf(bt()))
        val ctxRule = ContextRule(id = "ctx", page = 1, trigger = ContextTrigger.WIRED_HEADPHONES)
        val ctxEval = AutomationEngine.evaluateContexts(
            listOf(ctxRule), facts(nowMs = 1_000, outputs = listOf(wired)), defaults
        )
        val sceneEval = AutomationEngine.evaluateScenes(
            listOf(car), facts(nowMs = 2_000, outputs = listOf(buds)), defaults, ctxEval.state
        )
        val ctxAgain = AutomationEngine.evaluateContexts(
            listOf(ctxRule), facts(nowMs = 3_000, outputs = listOf(wired)), defaults, sceneEval.state
        )
        assertTrue(ctxAgain.state.hysteresis.keys.any { it.startsWith("scene:") })
        assertTrue(ctxAgain.state.hysteresis.keys.any { it.startsWith("ctx:") })
    }

    @Test
    fun overnightWindowSchedulesBothBoundariesAcrossMidnight() {
        val night = ContextRule(
            id = "night", page = 1, trigger = ContextTrigger.TIME_WINDOW,
            days = emptySet(), fromMinute = 22 * 60, toMinute = 6 * 60
        )
        val before = AutomationEngine.evaluateContexts(
            listOf(night), facts(nowMs = 1_000, minute = 21 * 60)
        )
        assertNull(before.decision.activeRuleId)
        assertEquals(1_000L + 60 * 60_000L, before.decision.nextEvaluationMs)
        val during = AutomationEngine.evaluateContexts(
            listOf(night), facts(nowMs = 2_000, minute = 23 * 60), previous = before.state
        )
        assertEquals("night", during.decision.activeRuleId)
        // 06:00 is 7 hours after 23:00.
        assertEquals(2_000L + 7 * 60 * 60_000L, during.decision.nextEvaluationMs)
    }

    @Test
    fun hourlyUsageWakeAtExactHourBoundaryAndOneMinuteBefore() {
        val hourly = rule(
            "hourly", activation = listOf(ContextCondition(ContextTrigger.HOURLY_USAGE, minLaunches = 1))
        )
        val exact = evaluate(listOf(hourly), facts(nowMs = 1_000, minute = 10 * 60, launchCounts = mapOf("a" to 1)))
        assertEquals(1_000L + 60 * 60_000L, exact.decision.nextEvaluationMs)
        val almost = evaluate(
            listOf(hourly),
            facts(nowMs = 2_000, minute = 10 * 60 + 59, launchCounts = mapOf("a" to 1))
        )
        assertEquals(2_000L + 60_000L, almost.decision.nextEvaluationMs)
    }

    @Test
    fun scheduledLatchPersistsIntoANonSelectedDayUntilReplacement() {
        val bed = rule("bed", scheduleMinute = 22 * 60, days = setOf(1))
        val monday = evaluate(
            listOf(bed), facts(nowMs = 1_000, day = 1, dateKey = 20261214, minute = 22 * 60)
        )
        assertEquals("bed", monday.decision.effectiveKey)
        val tuesdayEarly = evaluate(
            listOf(bed), facts(nowMs = 2_000, day = 2, dateKey = 20261215, minute = 30),
            monday.state
        )
        assertEquals("bed", tuesdayEarly.decision.effectiveKey)
    }

    private object ContextConditionMatcher {
        fun matches(condition: ContextCondition, facts: AutomationFacts): Boolean =
            com.supernova.launcher.data.ContextMatcher.matchesCondition(condition, facts.toContextFacts())
    }
}
