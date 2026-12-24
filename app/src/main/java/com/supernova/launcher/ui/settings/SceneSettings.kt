@file:Suppress(
    "LongMethod", "MaxLineLength", "MagicNumber", "ReturnCount", "TooManyFunctions",
    "LargeClass", "CyclomaticComplexMethod"
)

package com.supernova.launcher.ui.settings

import android.app.TimePickerDialog
import android.content.Context
import android.content.pm.PackageManager
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.supernova.launcher.AppFormat
import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.automation.AutomationMacros
import com.supernova.launcher.automation.AutomationStore
import com.supernova.launcher.data.ChargingCondition
import com.supernova.launcher.data.ConditionNodeKind
import com.supernova.launcher.data.ConditionTrees
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.Scene
import com.supernova.launcher.data.SetupConflicts
import com.supernova.launcher.ui.DialogField
import com.supernova.launcher.ui.LauncherViewModel
import com.supernova.launcher.ui.dp
import java.util.Calendar

object SceneSettings {
    fun items(
        context: Context,
        viewModel: LauncherViewModel,
        actions: SettingsCatalogue.Actions = SettingsCatalogue.Actions()
    ): List<SettingItem> {
        val scenes = viewModel.scenes.value
        val conflicts = SetupConflicts.scenes(scenes, AutomationStore.conditionGroups(context))
        val hub by lazy { (context.applicationContext as? SupernovaApp)?.automation }
        return buildList {
            if (!AutomationStore.isEnabled(context)) {
                add(
                    SettingItem.Row(
                        R.string.automation_off_row,
                        subtitle = { context.getString(R.string.automation_master_off) },
                        onClick = { actions.openSection(R.string.settings_section_automation) },
                        look = SettingItem.RowLook(icon = R.drawable.ic_settings_warn, warn = true)
                    ).describedBy(R.string.automation_master_off)
                )
            }
            if (AutomationStore.isEnabled(context) && hub?.automationState()?.manualOverride == true) {
                add(
                    SettingItem.Row(
                        R.string.scene_override_banner_title,
                        subtitle = {
                            val id = hub?.automationState()?.manualBaselineSceneId
                            val name = id?.let { sceneId ->
                                viewModel.scenes.value.firstOrNull { it.id == sceneId }?.name ?: sceneId
                            } ?: context.getString(R.string.automation_baseline_snapshot)
                            context.getString(R.string.scene_override_banner_subtitle, name)
                        },
                        onClick = { AutomationSettings.manualOverrideAction(context, viewModel, actions) },
                        look = SettingItem.RowLook(
                            icon = R.drawable.ic_settings_warn,
                            warn = true
                        )
                    )
                )
            }
            add(
                SettingItem.Row(
                    R.string.scene_about,
                    subtitle = { context.getString(R.string.scene_about_summary) },
                    onClick = { showAbout(context) },
                    look = SettingItem.RowLook(end = 0)
                )
            )
            add(
                SettingItem.Row(
                    R.string.guides_scene_entry,
                    subtitle = { context.getString(R.string.guides_scene_entry_subtitle) },
                    onClick = { AutomationGuides.showSceneWizard(context, viewModel) },
                    look = SettingItem.RowLook(icon = R.drawable.ic_settings_labs)
                )
            )
            add(SettingItem.Header(R.string.scene_starters_header))
            com.supernova.launcher.data.SceneStarterKind.entries.forEach { kind ->
                add(
                    SettingItem.Row(
                        starterTitle(kind),
                        subtitle = { context.getString(starterSummary(kind)) },
                        onClick = { showStarterPreview(context, viewModel, kind) },
                        look = SettingItem.RowLook(icon = starterIcon(kind))
                    )
                )
            }
            if (viewModel.scenesUnreadable.value) {
                add(
                    SettingItem.Row(
                        R.string.scene_unreadable,
                        subtitle = { context.getString(R.string.scene_unreadable_summary) },
                        onClick = {
                            Toast.makeText(context, R.string.scene_unreadable_summary, Toast.LENGTH_LONG).show()
                        },
                        look = SettingItem.RowLook(end = 0)
                    )
                )
            }
            scenes.forEach { scene ->
                val full = scene.layout != null || scene.layoutId != null
                val mine = SetupConflicts.involving(scene.id, conflicts)
                val row = SettingItem.Row(
                    0,
                    titleText = scene.name,
                    subtitle = {
                        val base = triggerSummary(context, scene)
                            ?: if (full) {
                                context.getString(R.string.scene_full_layout)
                            } else {
                                context.getString(R.string.scene_setting_count, scene.values.size)
                            }
                        val shown = if (AutomationStore.isEnabled(context) &&
                            hub?.automationState()?.effectiveSceneKey == scene.id
                        ) {
                            context.getString(R.string.scene_in_effect) + " · " + base
                        } else base
                        if (mine.isEmpty()) shown
                        else shown + "\n" + context.getString(R.string.setup_conflicts_row_hint, mine.size)
                    },
                    onClick = { showSceneMenu(context, viewModel, scene) },
                    look = SettingItem.RowLook(
                        icon = if (mine.isEmpty()) R.drawable.ic_menu_save else R.drawable.ic_settings_warn,
                        warn = mine.isNotEmpty()
                    )
                )
                if (mine.isNotEmpty()) row.withWarn { SetupConflictUi.show(context, mine) }
                add(row)
            }
            add(
                SettingItem.Row(
                    R.string.scene_new,
                    subtitle = { context.getString(R.string.scene_new_summary) },
                    onClick = { createScene(context, viewModel) },
                    look = SettingItem.RowLook(icon = R.drawable.ic_menu_add)
                )
            )
        }
    }

