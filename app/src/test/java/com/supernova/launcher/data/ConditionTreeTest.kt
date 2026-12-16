package com.supernova.launcher.data

import org.junit.Assert.assertEquals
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

    @Test
    fun removeAtHandlesRootNotAndNestedNotChildren() {
        val notLeaf = ConditionTrees.not(leaf(), "root-not")
        val cleared = ConditionTrees.removeAt(notLeaf, listOf(0))
        assertEquals(ConditionNodeKind.AND, cleared.kind)
        assertEquals("root-not", cleared.id)
        assertTrue(cleared.children.isEmpty())

        val other = ConditionTrees.leaf(
            ContextCondition(ContextTrigger.CHARGING_ANY),
            "other"
        )
        val tree = ConditionTrees.allOf(listOf(ConditionTrees.not(leaf(), "not"), other), "root")
        // Removing the leaf inside NOT drops the now-empty NOT.
        val pruned = ConditionTrees.removeAt(tree, listOf(0, 0))
        assertEquals(listOf("other"), pruned.children.map { it.id })
        // Removing the NOT itself leaves its sibling.
        val prunedNot = ConditionTrees.removeAt(tree, listOf(0))
        assertEquals(listOf("other"), prunedNot.children.map { it.id })
        // Out-of-range paths leave the tree alone.
        assertEquals(tree, ConditionTrees.removeAt(tree, listOf(9)))
    }

    @Test
    fun savedGroupChainsAllowEightAndRejectNinthOrCycles() {
        val leaf = ConditionTrees.leaf(ContextCondition(ContextTrigger.CHARGING_ANY), "leaf")
        val chain = mutableListOf<ConditionGroup>()
        var childId: String? = null
        for (depth in 8 downTo 1) {
            val id = "g$depth"
            val root = if (childId == null) leaf else ConditionTrees.ref(childId)
            chain += ConditionGroup(id = id, name = "Group $depth", root = root)
            childId = id
        }
        assertEquals(8, ConditionTrees.groupDepth("g1", chain))
        assertTrue(ConditionTrees.canReference(null, "g1", chain))
        assertEquals(
            listOf(ContextCondition(ContextTrigger.CHARGING_ANY)),
            ConditionTrees.collectConditions(ConditionTrees.ref("g1"), chain)
        )
        assertFalse(ConditionTrees.exceedsEvaluationDepth(ConditionTrees.ref("g1"), chain))

        val ninth = ConditionGroup(id = "g9", name = "Ninth", root = ConditionTrees.ref("g1"))
        assertFalse(ConditionTrees.canReference(null, "g9", chain + ninth))

        val cycleA = ConditionGroup(id = "a", name = "A", root = ConditionTrees.ref("b"))
        val cycleB = ConditionGroup(id = "b", name = "B", root = ConditionTrees.ref("a"))
        assertFalse(ConditionTrees.canReference("a", "b", listOf(cycleA, cycleB)))
    }

    @Test
    fun evaluationDepthSafetyLimitIsConsistent() {
        var deep: ConditionNode = leaf()
        repeat(70) { deep = ConditionTrees.not(deep, "n$it") }
        assertTrue(ConditionTrees.exceedsEvaluationDepth(deep, emptyList()))
        assertTrue(ConditionTrees.collectConditions(deep, emptyList()).isEmpty())

        val ok = ConditionTrees.allOf(listOf(leaf()), "root")
        assertFalse(ConditionTrees.exceedsEvaluationDepth(ok, emptyList()))
        assertEquals(1, ConditionTrees.collectConditions(ok, emptyList()).size)
    }
}
