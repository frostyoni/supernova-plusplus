@file:Suppress("TooManyFunctions", "ReturnCount", "MaxLineLength")

package com.supernova.launcher.data

import java.util.UUID
import kotlinx.serialization.Serializable

// Grouped automation conditions: a small expression tree over the existing
// leaf conditions. AND keeps the old flat-list behavior, OR and NOT add
// explicit boolean logic, and GROUP references a reusable named definition.
@Serializable
enum class ConditionNodeKind {
    LEAF,
    AND,
    OR,
    NOT,
    GROUP
}

@Serializable
data class ConditionNode(
    val kind: ConditionNodeKind = ConditionNodeKind.LEAF,
    val id: String = "",
    // Set for LEAF nodes.
    val condition: ContextCondition? = null,
    // Children for AND / OR, and the single child of NOT (or the expanded root
    // when rendering a GROUP result in diagnostics).
    val children: List<ConditionNode> = emptyList(),
    // Set for GROUP references.
    val groupId: String = ""
)

@Serializable
data class ConditionGroup(
    val id: String,
    val name: String = "",
    val root: ConditionNode = ConditionNode(kind = ConditionNodeKind.AND, id = "root")
)

object ConditionTrees {
    const val MAX_DEPTH = 8

    fun newId(): String = UUID.randomUUID().toString()

    fun leaf(condition: ContextCondition, id: String = newId()): ConditionNode =
        ConditionNode(kind = ConditionNodeKind.LEAF, id = id, condition = condition)

    fun allOf(children: List<ConditionNode>, id: String = newId()): ConditionNode =
        ConditionNode(kind = ConditionNodeKind.AND, id = id, children = children)

    fun anyOf(children: List<ConditionNode>, id: String = newId()): ConditionNode =
        ConditionNode(kind = ConditionNodeKind.OR, id = id, children = children)

    fun not(child: ConditionNode, id: String = newId()): ConditionNode =
        ConditionNode(kind = ConditionNodeKind.NOT, id = id, children = listOf(child))

    fun ref(groupId: String, id: String = newId()): ConditionNode =
        ConditionNode(kind = ConditionNodeKind.GROUP, id = id, groupId = groupId)

    fun fromConditions(
        conditions: List<ContextCondition>,
        kind: ConditionNodeKind = ConditionNodeKind.AND,
        id: String = "root",
        leafId: (Int) -> String = { it.toString() }
    ): ConditionNode = ConditionNode(
        kind = kind,
        id = id,
        children = conditions.mapIndexed { index, condition ->
            leaf(condition, leafId(index))
        }
    )

    // Flattens every leaf under the expression, expanding saved groups when
    // supplied. Missing groups and cycles contribute no leaves.
    fun collectConditions(
        node: ConditionNode,
        groups: List<ConditionGroup> = emptyList(),
        maxDepth: Int = MAX_DEPTH
    ): List<ContextCondition> {
        val byId = groups.associateBy { it.id }
        val out = mutableListOf<ContextCondition>()
        fun walk(current: ConditionNode, depth: Int, visiting: Set<String>) {
            if (depth > maxDepth) return
            when (current.kind) {
                ConditionNodeKind.LEAF -> current.condition?.let(out::add)
                ConditionNodeKind.AND, ConditionNodeKind.OR ->
                    current.children.forEach { walk(it, depth + 1, visiting) }
                ConditionNodeKind.NOT -> current.children.firstOrNull()?.let { walk(it, depth + 1, visiting) }
                ConditionNodeKind.GROUP -> {
                    val group = byId[current.groupId] ?: return
                    if (current.groupId in visiting) return
                    walk(group.root, depth + 1, visiting + current.groupId)
                }
            }
        }
        walk(node, 0, emptySet())
        return out
    }

    fun containsGroupRef(node: ConditionNode): Boolean = when (node.kind) {
        ConditionNodeKind.GROUP -> true
        ConditionNodeKind.AND, ConditionNodeKind.OR, ConditionNodeKind.NOT ->
            node.children.any(::containsGroupRef)
        ConditionNodeKind.LEAF -> false
    }

    fun referencedGroupIds(node: ConditionNode): Set<String> = buildSet {
        when (node.kind) {
            ConditionNodeKind.GROUP -> if (node.groupId.isNotBlank()) add(node.groupId)
            ConditionNodeKind.AND, ConditionNodeKind.OR, ConditionNodeKind.NOT ->
                node.children.forEach { addAll(referencedGroupIds(it)) }
            ConditionNodeKind.LEAF -> Unit
        }
    }

    fun hasAnyCondition(node: ConditionNode, groups: List<ConditionGroup> = emptyList()): Boolean =
        collectConditions(node, groups).isNotEmpty() || containsGroupRef(node)