    private fun starterTitle(kind: com.supernova.launcher.data.SceneStarterKind): Int = when (kind) {
        com.supernova.launcher.data.SceneStarterKind.CAR -> R.string.scene_starter_car
        com.supernova.launcher.data.SceneStarterKind.WORK -> R.string.scene_starter_work
        com.supernova.launcher.data.SceneStarterKind.NIGHT -> R.string.scene_starter_night
    }

    private fun starterSummary(kind: com.supernova.launcher.data.SceneStarterKind): Int = when (kind) {
        com.supernova.launcher.data.SceneStarterKind.CAR -> R.string.scene_starter_car_summary
        com.supernova.launcher.data.SceneStarterKind.WORK -> R.string.scene_starter_work_summary
        com.supernova.launcher.data.SceneStarterKind.NIGHT -> R.string.scene_starter_night_summary
    }

    private fun starterIcon(kind: com.supernova.launcher.data.SceneStarterKind): Int = when (kind) {
        com.supernova.launcher.data.SceneStarterKind.CAR -> R.drawable.ic_settings_dock
        com.supernova.launcher.data.SceneStarterKind.WORK -> R.drawable.ic_settings_labs
        com.supernova.launcher.data.SceneStarterKind.NIGHT -> R.drawable.ic_settings_home
    }

