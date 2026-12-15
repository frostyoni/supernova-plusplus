@file:Suppress(
    "LongMethod", "MagicNumber", "MaxLineLength", "ReturnCount",
    "CyclomaticComplexMethod", "TooManyFunctions", "NestedBlockDepth"
)

package com.supernova.launcher.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.LauncherActivity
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
import com.supernova.launcher.ui.DialogField
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp

// Structured macro builder: token list as a sheet, macro editor as a sheet,
// and bounded action/target/condition pickers. No free-form scripting.
object MacroSettings {

    fun show(
        context: Context,
        viewModel: LauncherViewModel,
        onChanged: () -> Unit = {}
    ) {
        val macros = AutomationMacros.list(context)
        val sheet = AutomationUi.sheet(
            context,
            R.string.automation_macros,
            context.getString(R.string.automation_macros_summary)
        )
        if (macros.isEmpty()) {
            sheet.note(context.getString(R.string.macro_none))
        } else {
            sheet.section(R.string.macro_list_section)
            macros.forEach { macro ->
                val title = AutomationGuides.macroTitle(macro)
                val subtitle = if (macro.steps.isEmpty()) {
                    context.getString(R.string.macro_detail_empty)
                } else {
                    val shown = macro.steps.take(3).joinToString(" → ") { stepLabel(context, viewModel, it) }
                    if (macro.steps.size > 3) "$shown → …" else shown
                }
                sheet.row(
                    title = title,
                    subtitle = subtitle,
                    icon = R.drawable.ic_menu_edit,
                    iconColor = AutomationUi.mutedColor(context),
                    value = context.resources.getQuantityString(
                        R.plurals.macro_steps_count, macro.steps.size, macro.steps.size
                    ),
                    onClick = {
                        sheet.dialog.dismiss()
                        editMacro(context, viewModel, macro, onChanged)
                    }
                )
            }
        }
        sheet.addRowButton(context.getString(R.string.macro_new)) {
            sheet.dialog.dismiss()
            askTokenAndName(context, null) { created ->
                save(context, macros + created)
                onChanged()
                editMacro(context, viewModel, created, onChanged)
            }
        }
        sheet.row(
            title = context.getString(R.string.guides_macro_entry),
            subtitle = context.getString(R.string.guides_macro_entry_subtitle),
            icon = R.drawable.ic_settings_labs,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                AutomationGuides.showMacroWizard(context, viewModel, onChanged)
            }
        )
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    internal fun runMacroNow(context: Context, macro: AutomationMacro) {
        if (macro.steps.isEmpty()) {
            Toast.makeText(context, R.string.macro_detail_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(context, LauncherActivity::class.java)
            .putExtra(LauncherActivity.EXTRA_RUN_MACRO_ID, macro.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onSuccess { (context as? Activity)?.finish() }
            .onFailure {
                Toast.makeText(context, R.string.macro_run_failed, Toast.LENGTH_SHORT).show()
            }
    }

    internal fun editMacro(
        context: Context,
        viewModel: LauncherViewModel,
        macro: AutomationMacro,
        onChanged: () -> Unit = {}
    ) {
        var current = AutomationMacros.list(context).firstOrNull { it.id == macro.id } ?: macro
        var sheet = AutomationUi.sheetText(
            context,
            AutomationGuides.macroTitle(current),
            context.getString(R.string.macro_run_hint, current.token)
        )

        fun render() {
            sheet.clear()
            sheet.setTitle(AutomationGuides.macroTitle(current))
            sheet.setSubtitle(context.getString(R.string.macro_run_hint, current.token))
            sheet.row(
                title = context.getString(R.string.macro_run_now),
                subtitle = context.getString(R.string.macro_run_now_subtitle, current.token),
                icon = R.drawable.ic_media_play,
                iconColor = AutomationUi.okColor(context),
                end = null,
                onClick = {
                    sheet.dialog.dismiss()
                    runMacroNow(context, current)
                }
            )
            sheet.row(
                title = context.getString(R.string.macro_rename),
                subtitle = "!${current.token}",
                icon = R.drawable.ic_menu_edit,
                iconColor = AutomationUi.mutedColor(context),
                onClick = {
                    askTokenAndName(context, current) { updated ->
                        replace(context, updated)
                        current = updated
                        onChanged()
                        render()
                    }
                }
            )
            sheet.section(R.string.macro_edit_step)
            if (current.steps.isEmpty()) {
                sheet.note(context.getString(R.string.macro_detail_empty))
            }
            current.steps.forEachIndexed { index, step ->
                val condition = step.onlyIf?.let { cond ->
                    context.getString(R.string.macro_condition_label, conditionText(context, viewModel, cond))
                } ?: context.getString(R.string.macro_always)
                sheet.row(
                    title = "${index + 1}. ${stepLabel(context, viewModel, step)}",
                    subtitle = condition,
                    icon = R.drawable.ic_menu_edit,
                    iconColor = AutomationUi.mutedColor(context),
                    onClick = {
                        editStep(context, viewModel, current, index) { updated ->
                            current = updated
                            onChanged()
                            render()
                        }
                    }
                )
            }
            if (current.steps.dropLast(1).any { it.action == MacroActionKind.LAUNCH_APP }) {
                sheet.note(context.getString(R.string.macro_launch_order_warning))
            }
            sheet.addRowButton(context.getString(R.string.macro_add_step)) {
                addStep(context, viewModel, current) { step ->
                    val updated = current.copy(steps = current.steps + step)
                    replace(context, updated)
                    current = updated
                    onChanged()
                    render()
                }
            }
            sheet.addRowButton(
                title = context.getString(R.string.macro_delete),
                icon = R.drawable.ic_menu_remove,
                onClick = {
                    MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.macro_delete_confirm_title)
                        .setMessage(context.getString(R.string.macro_delete_confirm_message, AutomationGuides.macroTitle(current)))
                        .setPositiveButton(R.string.macro_delete) { _, _ ->
                            AutomationMacros.save(
                                context,
                                AutomationMacros.list(context).filterNot { it.id == current.id }
                            )
                            onChanged()
                            sheet.dialog.dismiss()
                            Toast.makeText(context, R.string.macro_deleted, Toast.LENGTH_SHORT).show()
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
            )
        }
        render()
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun editStep(
        context: Context,
        viewModel: LauncherViewModel,
        current: AutomationMacro,
        index: Int,
        then: (AutomationMacro) -> Unit
    ) {
        val step = current.steps.getOrNull(index) ?: return
        val entries = mutableListOf<Pair<String, () -> Unit>>()
        if (index > 0) {
            entries += context.getString(R.string.macro_move_step_up) to {
                val updated = AutomationMacros.moveStep(current, index, -1)
                replace(context, updated)
                then(updated)
            }
        }
        if (index < current.steps.lastIndex) {
            entries += context.getString(R.string.macro_move_step_down) to {
                val updated = AutomationMacros.moveStep(current, index, 1)
                replace(context, updated)
                then(updated)
            }
        }
        entries += context.getString(R.string.macro_replace_step) to {
            addStep(context, viewModel, current) { replacement ->
                val steps = current.steps.toMutableList()
                steps[index] = replacement
                val updated = current.copy(steps = steps)
                replace(context, updated)
                then(updated)
            }
        }
        entries += context.getString(R.string.macro_edit_condition) to {
            pickCondition(context, viewModel) { condition ->
                val steps = current.steps.toMutableList()
                steps[index] = step.copy(onlyIf = condition)
                val updated = current.copy(steps = steps)
                replace(context, updated)
                then(updated)
            }
        }
        entries += context.getString(R.string.macro_remove_step) to {
            val updated = current.copy(steps = current.steps.filterIndexed { i, _ -> i != index })
            replace(context, updated)
            then(updated)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(stepLabel(context, viewModel, step))
            .setItems(entries.map { it.first }.toTypedArray()) { _, which -> entries[which].second() }
            .setNegativeButton(R.string.cancel, null)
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
        val help = TextView(context).apply {
            setText(R.string.macro_token_help)
            textSize = 12f
            setPadding(context.dp(24), context.dp(6), context.dp(24), 0)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(DialogField.wrap(token))
            addView(DialogField.wrap(name))
            addView(help)
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(if (existing == null) R.string.macro_new else R.string.macro_rename)
            .setView(column)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        // Validate before dismissing so an invalid/duplicate token keeps the
        // typed text in place for a quick correction.
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val raw = token.text?.toString().orEmpty().trim().removePrefix("!").lowercase()
                val valid = AutomationMacros.tokenIsValid(raw)
                val duplicate = AutomationMacros.list(context).any {
                    it.token.equals(raw, ignoreCase = true) && it.id != existing?.id
                }
                when {
                    !valid -> Toast.makeText(context, R.string.macro_token_invalid, Toast.LENGTH_SHORT).show()
                    duplicate -> Toast.makeText(context, R.string.macro_token_duplicate, Toast.LENGTH_SHORT).show()
                    else -> {
                        val display = name.text?.toString().orEmpty().trim()
                        val next = existing?.copy(token = raw, name = display)
                            ?: AutomationMacros.newMacro(raw, display, emptyList())
                        dialog.dismiss()
                        then(next)
                    }
                }
            }
        }
        dialog.show()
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
                if (apps.isEmpty()) {
                    Toast.makeText(context, R.string.guides_no_apps, Toast.LENGTH_SHORT).show()
                    return
                }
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
                    setSingleLine()
                }
                val dialog = MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_page)
                    .setView(DialogField.wrap(input))
                    .setPositiveButton(R.string.save, null)
                    .setNegativeButton(R.string.cancel, null)
                    .create()
                dialog.setOnShowListener {
                    dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                        val n = input.text?.toString()?.trim()?.toIntOrNull()
                        if (n != null && n in 1..pages) {
                            dialog.dismiss()
                            then("", n)
                        } else {
                            Toast.makeText(context, R.string.macro_page_invalid, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                dialog.show()
            }
            MacroActionKind.NAVIGATE_WIDGET -> {
                val items = viewModel.state.value.model.items.filter {
                    it.itemType == ItemType.WIDGET && it.container == ContainerType.WORKSPACE
                }
                if (items.isEmpty()) {
                    Toast.makeText(context, R.string.macro_no_widgets, Toast.LENGTH_SHORT).show()
                    return
                }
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
                if (folders.isEmpty()) {
                    Toast.makeText(context, R.string.guides_no_folders, Toast.LENGTH_SHORT).show()
                    return
                }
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
                    setSingleLine()
                }
                val dialog = MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.macro_target_wait)
                    .setView(DialogField.wrap(input))
                    .setPositiveButton(R.string.save, null)
                    .setNegativeButton(R.string.cancel, null)
                    .create()
                dialog.setOnShowListener {
                    dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                        val seconds = input.text?.toString()?.trim()?.toIntOrNull()
                        if (seconds != null && seconds in 0..30) {
                            dialog.dismiss()
                            then("", seconds)
                        } else {
                            Toast.makeText(context, R.string.macro_wait_invalid, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                dialog.show()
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
                        Toast.makeText(context, R.string.scene_none, Toast.LENGTH_SHORT).show()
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

    private fun conditionText(context: Context, viewModel: LauncherViewModel, cond: MacroCondition): String {
        val base = context.getString(conditionLabel(cond.kind))
        if (cond.kind != MacroConditionKind.SCENE_ACTIVE) return base
        val scene = viewModel.scenes.value.firstOrNull { it.id == cond.value }?.name ?: cond.value
        return if (scene.isBlank()) base else "$base: $scene"
    }

    internal fun stepLabel(context: Context, viewModel: LauncherViewModel, step: MacroStep): String {
        val target = when (step.action) {
            MacroActionKind.APPLY_SCENE -> viewModel.scenes.value.firstOrNull { it.id == step.target }?.name ?: step.target
            MacroActionKind.LAUNCH_APP -> viewModel.visibleApps().firstOrNull {
                "${it.packageName}/${it.className}" == step.target || it.packageName == step.target
            }?.label?.takeIf { it.isNotBlank() }
                ?: step.target.substringAfterLast('/').ifBlank { step.target }.substringAfterLast('.')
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
