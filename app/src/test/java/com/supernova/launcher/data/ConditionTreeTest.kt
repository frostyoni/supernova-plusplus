package com.supernova.launcher.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConditionTreeTest {

    private fun leaf() = ConditionTrees.leaf(
        ContextCondition(ContextTrigger.MEDIA_PLAYING),
        "leaf"
    )

    @Test
    fun flatTreesOpenInBasicEditor() {
        assertFalse(ConditionTrees.needsAdvancedEditor(leaf()))
        assertFalse(ConditionTrees.needsAdvancedEditor(ConditionTrees.ref("group")))
        assertFalse(ConditionTrees.needsAdvancedEditor(ConditionTrees.not(leaf())))
        assertFalse(
            ConditionTrees.needsAdvancedEditor(
                ConditionTrees.allOf(
                    listOf(
                        leaf(),
                        ConditionTrees.not(leaf()),
                        ConditionTrees.ref("group")
                    )
                )
            )
        )
        assertFalse(
            ConditionTrees.needsAdvancedEditor(
                ConditionTrees.anyOf(listOf(leaf(), ConditionTrees.not(ConditionTrees.ref("group"))))
            )
        )
    }

    @Test
    fun nestedOrNegatedGroupsOpenInAdvancedEditor() {
        assertTrue(
            ConditionTrees.needsAdvancedEditor(
                ConditionTrees.allOf(
                    listOf(
                        leaf(),
                        ConditionTrees.anyOf(listOf(leaf()), "nested")
                    )
                )
            )
        )
        assertTrue(
            ConditionTrees.needsAdvancedEditor(
                ConditionTrees.not(ConditionTrees.allOf(listOf(leaf()), "nested"))
            )
        )
        assertTrue(
            ConditionTrees.needsAdvancedEditor(
                ConditionTrees.allOf(
                    listOf(leaf(), ConditionTrees.not(ConditionTrees.not(leaf())))
                )
            )
        )
        assertTrue(
            ConditionTrees.needsAdvancedEditor(
                ConditionTrees.anyOf(listOf(leaf(), ConditionTrees.anyOf(listOf(leaf()), "nested")))
            )
        )
    }
}
