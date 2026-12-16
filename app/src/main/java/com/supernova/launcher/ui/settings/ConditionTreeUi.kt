@file:Suppress(
    "LongMethod", "MagicNumber", "MaxLineLength", "ReturnCount",
    "CyclomaticComplexMethod", "TooManyFunctions", "NestedBlockDepth", "LongParameterList"
)

package com.supernova.launcher.ui.settings

import android.content.Context
import android.widget.EditText
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationStore
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionNode
import com.supernova.launcher.data.ConditionNodeKind
import com.supernova.launcher.data.ConditionTrees
import java.util.UUID

// Shared editor and summaries for grouped AND/OR/NOT condition trees and the
// reusable named condition groups. Leaves still use ContextualDockSettings'
// condition and delay dialogs, so delay semantics stay identical.
object ConditionTreeUi {

    fun summary(
        context: Context,
        node: ConditionNode,
        groups: List<ConditionGroup>,
        depth: Int = 0,
        visiting: Set<String> = emptySet()
    ): String {
        if (depth > ConditionTrees.MAX_DEPTH) return "…"
        val byId = groups.associateBy { it.id }
        fun walk(current: ConditionNode, level: Int, seen: Set<String>): String = when (current.kind) {
            ConditionNodeKind.LEAF -> current.condition?.let {
                ContextualDockSettings.conditionLabel(context, it)
            } ?: context.getString(R.string.automation_tree_empty_leaf)
            ConditionNodeKind.NOT -> {
                val child = current.children.firstOrNull()?.let { walk(it, level + 1, seen) } ?: "…"
                context.getString(R.string.condition_tree_not_summary, child)
            }
            ConditionNodeKind.AND, ConditionNodeKind.OR -> {
                val parts = current.children.map { walk(it, level + 1, seen) }
                if (parts.isEmpty()) {
                    context.getString(
                        if (current.kind == ConditionNodeKind.AND) R.string.condition_tree_empty_all
                        else R.string.condition_tree_empty_any
                    )
                } else {
                    val joiner = " " + context.getString(
                        if (current.kind == ConditionNodeKind.AND) R.string.condition_tree_and
                        else R.string.condition_tree_or
                    ) + " "
                    if (parts.size == 1) parts.single() else "(" + parts.joinToString(joiner) + ")"
                }
            }
            ConditionNodeKind.GROUP -> {
                val group = byId[current.groupId]
                when {
                    group == null -> context.getString(
                        R.string.condition_tree_missing_group,
                        current.groupId.take(8).ifBlank { "?" }
                    )
                    current.groupId in seen -> "…"
                    else -> group.name.ifBlank { context.getString(R.string.condition_group_unnamed) }
                }
            }
        }
        return walk(node, depth, visiting)
    }