    private fun showStarterPreview(
        context: Context,
        viewModel: LauncherViewModel,
        kind: com.supernova.launcher.data.SceneStarterKind
    ) {
        val title = context.getString(starterTitle(kind))
        val sheet = AutomationUi.sheetText(
            context,
            title,
            context.getString(R.string.scene_starter_preview_subtitle)
        )
        val preview = com.supernova.launcher.data.SceneStarters.apply(
            Scene(id = "preview", name = title), kind
        )
        val trigger = triggerSummary(context, preview) ?: context.getString(R.string.scene_menu_none)
        sheet.section(R.string.scene_starter_trigger_section)
        sheet.row(
            title = trigger,
            subtitle = context.getString(
                when (kind) {
                    com.supernova.launcher.data.SceneStarterKind.CAR -> R.string.scene_starter_car_note
                    com.supernova.launcher.data.SceneStarterKind.WORK -> R.string.scene_starter_work_note
                    com.supernova.launcher.data.SceneStarterKind.NIGHT -> R.string.scene_starter_night_note
                }
            ),
            icon = starterIcon(kind),
            iconColor = AutomationUi.okColor(context),
            end = null
        )
        sheet.section(R.string.scene_starter_captures_section)
        sheet.note(context.getString(R.string.scene_starter_captures))
        sheet.primaryButton(R.string.scene_starter_create) {
            sheet.dialog.dismiss()
            val name = com.supernova.launcher.data.CopyNames.unique(
                title, viewModel.scenes.value.map { it.name }
            )
            viewModel.createScene(name) { scene ->
                val updated = com.supernova.launcher.data.SceneStarters.apply(scene, kind)
                save(
                    viewModel,
                    viewModel.scenes.value.map { if (it.id == updated.id) updated else it }
                )
                Toast.makeText(
                    context,
                    context.getString(R.string.scene_starter_saved, updated.name),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        sheet.secondaryButton(R.string.cancel) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun showAbout(context: Context) {
        val message = TextView(context).apply {
            setText(R.string.scene_about_message)
            textSize = 13f
            setLineSpacing(0f, 1.12f)
            setPadding(context.dp(24), context.dp(8), context.dp(24), context.dp(8))
        }
        val scroll = ScrollView(context).apply { addView(message) }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_about)
            .setView(scroll)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    internal fun showSceneMenu(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val sheet = AutomationUi.sheetText(
            context,
            scene.name,
            sceneSummary(context, scene).ifBlank { null }
        )
        fun item(@StringRes label: Int, subtitle: String? = null, action: () -> Unit) {
            sheet.row(
                title = context.getString(label),
                subtitle = subtitle,
                end = null,
                onClick = {
                    sheet.dialog.dismiss()
                    action()
                }
            )
        }

        sheet.section(R.string.scene_menu_section_use)
        item(R.string.scene_apply) { confirmApply(context, viewModel, scene) }
        item(R.string.scene_test) { startSceneTrial(context, viewModel, scene) }
        item(R.string.scene_update) { confirmUpdateScene(context, viewModel, scene) }
        item(
            R.string.scene_why,
            context.getString(R.string.scene_menu_why_subtitle)
        ) { AutomationDiagnostics.show(context, viewModel, scene.id) }

        sheet.section(R.string.scene_menu_section_when)
        item(
            R.string.scene_schedule,
            scheduleSummary(context, scene) ?: context.getString(R.string.scene_menu_none)
        ) { scheduleScene(context, viewModel, scene) }
        item(
            R.string.scene_menu_conditions_legacy,
            legacyConditionSummary(context, scene) ?: context.getString(R.string.scene_menu_none)
        ) { configureConditions(context, viewModel, scene) }
        item(
            R.string.scene_activation_conditions,
            conditionTreeSummary(context, scene, deactivate = false)
        ) { editConditionList(context, viewModel, scene, deactivate = false) }
        item(
            R.string.scene_deactivation_conditions,
            conditionTreeSummary(context, scene, deactivate = true)
        ) { editConditionList(context, viewModel, scene, deactivate = true) }
        item(
            R.string.scene_expiry_min_duration,
            timingSummary(context, scene)
        ) { editAutomationTiming(context, viewModel, scene) }
        item(
            R.string.scene_priority,
            context.getString(R.string.scene_menu_priority_value, scene.priority)
        ) { editPriority(context, viewModel, scene) }
        item(
            R.string.scene_macros,
            sceneMacrosSummary(context, scene)
        ) { pickSceneMacros(context, viewModel, scene) }

        sheet.section(R.string.scene_menu_section_look)
        item(
            R.string.scene_menu_theme,
            scene.themeId?.let { id ->
                com.supernova.launcher.data.ThemeStore.findById(context, id)?.name
            } ?: context.getString(R.string.theme_none)
        ) { pickSceneTheme(context, viewModel, scene) }
        item(
            R.string.scene_change_animation,
            sceneApplyAnimationLabel(context, scene)
        ) { pickSceneAnimation(context, viewModel, scene) }
        item(
            R.string.scene_custom_transition_builder,
            sceneCustomTransitionSummary(context, scene)
        ) { openSceneTransitionBuilder(context, scene) }
        item(
            if (scene.transition.isNullOrBlank()) R.string.scene_pin_transition
            else R.string.scene_clear_transition
        ) { toggleTransitionPin(context, viewModel, scene) }

        sheet.section(R.string.scene_menu_section_manage)
        item(R.string.scene_duplicate) { duplicateScene(context, viewModel, scene) }
        item(R.string.scene_rename) { renameScene(context, viewModel, scene) }
        sheet.row(
            title = context.getString(R.string.scene_delete),
            icon = R.drawable.ic_menu_remove,
            iconColor = AutomationUi.warnColor(context),
            end = null,
            onClick = {
                sheet.dialog.dismiss()
                deleteScene(context, viewModel, scene)
            }
        )
        sheet.show()
    }

    private fun scheduleSummary(context: Context, scene: Scene): String? {
        val minute = scene.triggerMinute ?: return null
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, minute / 60)
            set(Calendar.MINUTE, minute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val time = AppFormat.time(context, cal.timeInMillis)
        return if (scene.days.isEmpty() || scene.days.size == 7) {
            context.getString(R.string.scene_schedule_daily, time)
        } else {
            val names = weekdayShortNames(context)
            val initials = scene.days.filter { it in 1..7 }.sorted()
                .joinToString("") { names[it - 1].take(1) }
            context.getString(R.string.scene_schedule_value, initials, time)
        }
    }

    private fun legacyConditionSummary(context: Context, scene: Scene): String? {
        val parts = mutableListOf<String>()
        scene.charging?.let {
            parts += context.getString(
                when (it) {
                    ChargingCondition.CHARGING -> R.string.scene_conditions_charging
                    ChargingCondition.FULL -> R.string.scene_conditions_full
                    ChargingCondition.NOT_CHARGING -> R.string.scene_conditions_not_charging
                }
            )
        }
        scene.calendarKeyword?.takeIf { it.isNotBlank() }?.let {
            parts += context.getString(R.string.scene_calendar_match, it)
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun conditionTreeSummary(context: Context, scene: Scene, deactivate: Boolean): String {
        val groups = AutomationStore.conditionGroups(context)
        val tree = if (deactivate) scene.deactivationTree else scene.activationTree
        if (tree != null) return ConditionTreeUi.summary(context, tree, groups)
        val flat = if (deactivate) scene.deactivateOn else scene.conditions
        return if (flat.isEmpty()) context.getString(R.string.scene_menu_none)
        else flat.joinToString(", ") { ContextualDockSettings.conditionLabel(context, it) }
    }

    private fun timingSummary(context: Context, scene: Scene): String {
        val parts = buildList {
            scene.expiresAfterMinutes?.let {
                add(context.getString(R.string.scene_menu_timing_expiry, it))
            }
            scene.minDurationMinutes?.let {
                add(context.getString(R.string.scene_menu_timing_hold, it))
            }
        }
        return parts.joinToString(" · ").ifBlank { context.getString(R.string.scene_menu_none) }
    }

    private fun sceneMacrosSummary(context: Context, scene: Scene): String {
        val activate = scene.activateMacroId?.takeIf { it.isNotBlank() }
        val deactivate = scene.deactivateMacroId?.takeIf { it.isNotBlank() }
        if (activate == null && deactivate == null) {
            return context.getString(R.string.scene_menu_macros_none)
        }
        val on = activate?.let { macroDisplay(context, it) } ?: context.getString(R.string.scene_macro_none)
        val off = deactivate?.let { macroDisplay(context, it) } ?: context.getString(R.string.scene_macro_none)
        return context.getString(R.string.scene_menu_macros_value, on, off)
    }

    private fun macroDisplay(context: Context, id: String): String {
        val macro = AutomationMacros.list(context).firstOrNull { it.id == id }
        if (macro == null) return context.getString(R.string.scene_macro_missing)
        val label = "!${macro.token} — ${macro.name.ifBlank { macro.token }}"
        return if (AutomationMacros.runnableWithoutArguments(macro)) label
        else context.getString(R.string.scene_macro_needs_args_value, label)
    }

    internal fun startSceneTrial(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        if (com.supernova.launcher.data.TrialStore.isActive(context)) {
            Toast.makeText(context, R.string.trial_already_active, Toast.LENGTH_SHORT).show()
            return
        }
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        if (nm != null && !nm.areNotificationsEnabled()) {
            Toast.makeText(context, R.string.trial_need_notifications, Toast.LENGTH_LONG).show()
        }
        viewModel.startSceneTrial(scene.id) { applied ->
            val message = if (applied) {
                context.getString(R.string.trial_started)
            } else {
                context.getString(R.string.scene_apply_failed, scene.name)
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun pickSceneTheme(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val themes = com.supernova.launcher.data.ThemeStore.all(context)
        val labels = listOf(context.getString(R.string.theme_none)) + themes.map { it.name }
        val checked = scene.themeId?.let { id -> themes.indexOfFirst { it.id == id } }?.let { if (it >= 0) it + 1 else 0 } ?: 0
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_pick_theme)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                val chosenId = if (which == 0) null else themes.getOrNull(which - 1)?.id
                val next = scene.copy(themeId = chosenId, updatedAt = System.currentTimeMillis())
                save(viewModel, viewModel.scenes.value.map { if (it.id == scene.id) next else it })
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun sceneSummary(context: Context, scene: Scene): String {
        val parts = mutableListOf<String>()
        if (scene.layout != null || scene.layoutId != null) {
            parts += context.getString(R.string.scene_carries_layout)
        } else if (scene.values.isNotEmpty()) {
            parts += context.getString(R.string.scene_carries_settings, scene.values.size)
        }
        if (!scene.wallpaper.isNullOrBlank()) {
            parts += context.getString(R.string.scene_carries_wallpaper)
        }
        if (!scene.transition.isNullOrBlank()) {
            parts += context.getString(R.string.scene_carries_transition)
        }
        if (scene.applyAnimation != com.supernova.launcher.data.SceneApplyAnimation.AUTO) {
            parts += context.getString(R.string.scene_carries_animation, sceneApplyAnimationLabel(context, scene))
        }
        scene.themeId?.let { id ->
            com.supernova.launcher.data.ThemeStore.findById(context, id)?.let { theme ->
                parts += context.getString(R.string.scene_carries_theme, theme.name)
            }
        }
        triggerSummary(context, scene)?.let { parts += it }
        return parts.joinToString("\n")
    }

    private fun confirmApply(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.scene_apply_confirm_title, scene.name))
            .setMessage(
                context.getString(
                    R.string.scene_apply_confirm_body,
                    sceneSummary(context, scene).ifBlank {
                        context.getString(R.string.scene_setting_count, scene.values.size)
                    }
                )
            )
            .setPositiveButton(R.string.scene_apply) { _, _ ->
                viewModel.applyScene(scene.id) { applied ->
                    val message = if (applied) R.string.scene_applied else R.string.scene_apply_failed
                    Toast.makeText(context, context.getString(message, scene.name), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun duplicateScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val id = java.util.UUID.randomUUID().toString()
        // Copy layout bytes under a new id so deleting one scene cannot
        // take the other's file; inline layouts stay inline. Wallpaper is
        // left unset — Update scene captures a fresh one.
        val layoutId = scene.layoutId?.let { old ->
            val raw = com.supernova.launcher.data.SceneLayoutStore.read(context, old) ?: return@let null
            if (com.supernova.launcher.data.SceneLayoutStore.write(context, id, raw)) id else null
        }
        val copyName = com.supernova.launcher.data.CopyNames.unique(
            context.getString(R.string.scene_copy_name, scene.name),
            viewModel.scenes.value.map { it.name }
        )
        val copy = scene.copy(
            id = id,
            name = copyName,
            layoutId = layoutId,
            layout = if (layoutId != null) null else scene.layout,
            wallpaper = null,
            updatedAt = System.currentTimeMillis()
        )
        save(viewModel, viewModel.scenes.value + copy)
        Toast.makeText(context, context.getString(R.string.scene_saved, copy.values.size), Toast.LENGTH_SHORT).show()
        showSceneMenu(context, viewModel, copy)
    }

    private fun sceneApplyAnimationLabel(context: Context, scene: Scene): String =
        context.getString(sceneApplyAnimationLabel(scene.applyAnimation))

    private fun sceneApplyAnimationLabel(animation: com.supernova.launcher.data.SceneApplyAnimation): Int =
        when (animation) {
            com.supernova.launcher.data.SceneApplyAnimation.AUTO -> R.string.scene_animation_auto
            com.supernova.launcher.data.SceneApplyAnimation.FADE -> R.string.scene_animation_fade
            com.supernova.launcher.data.SceneApplyAnimation.FLIP_HORIZONTAL -> R.string.scene_animation_flip_horizontal
            com.supernova.launcher.data.SceneApplyAnimation.FLIP_VERTICAL -> R.string.scene_animation_flip_vertical
            com.supernova.launcher.data.SceneApplyAnimation.ZOOM_FADE -> R.string.scene_animation_zoom_fade
            com.supernova.launcher.data.SceneApplyAnimation.CUBE -> R.string.scene_animation_cube
            com.supernova.launcher.data.SceneApplyAnimation.ACCORDION -> R.string.scene_animation_accordion
            com.supernova.launcher.data.SceneApplyAnimation.CUSTOM -> R.string.scene_animation_custom
        }

    private fun sceneCustomTransitionSummary(context: Context, scene: Scene): String =
        scene.transition?.let { com.supernova.launcher.data.CustomTransition.parse(it) }?.name?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.scene_custom_transition_summary)

    private fun pickSceneAnimation(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val values = com.supernova.launcher.data.SceneApplyAnimation.entries
        val labels = values.map { context.getString(sceneApplyAnimationLabel(it)) }.toTypedArray()
        val checked = values.indexOf(scene.applyAnimation)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_change_animation)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                dialog.dismiss()
                chooseSceneAnimation(context, viewModel, scene, values[which])
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun chooseSceneAnimation(
        context: Context,
        viewModel: LauncherViewModel,
        scene: Scene,
        chosen: com.supernova.launcher.data.SceneApplyAnimation
    ) {
        val pinned = scene.transition?.let { com.supernova.launcher.data.CustomTransition.parse(it) }
        val current = com.supernova.launcher.data.CustomTransitionStore.raw(context)
            ?.let { com.supernova.launcher.data.CustomTransition.parse(it) }
        val custom = pinned ?: current
        if (chosen == com.supernova.launcher.data.SceneApplyAnimation.CUSTOM && custom == null) {
            openSceneTransitionBuilder(context, scene)
            return
        }
        var next = scene.copy(
            applyAnimation = chosen,
            updatedAt = System.currentTimeMillis()
        )
        if (chosen == com.supernova.launcher.data.SceneApplyAnimation.CUSTOM && pinned == null && custom != null) {
            next = next.copy(transition = com.supernova.launcher.data.CustomTransition.encode(custom))
        }
        save(viewModel, viewModel.scenes.value.map { if (it.id == scene.id) next else it })
    }

    private fun openSceneTransitionBuilder(context: Context, scene: Scene) {
        val spec = scene.transition?.takeIf {
            com.supernova.launcher.data.CustomTransition.parse(it) != null
        } ?: com.supernova.launcher.data.CustomTransitionStore.raw(context)?.takeIf {
            com.supernova.launcher.data.CustomTransition.parse(it) != null
        }
        val intent = android.content.Intent(
            context,
            com.supernova.launcher.ui.CustomTransitionBuilderActivity::class.java
        )
            .putExtra(com.supernova.launcher.ui.CustomTransitionBuilderActivity.EXTRA_SCENE_ID, scene.id)
            .putExtra(com.supernova.launcher.ui.CustomTransitionBuilderActivity.EXTRA_SCENE_SPEC, spec.orEmpty())
        if (context !is android.app.Activity) {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun toggleTransitionPin(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val next = if (scene.transition.isNullOrBlank()) {
            val raw = com.supernova.launcher.data.CustomTransitionStore.raw(context)
            if (raw.isNullOrBlank()) {
                Toast.makeText(context, R.string.labs_custom_transition_invalid, Toast.LENGTH_SHORT).show()
                return
            }
            scene.copy(transition = raw, updatedAt = System.currentTimeMillis())
        } else {
            scene.copy(transition = null, updatedAt = System.currentTimeMillis())
        }
        save(
            viewModel,
            viewModel.scenes.value.map { if (it.id == scene.id) next else it }
        )
    }

    private fun createScene(context: Context, viewModel: LauncherViewModel) {
        val input = EditText(context).apply { setSingleLine() }
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_new)
            .setView(wrapper)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) {
                    Toast.makeText(context, R.string.scene_name_required, Toast.LENGTH_SHORT).show()
                } else {
                    viewModel.createScene(name) { scene ->
                        Toast.makeText(context, context.getString(R.string.scene_saved, scene.values.size), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun renameScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val input = EditText(context).apply {
            setText(scene.name)
            setSingleLine()
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_rename)
            .setView(input)
            .setPositiveButton(R.string.save) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotBlank()) {
                    save(
                        viewModel,
                        viewModel.scenes.value.map {
                            if (it.id == scene.id) it.copy(name = name, updatedAt = System.currentTimeMillis()) else it
                        }
                    )
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_delete)
            .setMessage(context.getString(R.string.scene_delete_message, scene.name))
            .setPositiveButton(R.string.remove) { _, _ ->
                viewModel.deleteScene(scene.id)
                Toast.makeText(context, R.string.scene_deleted, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmUpdateScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_update_confirm_title)
            .setMessage(context.getString(R.string.scene_update_confirm_message, scene.name))
            .setPositiveButton(R.string.scene_update) { _, _ ->
                viewModel.updateScene(scene.id)
                Toast.makeText(context, context.getString(R.string.scene_updated, scene.name), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun scheduleScene(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val minute = scene.triggerMinute
        TimePickerDialog(
            context,
            { _, hour, min -> chooseDays(context, viewModel, scene, hour * 60 + min) },
            minute?.div(60) ?: 8,
            minute?.rem(60) ?: 0,
            true
        ).show()
    }

    private fun weekdayShortNames(context: Context): List<String> = (1..7).map { iso ->
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, iso - 1)
        }
        AppFormat.date(context, cal.timeInMillis, AppFormat.WEEKDAY)
    }

    private fun chooseDays(
        context: Context,
        viewModel: LauncherViewModel,
        scene: Scene,
        minute: Int
    ) {
        val labels = weekdayShortNames(context).toTypedArray()
        val chosen = BooleanArray(7) { scene.days.isEmpty() || (it + 1) in scene.days }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_days)
            .setMultiChoiceItems(labels, chosen) { _, which, checked -> chosen[which] = checked }
            .setPositiveButton(R.string.save, null)
            .setNeutralButton(R.string.scene_schedule_off) { _, _ ->
                save(
                    viewModel,
                    viewModel.scenes.value.map {
                        if (it.id == scene.id) it.copy(triggerMinute = null, days = emptySet()) else it
                    }
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val selected = chosen.indices.filter { chosen[it] }.map { it + 1 }.toSet()
                if (selected.isEmpty()) {
                    Toast.makeText(context, R.string.scene_days_required, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val days = if (selected.size == 7) emptySet() else selected
                dialog.dismiss()
                save(
                    viewModel,
                    viewModel.scenes.value.map {
                        if (it.id == scene.id) it.copy(triggerMinute = minute, days = days) else it
                    }
                )
            }
        }
        dialog.show()
    }

    private fun triggerSummary(context: Context, scene: Scene): String? {
        val parts = mutableListOf<String>()
        scheduleSummary(context, scene)?.let(parts::add)
        legacyConditionSummary(context, scene)?.let(parts::add)
        val groups = AutomationStore.conditionGroups(context)
        val activationTree = scene.activationTree
        if (activationTree != null) {
            if (ConditionTrees.hasAnyCondition(activationTree, groups)) {
                parts += ConditionTreeUi.summary(context, activationTree, groups)
            }
        } else if (scene.conditions.isNotEmpty()) {
            parts += scene.conditions.joinToString(", ") {
                ContextualDockSettings.conditionLabel(context, it)
            }
        }
        val deactivationTree = scene.deactivationTree
        if (deactivationTree != null) {
            if (ConditionTrees.hasAnyCondition(deactivationTree, groups)) {
                parts += context.getString(
                    R.string.scene_subtitle_ends,
                    ConditionTreeUi.summary(context, deactivationTree, groups)
                )
            }
        } else if (scene.deactivateOn.isNotEmpty()) {
            parts += context.getString(
                R.string.scene_subtitle_ends,
                scene.deactivateOn.joinToString(" / ") {
                    ContextualDockSettings.conditionLabel(context, it)
                }
            )
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun configureConditions(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val group = RadioGroup(context).apply { orientation = RadioGroup.VERTICAL }
        val labels = listOf(
            R.string.scene_conditions_any to null,
            R.string.scene_conditions_charging to ChargingCondition.CHARGING,
            R.string.scene_conditions_full to ChargingCondition.FULL,
            R.string.scene_conditions_not_charging to ChargingCondition.NOT_CHARGING
        )
        labels.forEachIndexed { index, (label, condition) ->
            group.addView(RadioButton(context).apply {
                id = index + 100
                setText(label)
                isChecked = scene.charging == condition
            })
        }
        val keyword = EditText(context).apply {
            setSingleLine()
            hint = context.getString(R.string.scene_calendar_keyword_hint)
            setText(scene.calendarKeyword.orEmpty())
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), context.dp(8))
            addView(group)
            addView(TextView(context).apply {
                text = context.getString(R.string.scene_calendar_keyword)
                setPadding(0, context.dp(12), 0, 0)
            })
            addView(keyword)
            addView(TextView(context).apply {
                text = context.getString(R.string.scene_conditions_help)
                textSize = 12f
                setPadding(0, context.dp(8), 0, 0)
            })
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_conditions)
            .setView(column)
            .setPositiveButton(R.string.save) { _, _ ->
                val selected = labels.getOrNull(group.checkedRadioButtonId - 100)?.second
                val text = keyword.text.toString().trim().ifBlank { null }
                if (text != null &&
                    ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALENDAR) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    if (context is android.app.Activity) {
                        ActivityCompat.requestPermissions(
                            context, arrayOf(android.Manifest.permission.READ_CALENDAR), 710
                        )
                    } else {
                        Toast.makeText(context, R.string.scene_calendar_permission, Toast.LENGTH_LONG).show()
                    }
                }
                save(
                    viewModel,
                    viewModel.scenes.value.map {
                        if (it.id == scene.id) {
                            it.copy(charging = selected, calendarKeyword = text, updatedAt = System.currentTimeMillis())
                        } else it
                    }
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun editPriority(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val input = EditText(context).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(scene.priority.toString())
            hint = context.getString(R.string.scene_priority_hint)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_priority)
            .setMessage(R.string.scene_priority_message)
            .setView(DialogField.wrap(input))
            .setPositiveButton(R.string.save) { _, _ ->
                val priority = input.text?.toString()?.trim()?.toIntOrNull() ?: 0
                save(
                    viewModel,
                    viewModel.scenes.value.map {
                        if (it.id == scene.id) it.copy(priority = priority, updatedAt = System.currentTimeMillis()) else it
                    }
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun editConditionList(
        context: Context,
        viewModel: LauncherViewModel,
        scene: Scene,
        deactivate: Boolean
    ) {
        val groups = AutomationStore.conditionGroups(context)
        val initial = if (deactivate) {
            scene.deactivationTree ?: ConditionTrees.fromConditions(
                scene.deactivateOn, ConditionNodeKind.OR
            )
        } else {
            scene.activationTree ?: ConditionTrees.fromConditions(
                scene.conditions, ConditionNodeKind.AND
            )
        }
        ConditionTreeUi.edit(
            context = context,
            title = context.getString(
                if (deactivate) R.string.scene_deactivation_conditions else R.string.scene_activation_conditions
            ),
            initial = initial,
            groups = groups,
            allowEmpty = true,
            editingGroupId = null,
            onSave = { tree ->
                val has = ConditionTrees.hasAnyCondition(tree, groups)
                val updated = if (deactivate) {
                    scene.copy(
                        deactivationTree = if (has) tree else null,
                        deactivateOn = ConditionTrees.collectConditions(tree),
                        updatedAt = System.currentTimeMillis()
                    )
                } else {
                    scene.copy(
                        activationTree = if (has) tree else null,
                        conditions = ConditionTrees.collectConditions(tree),
                        updatedAt = System.currentTimeMillis()
                    )
                }
                save(
                    viewModel,
                    viewModel.scenes.value.map { if (it.id == scene.id) updated else it }
                )
                showSceneMenu(context, viewModel, updated)
            },
            onCancel = { showSceneMenu(context, viewModel, scene) }
        )
    }

    private fun editAutomationTiming(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        val expiry = EditText(context).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(scene.expiresAfterMinutes?.toString().orEmpty())
            hint = context.getString(R.string.scene_expires_after)
        }
        val minDuration = EditText(context).apply {
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(scene.minDurationMinutes?.toString().orEmpty())
            hint = context.getString(R.string.scene_min_duration)
        }
        val help = TextView(context).apply {
            setText(R.string.scene_timing_help)
            textSize = 12f
            setPadding(context.dp(24), context.dp(8), context.dp(24), 0)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(DialogField.wrap(expiry))
            addView(DialogField.wrap(minDuration))
            addView(help)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_expiry_min_duration)
            .setView(column)
            .setPositiveButton(R.string.save) { _, _ ->
                fun parse(field: EditText): Int? =
                    field.text?.toString()?.trim()?.toIntOrNull()?.takeIf { it > 0 }
                save(
                    viewModel,
                    viewModel.scenes.value.map {
                        if (it.id == scene.id) it.copy(
                            expiresAfterMinutes = parse(expiry),
                            minDurationMinutes = parse(minDuration),
                            updatedAt = System.currentTimeMillis()
                        ) else it
                    }
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun pickSceneMacros(context: Context, viewModel: LauncherViewModel, scene: Scene) {
        fun choose(currentId: String, then: (String?) -> Unit) {
            val macros = com.supernova.launcher.automation.AutomationMacros.list(context)
            val labels = listOf(context.getString(R.string.scene_macro_none)) +
                macros.map { macro ->
                    val label = "!${macro.token} — ${macro.name.ifBlank { macro.token }}"
                    if (com.supernova.launcher.automation.AutomationMacros.runnableWithoutArguments(macro)) {
                        label
                    } else {
                        context.getString(R.string.scene_macro_needs_args_option, label)
                    }
                } +
                context.getString(R.string.macro_manage)
            val selected = currentId.takeIf { it.isNotBlank() }
                ?.let { id -> macros.indexOfFirst { it.id == id } + 1 }?.coerceAtLeast(0) ?: 0
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.scene_macros)
                .setSingleChoiceItems(labels.toTypedArray(), selected) { dialog, which ->
                    dialog.dismiss()
                    when {
                        which == 0 -> then(null)
                        which <= macros.size -> {
                            val chosen = macros[which - 1]
                            if (!com.supernova.launcher.automation.AutomationMacros.runnableWithoutArguments(chosen)) {
                                Toast.makeText(
                                    context,
                                    R.string.scene_macro_needs_args_toast,
                                    Toast.LENGTH_LONG
                                ).show()
                            } else if (chosen.id != currentId) {
                                then(chosen.id)
                            }
                        }
                        else -> MacroSettings.show(context, viewModel)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        fun macroLabel(id: String?): String {
            if (id.isNullOrBlank()) return context.getString(R.string.scene_macro_none)
            return macroDisplay(context, id)
        }
        fun saveChoice(activate: Boolean, id: String?) {
            save(
                viewModel,
                viewModel.scenes.value.map {
                    if (it.id == scene.id) {
                        (if (activate) it.copy(activateMacroId = id) else it.copy(deactivateMacroId = id))
                            .copy(updatedAt = System.currentTimeMillis())
                    } else it
                }
            )
        }
        val entries = listOf<Pair<String, () -> Unit>>(
            context.getString(R.string.scene_macro_on_activate_value, macroLabel(scene.activateMacroId)) to {
                choose(scene.activateMacroId.orEmpty()) { id -> saveChoice(activate = true, id = id) }
            },
            context.getString(R.string.scene_macro_on_deactivate_value, macroLabel(scene.deactivateMacroId)) to {
                choose(scene.deactivateMacroId.orEmpty()) { id -> saveChoice(activate = false, id = id) }
            }
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.scene_macros)
            .setItems(entries.map { it.first }.toTypedArray()) { _, which -> entries[which].second() }
            .setNegativeButton(R.string.ok, null)
            .show()
    }

    private fun save(viewModel: LauncherViewModel, scenes: List<Scene>) {
        viewModel.saveScenes(scenes)
    }
}