    // The basic editor handles flat AND/OR lists with leaves, NOT-wrapped
    // leaves or saved groups. Anything nested opens in the advanced tree.
    fun needsAdvancedEditor(node: ConditionNode): Boolean {
        fun simpleChild(child: ConditionNode): Boolean = when (child.kind) {
            ConditionNodeKind.LEAF, ConditionNodeKind.GROUP -> true
            ConditionNodeKind.NOT -> child.children.all {
                it.kind == ConditionNodeKind.LEAF || it.kind == ConditionNodeKind.GROUP
            }
            ConditionNodeKind.AND, ConditionNodeKind.OR -> false
        }
        return when (node.kind) {
            ConditionNodeKind.LEAF, ConditionNodeKind.GROUP -> false
            ConditionNodeKind.NOT -> node.children.any {
                it.kind != ConditionNodeKind.LEAF && it.kind != ConditionNodeKind.GROUP
            }
            ConditionNodeKind.AND, ConditionNodeKind.OR -> node.children.any { !simpleChild(it) }
        }
    }

    // Deepest chain of references inside a group's own tree (1 = only leaves).
    fun groupDepth(
        groupId: String,
        groups: List<ConditionGroup>,
        visiting: Set<String> = emptySet()
    ): Int {
        if (groupId in visiting) return MAX_DEPTH + 1
        val group = groups.firstOrNull { it.id == groupId } ?: return 0
        val refs = referencedGroupIds(group.root)
        if (refs.isEmpty()) return 1
        val deepest = refs.maxOfOrNull { groupDepth(it, groups, visiting + groupId) } ?: 0
        return 1 + deepest.coerceAtMost(MAX_DEPTH + 1)
    }

    private fun references(
        node: ConditionNode,
        targetId: String,
        groups: List<ConditionGroup>,
        visiting: Set<String>
    ): Boolean {
        if (node.kind == ConditionNodeKind.GROUP) {
            if (node.groupId == targetId) return true
            if (node.groupId in visiting) return false
            val group = groups.firstOrNull { it.id == node.groupId } ?: return false
            return references(group.root, targetId, groups, visiting + node.groupId)
        }
        return node.children.any { references(it, targetId, groups, visiting) }
    }

    fun canReference(fromGroupId: String?, targetGroupId: String, groups: List<ConditionGroup>): Boolean {
        if (fromGroupId == targetGroupId) return false
        val target = groups.firstOrNull { it.id == targetGroupId } ?: return false
        if (fromGroupId != null && references(target.root, fromGroupId, groups, emptySet())) return false
        return groupDepth(targetGroupId, groups) <= MAX_DEPTH
    }

    fun sceneLegacyActivation(scene: Scene): List<ContextCondition> = buildList {
        scene.charging?.let {
            add(
                ContextCondition(
                    trigger = when (it) {
                        ChargingCondition.CHARGING -> ContextTrigger.CHARGING_ANY
                        ChargingCondition.FULL -> ContextTrigger.CHARGING_FULL
                        ChargingCondition.NOT_CHARGING -> ContextTrigger.NOT_CHARGING
                    }
                )
            )
        }
        scene.calendarKeyword?.trim()?.takeIf { it.isNotEmpty() }?.let {
            add(ContextCondition(trigger = ContextTrigger.CALENDAR_KEYWORD, keyword = it))
        }
    }

    fun sceneActivationRoot(scene: Scene): ConditionNode {
        val legacy = sceneLegacyActivation(scene)
        val extra = scene.activationTree
        return when {
            extra == null -> fromConditions(
                legacy + scene.conditions,
                ConditionNodeKind.AND,
                "root"
            )
            legacy.isEmpty() -> extra
            else -> allOf(
                listOf(
                    fromConditions(legacy, ConditionNodeKind.AND, "legacy"),
                    extra
                ),
                id = "root"
            )
        }
    }

    fun sceneDeactivationRoot(scene: Scene): ConditionNode =
        scene.deactivationTree ?: fromConditions(
            scene.deactivateOn,
            ConditionNodeKind.OR,
            "root"
        )

    fun sceneActivationLeaves(scene: Scene, groups: List<ConditionGroup> = emptyList()): List<ContextCondition> =
        collectConditions(sceneActivationRoot(scene), groups)

    fun sceneDeactivationLeaves(scene: Scene, groups: List<ConditionGroup> = emptyList()): List<ContextCondition> =
        collectConditions(sceneDeactivationRoot(scene), groups)

    fun contextRoot(rule: ContextRule): ConditionNode =
        rule.conditionTree ?: fromConditions(
            listOf(rule.primaryCondition()) + rule.extraConditions,
            ConditionNodeKind.AND,
            "root"
        )

    fun contextLeaves(rule: ContextRule, groups: List<ConditionGroup> = emptyList()): List<ContextCondition> =
        collectConditions(contextRoot(rule), groups)
}
