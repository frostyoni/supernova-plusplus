@file:Suppress("MaxLineLength")

package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConditionTextTest {

    private val carGroup = ConditionGroup(
        id = "car-audio",
        name = "Car audio",
        root = ConditionTrees.anyOf(
            listOf(
                ConditionTrees.leaf(ContextCondition(ContextTrigger.AUDIO_DEVICE, deviceName = "Car"), "a"),
                ConditionTrees.leaf(ContextCondition(ContextTrigger.AUDIO_DEVICE, deviceName = "Android Auto"), "b")
            )
        )
    )
    private val weekendGroup = ConditionGroup(
        id = "weekend",
        name = "Weekend",
        root = ConditionTrees.anyOf(
            listOf(
                ConditionTrees.leaf(ContextCondition(ContextTrigger.TIME_WINDOW, days = setOf(6), fromMinute = 0, toMinute = 0), "c"),
                ConditionTrees.leaf(ContextCondition(ContextTrigger.TIME_WINDOW, days = setOf(7), fromMinute = 0, toMinute = 0), "d")
            )
        )
    )

    @Test
    fun parsesGroupedCarModeWithParenthesesGroupsAndNot() {
        val text = """(group "Car audio" OR device mac "AA:BB:CC:DD:EE:FF") AND (time any all-day OR group "Weekend") AND NOT charging wireless"""
        val groups = listOf(carGroup, weekendGroup)
        val parsed = ConditionText.parse(text, groups)
        assertNull(parsed.error)
        val root = parsed.node!!
        assertEquals(ConditionNodeKind.AND, root.kind)
        assertEquals(3, root.children.size)
        val first = root.children[0]
        assertEquals(ConditionNodeKind.OR, first.kind)
        assertEquals(ConditionNodeKind.GROUP, first.children[0].kind)
        assertEquals("car-audio", first.children[0].groupId)
        val last = root.children[2]
        assertEquals(ConditionNodeKind.NOT, last.kind)
        assertEquals(ContextTrigger.CHARGING_WIRELESS, last.children.single().condition!!.trigger)
        // Round-trips through the canonical formatter.
        val formatted = ConditionText.format(root, groups)
        val reparsed = ConditionText.parse(formatted, groups)
        assertNull(reparsed.error)
        assertEquals(formatted, ConditionText.format(reparsed.node!!, groups))
        assertTrue(formatted.contains("NOT charging wireless"))
        assertTrue(formatted.contains("group \"Car audio\""))
    }

    @Test
    fun parsesEveryLeafKindWithParametersAndDelays() {
        val text = """
            (
              wired OR bluetooth OR device "Car" OR device mac "AA:BB" name "Auto" OR
              media OR charging cable OR charging wireless OR charging fast OR charging slow OR
              charging any OR charging full OR uncharged OR calendar "Standup" OR
              usage >= 12 OR time weekdays 09:00-17:00 OR time weekend all-day
            ) AND charging any [entry=2s exit=500ms]
        """.trimIndent()
        val parsed = ConditionText.parse(text, emptyList())
        assertNull(parsed.error)
        val root = parsed.node!!
        assertEquals(ConditionNodeKind.AND, root.kind)
        val leaves = ConditionTrees.collectConditions(root)
        assertEquals(17, leaves.size)
        assertEquals(ContextCondition(ContextTrigger.AUDIO_DEVICE, deviceAddress = "AA:BB", deviceName = "Auto"), leaves[3])
        assertEquals(ContextCondition(ContextTrigger.HOURLY_USAGE, minLaunches = 12), leaves[13])
        assertEquals(ContextCondition(ContextTrigger.TIME_WINDOW, days = setOf(1, 2, 3, 4, 5), fromMinute = 540, toMinute = 1020), leaves[14])
        val delayed = leaves.last()
        assertEquals(2_000L, delayed.entryDelayMs)
        assertEquals(500L, delayed.exitDelayMs)
        val formatted = ConditionText.format(root, emptyList())
        val reparsed = ConditionText.parse(formatted, emptyList())
        assertNull(reparsed.error)
        assertEquals(formatted, ConditionText.format(reparsed.node!!, emptyList()))
    }

    @Test
    fun precedenceAndNotParsingFollowStandardRules() {
        val parsed = ConditionText.parse("NOT charging any OR bluetooth AND media", emptyList())
        assertNull(parsed.error)
        val root = parsed.node!!
        assertEquals(ConditionNodeKind.OR, root.kind)
        assertEquals(ConditionNodeKind.NOT, root.children[0].kind)
        assertEquals(ConditionNodeKind.AND, root.children[1].kind)
        val formatted = ConditionText.format(root, emptyList())
        assertEquals("NOT charging any OR bluetooth AND media", formatted)
        // A grouped OR inside AND is parenthesised on format.
        val grouped = ConditionText.parse("charging any AND (wired OR bluetooth)", emptyList()).node!!
        assertEquals("charging any AND (wired OR bluetooth)", ConditionText.format(grouped, emptyList()))
    }

    @Test
    fun alwaysNeverAndMissingGroupIdRoundTrip() {
        val parsed = ConditionText.parse("ALWAYS", emptyList())
        assertEquals(ConditionNodeKind.AND, parsed.node!!.kind)
        assertEquals("ALWAYS", ConditionText.format(parsed.node!!, emptyList()))
        val never = ConditionText.parse("NEVER", emptyList())
        assertEquals(ConditionNodeKind.OR, never.node!!.kind)
        assertEquals("NEVER", ConditionText.format(never.node!!, emptyList()))
        val missing = ConditionTrees.ref("gone-group")
        assertEquals("group id \"gone-group\"", ConditionText.format(missing, emptyList()))
        val reparsed = ConditionText.parse("group id \"gone-group\"", emptyList())
        assertNull(reparsed.error)
        assertEquals("gone-group", reparsed.node!!.groupId)
    }

    @Test
    fun reportsUsefulErrorsForBadText() {
        listOf(
            "(charging any",
            "charging any AND",
            "charging horseradish",
            "time weekend 25:00-26:00",
            "usage >= 0",
            "charging any [entry=banana]",
            "group \"Missing\"",
            "charging any charging any",
            "charging any AND (wired OR"
        ).forEach { bad ->
            val result = ConditionText.parse(bad, listOf(carGroup))
            assertNotNull("Expected parse error for: $bad", result.error)
        }
        assertNull(ConditionText.parse("", emptyList(), allowEmpty = true).error)
        assertNotNull(ConditionText.parse("", emptyList(), allowEmpty = false).error)
    }
}
