@file:Suppress(
    "LongMethod", "MagicNumber", "MaxLineLength", "ReturnCount",
    "CyclomaticComplexMethod", "TooManyFunctions", "LargeClass", "LongParameterList"
)

package com.supernova.launcher.ui.settings

import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.AppFormat
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationMacro
import com.supernova.launcher.automation.AutomationMacros
import com.supernova.launcher.automation.MacroActionKind
import com.supernova.launcher.automation.MacroStep
import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ConditionNodeKind
import com.supernova.launcher.data.ConditionTrees
import com.supernova.launcher.data.ContextCondition
import com.supernova.launcher.data.ContextRule
import com.supernova.launcher.data.ContextTrigger
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.Scene
import com.supernova.launcher.ui.DialogField
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp
import java.util.Calendar
import java.util.UUID

// Human-first guided setup for the automation features. Wizards only write
// the same Scene / ContextRule / AutomationMacro records the full editors
// use; power users can keep editing everything there afterwards.
object AutomationGuides {

    fun showHub(
        context: Context,
        viewModel: LauncherViewModel,
        onChanged: () -> Unit = {},
        actions: SettingsCatalogue.Actions? = null
    ) {
        val sheet = AutomationUi.sheet(
            context,
            R.string.guides_title,
            context.getString(R.string.guides_subtitle)
        )
        sheet.section(R.string.guides_section_start)
        sheet.row(
            title = context.getString(R.string.guides_scene_title),
            subtitle = context.getString(R.string.guides_scene_subtitle),
            icon = R.drawable.ic_settings_scenes,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                showSceneWizard(context, viewModel, onChanged)
            }
        )
        sheet.row(
            title = context.getString(R.string.guides_context_title),
            subtitle = context.getString(R.string.guides_context_subtitle),
            icon = R.drawable.ic_settings_contexts,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                showContextWizard(context, viewModel, onChanged, actions)
            }
        )
        sheet.row(
            title = context.getString(R.string.guides_macro_title),
            subtitle = context.getString(R.string.guides_macro_subtitle),
            icon = R.drawable.ic_menu_edit,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                showMacroWizard(context, viewModel, onChanged)
            }
        )
        sheet.section(R.string.guides_section_learn)
        sheet.row(
            title = context.getString(R.string.guides_how_title),
            subtitle = context.getString(R.string.guides_how_subtitle),
            icon = R.drawable.ic_menu_info,
            iconColor = AutomationUi.mutedColor(context),
            onClick = {
                sheet.dialog.dismiss()
                showHowItWorks(context)
            }
        )
        sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun showHowItWorks(context: Context) {
        val sheet = AutomationUi.sheet(context, R.string.guides_how_title)
        sheet.section(R.string.guides_how_scenes_title)
        sheet.note(context.getString(R.string.guides_how_scenes_body))
        sheet.section(R.string.guides_how_contexts_title)
        sheet.note(context.getString(R.string.guides_how_contexts_body))
        sheet.section(R.string.guides_how_shortcuts_title)
        sheet.note(context.getString(R.string.guides_how_shortcuts_body))
        sheet.note(context.getString(R.string.guides_how_background_note))
        sheet.primaryButton(R.string.guides_done) { sheet.dialog.dismiss() }
        sheet.show()
    }

    // ---- Scene wizard ------------------------------------------------------

    private sealed interface SceneTrigger {
        data class Schedule(val minute: Int, val weekdays: Boolean) : SceneTrigger
        data class Charging(val condition: ChargingCondition) : SceneTrigger
        data class Condition(val condition: ContextCondition) : SceneTrigger
        object Manual : SceneTrigger
    }

    private fun applySceneTrigger(scene: Scene, trigger: SceneTrigger): Scene {
        val now = System.currentTimeMillis()
        return when (trigger) {
            is SceneTrigger.Schedule -> scene.copy(
                triggerMinute = trigger.minute,
                days = if (trigger.weekdays) setOf(1, 2, 3, 4, 5) else emptySet(),
                updatedAt = now
            )
            is SceneTrigger.Charging -> scene.copy(charging = trigger.condition, updatedAt = now)
            is SceneTrigger.Condition -> {
                val tree = scene.activationTree
                val leaf = ConditionTrees.leaf(trigger.condition)
                val nextTree = when {
                    tree == null -> null
                    tree.kind == ConditionNodeKind.AND || tree.kind == ConditionNodeKind.OR ->
                        tree.copy(children = tree.children + leaf)
                    else -> ConditionTrees.allOf(listOf(tree, leaf))
                }
                scene.copy(
                    conditions = scene.conditions + trigger.condition,
                    activationTree = nextTree,
                    updatedAt = now
                )
            }
            SceneTrigger.Manual -> scene
        }
    }

    private fun sceneTriggerSummary(context: Context, trigger: SceneTrigger): String = when (trigger) {
        is SceneTrigger.Schedule -> context.getString(
            if (trigger.weekdays) R.string.guides_trigger_weekdays_at else R.string.guides_trigger_every_day_at,
            timeLabel(context, trigger.minute)
        )
        is SceneTrigger.Charging -> context.getString(
            when (trigger.condition) {
                ChargingCondition.CHARGING -> R.string.guides_trigger_charging
                ChargingCondition.FULL -> R.string.guides_trigger_full
                ChargingCondition.NOT_CHARGING -> R.string.guides_trigger_unplugged
            }
        )
        is SceneTrigger.Condition -> ContextualDockSettings.conditionLabel(context, trigger.condition)
        SceneTrigger.Manual -> context.getString(R.string.guides_trigger_manual)
    }

    fun showSceneWizard(
        context: Context,
        viewModel: LauncherViewModel,
        onChanged: () -> Unit = {}
    ) {
        val sheet = AutomationUi.sheet(context, R.string.guides_scene_title)
        var chosenExisting: Scene? = null
        var captureNew = false
        var renderSource: () -> Unit = {}
        var renderTrigger: () -> Unit = {}
        var renderDone: (Scene, SceneTrigger) -> Unit = { _, _ -> }

        fun saveScene(updated: Scene) {
            val list = viewModel.scenes.value
            val next = if (list.any { it.id == updated.id }) {
                list.map { if (it.id == updated.id) updated else it }
            } else {
                list + updated
            }
            viewModel.saveScenes(next)
            onChanged()
        }

        fun finishTrigger(trigger: SceneTrigger) {
            if (captureNew) {
                askText(
                    context = context,
                    titleRes = R.string.guides_scene_name_title,
                    messageRes = R.string.guides_scene_name_message,
                    hintRes = R.string.guides_name_hint,
                    initial = defaultSceneName(context, trigger),
                    blankRes = R.string.scene_name_required
                ) { name ->
                    viewModel.createScene(name) { scene ->
                        val updated = applySceneTrigger(scene, trigger)
                        if (updated != scene) saveScene(updated)
                        else onChanged()
                        renderDone(updated, trigger)
                    }
                }
                return
            }
            val scene = chosenExisting ?: return
            val updated = applySceneTrigger(scene, trigger)
            if (updated != scene) saveScene(updated)
            else onChanged()
            renderDone(updated, trigger)
        }

        renderDone = { scene, trigger ->
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_scene_done_title))
            sheet.setSubtitle(context.getString(R.string.guides_scene_done_subtitle))
            sheet.row(
                title = scene.name,
                subtitle = sceneTriggerSummary(context, trigger),
                icon = R.drawable.ic_check,
                iconColor = AutomationUi.okColor(context),
                value = context.getString(R.string.guides_scene_value),
                valueColor = AutomationUi.okColor(context),
                end = null
            )
            sheet.row(
                title = context.getString(R.string.guides_scene_preview),
                subtitle = context.getString(R.string.guides_scene_preview_subtitle),
                icon = R.drawable.ic_media_play,
                iconColor = AutomationUi.mutedColor(context),
                end = null,
                onClick = {
                    sheet.dialog.dismiss()
                    SceneSettings.startSceneTrial(context, viewModel, scene)
                }
            )
            sheet.row(
                title = context.getString(R.string.guides_scene_edit),
                subtitle = context.getString(R.string.guides_scene_edit_subtitle),
                icon = R.drawable.ic_menu_edit,
                iconColor = AutomationUi.mutedColor(context),
                onClick = {
                    sheet.dialog.dismiss()
                    SceneSettings.showSceneMenu(context, viewModel, scene)
                }
            )
            if (trigger == SceneTrigger.Manual) {
                sheet.note(context.getString(R.string.guides_scene_manual_note))
            } else {
                sheet.note(context.getString(R.string.guides_scene_override_note))
                sheet.note(context.getString(R.string.guides_background_note_short))
            }
            sheet.secondaryButton(R.string.guides_add_another) {
                sheet.dialog.dismiss()
                showSceneWizard(context, viewModel, onChanged)
            }
            sheet.primaryButton(R.string.guides_done) { sheet.dialog.dismiss() }
            sheet.refit()
        }

        renderTrigger = {
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_scene_trigger_title))
            sheet.setSubtitle(context.getString(R.string.guides_scene_trigger_step))
            fun scheduleRow(label: Int, weekdays: Boolean) {
                sheet.row(
                    title = context.getString(label),
                    icon = R.drawable.ic_settings_labs,
                    iconColor = AutomationUi.mutedColor(context),
                    onClick = {
                        val now = Calendar.getInstance()
                        pickTime(context, now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)) { minute ->
                            finishTrigger(SceneTrigger.Schedule(minute, weekdays))
                        }
                    }
                )
            }
            scheduleRow(R.string.guides_scene_trigger_daily, weekdays = false)
            scheduleRow(R.string.guides_scene_trigger_weekdays, weekdays = true)
            sheet.row(
                title = context.getString(R.string.guides_scene_trigger_charging),
                icon = R.drawable.ic_settings_labs,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { finishTrigger(SceneTrigger.Charging(ChargingCondition.CHARGING)) }
            )
            sheet.row(
                title = context.getString(R.string.guides_scene_trigger_full),
                icon = R.drawable.ic_settings_labs,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { finishTrigger(SceneTrigger.Charging(ChargingCondition.FULL)) }
            )
            sheet.row(
                title = context.getString(R.string.guides_scene_trigger_unplugged),
                icon = R.drawable.ic_settings_labs,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { finishTrigger(SceneTrigger.Charging(ChargingCondition.NOT_CHARGING)) }
            )
            sheet.row(
                title = context.getString(R.string.guides_scene_trigger_wired),
                icon = R.drawable.ic_settings_contexts,
                iconColor = AutomationUi.mutedColor(context),
                onClick = {
                    finishTrigger(SceneTrigger.Condition(ContextCondition(ContextTrigger.WIRED_HEADPHONES)))
                }
            )
            sheet.row(
                title = context.getString(R.string.guides_scene_trigger_bluetooth),
                icon = R.drawable.ic_settings_contexts,
                iconColor = AutomationUi.mutedColor(context),
                onClick = {
                    finishTrigger(SceneTrigger.Condition(ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)))
                }
            )
            sheet.row(
                title = context.getString(R.string.guides_scene_trigger_manual),
                subtitle = context.getString(R.string.guides_scene_trigger_manual_subtitle),
                icon = R.drawable.ic_settings_scenes,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { finishTrigger(SceneTrigger.Manual) }
            )
            sheet.secondaryButton(R.string.back) { renderSource() }
            sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
            sheet.refit()
        }

        renderSource = {
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_scene_title))
            sheet.setSubtitle(context.getString(R.string.guides_scene_step))
            sheet.row(
                title = context.getString(R.string.guides_scene_capture),
                subtitle = context.getString(R.string.guides_scene_capture_subtitle),
                icon = R.drawable.ic_menu_save,
                iconColor = AutomationUi.okColor(context),
                onClick = {
                    captureNew = true
                    chosenExisting = null
                    renderTrigger()
                }
            )
            val untriggered = viewModel.scenes.value.filter {
                val extra = it.activationTree?.let { tree -> ConditionTrees.hasAnyCondition(tree) }
                    ?: it.conditions.isNotEmpty()
                it.triggerMinute == null && it.charging == null &&
                    it.calendarKeyword.isNullOrBlank() && !extra
            }
            if (untriggered.isNotEmpty()) {
                sheet.section(R.string.guides_scene_saved_section)
                untriggered.forEach { scene ->
                    sheet.row(
                        title = scene.name,
                        subtitle = context.getString(R.string.guides_scene_saved_subtitle),
                        icon = R.drawable.ic_settings_scenes,
                        iconColor = AutomationUi.mutedColor(context),
                        onClick = {
                            captureNew = false
                            chosenExisting = scene
                            renderTrigger()
                        }
                    )
                }
            } else if (viewModel.scenes.value.isNotEmpty()) {
                sheet.note(context.getString(R.string.guides_scene_all_triggered))
            }
            sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
            sheet.refit()
        }
        renderSource()
        sheet.show()
    }

    private fun defaultSceneName(context: Context, trigger: SceneTrigger): String = when (trigger) {
        is SceneTrigger.Schedule -> {
            val word = when (trigger.minute / 60) {
                in 21..23, in 0..4 -> R.string.guides_word_night
                in 5..11 -> R.string.guides_word_morning
                in 12..17 -> R.string.guides_word_afternoon
                else -> R.string.guides_word_evening
            }
            context.getString(R.string.guides_scene_name_from, context.getString(word))
        }
        is SceneTrigger.Charging -> context.getString(
            when (trigger.condition) {
                ChargingCondition.CHARGING -> R.string.guides_suggest_charging_scene
                ChargingCondition.FULL -> R.string.guides_suggest_full_scene
                ChargingCondition.NOT_CHARGING -> R.string.guides_suggest_unplugged_scene
            }
        )
        is SceneTrigger.Condition -> context.getString(
            if (trigger.condition.trigger == ContextTrigger.WIRED_HEADPHONES) {
                R.string.guides_suggest_wired_scene
            } else {
                R.string.guides_suggest_bluetooth_scene
            }
        )
        SceneTrigger.Manual -> context.getString(R.string.guides_suggest_manual_scene)
    }

    // ---- Context wizard ----------------------------------------------------

    fun showContextWizard(
        context: Context,
        viewModel: LauncherViewModel,
        onChanged: () -> Unit = {},
        actions: SettingsCatalogue.Actions? = null
    ) {
        val sheet = AutomationUi.sheet(context, R.string.guides_context_title)
        var chosenCondition: ContextCondition? = null
        var chosenPage: Int? = null
        var renderTrigger: () -> Unit = {}
        var renderPage: () -> Unit = {}
        var renderSwitch: () -> Unit = {}
        var renderDone: (String, ContextCondition, Int, Boolean) -> Unit = { _, _, _, _ -> }

        fun pickWindowStart() {
            pickTime(context, 9 * 60) { from ->
                pickTime(context, 17 * 60) { until ->
                    if (from == until) {
                        Toast.makeText(context, R.string.guides_time_window_same, Toast.LENGTH_SHORT).show()
                    } else {
                        chosenCondition = ContextCondition(
                            trigger = ContextTrigger.TIME_WINDOW,
                            fromMinute = from,
                            toMinute = until
                        )
                        renderPage()
                    }
                }
            }
        }

        fun pickCondition(condition: ContextCondition) {
            chosenCondition = condition
            chosenPage = null
            renderPage()
        }

        fun askName(condition: ContextCondition, page: Int, autoTurn: Boolean) {
            val taken = ContextualDockStore.rules(context).map { it.name.trim().lowercase() }.toSet()
            askText(
                context = context,
                titleRes = R.string.guides_context_name_title,
                messageRes = null,
                hintRes = R.string.guides_context_name_hint,
                initial = uniqueContextName(context, condition, taken),
                blankRes = R.string.contexts_name_required,
                taken = taken,
                duplicateRes = R.string.contexts_name_duplicate
            ) { name ->
                val id = UUID.randomUUID().toString()
                val rule = ContextRule(
                    id = id,
                    page = page,
                    trigger = condition.trigger,
                    name = name,
                    enabled = true
                ).withConditions(listOf(condition))
                ContextualDockStore.saveRules(context, ContextualDockStore.rules(context) + rule)
                ContextualDockStore.setEnabled(context, true)
                ContextualDockStore.setAutoTurn(context, autoTurn)
                onChanged()
                renderDone(name, condition, page, autoTurn)
            }
        }

        renderDone = { name, condition, page, autoTurn ->
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_context_done_title))
            sheet.setSubtitle(context.getString(R.string.guides_context_done_subtitle))
            sheet.row(
                title = name,
                subtitle = context.getString(
                    R.string.guides_context_done_detail,
                    ContextualDockSettings.conditionLabel(context, condition),
                    pageLabel(context, page)
                ),
                icon = R.drawable.ic_check,
                iconColor = AutomationUi.okColor(context),
                value = context.getString(R.string.guides_context_value),
                valueColor = AutomationUi.okColor(context),
                end = null
            )
            sheet.note(
                context.getString(
                    if (autoTurn) R.string.guides_context_auto_turn_note
                    else R.string.guides_context_hint_note
                )
            )
            sheet.note(context.getString(R.string.guides_background_note_short))
            sheet.secondaryButton(R.string.guides_add_another) {
                sheet.dialog.dismiss()
                showContextWizard(context, viewModel, onChanged, actions)
            }
            sheet.primaryButton(R.string.guides_done) { sheet.dialog.dismiss() }
            sheet.refit()
        }

        renderPage = page@ {
            val condition = chosenCondition ?: return@page
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_context_page_title))
            sheet.setSubtitle(context.getString(R.string.guides_context_page_step))
            val pages = viewModel.state.value.prefs.dockPages.coerceAtLeast(1)
            for (page in 0 until pages) {
                sheet.row(
                    title = pageLabel(context, page),
                    subtitle = if (page == 0) {
                        context.getString(R.string.guides_context_main_page_subtitle)
                    } else {
                        null
                    },
                    icon = if (page == 0) R.drawable.ic_settings_home else R.drawable.ic_settings_dock,
                    iconColor = AutomationUi.mutedColor(context),
                    onClick = {
                        chosenPage = page
                        renderSwitch()
                    }
                )
            }
            if (pages <= 1) {
                sheet.note(context.getString(R.string.guides_context_one_page_note))
                if (actions != null) {
                    sheet.addRowButton(context.getString(R.string.guides_context_open_dock_settings)) {
                        sheet.dialog.dismiss()
                        actions.openSection(R.string.settings_section_dock)
                    }
                }
            }
            sheet.secondaryButton(R.string.back) { renderTrigger() }
            sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
            sheet.refit()
        }

        renderSwitch = sw@ {
            val condition = chosenCondition ?: return@sw
            val page = chosenPage ?: return@sw
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_context_switch_title))
            sheet.setSubtitle(context.getString(R.string.guides_context_switch_step))
            sheet.row(
                title = context.getString(R.string.guides_context_switch_auto),
                subtitle = context.getString(R.string.guides_context_switch_auto_subtitle),
                icon = R.drawable.ic_check,
                iconColor = AutomationUi.okColor(context),
                onClick = { askName(condition, page, autoTurn = true) }
            )
            sheet.row(
                title = context.getString(R.string.guides_context_switch_manual),
                subtitle = context.getString(R.string.guides_context_switch_manual_subtitle),
                icon = R.drawable.ic_menu_info,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { askName(condition, page, autoTurn = false) }
            )
            sheet.secondaryButton(R.string.back) { renderPage() }
            sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
            sheet.refit()
        }

        renderTrigger = {
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_context_trigger_title))
            sheet.setSubtitle(context.getString(R.string.guides_context_trigger_step))
            sheet.row(
                title = context.getString(R.string.guides_context_trigger_wired),
                icon = R.drawable.ic_settings_contexts,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickCondition(ContextCondition(ContextTrigger.WIRED_HEADPHONES)) }
            )
            sheet.row(
                title = context.getString(R.string.guides_context_trigger_bluetooth),
                icon = R.drawable.ic_settings_contexts,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickCondition(ContextCondition(ContextTrigger.BLUETOOTH_AUDIO)) }
            )
            sheet.row(
                title = context.getString(R.string.guides_context_trigger_charging),
                icon = R.drawable.ic_settings_labs,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickCondition(ContextCondition(ContextTrigger.CHARGING_ANY)) }
            )
            sheet.row(
                title = context.getString(R.string.guides_context_trigger_time),
                icon = R.drawable.ic_settings_labs,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickWindowStart() }
            )
            sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
            sheet.refit()
        }
        renderTrigger()
        sheet.show()
    }

    private fun uniqueContextName(
        context: Context,
        condition: ContextCondition,
        taken: Set<String>
    ): String {
        val base = defaultContextName(context, condition)
        if (base.lowercase() !in taken) return base
        var n = 2
        while ("$base $n".lowercase() in taken) n++
        return "$base $n"
    }

    private fun defaultContextName(context: Context, condition: ContextCondition): String =
        context.getString(
            when (condition.trigger) {
                ContextTrigger.WIRED_HEADPHONES -> R.string.guides_word_headphones
                ContextTrigger.BLUETOOTH_AUDIO -> R.string.guides_word_bluetooth_audio
                ContextTrigger.CHARGING_ANY -> R.string.guides_word_charging
                ContextTrigger.TIME_WINDOW -> when (condition.fromMinute / 60) {
                    in 0..11 -> R.string.guides_word_morning
                    in 12..17 -> R.string.guides_word_afternoon
                    else -> R.string.guides_word_evening
                }
                else -> R.string.guides_word_context
            }
        )

    // ---- Shortcut macro wizard --------------------------------------------

    fun showMacroWizard(
        context: Context,
        viewModel: LauncherViewModel,
        onChanged: () -> Unit = {}
    ) {
        val sheet = AutomationUi.sheet(context, R.string.guides_macro_title)
        var token = ""
        var displayName = ""
        val steps = mutableListOf<MacroStep>()
        var renderName: () -> Unit = {}
        var renderAction: () -> Unit = {}
        var renderBuilder: () -> Unit = {}
        var renderDone: (AutomationMacro) -> Unit = { _ -> }

        fun openNameDialog() {
            askMacroName(context, displayName, token) { name, chosenToken ->
                displayName = name
                token = chosenToken
                renderAction()
            }
        }

        fun addStep(step: MacroStep) {
            steps += step
            renderBuilder()
        }

        fun saveMacro() {
            if (steps.isEmpty()) return
            val macro = AutomationMacros.newMacro(token, displayName, steps.toList())
            AutomationMacros.save(context, AutomationMacros.list(context) + macro)
            onChanged()
            renderDone(macro)
        }

        fun cancelWizard() {
            if (steps.isEmpty()) {
                sheet.dialog.dismiss()
                return
            }
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.guides_macro_discard_title)
                .setMessage(R.string.guides_macro_discard_message)
                .setPositiveButton(R.string.guides_macro_discard) { _, _ -> sheet.dialog.dismiss() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        renderDone = { macro ->
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_macro_done_title))
            sheet.setSubtitle(context.getString(R.string.guides_macro_done_subtitle, macro.token))
            sheet.row(
                title = macroTitle(macro),
                subtitle = macro.steps.joinToString(" → ") {
                    MacroSettings.stepLabel(context, viewModel, it)
                },
                icon = R.drawable.ic_check,
                iconColor = AutomationUi.okColor(context),
                value = context.getString(R.string.guides_macro_value),
                valueColor = AutomationUi.okColor(context),
                end = null
            )
            sheet.row(
                title = context.getString(R.string.guides_macro_try),
                subtitle = context.getString(R.string.guides_macro_try_subtitle, macro.token),
                icon = R.drawable.ic_media_play,
                iconColor = AutomationUi.okColor(context),
                end = null,
                onClick = {
                    sheet.dialog.dismiss()
                    MacroSettings.runMacroNow(context, macro)
                }
            )
            sheet.row(
                title = context.getString(R.string.guides_macro_edit),
                subtitle = context.getString(R.string.guides_macro_edit_subtitle),
                icon = R.drawable.ic_menu_edit,
                iconColor = AutomationUi.mutedColor(context),
                onClick = {
                    sheet.dialog.dismiss()
                    MacroSettings.editMacro(context, viewModel, macro, onChanged)
                }
            )
            sheet.note(context.getString(R.string.guides_macro_done_note))
            sheet.secondaryButton(R.string.guides_add_another) {
                sheet.dialog.dismiss()
                showMacroWizard(context, viewModel, onChanged)
            }
            sheet.primaryButton(R.string.guides_done) { sheet.dialog.dismiss() }
            sheet.refit()
        }

        renderBuilder = {
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_macro_steps_title))
            sheet.setSubtitle(context.getString(R.string.guides_macro_steps_step, token))
            sheet.section(R.string.guides_macro_steps_section)
            steps.forEachIndexed { index, step ->
                sheet.row(
                    title = "${index + 1}. ${MacroSettings.stepLabel(context, viewModel, step)}",
                    icon = R.drawable.ic_check,
                    iconColor = AutomationUi.okColor(context),
                    end = null
                )
            }
            if (steps.dropLast(1).any { it.action == MacroActionKind.LAUNCH_APP }) {
                sheet.note(context.getString(R.string.macro_launch_order_warning))
            }
            sheet.addRowButton(context.getString(R.string.guides_macro_add_step)) { renderAction() }
            if (steps.isNotEmpty()) {
                sheet.row(
                    title = context.getString(R.string.guides_macro_undo),
                    icon = R.drawable.ic_menu_remove,
                    iconColor = AutomationUi.warnColor(context),
                    end = null,
                    onClick = {
                        steps.removeAt(steps.lastIndex)
                        if (steps.isEmpty()) renderAction() else renderBuilder()
                    }
                )
            }
            sheet.secondaryButton(R.string.back) { renderAction() }
            sheet.primaryButton(R.string.guides_macro_save) { saveMacro() }
            sheet.refit()
        }

        fun pickScene() {
            val scenes = viewModel.scenes.value
            if (scenes.isEmpty()) {
                Toast.makeText(context, R.string.guides_no_scenes, Toast.LENGTH_SHORT).show()
                return
            }
            pickList(context, R.string.macro_target_scene, scenes.map { it.name }) { which ->
                addStep(MacroStep(action = MacroActionKind.APPLY_SCENE, target = scenes[which].id))
            }
        }

        fun pickApp() {
            val apps = viewModel.visibleApps()
            if (apps.isEmpty()) {
                Toast.makeText(context, R.string.guides_no_apps, Toast.LENGTH_SHORT).show()
                return
            }
            pickList(context, R.string.macro_target_app, apps.map { it.label }) { which ->
                val app = apps[which]
                addStep(
                    MacroStep(
                        action = MacroActionKind.LAUNCH_APP,
                        target = "${app.packageName}/${app.className}"
                    )
                )
            }
        }

        fun pickFolder() {
            val folders = viewModel.state.value.model.items.filter { it.itemType == ItemType.FOLDER }
            if (folders.isEmpty()) {
                Toast.makeText(context, R.string.guides_no_folders, Toast.LENGTH_SHORT).show()
                return
            }
            pickList(context, R.string.macro_target_folder, folders.map { it.label.ifBlank { it.id } }) { which ->
                addStep(MacroStep(action = MacroActionKind.OPEN_FOLDER, target = folders[which].id))
            }
        }

        fun pickPage() {
            val pages = viewModel.state.value.model.pageCount.coerceAtLeast(1)
            if (pages <= 1) {
                Toast.makeText(context, R.string.guides_one_page_only, Toast.LENGTH_SHORT).show()
                return
            }
            val labels = (1..pages).map { context.getString(R.string.guides_macro_page_n, AppFormat.number(context, it)) }
            pickList(context, R.string.macro_target_page, labels) { which ->
                addStep(MacroStep(action = MacroActionKind.NAVIGATE_PAGE, number = which + 1))
            }
        }

        fun pickWait() {
            val seconds = listOf(2, 5, 10)
            val labels = seconds.map { context.getString(R.string.guides_macro_seconds, it) }
            pickList(context, R.string.guides_macro_action_wait, labels) { which ->
                addStep(MacroStep(action = MacroActionKind.WAIT, number = seconds[which]))
            }
        }

        renderAction = {
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_macro_action_title))
            sheet.setSubtitle(context.getString(R.string.guides_macro_action_step, token))
            sheet.row(
                title = context.getString(R.string.macro_action_scene),
                icon = R.drawable.ic_settings_scenes,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickScene() }
            )
            sheet.row(
                title = context.getString(R.string.macro_action_launch),
                icon = R.drawable.ic_menu_open,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickApp() }
            )
            sheet.row(
                title = context.getString(R.string.macro_action_folder),
                icon = R.drawable.ic_settings_folders,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickFolder() }
            )
            sheet.row(
                title = context.getString(R.string.guides_macro_action_page),
                icon = R.drawable.ic_menu_home,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickPage() }
            )
            sheet.row(
                title = context.getString(R.string.guides_macro_action_wait),
                icon = R.drawable.ic_history,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { pickWait() }
            )
            sheet.secondaryButton(R.string.back) {
                if (steps.isEmpty()) openNameDialog() else renderBuilder()
            }
            sheet.primaryButton(R.string.cancel) { cancelWizard() }
            sheet.refit()
        }

        renderName = {
            sheet.clear()
            sheet.clearButtons()
            sheet.setTitle(context.getString(R.string.guides_macro_title))
            sheet.setSubtitle(context.getString(R.string.guides_macro_name_step))
            sheet.row(
                title = context.getString(R.string.guides_macro_choose_name),
                subtitle = context.getString(R.string.guides_macro_choose_name_subtitle),
                icon = R.drawable.ic_menu_edit,
                iconColor = AutomationUi.mutedColor(context),
                onClick = { openNameDialog() }
            )
            sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
            sheet.refit()
        }
        renderName()
        sheet.show()
        // Start the wizard with the name prompt so it is genuinely guided.
        openNameDialog()
    }

    // ---- Shared helpers ----------------------------------------------------

    internal fun macroTitle(macro: AutomationMacro): String = buildString {
        append('!').append(macro.token)
        if (macro.name.isNotBlank() && !macro.name.equals(macro.token, ignoreCase = true)) {
            append(" — ").append(macro.name)
        }
    }

    private fun pickTime(context: Context, initialMinute: Int, onPicked: (Int) -> Unit) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, initialMinute / 60)
            set(Calendar.MINUTE, initialMinute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        TimePickerDialog(
            context,
            { _, hour, minute -> onPicked(hour * 60 + minute) },
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
            DateFormat.is24HourFormat(context)
        ).show()
    }

    private fun timeLabel(context: Context, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return AppFormat.time(context, cal.timeInMillis)
    }

    private fun pageLabel(context: Context, page: Int): String {
        val number = AppFormat.number(context, page + 1)
        return if (page == 0) {
            context.getString(R.string.contextual_dock_page_main, number)
        } else {
            context.getString(R.string.contextual_dock_page, number)
        }
    }

    private fun pickList(
        context: Context,
        titleRes: Int,
        labels: List<String>,
        onPick: (Int) -> Unit
    ) {
        MaterialAlertDialogBuilder(context)
            .setTitle(titleRes)
            .setItems(labels.toTypedArray()) { dialog, which ->
                dialog.dismiss()
                onPick(which)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // Shortcut name dialog with a live, editable !token so the user can see
    // and change the command they will type in search.
    private fun askMacroName(
        context: Context,
        initialName: String,
        initialToken: String,
        onValid: (String, String) -> Unit
    ) {
        val taken = AutomationMacros.list(context).map { it.token.lowercase() }.toSet()
        val name = EditText(context).apply {
            setSingleLine()
            setText(initialName)
            hint = context.getString(R.string.guides_macro_name_hint)
        }
        val token = EditText(context).apply {
            setSingleLine()
            setText(initialToken)
            hint = context.getString(R.string.guides_macro_token_hint)
        }
        var tokenEdited = initialToken.isNotBlank()
        name.doAfterTextChanged { text ->
            if (!tokenEdited) token.setText(AutomationMacros.uniqueToken(text?.toString().orEmpty(), taken))
        }
        token.doAfterTextChanged {
            if (token.hasFocus()) tokenEdited = true
        }
        val help = TextView(context).apply {
            setText(R.string.guides_macro_name_message)
            textSize = 12f
            setPadding(context.dp(24), context.dp(6), context.dp(24), 0)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(DialogField.wrap(name))
            addView(DialogField.wrap(token))
            addView(help)
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.guides_macro_name_title)
            .setView(column)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val typedName = name.text?.toString().orEmpty().trim()
                val typedToken = token.text?.toString().orEmpty().trim().removePrefix("!").lowercase()
                when {
                    typedName.isEmpty() ->
                        Toast.makeText(context, R.string.guides_macro_name_required, Toast.LENGTH_SHORT).show()
                    !AutomationMacros.tokenIsValid(typedToken) ->
                        Toast.makeText(context, R.string.macro_token_invalid, Toast.LENGTH_SHORT).show()
                    typedToken in taken ->
                        Toast.makeText(context, R.string.macro_token_duplicate, Toast.LENGTH_SHORT).show()
                    else -> {
                        dialog.dismiss()
                        onValid(typedName, typedToken)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun askText(
        context: Context,
        titleRes: Int,
        messageRes: Int?,
        hintRes: Int,
        initial: String,
        blankRes: Int,
        taken: Set<String>? = null,
        duplicateRes: Int? = null,
        onValid: (String) -> Unit
    ) {
        val input = EditText(context).apply {
            setSingleLine()
            setText(initial)
            hint = context.getString(hintRes)
            setSelectAllOnFocus(initial.isNotBlank())
        }
        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(titleRes)
            .setView(DialogField.wrap(input))
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
        messageRes?.let(builder::setMessage)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val typed = input.text?.toString().orEmpty().trim()
                when {
                    typed.isEmpty() -> Toast.makeText(context, blankRes, Toast.LENGTH_SHORT).show()
                    taken != null && typed.lowercase() in taken -> {
                        Toast.makeText(
                            context,
                            duplicateRes ?: blankRes,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    else -> {
                        dialog.dismiss()
                        onValid(typed)
                    }
                }
            }
        }
        dialog.show()
    }
}
