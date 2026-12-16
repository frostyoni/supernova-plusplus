@file:Suppress("MaxLineLength")

package com.supernova.launcher.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConditionPromptTest {

    private val groups = listOf(
        ConditionGroup(
            id = "car",
            name = "Car audio",
            root = ConditionTrees.leaf(ContextCondition(ContextTrigger.BLUETOOTH_AUDIO))
        ),
        ConditionGroup(
            id = "weekend",
            name = "Weekend",
            root = ConditionTrees.leaf(
                ContextCondition(ContextTrigger.TIME_WINDOW, days = setOf(6, 7))
            )
        )
    )

    @Test
    fun promptCoversGrammarSavedGroupsAndCurrentExpression() {
        val current = ConditionTrees.allOf(
            listOf(
                ConditionTrees.leaf(ContextCondition(ContextTrigger.CHARGING_ANY)),
                ConditionTrees.not(
                    ConditionTrees.leaf(ContextCondition(ContextTrigger.CHARGING_WIRELESS))
                ),
                ConditionTrees.ref("car")
            )
        )
        val prompt = ConditionPrompt.build(current, groups, allowEmpty = false)
        assertTrue(prompt.contains("Before writing an expression, ask me"))
        assertTrue(prompt.contains("charging wireless"))
        assertTrue(prompt.contains("usage >= N"))
        assertTrue(prompt.contains("time weekdays 09:00-17:00"))
        assertTrue(prompt.contains("device mac \"AA:BB:CC:DD:EE:FF\" name \"Car\""))
        assertTrue(prompt.contains("Available saved groups (exact references): group \"Car audio\", group \"Weekend\""))
        assertTrue(prompt.contains("At least one real condition"))
        assertFalse(prompt.contains("The expression may be empty"))
        assertTrue(prompt.contains(ConditionText.format(current, groups)))
    }

    @Test
    fun promptQuotesGroupNamesAndDisambiguatesDuplicates() {
        val tricky = listOf(
            ConditionGroup(id = "g1", name = "Morning \"A\""),
            ConditionGroup(id = "g2", name = "Car"),
            ConditionGroup(id = "g3", name = "Car")
        )
        val prompt = ConditionPrompt.build(
            ConditionNode(kind = ConditionNodeKind.AND, id = "root"),
            tricky,
            allowEmpty = true
        )
        assertTrue(prompt.contains("group \"Morning \\\"A\\\"\""))
        assertTrue(prompt.contains("group id \"g2\", group id \"g3\""))
        assertTrue(prompt.contains("The expression may be empty"))
        assertFalse(prompt.contains("At least one real condition is required"))
    }

    @Test
    fun promptExamplesParseWithTheSameGrammar() {
        val prompt = ConditionPrompt.build(
            ConditionTrees.allOf(listOf(ConditionTrees.leaf(ContextCondition(ContextTrigger.MEDIA_PLAYING)))),
            groups,
            allowEmpty = false
        )
        val examples = prompt.lines()
            .dropWhile { !it.startsWith("Examples:") }
            .drop(1)
            .takeWhile { it.startsWith("- ") }
            .map { it.removePrefix("- ") }
        assertTrue(examples.isNotEmpty())
        examples.forEach { example ->
            assertNull("Example failed to parse: $example", ConditionText.parse(example, groups).error)
        }
    }
}
