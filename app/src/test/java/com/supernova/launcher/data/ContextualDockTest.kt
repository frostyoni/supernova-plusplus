@file:Suppress("MaxLineLength", "LongParameterList")

package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextualDockTest {

    private fun rule(
        id: String,
        trigger: ContextTrigger,
        page: Int = 1,
        enabled: Boolean = true,
        deviceAddress: String? = null,
        deviceName: String? = null,
        keyword: String? = null,
        days: Set<Int> = emptySet(),
        from: Int = 0,
        until: Int = 0
    ) = ContextRule(
        id = id, page = page, trigger = trigger, enabled = enabled, deviceAddress = deviceAddress,
        deviceName = deviceName, keyword = keyword, days = days, fromMinute = from, toMinute = until
    )

    private fun facts(
        outputs: List<AudioOutput> = emptyList(),
        media: Boolean = false,
        charger: ChargerFacts? = null,
        keywords: Set<String> = emptySet(),
        minute: Int = 12 * 60,
        day: Int = 1,
        charging: ChargingCondition? = null,
        launchCounts: Map<String, Int> = emptyMap()
    ) = ContextFacts(outputs, media, charger, keywords, minute, day, charging, launchCounts = launchCounts)

    private val wired = AudioOutput(OutputKind.WIRED, "", "Wired")
    private val buds = AudioOutput(OutputKind.BLUETOOTH, "AA:BB:CC:DD:EE:01", "Buds")

    @Test
    fun audioTriggersReadTheirOutputKind() {
        assertTrue(ContextMatcher.matches(rule("w", ContextTrigger.WIRED_HEADPHONES), facts(listOf(wired))))
        assertFalse(ContextMatcher.matches(rule("w", ContextTrigger.WIRED_HEADPHONES), facts(listOf(buds))))
        assertTrue(ContextMatcher.matches(rule("b", ContextTrigger.BLUETOOTH_AUDIO), facts(listOf(buds))))
        assertFalse(ContextMatcher.matches(rule("b", ContextTrigger.BLUETOOTH_AUDIO), facts(listOf(wired))))
    }

    @Test
    fun specificDeviceMatchesByAddressWhenBothHaveOne() {
        val byAddress = rule("d", ContextTrigger.AUDIO_DEVICE, deviceAddress = "aa:bb:cc:dd:ee:01", deviceName = "Buds")
        assertTrue(ContextMatcher.matches(byAddress, facts(listOf(buds))))
        // Same name, different address: a different device, so no match.
        val other = AudioOutput(OutputKind.BLUETOOTH, "11:22:33:44:55:66", "Buds")
        assertFalse(ContextMatcher.matches(byAddress, facts(listOf(other))))
    }

    @Test
    fun specificDeviceFallsBackToNameWithoutAnAddress() {
        val byName = rule("d", ContextTrigger.AUDIO_DEVICE, deviceName = "buds")
        assertTrue(ContextMatcher.matches(byName, facts(listOf(buds))))
        assertFalse(ContextMatcher.matches(byName, facts(listOf(wired))))
    }

    @Test
    fun chargerTriggersSplitCableWirelessAndPower() {
        val cable = ChargerFacts(wireless = false, watts = 25f)
        val wireless = ChargerFacts(wireless = true, watts = 7.5f)
        val unknown = ChargerFacts(wireless = false, watts = null)
        assertTrue(ContextMatcher.matches(rule("c", ContextTrigger.CHARGING_CABLE), facts(charger = cable)))
        assertFalse(ContextMatcher.matches(rule("c", ContextTrigger.CHARGING_CABLE), facts(charger = wireless)))
        assertTrue(ContextMatcher.matches(rule("w", ContextTrigger.CHARGING_WIRELESS), facts(charger = wireless)))
        assertTrue(ContextMatcher.matches(rule("f", ContextTrigger.CHARGING_FAST), facts(charger = cable)))
        assertTrue(ContextMatcher.matches(rule("s", ContextTrigger.CHARGING_SLOW), facts(charger = wireless)))
        // Fifteen watts is fast; a phone that reports no power is neither.
        assertTrue(ContextMatcher.matches(rule("f", ContextTrigger.CHARGING_FAST), facts(charger = ChargerFacts(false, 15f))))
        assertFalse(ContextMatcher.matches(rule("s", ContextTrigger.CHARGING_SLOW), facts(charger = ChargerFacts(false, 15f))))
        assertFalse(ContextMatcher.matches(rule("f", ContextTrigger.CHARGING_FAST), facts(charger = unknown)))
        assertFalse(ContextMatcher.matches(rule("s", ContextTrigger.CHARGING_SLOW), facts(charger = unknown)))
        assertFalse(ContextMatcher.matches(rule("c", ContextTrigger.CHARGING_CABLE), facts(charger = null)))
    }

    @Test
    fun chargingStateTriggersReadTheBatteryState() {
        val charging = facts(charger = ChargerFacts(false, 25f), charging = ChargingCondition.CHARGING)
        val full = facts(charger = ChargerFacts(false, 25f), charging = ChargingCondition.FULL)
        val unplugged = facts(charging = ChargingCondition.NOT_CHARGING)
        assertTrue(ContextMatcher.matches(rule("a", ContextTrigger.CHARGING_ANY), charging))
        assertFalse(ContextMatcher.matches(rule("a", ContextTrigger.CHARGING_ANY), full))
        assertTrue(ContextMatcher.matches(rule("f", ContextTrigger.CHARGING_FULL), full))
        assertFalse(ContextMatcher.matches(rule("f", ContextTrigger.CHARGING_FULL), charging))
        assertTrue(ContextMatcher.matches(rule("n", ContextTrigger.NOT_CHARGING), unplugged))
        assertFalse(ContextMatcher.matches(rule("n", ContextTrigger.NOT_CHARGING), charging))
    }

    @Test
    fun mediaAndCalendarReadTheirFacts() {
        assertTrue(ContextMatcher.matches(rule("m", ContextTrigger.MEDIA_PLAYING), facts(media = true)))
        assertFalse(ContextMatcher.matches(rule("m", ContextTrigger.MEDIA_PLAYING), facts(media = false)))
        val gym = rule("g", ContextTrigger.CALENDAR_KEYWORD, keyword = " Gym ")
        assertTrue(ContextMatcher.matches(gym, facts(keywords = setOf("Gym"))))
        assertFalse(ContextMatcher.matches(gym, facts(keywords = setOf("Dentist"))))
    }

    @Test
    fun hourlyUsageCountsOnlyLauncherLaunchesAndHonoursThreshold() {
        val two = ContextCondition(ContextTrigger.HOURLY_USAGE, minLaunches = 2)
        val rule = rule("u", ContextTrigger.HOURLY_USAGE).copy(minLaunches = 2)
        assertTrue(ContextMatcher.matches(rule, facts(launchCounts = mapOf("a" to 1, "b" to 1))))
        assertFalse(ContextMatcher.matches(rule, facts(launchCounts = mapOf("a" to 1))))
        assertTrue(ContextMatcher.matchesCondition(two, facts(launchCounts = mapOf("a" to 3))))
        assertEquals(ContextNeed.NONE, ContextTrigger.HOURLY_USAGE.need(36))
    }

    @Test
    fun primaryConditionDelaysAndThresholdSurviveWithConditions() {
        val primary = ContextCondition(
            ContextTrigger.HOURLY_USAGE,
            entryDelayMs = 5_000,
            exitDelayMs = 15_000,
            minLaunches = 4
        )
        val extra = ContextCondition(ContextTrigger.CHARGING_ANY, entryDelayMs = 2_000)
        val saved = rule("h", ContextTrigger.WIRED_HEADPHONES, page = 1)
            .withConditions(listOf(primary, extra))
        assertEquals(primary, saved.primaryCondition())
        assertEquals(listOf(primary, extra), saved.allConditions())
        assertEquals(saved, ContextRules.parse(ContextRules.encode(listOf(saved))).single())
    }

    @Test
    fun contextFeedModeOverridesOnlyWhenSet() {
        assertTrue(null.effectiveFeedEnabled(true))
        assertFalse(null.effectiveFeedEnabled(false))
        assertFalse(rule("leave", ContextTrigger.WIRED_HEADPHONES).effectiveFeedEnabled(false))
        assertTrue(rule("show", ContextTrigger.WIRED_HEADPHONES).copy(feedMode = ContextFeedMode.SHOW).effectiveFeedEnabled(false))
        assertFalse(rule("hide", ContextTrigger.WIRED_HEADPHONES).copy(feedMode = ContextFeedMode.HIDE).effectiveFeedEnabled(true))
        val saved = rule("feed", ContextTrigger.WIRED_HEADPHONES).copy(feedMode = ContextFeedMode.HIDE)
        assertEquals(saved, ContextRules.parse(ContextRules.encode(listOf(saved))).single())
    }

    @Test
    fun contextPanelPageBindingSurvivesRoundTrip() {
        val saved = rule("panel", ContextTrigger.WIRED_HEADPHONES).copy(panelPage = 2)
        val parsed = ContextRules.parse(ContextRules.encode(listOf(saved))).single()
        assertEquals(2, parsed.panelPage)
        assertNull(rule("no-panel", ContextTrigger.WIRED_HEADPHONES).panelPage)
    }

    @Test
    fun timeWindowChecksDaysAndMinutes() {
        val weekdayMornings = rule("t", ContextTrigger.TIME_WINDOW, days = setOf(1, 2, 3, 4, 5), from = 9 * 60, until = 17 * 60)
        assertTrue(ContextMatcher.matches(weekdayMornings, facts(minute = 9 * 60, day = 3)))
        assertFalse(ContextMatcher.matches(weekdayMornings, facts(minute = 17 * 60, day = 3)))
        assertFalse(ContextMatcher.matches(weekdayMornings, facts(minute = 10 * 60, day = 6)))
    }

    @Test
    fun overnightWindowBelongsToTheDayItStartedOn() {
        // Fridays, 22:00 until 02:00.
        val night = rule("n", ContextTrigger.TIME_WINDOW, days = setOf(5), from = 22 * 60, until = 2 * 60)
        assertTrue(ContextMatcher.matches(night, facts(minute = 23 * 60, day = 5)))
        // Saturday 01:00 is the tail of Friday's window.
        assertTrue(ContextMatcher.matches(night, facts(minute = 60, day = 6)))
        // Saturday 23:00 is not Friday's window.
        assertFalse(ContextMatcher.matches(night, facts(minute = 23 * 60, day = 6)))
        // Friday 01:00 is the tail of Thursday's window, which is not selected.
        assertFalse(ContextMatcher.matches(night, facts(minute = 60, day = 5)))
    }

    @Test
    fun equalStartAndEndMeansAllDay() {
        val always = rule("a", ContextTrigger.TIME_WINDOW)
        assertTrue(ContextMatcher.matches(always, facts(minute = 0, day = 1)))
        assertTrue(ContextMatcher.matches(always, facts(minute = 23 * 60 + 59, day = 7)))
    }

    @Test
    fun firstEnabledMatchInListOrderWins() {
        val rules = listOf(
            rule("off", ContextTrigger.WIRED_HEADPHONES, page = 1, enabled = false),
            rule("first", ContextTrigger.WIRED_HEADPHONES, page = 2),
            rule("second", ContextTrigger.WIRED_HEADPHONES, page = 3)
        )
        assertEquals("first", ContextMatcher.active(rules, facts(listOf(wired)))?.id)
        assertNull(ContextMatcher.active(rules, facts(emptyList())))
        // Presence ignores dock page range; dock filtering is separate.
        assertEquals(
            "gone",
            ContextMatcher.active(
                listOf(rule("gone", ContextTrigger.WIRED_HEADPHONES, page = 9)),
                facts(listOf(wired))
            )?.id
        )
        assertNull(
            ContextMatcher.activeDock(
                listOf(rule("beyond", ContextTrigger.WIRED_HEADPHONES, page = 3)),
                facts(listOf(wired)),
                pages = 2
            )
        )
    }

    @Test
    fun aRuleOnAPageTheDockDoesNotHaveIsSkippedForDock() {
        val rules = listOf(rule("beyond", ContextTrigger.WIRED_HEADPHONES, page = 3))
        assertNull(ContextMatcher.activeDock(rules, facts(listOf(wired)), pages = 2))
        assertEquals("beyond", ContextMatcher.active(rules, facts(listOf(wired)))?.id)
    }

    @Test
    fun rulesSurviveAStoredRoundTrip() {
        val rules = listOf(
            rule("d", ContextTrigger.AUDIO_DEVICE, page = 2, deviceAddress = "AA", deviceName = "Buds"),
            rule("t", ContextTrigger.TIME_WINDOW, days = setOf(1, 6), from = 540, until = 1020, enabled = false),
            rule("h", ContextTrigger.BLUETOOTH_AUDIO).copy(
                extraConditions = listOf(
                    ContextCondition(ContextTrigger.CHARGING_ANY, entryDelayMs = 5_000, exitDelayMs = 15_000)
                )
            )
        )
        assertEquals(rules, ContextRules.parse(ContextRules.encode(rules)))
    }

    @Test
    fun dockBackupRoundTripsAndRejectsFutureVersions() {
        val backup = ContextualDockBackup(
            enabled = true,
            autoTurn = true,
            rules = listOf(rule("h", ContextTrigger.AUDIO_DEVICE, deviceAddress = "AA:BB", deviceName = "Buds"))
        )
        val raw = ContextRules.encodeBackup(backup)
        assertEquals(backup, ContextRules.parseBackup(raw))
        val future = """{"version":3,"enabled":true,"rules":[]}"""
        assertNull(ContextRules.parseBackup(future))
        val legacyNoVersion = """{"enabled":true,"autoTurn":false,"rules":[]}"""
        assertEquals(true, ContextRules.parseBackup(legacyNoVersion)?.enabled)
        assertEquals(ContextRules.BACKUP_VERSION, ContextRules.parseBackup(legacyNoVersion)?.version)
    }

    @Test
    fun brokenStorageReadsAsNoRules() {
        assertEquals(emptyList<ContextRule>(), ContextRules.parse("{not json"))
        assertEquals(emptyList<ContextRule>(), ContextRules.parse(null))
    }

    @Test
    fun specificDeviceNeedsNearbyDevicesFromAndroid12Only() {
        assertEquals(ContextNeed.NONE, ContextTrigger.AUDIO_DEVICE.need(30))
        assertEquals(ContextNeed.NEARBY_DEVICES, ContextTrigger.AUDIO_DEVICE.need(31))
        assertEquals(ContextNeed.CALENDAR, ContextTrigger.CALENDAR_KEYWORD.need(36))
        assertEquals(ContextNeed.NOTIFICATION_ACCESS, ContextTrigger.MEDIA_PLAYING.need(36))
        assertEquals(ContextNeed.NONE, ContextTrigger.TIME_WINDOW.need(36))
    }

    @Test
    fun contextMatcherResolvesSavedGroupsAndRejectsCycles() {
        val wiredGroup = ConditionGroup(
            id = "wired",
            name = "Wired",
            root = ConditionTrees.leaf(ContextCondition(ContextTrigger.WIRED_HEADPHONES), "leaf")
        )
        val wiredRule = ContextRule(
            id = "r", page = 1, trigger = ContextTrigger.MEDIA_PLAYING,
            conditionTree = ConditionTrees.ref("wired")
        )
        assertTrue(ContextMatcher.matches(wiredRule, facts(listOf(wired)), listOf(wiredGroup)))
        assertFalse(ContextMatcher.matches(wiredRule, facts(listOf(buds)), listOf(wiredGroup)))

        val notWired = wiredRule.copy(
            conditionTree = ConditionTrees.not(ConditionTrees.ref("wired"))
        )
        assertTrue(ContextMatcher.matches(notWired, facts(listOf(buds)), listOf(wiredGroup)))
        assertFalse(ContextMatcher.matches(notWired, facts(listOf(wired)), listOf(wiredGroup)))

        val cycleA = ConditionGroup(id = "a", name = "A", root = ConditionTrees.ref("b"))
        val cycleB = ConditionGroup(id = "b", name = "B", root = ConditionTrees.ref("a"))
        val cycleRule = wiredRule.copy(conditionTree = ConditionTrees.ref("a"))
        assertFalse(ContextMatcher.matches(cycleRule, facts(listOf(wired)), listOf(cycleA, cycleB)))
        val notCycleRule = wiredRule.copy(conditionTree = ConditionTrees.not(ConditionTrees.ref("a")))
        assertFalse(ContextMatcher.matches(notCycleRule, facts(listOf(wired)), listOf(cycleA, cycleB)))
    }

    @Test
    fun multiConditionRuleRequiresAllConditionsAndRoundTrips() {
        val combined = rule("bedside", ContextTrigger.CHARGING_CABLE, page = 1).copy(
            extraConditions = listOf(
                ContextCondition(ContextTrigger.TIME_WINDOW, fromMinute = 22 * 60, toMinute = 7 * 60)
            )
        )
        val chargingDay = ContextFacts(charger = ChargerFacts(wireless = false, watts = 25f), minute = 12 * 60)
        val chargingNight = ContextFacts(charger = ChargerFacts(wireless = false, watts = 25f), minute = 23 * 60)
        val unpluggedNight = ContextFacts(charger = null, minute = 23 * 60)
        assertFalse(ContextMatcher.matches(combined, chargingDay))
        assertFalse(ContextMatcher.matches(combined, unpluggedNight))
        assertTrue(ContextMatcher.matches(combined, chargingNight))
        assertEquals(listOf(combined), ContextRules.parse(ContextRules.encode(listOf(combined))))
    }
}