    fun edit(
        context: Context,
        title: String,
        initial: ConditionNode,
        groups: List<ConditionGroup>,
        allowEmpty: Boolean,
        editingGroupId: String? = null,
        onSave: (ConditionNode) -> Unit,
        onCancel: () -> Unit = {}
    ) {
        var root = initial
        val sheet = AutomationUi.sheetText(context, title)

        fun render() {
            sheet.clear()
            sheet.clearButtons()
            sheet.setSubtitle(summary(context, root, groups))
            fun nodeAt(path: List<Int>): ConditionNode {
                var node = root
                path.forEach { index -> node = node.children.getOrNull(index) ?: return node }
                return node
            }
            fun replaceAt(path: List<Int>, replacement: ConditionNode): ConditionNode {
                if (path.isEmpty()) return replacement
                val parent = nodeAt(path.dropLast(1))
                val index = path.last()
                val next = parent.children.toMutableList()
                if (index in next.indices) {
                    next[index] = replacement
                } else {
                    next += replacement
                }
                return replaceAt(path.dropLast(1), parent.copy(children = next))
            }
            fun removeAt(path: List<Int>): ConditionNode {
                if (path.isEmpty()) return root
                val parentPath = path.dropLast(1)
                val index = path.last()
                val parent = nodeAt(parentPath)
                val next = parent.children.filterIndexed { i, _ -> i != index }
                return if (next.isEmpty() && parentPath.isNotEmpty()) {
                    if (parent.kind == ConditionNodeKind.NOT) {
                        removeAt(parentPath)
                    } else {
                        replaceAt(parentPath, parent.copy(children = next))
                    }
                } else if (parent.kind == ConditionNodeKind.NOT && next.isEmpty()) {
                    removeAt(parentPath)
                } else {
                    replaceAt(parentPath, parent.copy(children = next))
                }
            }

            fun leafTitle(condition: com.supernova.launcher.data.ContextCondition): String =
                ContextualDockSettings.conditionLabel(context, condition)

            fun editLeaf(path: List<Int>, node: ConditionNode) {
                val condition = node.condition ?: return
                MaterialAlertDialogBuilder(context)
                    .setTitle(leafTitle(condition))
                    .setItems(
                        arrayOf(
                            context.getString(R.string.condition_leaf_edit),
                            context.getString(R.string.condition_leaf_delays),
                            context.getString(R.string.condition_tree_wrap_not),
                            context.getString(R.string.contextual_dock_move_up),
                            context.getString(R.string.contextual_dock_move_down),
                            context.getString(R.string.contextual_dock_remove_condition)
                        )
                    ) { _, which ->
                        when (which) {
                            0 -> ContextualDockSettings.pickCondition(
                                context,
                                current = condition,
                                allowRemove = false
                            ) { updated ->
                                root = replaceAt(path, node.copy(condition = updated))
                                render()
                            }
                            1 -> ContextualDockSettings.askDelays(context, condition) { updated ->
                                root = replaceAt(path, node.copy(condition = updated))
                                render()
                            }
                            2 -> {
                                root = replaceAt(path, ConditionTrees.not(node))
                                render()
                            }
                            3 -> {
                                root = moveSibling(root, path, -1)
                                render()
                            }
                            4 -> {
                                root = moveSibling(root, path, 1)
                                render()
                            }
                            else -> {
                                root = removeAt(path)
                                render()
                            }
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            fun pickSavedGroup(path: List<Int>, node: ConditionNode) {
                val candidates = groups.filter { ConditionTrees.canReference(editingGroupId, it.id, groups) }
                if (candidates.isEmpty()) {
                    Toast.makeText(context, R.string.condition_tree_no_groups, Toast.LENGTH_SHORT).show()
                    return
                }
                val labels = candidates.map { group ->
                    val name = group.name.ifBlank { context.getString(R.string.condition_group_unnamed) }
                    "$name — ${summary(context, group.root, groups)}"
                }.toTypedArray()
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.condition_tree_pick_group)
                    .setItems(labels) { _, which ->
                        val child = ConditionTrees.ref(candidates[which].id)
                        val updated = if (node.kind == ConditionNodeKind.AND || node.kind == ConditionNodeKind.OR) {
                            node.copy(children = node.children + child)
                        } else {
                            ConditionTrees.allOf(listOf(node, child))
                        }
                        root = replaceAt(path, updated)
                        render()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            fun addLeaf(path: List<Int>, node: ConditionNode) {
                ContextualDockSettings.pickCondition(context, current = null, allowRemove = false) { condition ->
                    val child = ConditionTrees.leaf(condition)
                    val updated = if (node.kind == ConditionNodeKind.AND || node.kind == ConditionNodeKind.OR) {
                        node.copy(children = node.children + child)
                    } else {
                        ConditionTrees.allOf(listOf(node, child))
                    }
                    root = replaceAt(path, updated)
                    render()
                }
            }

            fun addGroup(path: List<Int>, node: ConditionNode, kind: ConditionNodeKind) {
                val child = ConditionNode(kind = kind, id = ConditionTrees.newId())
                val updated = if (node.kind == ConditionNodeKind.AND || node.kind == ConditionNodeKind.OR) {
                    node.copy(children = node.children + child)
                } else {
                    ConditionTrees.allOf(listOf(node, child))
                }
                root = replaceAt(path, updated)
                render()
            }

            fun nodeMenu(path: List<Int>, node: ConditionNode) {
                if (node.kind == ConditionNodeKind.GROUP) {
                    val labels = mutableListOf(
                        context.getString(R.string.condition_tree_detach_group),
                        context.getString(R.string.condition_tree_wrap_not)
                    )
                    if (path.isNotEmpty()) labels += context.getString(R.string.condition_tree_remove_group)
                    MaterialAlertDialogBuilder(context)
                        .setTitle(node.groupId.ifBlank { context.getString(R.string.condition_group_unnamed) })
                        .setItems(labels.toTypedArray()) { _, which ->
                            when (which) {
                                0 -> {
                                    val group = groups.firstOrNull { it.id == node.groupId }
                                    if (group == null) {
                                        Toast.makeText(context, R.string.condition_tree_missing_group_toast, Toast.LENGTH_SHORT).show()
                                    } else {
                                        root = replaceAt(path, group.root.copy(id = node.id))
                                        render()
                                    }
                                }
                                1 -> {
                                    root = replaceAt(path, ConditionTrees.not(node))
                                    render()
                                }
                                else -> {
                                    root = removeAt(path)
                                    render()
                                }
                            }
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                    return
                }
                if (node.kind == ConditionNodeKind.NOT) {
                    val labels = if (path.isEmpty()) {
                        arrayOf(context.getString(R.string.condition_tree_remove_not))
                    } else {
                        arrayOf(
                            context.getString(R.string.condition_tree_remove_not),
                            context.getString(R.string.condition_tree_remove_group)
                        )
                    }
                    MaterialAlertDialogBuilder(context)
                        .setTitle(context.getString(R.string.condition_tree_not))
                        .setItems(labels) { _, which ->
                            if (which == 0) {
                                val child = node.children.firstOrNull()
                                root = if (child != null) replaceAt(path, child) else removeAt(path)
                            } else {
                                root = removeAt(path)
                            }
                            render()
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                    return
                }
                val isAll = node.kind == ConditionNodeKind.AND
                val entries = mutableListOf<Pair<String, () -> Unit>>()
                entries += context.getString(
                    if (isAll) R.string.condition_tree_change_to_any
                    else R.string.condition_tree_change_to_all
                ) to {
                    val kind = if (isAll) ConditionNodeKind.OR else ConditionNodeKind.AND
                    root = replaceAt(path, node.copy(kind = kind))
                    render()
                }
                entries += context.getString(R.string.condition_tree_add_condition) to { addLeaf(path, node) }
                entries += context.getString(R.string.condition_tree_add_nested_all) to {
                    addGroup(path, node, ConditionNodeKind.AND)
                }
                entries += context.getString(R.string.condition_tree_add_nested_any) to {
                    addGroup(path, node, ConditionNodeKind.OR)
                }
                if (groups.isNotEmpty()) {
                    entries += context.getString(R.string.condition_tree_add_saved_group) to {
                        pickSavedGroup(path, node)
                    }
                }
                entries += context.getString(R.string.condition_tree_wrap_not) to {
                    root = replaceAt(path, ConditionTrees.not(node))
                    render()
                }
                if (path.isNotEmpty()) {
                    entries += context.getString(R.string.condition_tree_remove_group) to {
                        root = removeAt(path)
                        render()
                    }
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(context.getString(R.string.condition_tree_edit_group))
                    .setItems(entries.map { it.first }.toTypedArray()) { _, which ->
                        entries[which].second()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            fun renderNode(node: ConditionNode, path: List<Int>, depth: Int) {
                val pad = "  ".repeat(depth)
                if (node.kind == ConditionNodeKind.LEAF) {
                    val condition = node.condition
                    sheet.conditionRow(
                        title = pad + (condition?.let(::leafTitle)
                            ?: context.getString(R.string.automation_tree_empty_leaf)),
                        delay = condition?.let { ContextualDockSettings.conditionDelaySummary(context, it) }.orEmpty(),
                        onEdit = { editLeaf(path, node) },
                        onDelays = {
                            if (condition != null) {
                                ContextualDockSettings.askDelays(context, condition) { updated ->
                                    root = replaceAt(path, node.copy(condition = updated))
                                    render()
                                }
                            }
                        }
                    )
                    return
                }
                val title = when (node.kind) {
                    ConditionNodeKind.AND -> context.getString(R.string.condition_tree_match_all)
                    ConditionNodeKind.OR -> context.getString(R.string.condition_tree_match_any)
                    ConditionNodeKind.NOT -> context.getString(R.string.condition_tree_not)
                    ConditionNodeKind.GROUP -> {
                        val group = groups.firstOrNull { it.id == node.groupId }
                        group?.name?.ifBlank { context.getString(R.string.condition_group_unnamed) }
                            ?: context.getString(R.string.condition_tree_missing_group, node.groupId.take(8))
                    }
                    ConditionNodeKind.LEAF -> ""
                }
                val subtitle = when (node.kind) {
                    ConditionNodeKind.GROUP -> if (groups.any { it.id == node.groupId }) {
                        context.getString(R.string.condition_tree_saved_group)
                    } else {
                        context.getString(R.string.condition_tree_group_missing)
                    }
                    ConditionNodeKind.NOT -> null
                    else -> null
                }
                sheet.row(
                    title = pad + title,
                    subtitle = subtitle,
                    icon = R.drawable.ic_settings_contexts,
                    iconColor = if (node.kind == ConditionNodeKind.GROUP && groups.none { it.id == node.groupId }) {
                        AutomationUi.warnColor(context)
                    } else {
                        AutomationUi.mutedColor(context)
                    },
                    end = null,
                    onClick = { nodeMenu(path, node) }
                )
                node.children.forEachIndexed { index, child ->
                    renderNode(child, path + index, depth + 1)
                }
            }

            renderNode(root, emptyList(), 0)
            if (root.kind == ConditionNodeKind.AND || root.kind == ConditionNodeKind.OR) {
                sheet.addRowButton(context.getString(R.string.condition_tree_add_condition)) {
                    addLeaf(emptyList(), root)
                }
            }
            sheet.note(context.getString(R.string.condition_tree_help))
            sheet.secondaryButton(R.string.cancel) {
                sheet.dialog.dismiss()
                onCancel()
            }
            sheet.primaryButton(R.string.save) {
                when {
                    !allowEmpty && !ConditionTrees.hasAnyCondition(root, groups) -> {
                        Toast.makeText(context, R.string.condition_tree_needs_condition, Toast.LENGTH_SHORT).show()
                    }
                    hasInvalidEmptyGroup(root, root = true, allowEmpty = allowEmpty) -> {
                        Toast.makeText(context, R.string.condition_tree_empty_group_toast, Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        sheet.dialog.dismiss()
                        onSave(root)
                    }
                }
            }
            sheet.refit()
        }

        render()
        sheet.show()
    }

    private fun moveSibling(root: ConditionNode, path: List<Int>, delta: Int): ConditionNode {
        if (path.isEmpty()) return root
        fun nodeAt(path: List<Int>): ConditionNode {
            var node = root
            path.forEach { index -> node = node.children.getOrNull(index) ?: return node }
            return node
        }
        fun replaceAt(path: List<Int>, replacement: ConditionNode): ConditionNode {
            if (path.isEmpty()) return replacement
            val parent = nodeAt(path.dropLast(1))
            val index = path.last()
            val next = parent.children.toMutableList()
            if (index in next.indices) next[index] = replacement else next += replacement
            return replaceAt(path.dropLast(1), parent.copy(children = next))
        }
        val parentPath = path.dropLast(1)
        val parent = nodeAt(parentPath)
        if (parent.kind != ConditionNodeKind.AND && parent.kind != ConditionNodeKind.OR) return root
        val index = path.last()
        val target = index + delta
        if (index !in parent.children.indices || target !in parent.children.indices) return root
        val children = parent.children.toMutableList()
        val item = children.removeAt(index)
        children.add(target, item)
        return replaceAt(parentPath, parent.copy(children = children))
    }

    private fun hasInvalidEmptyGroup(node: ConditionNode, root: Boolean, allowEmpty: Boolean): Boolean = when (node.kind) {
        ConditionNodeKind.LEAF -> false
        ConditionNodeKind.NOT -> node.children.isEmpty() ||
            node.children.any { hasInvalidEmptyGroup(it, root = false, allowEmpty = false) }
        ConditionNodeKind.AND, ConditionNodeKind.OR -> {
            if (node.children.isEmpty()) {
                !(root && allowEmpty)
            } else {
                node.children.any { hasInvalidEmptyGroup(it, root = false, allowEmpty = false) }
            }
        }
        ConditionNodeKind.GROUP -> false
    }
}

object ConditionGroupSettings {

    fun show(context: Context, onChanged: () -> Unit = {}) {
        val groups = AutomationStore.conditionGroups(context)
        val sheet = AutomationUi.sheet(
            context,
            R.string.automation_condition_groups,
            context.resources.getQuantityString(
                R.plurals.automation_condition_groups_count, groups.size, groups.size
            )
        )
        if (groups.isEmpty()) {
            sheet.note(context.getString(R.string.condition_groups_empty))
        } else {
            sheet.section(R.string.condition_groups_list_section)
            groups.forEach { group ->
                sheet.row(
                    title = group.name.ifBlank { context.getString(R.string.condition_group_unnamed) },
                    subtitle = ConditionTreeUi.summary(context, group.root, groups),
                    icon = R.drawable.ic_settings_contexts,
                    iconColor = AutomationUi.mutedColor(context),
                    onClick = {
                        sheet.dialog.dismiss()
                        editGroup(context, group, onChanged)
                    }
                )
            }
        }
        sheet.addRowButton(context.getString(R.string.condition_group_new)) {
            sheet.dialog.dismiss()
            askName(context, "") { name ->
                val id = UUID.randomUUID().toString()
                val initial = ConditionNode(kind = ConditionNodeKind.AND, id = "root")
                val all = AutomationStore.conditionGroups(context)
                ConditionTreeUi.edit(
                    context = context,
                    title = name,
                    initial = initial,
                    groups = all,
                    allowEmpty = false,
                    editingGroupId = id,
                    onSave = { tree ->
                        val next = all + ConditionGroup(id = id, name = name, root = tree)
                        AutomationStore.saveConditionGroups(context, next)
                        onChanged()
                        show(context, onChanged)
                    },
                    onCancel = { show(context, onChanged) }
                )
            }
        }
        sheet.note(context.getString(R.string.condition_groups_help))
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun editGroup(context: Context, group: ConditionGroup, onChanged: () -> Unit) {
        val groups = AutomationStore.conditionGroups(context)
        val sheet = AutomationUi.sheetText(
            context,
            group.name.ifBlank { context.getString(R.string.condition_group_unnamed) },
            ConditionTreeUi.summary(context, group.root, groups)
        )
        sheet.row(
            title = context.getString(R.string.contexts_name),
            subtitle = group.name.ifBlank { context.getString(R.string.condition_group_unnamed) },
            icon = R.drawable.ic_menu_edit,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                askName(context, group.name) { name ->
                    save(context, groups.map { if (it.id == group.id) it.copy(name = name) else it })
                    onChanged()
                    editGroup(context, group.copy(name = name), onChanged)
                }
            }
        )
        sheet.row(
            title = context.getString(R.string.condition_tree_edit_conditions),
            subtitle = ConditionTreeUi.summary(context, group.root, groups),
            icon = R.drawable.ic_settings_contexts,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                ConditionTreeUi.edit(
                    context = context,
                    title = group.name.ifBlank { context.getString(R.string.condition_group_unnamed) },
                    initial = group.root,
                    groups = groups,
                    allowEmpty = false,
                    editingGroupId = group.id,
                    onSave = { tree ->
                        val updated = group.copy(root = tree)
                        save(context, groups.map { if (it.id == group.id) updated else it })
                        onChanged()
                        editGroup(context, updated, onChanged)
                    },
                    onCancel = { editGroup(context, group, onChanged) }
                )
            }
        )
        sheet.row(
            title = context.getString(R.string.scene_duplicate),
            icon = R.drawable.ic_menu_paste,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                val copyName = uniqueCopyName(context, group.name, groups)
                val copy = ConditionGroup(
                    id = UUID.randomUUID().toString(),
                    name = copyName,
                    root = group.root
                )
                save(context, groups + copy)
                onChanged()
                Toast.makeText(
                    context,
                    context.getString(R.string.condition_group_duplicated, copyName),
                    Toast.LENGTH_SHORT
                ).show()
                show(context, onChanged)
            }
        )
        sheet.row(
            title = context.getString(R.string.contextual_dock_delete),
            icon = R.drawable.ic_menu_remove,
            iconColor = AutomationUi.warnColor(context),
            end = null,
            onClick = {
                sheet.dialog.dismiss()
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.condition_group_delete_title)
                    .setMessage(context.getString(R.string.condition_group_delete_message, group.name))
                    .setPositiveButton(R.string.remove) { _, _ ->
                        save(context, groups.filterNot { it.id == group.id })
                        onChanged()
                        show(context, onChanged)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        )
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun save(context: Context, groups: List<ConditionGroup>) {
        AutomationStore.saveConditionGroups(context, groups)
    }

    private fun askName(context: Context, initial: String, then: (String) -> Unit) {
        val input = EditText(context).apply {
            setSingleLine()
            setText(initial)
            hint = context.getString(R.string.condition_group_name_hint)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.condition_group_name_title)
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text?.toString().orEmpty().trim()
                    .ifBlank { context.getString(R.string.condition_group_unnamed) }
                then(name)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun uniqueCopyName(context: Context, original: String, groups: List<ConditionGroup>): String {
        val base = original.ifBlank { context.getString(R.string.condition_group_unnamed) }
        val copy = context.getString(R.string.condition_group_copy_name, base)
        if (groups.none { it.name.equals(copy, ignoreCase = true) }) return copy
        var n = 2
        while (groups.any { it.name.equals("$copy $n", ignoreCase = true) }) n++
        return "$copy $n"
    }
}
