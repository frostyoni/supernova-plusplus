@file:Suppress(
    "LongMethod", "MagicNumber", "MaxLineLength", "ReturnCount",
    "CyclomaticComplexMethod", "TooManyFunctions"
)

package com.supernova.launcher.ui.settings

import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationMacro
import com.supernova.launcher.automation.AutomationMacros
import com.supernova.launcher.automation.MacroActionKind
import com.supernova.launcher.automation.MacroCondition
import com.supernova.launcher.automation.MacroConditionKind
import com.supernova.launcher.automation.MacroStep
import com.supernova.launcher.data.ContainerType
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.WidgetStacks
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp

// Structured macro builder. No free-form scripting: every step is one of the
// bounded actions and optional one-condition gate; targets are chosen from
// real scenes, apps, folders and widgets.
object MacroSettings {

    private val RESERVED = setOf(
        "a", "apps", "f", "fol", "folder", "folders", "c", "con", "contact", "contacts",
        "s", "shortcut", "shortcuts", "card", "cards", "calc", "calculator",
        "settings", "scene", "scenes", "p", "page", "w", "widget"
    )

    fun show(context: Context, viewModel: LauncherViewModel) {
        val macros = AutomationMacros.list(context)
        if (macros.isEmpty()) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.automation_macros)
                .setMessage(R.string.macro_none)
                .setPositiveButton(R.string.macro_new) { _, _ ->
                    askTokenAndName(context, null) { created ->
                        save(context, macros + created)
                        editMacro(context, viewModel, created)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        val labels = macros.map { "!${it.token} — ${it.name.ifBlank { it.token }}" }.toMutableList()
        labels += context.getString(R.string.macro_new)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.automation_macros)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == macros.size) {
                    askTokenAndName(context, null) { created ->
                        save(context, macros + created)
                        editMacro(context, viewModel, created)
                    }
                } else {
                    editMacro(context, viewModel, macros[which])
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun editMacro(context: Context, viewModel: LauncherViewModel, macro: AutomationMacro) {
        val current = AutomationMacros.list(context).firstOrNull { it.id == macro.id } ?: macro
        val entries = mutableListOf<Pair<String, () -> Unit>>()
        entries += context.getString(R.string.macro_rename) + ": !${current.token}" to {
            askTokenAndName(context, current) { updated ->
                save(context, AutomationMacros.list(context).map { if (it.id == current.id) updated else it })
                editMacro(context, viewModel, updated)
            }
        }
        entries += context.getString(R.string.macro_add_step) to {
            addStep(context, viewModel, current) { step ->
                val updated = current.copy(steps = current.steps + step)
                replace(context, updated)
                editMacro(context, viewModel, updated)
            }
        }
        current.steps.forEachIndexed { index, step ->
            entries += "${index + 1}. ${stepLabel(context, viewModel, step)}" to {
                val stepEntries = listOf<Pair<String, () -> Unit>>(
                    context.getString(R.string.macro_replace_step) to {
                        addStep(context, viewModel, current) { replacement ->
                            val steps = current.steps.toMutableList()
                            steps[index] = replacement
                            val updated = current.copy(steps = steps)
                            replace(context, updated)
                            editMacro(context, viewModel, updated)
                        }
                    },
                    context.getString(R.string.macro_edit_condition) to {
                        pickCondition(context, viewModel) { condition ->
                            val steps = current.steps.toMutableList()
                            steps[index] = step.copy(onlyIf = condition)
                            val updated = current.copy(steps = steps)
                            replace(context, updated)
                            editMacro(context, viewModel, updated)
                        }
                    },
                    context.getString(R.string.macro_remove_step) to {
                        val updated = current.copy(steps = current.steps.filterIndexed { i, _ -> i != index })
                        replace(context, updated)
                        editMacro(context, viewModel, updated)
                    }
                )
                MaterialAlertDialogBuilder(context)
                    .setTitle(stepLabel(context, viewModel, step))
                    .setItems(stepEntries.map { it.first }.toTypedArray()) { _, which -> stepEntries[which].second() }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }
        entries += context.getString(R.string.macro_delete) to {
            AutomationMacros.save(context, AutomationMacros.list(context).filterNot { it.id == current.id })
            Toast.makeText(context, R.string.macro_deleted, Toast.LENGTH_SHORT).show()
        }
        MaterialAlertDialogBuilder(context)
            .setTitle("!${current.token}")
            .setItems(entries.map { it.first }.toTypedArray()) { _, which -> entries[which].second() }
            .setNegativeButton(R.string.ok, null)
            .show()
    }

    private fun replace(context: Context, macro: AutomationMacro) {
        save(context, AutomationMacros.list(context).map { if (it.id == macro.id) macro else it })
    }

    private fun save(context: Context, macros: List<AutomationMacro>) {
        AutomationMacros.save(context, macros)
    }

    private fun askTokenAndName(
        context: Context,
        existing: AutomationMacro?,
        then: (AutomationMacro) -> Unit
    ) {
        val token = EditText(context).apply {
            setSingleLine()
            setText(existing?.token.orEmpty())
            hint = context.getString(R.string.macro_token_hint)
        }
        val name = EditText(context).apply {
            setSingleLine()
            setText(existing?.name.orEmpty())
            hint = context.getString(R.string.macro_name_hint)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
            addView(token, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(TextView(context).apply {
                setText(R.string.macro_token_help)
                textSize = 12f
                setPadding(0, context.dp(6), 0, 0)
            })
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(if (existing == null) R.string.macro_new else R.string.macro_rename)
            .setView(column)
            .setPositiveButton(R.string.save) { _, _ ->
                val raw = token.text?.toString().orEmpty().trim().removePrefix("!").lowercase()
                val valid = raw.matches(Regex("[a-z0-9_-]{1,24}"))
                val duplicate = AutomationMacros.list(context).any {
                    it.token.equals(raw, ignoreCase = true) && it.id != existing?.id
                }
                when {
                    !valid || raw in RESERVED -> Toast.makeText(context, R.string.macro_token_invalid, Toast.LENGTH_SHORT).show()
                    duplicate -> Toast.makeText(context, R.string.macro_token_duplicate, Toast.LENGTH_SHORT).show()
                    else -> {
                        val display = name.text?.toString().orEmpty().trim()
                        val next = existing?.copy(token = raw, name = display)
                            ?: AutomationMacros.newMacro(raw, display, emptyList())
                        then(next)
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun addStep(context: Context, viewModel: LauncherViewModel, macro: AutomationMacro, then: (MacroStep) -> Unit) {
        val actions = MacroActionKind.entries
        val labels = actions.map { context.getString(actionLabel(it)) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.macro_pick_action)
            .setItems(labels) { _, which ->
                val action = actions[which]
                pickTarget(context, viewModel, action, macro.id) { target, number ->
                    pickCondition(context, viewModel) { condition ->
                        then(MacroStep(action = action, target = target, number = number, onlyIf = condition))
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickTarget(
        context: Context,
        viewModel: LauncherViewModel,
        action: MacroActionKind,
        macroId: String?,
        then: (String, Int?) -> Unit
    ) {
        when (action) {
            MacroActionKind.RELEASE_MANUAL_OVERRIDE -> then("", null)
            MacroActionKind.APPLY_SCENE -> {
                val scenes = viewModel.scenes.value
                if (scenes.isEmpty()) {
                    Toast.makeText(context, R.string.scene_none, Toast.LENGTH_SHORT).show()
                    return
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_scene)
                    .setItems(scenes.map { it.name }.toTypedArray()) { _, which -> then(scenes[which].id, null) }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            MacroActionKind.LAUNCH_APP -> {
                val apps = viewModel.visibleApps()
                if (apps.isEmpty()) return
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_app)
                    .setItems(apps.map { it.label }.toTypedArray()) { _, which ->
                        val app = apps[which]
                        then("${app.packageName}/${app.className}", null)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            MacroActionKind.SHOW_POPUP_WIDGET -> {
                val items = viewModel.state.value.model.items.filter { it.popupWidget != null }
                if (items.isEmpty()) {
                    Toast.makeText(context, R.string.macro_no_popup_widgets, Toast.LENGTH_SHORT).show()
                    return
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_popup_widget)
                    .setItems(items.map { it.label.ifBlank { it.id } }.toTypedArray()) { _, which ->
                        then(items[which].id, null)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            MacroActionKind.SELECT_WIDGET_STACK_MEMBER -> {
                val items = viewModel.state.value.model.items.filter { it.widgetStack.isNotEmpty() }
                if (items.isEmpty()) {
                    Toast.makeText(context, R.string.macro_no_stacks, Toast.LENGTH_SHORT).show()
                    return
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_stack)
                    .setItems(items.map { it.label.ifBlank { it.id } }.toTypedArray()) { _, which ->
                        val item = items[which]
                        val members = WidgetStacks.order(item)
                        MaterialAlertDialogBuilder(context)
                            .setTitle(R.string.macro_target_stack_member)
                            .setItems(members.mapIndexed { index, member ->
                                "${index + 1}. ${member.provider.substringBefore('/').ifBlank { member.appWidgetId?.toString() ?: "Widget" }}"
                            }.toTypedArray()) { _, memberWhich -> then(item.id, memberWhich) }
                            .setNegativeButton(R.string.cancel, null)
                            .show()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            MacroActionKind.NAVIGATE_PAGE -> {
                val pages = viewModel.state.value.model.pageCount.coerceAtLeast(1)
                val input = EditText(context).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    hint = context.getString(R.string.macro_page_hint, pages)
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_page)
                    .setView(input)
                    .setPositiveButton(R.string.save) { _, _ ->
                        val n = input.text?.toString()?.toIntOrNull()
                        if (n != null && n in 1..pages) then("", n) else Toast.makeText(
                            context, R.string.macro_page_invalid, Toast.LENGTH_SHORT
                        ).show()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            MacroActionKind.NAVIGATE_WIDGET -> {
                val items = viewModel.state.value.model.items.filter {
                    it.itemType == ItemType.WIDGET && it.container == ContainerType.WORKSPACE
                }
                if (items.isEmpty()) return
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_widget)
                    .setItems(items.map { it.label.ifBlank { it.id } }.toTypedArray()) { _, which ->
                        then(items[which].id, null)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            MacroActionKind.OPEN_FOLDER -> {
                val folders = viewModel.state.value.model.items.filter { it.itemType == ItemType.FOLDER }
                if (folders.isEmpty()) return
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_folder)
                    .setItems(folders.map { it.label.ifBlank { it.id } }.toTypedArray()) { _, which ->
                        then(folders[which].id, null)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            MacroActionKind.WAIT -> {
                val input = EditText(context).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    hint = context.getString(R.string.macro_wait_hint)
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_wait)
                    .setView(input)
                    .setPositiveButton(R.string.save) { _, _ ->
                        val seconds = (input.text?.toString()?.toIntOrNull() ?: 0).coerceIn(0, 30)
                        then("", seconds)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            MacroActionKind.RUN_MACRO -> {
                val others = AutomationMacros.list(context).filter { it.id != macroId }
                if (others.isEmpty()) {
                    Toast.makeText(context, R.string.macro_no_others, Toast.LENGTH_SHORT).show()
                    return
                }
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_macro)
                    .setItems(others.map { "!${it.token}" }.toTypedArray()) { _, which ->
                        then(others[which].id, null)
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun pickCondition(
        context: Context,
        viewModel: LauncherViewModel,
        then: (MacroCondition?) -> Unit
    ) {
        val kinds = listOf<MacroConditionKind?>(null) + MacroConditionKind.entries
        val labels = kinds.map {
            if (it == null) context.getString(R.string.macro_condition_none)
            else context.getString(conditionLabel(it))
        }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.macro_pick_condition)
            .setItems(labels) { _, which ->
                val kind = kinds[which] ?: run { then(null); return@setItems }
                if (kind == MacroConditionKind.SCENE_ACTIVE) {
                    val scenes = viewModel.scenes.value
                    if (scenes.isEmpty()) {
                        then(MacroCondition(kind, ""))
                        return@setItems
                    }
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.macro_condition_scene)
                        .setItems(scenes.map { it.name }.toTypedArray()) { _, sceneWhich ->
                            then(MacroCondition(kind, scenes[sceneWhich].id))
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                } else {
                    then(MacroCondition(kind))
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun stepLabel(context: Context, viewModel: LauncherViewModel, step: MacroStep): String {
        val target = when (step.action) {
            MacroActionKind.APPLY_SCENE -> viewModel.scenes.value.firstOrNull { it.id == step.target }?.name ?: step.target
            MacroActionKind.LAUNCH_APP -> step.target.substringAfterLast('/').ifBlank { step.target }.substringAfterLast('.')
            MacroActionKind.NAVIGATE_WIDGET, MacroActionKind.OPEN_FOLDER, MacroActionKind.SHOW_POPUP_WIDGET ->
                viewModel.state.value.model.items.firstOrNull { it.id == step.target }?.label ?: step.target
            MacroActionKind.SELECT_WIDGET_STACK_MEMBER -> {
                val label = viewModel.state.value.model.items.firstOrNull { it.id == step.target }?.label ?: step.target
                val member = step.number?.let { (it + 1).toString() } ?: "?"
                "$label #$member"
            }
            MacroActionKind.WAIT -> "${step.number ?: 0}s"
            MacroActionKind.NAVIGATE_PAGE -> "${step.number ?: "?"}"
            MacroActionKind.RUN_MACRO -> AutomationMacros.list(context).firstOrNull { it.id == step.target }?.let { "!${it.token}" } ?: step.target
            MacroActionKind.RELEASE_MANUAL_OVERRIDE -> ""
        }
        val base = context.getString(actionLabel(step.action))
        val condition = step.onlyIf?.let { cond ->
            " [" + context.getString(conditionLabel(cond.kind)) + "]"
        }.orEmpty()
        return if (target.isBlank()) "$base$condition" else "$base: $target$condition"
    }

    @StringRes
    private fun actionLabel(action: MacroActionKind): Int = when (action) {
        MacroActionKind.APPLY_SCENE -> R.string.macro_action_scene
        MacroActionKind.RELEASE_MANUAL_OVERRIDE -> R.string.macro_action_release
        MacroActionKind.LAUNCH_APP -> R.string.macro_action_launch
        MacroActionKind.SHOW_POPUP_WIDGET -> R.string.macro_action_popup
        MacroActionKind.SELECT_WIDGET_STACK_MEMBER -> R.string.macro_action_stack
        MacroActionKind.NAVIGATE_PAGE -> R.string.macro_action_page
        MacroActionKind.NAVIGATE_WIDGET -> R.string.macro_action_widget
        MacroActionKind.OPEN_FOLDER -> R.string.macro_action_folder
        MacroActionKind.WAIT -> R.string.macro_action_wait
        MacroActionKind.RUN_MACRO -> R.string.macro_action_run_macro
    }

    @StringRes
    private fun conditionLabel(kind: MacroConditionKind): Int = when (kind) {
        MacroConditionKind.CHARGING_ANY -> R.string.macro_cond_charging
        MacroConditionKind.NOT_CHARGING -> R.string.macro_cond_not_charging
        MacroConditionKind.BLUETOOTH_AUDIO -> R.string.macro_cond_bluetooth
        MacroConditionKind.WIRED_HEADPHONES -> R.string.macro_cond_wired
        MacroConditionKind.MEDIA_PLAYING -> R.string.macro_cond_media
        MacroConditionKind.SCENE_ACTIVE -> R.string.macro_cond_scene
        MacroConditionKind.MANUAL_OVERRIDE -> R.string.macro_cond_manual_override
    }
}
