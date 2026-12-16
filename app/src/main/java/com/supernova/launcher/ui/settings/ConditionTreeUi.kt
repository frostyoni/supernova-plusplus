@file:Suppress(
    "LongMethod", "MagicNumber", "MaxLineLength", "ReturnCount", "LargeClass",
    "CyclomaticComplexMethod", "TooManyFunctions", "NestedBlockDepth", "LongParameterList"
)

package com.supernova.launcher.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationStore
import com.supernova.launcher.data.ConditionGroup
import com.supernova.launcher.data.ConditionNode
import com.supernova.launcher.data.ConditionNodeKind
import com.supernova.launcher.data.ConditionPrompt
import com.supernova.launcher.data.ConditionText
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.CopyNames
import com.supernova.launcher.ui.dp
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
        if (depth > ConditionTrees.MAX_EVAL_DEPTH) return "…"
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
        var textMode = false
        var advanced = ConditionTrees.needsAdvancedEditor(initial)
        var textDraft = ConditionText.format(initial, groups)
        val sheet = AutomationUi.sheetText(context, title)

        fun parseDraft(draft: String): ConditionText.ParseResult {
            val parsed = ConditionText.parse(draft, groups, allowEmpty, reuseIdsFrom = root)
            val node = parsed.node ?: return parsed
            if (!allowEmpty && !ConditionTrees.hasAnyCondition(node, groups)) {
                return ConditionText.ParseResult(
                    null,
                    context.getString(R.string.condition_tree_needs_condition)
                )
            }
            if (hasInvalidEmptyGroup(node, root = true, allowEmpty = allowEmpty)) {
                return ConditionText.ParseResult(
                    null,
                    context.getString(R.string.condition_tree_empty_group_toast)
                )
            }
            return parsed
        }

        fun render() {
            sheet.clear()
            sheet.clearButtons()
            sheet.setSubtitle(
                if (textMode) context.getString(R.string.condition_tree_text_subtitle)
                else summary(context, root, groups)
            )
            fun switchMode() {
                if (!textMode) {
                    textDraft = ConditionText.format(root, groups)
                    textMode = true
                    render()
                } else {
                    val parsed = parseDraft(textDraft)
                    if (parsed.node == null) {
                        Toast.makeText(
                            context,
                            parsed.error ?: context.getString(R.string.condition_tree_parse_failed),
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        root = parsed.node
                        textMode = false
                        render()
                    }
                }
            }
            if (textMode) {
                sheet.row(
                    title = context.getString(R.string.condition_tree_visual_editor),
                    subtitle = context.getString(R.string.condition_tree_visual_editor_subtitle),
                    icon = R.drawable.ic_menu_edit,
                    iconColor = AutomationUi.mutedColor(context),
                    end = null,
                    onClick = { switchMode() }
                )
            } else {
                sheet.row(
                    title = context.getString(
                        if (advanced) R.string.condition_tree_mode_advanced
                        else R.string.condition_tree_mode_basic
                    ),
                    subtitle = context.getString(
                        if (advanced) R.string.condition_tree_mode_advanced_subtitle
                        else R.string.condition_tree_mode_basic_subtitle
                    ),
                    icon = R.drawable.ic_settings_contexts,
                    iconColor = AutomationUi.mutedColor(context),
                    onClick = {
                        advanced = !advanced
                        render()
                    }
                )
                if (advanced) {
                    sheet.row(
                        title = context.getString(R.string.condition_tree_text_editor),
                        subtitle = context.getString(R.string.condition_tree_text_editor_subtitle),
                        icon = R.drawable.ic_menu_edit,
                        iconColor = AutomationUi.mutedColor(context),
                        end = null,
                        onClick = { switchMode() }
                    )
                }
            }
            if (textMode) {
                val status = TextView(context).apply {
                    setTextSize(13f)
                    setLineSpacing(0f, 1.15f)
                    setPadding(context.dp(16), context.dp(6), context.dp(16), context.dp(4))
                }
                val input = EditText(context).apply {
                    setText(textDraft)
                    setSelection(text.length)
                    setTextSize(14f)
                    typeface = Typeface.MONOSPACE
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    setHorizontallyScrolling(false)
                    minLines = 4
                    maxLines = 12
                    gravity = Gravity.TOP or Gravity.START
                    hint = context.getString(R.string.condition_tree_text_hint)
                    contentDescription = context.getString(R.string.condition_tree_text_editor)
                }
                val wrapper = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(4))
                }
                wrapper.addView(
                    input,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )
                wrapper.addView(
                    status,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )
                sheet.addView(wrapper)
                input.doAfterTextChanged { editable ->
                    textDraft = editable?.toString().orEmpty()
                    val parsed = parseDraft(textDraft)
                    if (parsed.node == null) {
                        status.text = context.getString(
                            R.string.condition_tree_invalid,
                            parsed.error ?: context.getString(R.string.condition_tree_parse_failed)
                        )
                        status.setTextColor(AutomationUi.warnColor(context))
                        sheet.binding.autoPrimary.isEnabled = false
                    } else {
                        status.text = context.getString(R.string.condition_tree_valid)
                        status.setTextColor(AutomationUi.okColor(context))
                        sheet.binding.autoPrimary.isEnabled = true
                    }
                }
                sheet.row(
                    title = context.getString(R.string.condition_tree_prompt_title),
                    subtitle = context.getString(R.string.condition_tree_prompt_subtitle),
                    icon = R.drawable.glyph_copy,
                    iconColor = AutomationUi.mutedColor(context),
                    end = null,
                    onClick = {
                        val current = parseDraft(textDraft).node ?: root
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText(
                                context.getString(R.string.condition_tree_prompt_title),
                                ConditionPrompt.build(current, groups, allowEmpty)
                            )
                        )
                        Toast.makeText(
                            context,
                            R.string.condition_tree_prompt_copied,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
                sheet.section(R.string.condition_tree_examples_section)
                val examples = buildList {
                    add(
                        context.getString(R.string.condition_example_charging_title) to
                            "charging any AND NOT charging wireless"
                    )
                    add(
                        context.getString(R.string.condition_example_car_title) to
                            """(device "Car" OR device "Android Auto") AND NOT charging wireless"""
                    )
                    add(
                        context.getString(R.string.condition_example_calendar_title) to
                            "time weekdays 09:00-17:00 AND calendar \"Standup\""
                    )
                    add(
                        context.getString(R.string.condition_example_delays_title) to
                            "charging any [entry=2s exit=5s]"
                    )
                    groups.firstOrNull()?.let { group ->
                        add(
                            context.getString(R.string.condition_example_group_title) to
                                ConditionText.format(ConditionTrees.ref(group.id), groups)
                        )
                    }
                }
                examples.forEach { (title, example) ->
                    sheet.row(
                        title = title,
                        subtitle = example,
                        icon = R.drawable.ic_menu_edit,
                        iconColor = AutomationUi.mutedColor(context),
                        onClick = {
                            textDraft = example
                            input.setText(example)
                            input.setSelection(example.length)
                        }
                    )
                }
                sheet.note(context.getString(R.string.condition_tree_text_help))
                sheet.secondaryButton(R.string.cancel) {
                    sheet.dialog.dismiss()
                    onCancel()
                }
                sheet.primaryButton(R.string.save) {
                    val parsed = parseDraft(textDraft)
                    if (parsed.node == null) {
                        Toast.makeText(
                            context,
                            parsed.error ?: context.getString(R.string.condition_tree_parse_failed),
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        sheet.dialog.dismiss()
                        onSave(parsed.node)
                    }
                }
                sheet.binding.autoPrimary.isEnabled = false
                val initial = parseDraft(textDraft)
                if (initial.node == null) {
                    status.text = context.getString(
                        R.string.condition_tree_invalid,
                        initial.error ?: context.getString(R.string.condition_tree_parse_failed)
                    )
                    status.setTextColor(AutomationUi.warnColor(context))
                } else {
                    status.text = context.getString(R.string.condition_tree_valid)
                    status.setTextColor(AutomationUi.okColor(context))
                    sheet.binding.autoPrimary.isEnabled = true
                }
                sheet.refit()
                return
            }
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
            fun removeAt(path: List<Int>): ConditionNode = ConditionTrees.removeAt(root, path)

            fun leafTitle(condition: com.supernova.launcher.data.ContextCondition): String =
                ContextualDockSettings.conditionLabel(context, condition)

            fun indentRow(view: View, depth: Int) {
                val indent = context.dp(18) * depth
                view.setPaddingRelative(
                    view.paddingStart + indent,
                    view.paddingTop,
                    view.paddingEnd,
                    view.paddingBottom
                )
            }

            fun wrapInGroup(path: List<Int>, node: ConditionNode, kind: ConditionNodeKind) {
                root = replaceAt(
                    path,
                    ConditionNode(kind = kind, id = ConditionTrees.newId(), children = listOf(node))
                )
                render()
            }

            fun editLeaf(path: List<Int>, node: ConditionNode) {
                val condition = node.condition ?: return
                val options = mutableListOf<Pair<String, () -> Unit>>()
                options += context.getString(R.string.condition_leaf_edit) to {
                    ContextualDockSettings.pickCondition(
                        context,
                        current = condition,
                        allowRemove = false
                    ) { updated ->
                        root = replaceAt(path, node.copy(condition = updated))
                        render()
                    }
                }
                options += context.getString(R.string.condition_leaf_delays) to {
                    ContextualDockSettings.askDelays(context, condition) { updated ->
                        root = replaceAt(path, node.copy(condition = updated))
                        render()
                    }
                }
                if (isOnlyChildOfNot(root, path)) {
                    options += context.getString(R.string.condition_tree_include_again) to {
                        root = replaceAt(path.dropLast(1), node)
                        render()
                    }
                } else {
                    options += context.getString(R.string.condition_tree_exclude) to {
                        root = replaceAt(path, ConditionTrees.not(node))
                        render()
                    }
                }
                if (advanced) {
                    options += context.getString(R.string.condition_tree_wrap_and) to {
                        wrapInGroup(path, node, ConditionNodeKind.AND)
                    }
                    options += context.getString(R.string.condition_tree_wrap_or) to {
                        wrapInGroup(path, node, ConditionNodeKind.OR)
                    }
                    if (canMoveSibling(root, path)) {
                        options += context.getString(R.string.contextual_dock_move_up) to {
                            root = moveSibling(root, path, -1)
                            render()
                        }
                        options += context.getString(R.string.contextual_dock_move_down) to {
                            root = moveSibling(root, path, 1)
                            render()
                        }
                    }
                }
                options += context.getString(R.string.contextual_dock_remove_condition) to {
                    root = removeAt(path)
                    render()
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(leafTitle(condition))
                    .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                        options[which].second()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            fun pickSavedGroup(path: List<Int>, node: ConditionNode) {
                val candidates = groups.filter { ConditionTrees.canReference(editingGroupId, it.id, groups) }
                if (candidates.isEmpty()) {
                    Toast.makeText(
                        context,
                        if (groups.isEmpty()) R.string.condition_tree_no_groups
                        else R.string.condition_tree_no_available_groups,
                        Toast.LENGTH_SHORT
                    ).show()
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
                val entries = mutableListOf<Pair<String, () -> Unit>>()
                when (node.kind) {
                    ConditionNodeKind.GROUP -> {
                        if (advanced) {
                            entries += context.getString(R.string.condition_tree_detach_group) to {
                                val group = groups.firstOrNull { it.id == node.groupId }
                                if (group == null) {
                                    Toast.makeText(
                                        context,
                                        R.string.condition_tree_missing_group_toast,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    root = replaceAt(path, group.root.copy(id = node.id))
                                    render()
                                }
                            }
                        }
                    }
                    ConditionNodeKind.NOT -> {
                        entries += context.getString(R.string.condition_tree_remove_not) to {
                            val child = node.children.firstOrNull()
                            root = if (child != null) replaceAt(path, child) else removeAt(path)
                            render()
                        }
                    }
                    ConditionNodeKind.AND, ConditionNodeKind.OR -> {
                        val isAll = node.kind == ConditionNodeKind.AND
                        entries += context.getString(
                            if (isAll) R.string.condition_tree_change_to_any
                            else R.string.condition_tree_change_to_all
                        ) to {
                            val kind = if (isAll) ConditionNodeKind.OR else ConditionNodeKind.AND
                            root = replaceAt(path, node.copy(kind = kind))
                            render()
                        }
                        entries += context.getString(R.string.condition_tree_add_condition) to {
                            addLeaf(path, node)
                        }
                        if (advanced) {
                            entries += context.getString(R.string.condition_tree_add_nested_all) to {
                                addGroup(path, node, ConditionNodeKind.AND)
                            }
                            entries += context.getString(R.string.condition_tree_add_nested_any) to {
                                addGroup(path, node, ConditionNodeKind.OR)
                            }
                        }
                        if (groups.isNotEmpty()) {
                            entries += context.getString(R.string.condition_tree_add_saved_group) to {
                                pickSavedGroup(path, node)
                            }
                        }
                    }
                    ConditionNodeKind.LEAF -> Unit
                }
                if (node.kind != ConditionNodeKind.NOT) {
                    if (isOnlyChildOfNot(root, path)) {
                        entries += context.getString(R.string.condition_tree_include_again) to {
                            root = replaceAt(path.dropLast(1), node)
                            render()
                        }
                    } else {
                        entries += context.getString(R.string.condition_tree_exclude) to {
                            root = replaceAt(path, ConditionTrees.not(node))
                            render()
                        }
                    }
                }
                if (advanced) {
                    entries += context.getString(R.string.condition_tree_wrap_and) to {
                        wrapInGroup(path, node, ConditionNodeKind.AND)
                    }
                    entries += context.getString(R.string.condition_tree_wrap_or) to {
                        wrapInGroup(path, node, ConditionNodeKind.OR)
                    }
                    if (canMoveSibling(root, path)) {
                        entries += context.getString(R.string.contextual_dock_move_up) to {
                            root = moveSibling(root, path, -1)
                            render()
                        }
                        entries += context.getString(R.string.contextual_dock_move_down) to {
                            root = moveSibling(root, path, 1)
                            render()
                        }
                    }
                }
                if (path.isNotEmpty()) {
                    entries += context.getString(R.string.condition_tree_remove_group) to {
                        root = removeAt(path)
                        render()
                    }
                }
                val title = when (node.kind) {
                    ConditionNodeKind.GROUP -> {
                        val group = groups.firstOrNull { it.id == node.groupId }
                        group?.name?.ifBlank { context.getString(R.string.condition_group_unnamed) }
                            ?: context.getString(R.string.condition_tree_missing_group, node.groupId.take(8))
                    }
                    ConditionNodeKind.NOT -> context.getString(R.string.condition_tree_not)
                    else -> context.getString(R.string.condition_tree_edit_group)
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(title)
                    .setItems(entries.map { it.first }.toTypedArray()) { _, which ->
                        entries[which].second()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }

            fun renderNode(node: ConditionNode, path: List<Int>, depth: Int) {
                if (node.kind == ConditionNodeKind.LEAF) {
                    val condition = node.condition
                    val row = sheet.conditionRow(
                        title = condition?.let(::leafTitle)
                            ?: context.getString(R.string.automation_tree_empty_leaf),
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
                    indentRow(row.root, depth)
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
                    ConditionNodeKind.AND, ConditionNodeKind.OR -> {
                        val count = node.children.size
                        if (count == 0) context.getString(R.string.condition_tree_empty_hint)
                        else context.resources.getQuantityString(
                            R.plurals.condition_tree_children, count, count
                        )
                    }
                    else -> null
                }
                val row = sheet.row(
                    title = title,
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
                indentRow(row.root, depth)
                node.children.forEachIndexed { index, child ->
                    renderNode(child, path + index, depth + 1)
                }
            }

            renderNode(root, emptyList(), 0)
            sheet.addRowButton(context.getString(R.string.condition_tree_add_condition)) {
                addLeaf(emptyList(), root)
            }
            if (groups.isNotEmpty()) {
                sheet.addRowButton(
                    title = context.getString(R.string.condition_tree_add_saved_group),
                    icon = R.drawable.ic_settings_contexts
                ) {
                    pickSavedGroup(emptyList(), root)
                }
            }
            sheet.note(
                context.getString(
                    if (advanced) R.string.condition_tree_help
                    else R.string.condition_tree_help_basic
                )
            )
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

    private fun canMoveSibling(root: ConditionNode, path: List<Int>): Boolean {
        if (path.isEmpty()) return false
        var parent = root
        path.dropLast(1).forEach { index ->
            parent = parent.children.getOrNull(index) ?: return false
        }
        return (parent.kind == ConditionNodeKind.AND || parent.kind == ConditionNodeKind.OR) &&
            parent.children.size > 1
    }

    private fun isOnlyChildOfNot(root: ConditionNode, path: List<Int>): Boolean {
        if (path.isEmpty()) return false
        var parent = root
        path.dropLast(1).forEach { index ->
            parent = parent.children.getOrNull(index) ?: return false
        }
        return parent.kind == ConditionNodeKind.NOT && parent.children.size == 1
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
            askName(context, "") { typed ->
                val id = UUID.randomUUID().toString()
                val initial = ConditionNode(kind = ConditionNodeKind.AND, id = "root")
                val all = AutomationStore.conditionGroups(context)
                val name = uniqueGroupName(typed, all, excludingId = null)
                if (name != typed) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.condition_group_name_taken, name),
                        Toast.LENGTH_SHORT
                    ).show()
                }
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
                askName(context, group.name) { typed ->
                    val name = uniqueGroupName(typed, groups, excludingId = group.id)
                    if (name != typed) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.condition_group_name_taken, name),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    val renamed = group.copy(name = name)
                    save(context, groups.map { if (it.id == group.id) renamed else it })
                    onChanged()
                    editGroup(context, renamed, onChanged)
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
        return CopyNames.unique(
            context.getString(R.string.condition_group_copy_name, base),
            groups.map { it.name }
        )
    }

    private fun uniqueGroupName(
        desired: String,
        groups: List<ConditionGroup>,
        excludingId: String?
    ): String {
        val taken = groups.filter { it.id != excludingId }.map { it.name.trim() }
        val clean = desired.trim()
        if (taken.none { it.equals(clean, ignoreCase = true) }) return clean
        var n = 2
        while (taken.any { it.equals("$clean $n", ignoreCase = true) }) n++
        return "$clean $n"
    }
}
