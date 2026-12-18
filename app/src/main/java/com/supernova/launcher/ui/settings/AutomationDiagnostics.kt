@file:Suppress(
    "LongMethod", "MagicNumber", "MaxLineLength", "CyclomaticComplexMethod",
    "ComplexCondition", "LongParameterList", "NestedBlockDepth", "TooManyFunctions"
)

package com.supernova.launcher.ui.settings

import android.content.Context
import com.supernova.launcher.R
import com.supernova.launcher.SupernovaApp
import com.supernova.launcher.automation.AutomationEvent
import com.supernova.launcher.automation.AutomationHistory
import com.supernova.launcher.automation.BASELINE_KEY
import com.supernova.launcher.automation.ConditionResult
import com.supernova.launcher.automation.ContextDecision
import com.supernova.launcher.automation.ContextStatus
import com.supernova.launcher.automation.EvaluatedCondition
import com.supernova.launcher.automation.SceneDecision
import com.supernova.launcher.automation.SceneInactiveReason
import com.supernova.launcher.automation.SceneStatus
import com.supernova.launcher.automation.SuppressionReason
import com.supernova.launcher.data.ConditionNodeKind
import com.supernova.launcher.ui.LauncherViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// One place that turns the evaluator's structured SceneDecision /
// ContextDecision into the user-facing explanations. Both Settings →
// Automation and each scene's "Why is this scene active?" read the same
// decision objects and wording, never re-evaluating or reconstructing state.
object AutomationDiagnostics {

    fun hub(context: Context) =
        (context.applicationContext as? SupernovaApp)?.automation

    fun show(context: Context, viewModel: LauncherViewModel, focusSceneId: String? = null) {
        val hub = hub(context)
        val decision = hub?.latestSceneDecision()
        val contextDecision = hub?.latestContextDecision()
        val state = hub?.automationState()
        val sheet = AutomationUi.sheet(
            context,
            if (focusSceneId != null) R.string.scene_why else R.string.automation_diagnostics
        )
        if (focusSceneId != null) {
            val name = decision?.scenes?.firstOrNull { it.sceneId == focusSceneId }?.name
                ?: viewModel.scenes.value.firstOrNull { it.id == focusSceneId }?.name
                ?: hub?.sceneName(focusSceneId).orEmpty()
            if (name.isNotBlank()) sheet.setSubtitle(name)
        }
        if (state == null || decision == null) {
            sheet.note(context.getString(R.string.automation_not_evaluated))
            sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
            sheet.show()
            return
        }
        val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
        val next = decision.nextEvaluationMs
        sheet.setSubtitle(
            next?.let { context.getString(R.string.automation_next_evaluation, timeFormat.format(Date(it))) }
                ?: context.getString(R.string.automation_next_evaluation_event, context.getString(R.string.automation_next_on_event))
        )

        sheet.section(R.string.automation_section_now)
        val effectiveKey = state.effectiveSceneKey
        val effectiveName = if (effectiveKey == BASELINE_KEY) {
            context.getString(R.string.automation_baseline_snapshot)
        } else {
            decision.scenes.firstOrNull { it.sceneId == effectiveKey }?.name ?: effectiveKey
        }
        sheet.note(
            when {
                state.manualOverride -> context.getString(R.string.automation_summary_manual, effectiveName)
                effectiveKey == BASELINE_KEY -> context.getString(R.string.automation_summary_baseline)
                else -> context.getString(R.string.automation_summary_auto, effectiveName)
            }
        )
        val effectiveSubtitle = when {
            state.manualOverride -> context.getString(R.string.automation_effective_override_body)
            decision.automaticWinnerId == effectiveKey && effectiveKey != BASELINE_KEY ->
                context.getString(R.string.automation_effective_auto_body)
            state.manualBaselineSceneId == effectiveKey && effectiveKey != BASELINE_KEY ->
                context.getString(R.string.automation_effective_manual_baseline_body)
            else -> context.getString(R.string.automation_effective_baseline_body)
        }
        sheet.row(
            title = effectiveName,
            subtitle = effectiveSubtitle,
            icon = R.drawable.ic_settings_scenes,
            iconColor = AutomationUi.okColor(context),
            value = context.getString(R.string.automation_effective_label),
            valueColor = if (state.manualOverride) AutomationUi.warnColor(context) else AutomationUi.okColor(context),
            end = null
        )
        val activeContext = contextDecision?.statuses?.firstOrNull { it.ruleId == contextDecision.activeRuleId }
        if (contextDecision != null) {
            sheet.row(
                title = activeContext?.name?.ifBlank { activeContext.ruleId.take(8) }
                    ?: context.getString(R.string.automation_context_none),
                subtitle = if (activeContext != null) {
                    context.getString(R.string.automation_context_dock_effect)
                } else {
                    context.getString(R.string.automation_context_none_body)
                },
                icon = R.drawable.ic_settings_contexts,
                iconColor = if (activeContext != null) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
                value = context.getString(R.string.automation_context_value),
                end = null
            )
        }

        addDecisionResults(
            sheet, context, decision, contextDecision, focusSceneId,
            viewModel.scenes.value.firstOrNull { it.id == focusSceneId }?.name
        )
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    // Shared scene/context result rows for diagnostics and the simulator.
    internal fun addDecisionResults(
        sheet: AutomationUi.Sheet,
        context: Context,
        decision: SceneDecision,
        contextDecision: ContextDecision?,
        focusSceneId: String? = null,
        fallbackSceneName: String? = null
    ) {
        if (focusSceneId != null) {
            val focus = decision.scenes.firstOrNull { it.sceneId == focusSceneId }
            sheet.sectionText(
                focus?.name ?: fallbackSceneName ?: context.getString(R.string.automation_scenes_header)
            )
            if (focus == null) {
                sheet.note(context.getString(R.string.automation_scene_missing))
            } else {
                addScene(sheet, context, focus, decision)
            }
        } else {
            sheet.section(R.string.automation_scenes_header)
            if (decision.scenes.isEmpty()) {
                sheet.note(context.getString(R.string.automation_scenes_none))
            } else {
                decision.scenes.forEach { addScene(sheet, context, it, decision) }
            }
        }

        if (contextDecision != null && contextDecision.statuses.isNotEmpty()) {
            sheet.section(R.string.automation_contexts_header)
            contextDecision.statuses.forEach { addContext(sheet, context, it, contextDecision) }
        }
    }

    // Home long-press > Why did this change?: the current decision in one
    // glance plus the latest events that led there.
    fun showWhyChanged(context: Context, viewModel: LauncherViewModel) {
        val hub = hub(context)
        val decision = hub?.latestSceneDecision()
        val contextDecision = hub?.latestContextDecision()
        val state = hub?.automationState()
        val sheet = AutomationUi.sheet(context, R.string.automation_why_changed)
        val effectiveName = when {
            state == null -> null
            state.effectiveSceneKey == BASELINE_KEY ->
                context.getString(R.string.automation_baseline_snapshot)
            else -> decision?.scenes?.firstOrNull { it.sceneId == state.effectiveSceneKey }?.name
                ?: hub.sceneName(state.effectiveSceneKey)
        }
        val events = com.supernova.launcher.automation.AutomationHistory.events(context)
            .takeLast(8)
            .reversed()
        val lastApplied = events.firstOrNull {
            it.type == com.supernova.launcher.automation.AutomationEventType.APPLIED ||
                it.type == com.supernova.launcher.automation.AutomationEventType.SELECTED
        }
        sheet.setSubtitle(
            when {
                state == null -> context.getString(R.string.automation_not_evaluated)
                decision == null && state.effectiveSceneKey == BASELINE_KEY &&
                    !state.manualOverride -> context.getString(R.string.automation_summary_baseline)
                decision == null -> context.getString(R.string.automation_why_changed_now, effectiveName.orEmpty())
                lastApplied != null -> {
                    val minutes = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                        .format(Date(lastApplied.atMs))
                    context.getString(
                        R.string.automation_why_changed_summary,
                        effectiveName.orEmpty(),
                        minutes,
                        lastApplied.title
                    )
                }
                else -> context.getString(R.string.automation_why_changed_now, effectiveName.orEmpty())
            }
        )
        if (state != null) {
            sheet.section(R.string.automation_section_now)
            sheet.note(
                when {
                    state.manualOverride -> context.getString(
                        R.string.automation_summary_manual, effectiveName.orEmpty()
                    )
                    state.effectiveSceneKey == BASELINE_KEY ->
                        context.getString(R.string.automation_summary_baseline)
                    else -> context.getString(
                        R.string.automation_summary_auto, effectiveName.orEmpty()
                    )
                }
            )
        }
        if (decision != null) {
            sheet.section(R.string.automation_why_changed_recent)
            if (events.isEmpty()) {
                sheet.note(context.getString(R.string.automation_why_changed_no_events))
            } else {
                val format = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                events.forEach { event ->
                    val color = when (event.type) {
                        com.supernova.launcher.automation.AutomationEventType.APPLIED ->
                            AutomationUi.okColor(context)
                        com.supernova.launcher.automation.AutomationEventType.FAILED,
                        com.supernova.launcher.automation.AutomationEventType.SUPPRESSED ->
                            AutomationUi.warnColor(context)
                        else -> AutomationUi.mutedColor(context)
                    }
                    sheet.row(
                        title = event.title.ifBlank {
                            event.type.name.lowercase().replaceFirstChar(Char::uppercaseChar)
                        },
                        subtitle = listOfNotNull(
                            event.detail.takeIf { it.isNotBlank() },
                            event.source.name.lowercase().replaceFirstChar(Char::uppercaseChar) +
                                " · " + format.format(Date(event.atMs))
                        ).joinToString("\n"),
                        icon = when (event.type) {
                            com.supernova.launcher.automation.AutomationEventType.APPLIED -> R.drawable.ic_check
                            com.supernova.launcher.automation.AutomationEventType.FAILED,
                            com.supernova.launcher.automation.AutomationEventType.SUPPRESSED ->
                                R.drawable.ic_settings_warn
                            else -> R.drawable.ic_menu_info
                        },
                        iconColor = color,
                        end = null,
                        onClick = { showEventReplay(context, viewModel, event) }
                    )
                }
            }
        }
        if (decision != null) {
            sheet.section(R.string.automation_why_changed_state)
            addDecisionResults(sheet, context, decision, contextDecision, null)
        }
        sheet.secondaryButton(R.string.automation_why_changed_open) {
            sheet.dialog.dismiss()
            show(context, viewModel)
        }
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    // Replay a recorded change: show the surrounding history around its
    // timestamp and let the simulator open at that day and clock time.
    fun showEventReplay(context: Context, viewModel: LauncherViewModel, event: AutomationEvent) {
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(event.atMs))
        val dayFormat = SimpleDateFormat("EEE HH:mm", Locale.getDefault())
        val sheet = AutomationUi.sheetText(
            context, context.getString(R.string.automation_why_at, time)
        )
        val title = event.title.ifBlank { event.type.name.lowercase().replaceFirstChar(Char::uppercaseChar) }
        sheet.note(
            listOf(
                title,
                event.detail.takeIf { it.isNotBlank() },
                event.source.name.lowercase().replaceFirstChar(Char::uppercaseChar) +
                    " · " + dayFormat.format(Date(event.atMs))
            ).filterNotNull().joinToString("\n")
        )
        sheet.note(context.getString(R.string.automation_why_at_note))
        val near = AutomationHistory.events(context)
            .filter { kotlin.math.abs(it.atMs - event.atMs) <= 5 * 60_000L }
            .sortedBy { it.atMs }
        sheet.section(R.string.automation_why_at_events)
        if (near.isEmpty()) {
            sheet.note(context.getString(R.string.automation_conflict_finder_none))
        } else {
            near.forEach { item ->
                val selected = item.atMs == event.atMs && item.title == event.title
                sheet.row(
                    title = item.title.ifBlank {
                        item.type.name.lowercase().replaceFirstChar(Char::uppercaseChar)
                    },
                    subtitle = listOfNotNull(
                        item.detail.takeIf { it.isNotBlank() },
                        dayFormat.format(Date(item.atMs))
                    ).joinToString("\n"),
                    icon = if (selected) R.drawable.ic_check else R.drawable.ic_history,
                    iconColor = if (selected) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
                    value = item.type.name.lowercase().replaceFirstChar(Char::uppercaseChar),
                    end = null
                )
            }
        }
        sheet.secondaryButton(R.string.automation_why_at_open_simulator) {
            sheet.dialog.dismiss()
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = event.atMs }
            val isoDay = when (cal.get(java.util.Calendar.DAY_OF_WEEK)) {
                java.util.Calendar.MONDAY -> 1
                java.util.Calendar.TUESDAY -> 2
                java.util.Calendar.WEDNESDAY -> 3
                java.util.Calendar.THURSDAY -> 4
                java.util.Calendar.FRIDAY -> 5
                java.util.Calendar.SATURDAY -> 6
                else -> 7
            }
            AutomationSimulatorSheet.show(
                context, viewModel, isoDay,
                cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
            )
        }
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun addScene(
        sheet: AutomationUi.Sheet,
        context: Context,
        status: SceneStatus,
        decision: SceneDecision
    ) {
        val active = status.qualified && status.suppressedBy == null
        val icon = when {
            active -> R.drawable.ic_check
            status.qualified -> R.drawable.ic_settings_warn
            else -> R.drawable.ic_menu_info
        }
        val iconColor = when {
            active -> AutomationUi.okColor(context)
            status.qualified -> AutomationUi.warnColor(context)
            else -> AutomationUi.mutedColor(context)
        }
        sheet.row(
            title = status.name,
            subtitle = sceneSubtitle(context, status, decision),
            icon = icon,
            iconColor = iconColor,
            value = sceneStateLabel(context, status),
            valueColor = if (active) AutomationUi.okColor(context)
            else if (status.qualified) AutomationUi.warnColor(context) else AutomationUi.mutedColor(context),
            end = null
        )
    }

    private fun addContext(
        sheet: AutomationUi.Sheet,
        context: Context,
        status: ContextStatus,
        decision: ContextDecision
    ) {
        val active = status.qualified && status.suppressedByRuleId == null
        val stateLabel = contextLabel(context, status)
        val lines = mutableListOf<String>()
        lines += stateLabel
        status.suppressedByRuleId?.let { by ->
            val winner = decision.statuses.firstOrNull { it.ruleId == by }
            lines += context.getString(
                R.string.automation_suppressed_by,
                winner?.name?.ifBlank { winner.ruleId.take(8) } ?: by
            )
        }
        status.conditionTree?.let { lines += treeLines(context, it, root = true) }
            ?: status.conditions.forEach { cond -> lines += conditionLine(context, cond) }
        sheet.row(
            title = status.name.ifBlank { status.ruleId.take(8) },
            subtitle = lines.joinToString("\n"),
            icon = if (active) R.drawable.ic_check else R.drawable.ic_settings_contexts,
            iconColor = if (active) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
            value = context.getString(
                when {
                    !status.enabled -> R.string.automation_state_disabled
                    active -> R.string.automation_state_active
                    status.qualified -> R.string.automation_state_suppressed
                    else -> R.string.automation_state_inactive
                }
            ),
            valueColor = if (active) AutomationUi.okColor(context) else AutomationUi.mutedColor(context),
            end = null
        )
    }

    private fun sceneStateLabel(context: Context, status: SceneStatus): String = context.getString(
        when {
            !status.enabled -> R.string.automation_state_disabled
            status.qualified && status.suppressedBy == null -> R.string.automation_state_active
            status.qualified -> R.string.automation_state_suppressed
            else -> R.string.automation_state_inactive
        }
    )

    private fun sceneSubtitle(context: Context, status: SceneStatus, decision: SceneDecision): String {
        val lines = mutableListOf<String>()
        val stateLabel = when {
            !status.enabled -> context.getString(R.string.automation_state_disabled)
            status.qualified && status.suppressedBy == null -> context.getString(R.string.automation_state_active)
            status.qualified -> context.getString(R.string.automation_state_suppressed)
            else -> status.inactiveReason?.let { reasonLabel(context, it) }
                ?: context.getString(R.string.automation_state_inactive)
        }
        lines += stateLabel
        if (status.qualified && status.suppressedBy != null) {
            val by = if (status.suppressedBy == BASELINE_KEY) {
                context.getString(R.string.automation_baseline_snapshot)
            } else {
                decision.scenes.firstOrNull { it.sceneId == status.suppressedBy }?.name ?: status.suppressedBy
            }
            val reason = when (status.suppressionReason) {
                SuppressionReason.MANUAL_OVERRIDE -> context.getString(R.string.automation_reason_manual)
                SuppressionReason.MIN_DURATION -> context.getString(R.string.automation_reason_min_duration)
                else -> context.getString(R.string.automation_reason_priority)
            }
            lines += context.getString(R.string.automation_suppressed_by_reason, by, reason)
        }
        val activationTree = status.activationTree
        if (status.activation.isNotEmpty() || (activationTree != null && activationTree.kind != ConditionNodeKind.AND) ||
            (activationTree?.children?.isNotEmpty() == true)
        ) {
            if (activationTree != null) {
                lines += treeLines(context, activationTree, root = true)
            } else {
                status.activation.forEach { cond -> lines += conditionLine(context, cond) }
            }
        }
        if (status.scheduled) {
            lines += context.getString(
                if (status.scheduledFired) R.string.automation_schedule_fired
                else R.string.automation_schedule_pending
            )
        }
        val deactivationTree = status.deactivationTree
        if (status.deactivation.isNotEmpty() || deactivationTree?.children?.isNotEmpty() == true) {
            lines += context.getString(R.string.automation_exit_conditions)
            if (deactivationTree != null) {
                deactivationTree.children.forEach { child ->
                    lines += treeLines(context, child, root = true).map { "  $it" }
                }
            } else {
                status.deactivation.forEach { cond ->
                    lines += "  " + conditionLine(context, cond)
                }
            }
        }
        status.expiredAtMs?.let { expires ->
            lines += context.getString(
                R.string.automation_expires_at,
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(expires))
            )
        }
        return lines.joinToString("\n")
    }

    private fun treeLines(
        context: Context,
        eval: EvaluatedCondition,
        root: Boolean,
        indent: String = ""
    ): List<String> = when (eval.kind) {
        ConditionNodeKind.LEAF -> listOf(
            indent + (eval.leaf?.let { conditionLine(context, it) }
                ?: context.getString(R.string.automation_tree_empty_leaf))
        )
        ConditionNodeKind.NOT -> {
            val lines = mutableListOf(indent + context.getString(R.string.automation_tree_not))
            eval.children.forEach { lines += treeLines(context, it, root = false, indent = "$indent  ") }
            lines
        }
        ConditionNodeKind.AND, ConditionNodeKind.OR -> {
            val allLeaves = eval.children.all { it.kind == ConditionNodeKind.LEAF }
            val showHeader = !(root && eval.kind == ConditionNodeKind.AND && allLeaves)
            val lines = mutableListOf<String>()
            if (showHeader) {
                lines += indent + context.getString(
                    if (eval.kind == ConditionNodeKind.AND) R.string.automation_tree_and
                    else R.string.automation_tree_or
                )
            }
            val childIndent = if (showHeader) "$indent  " else indent
            eval.children.forEach { child ->
                lines += treeLines(context, child, root = false, indent = childIndent)
            }
            lines
        }
        ConditionNodeKind.GROUP -> {
            val idLabel = eval.groupId.orEmpty().take(8)
            val name = eval.groupName?.ifBlank { idLabel }
                ?: context.getString(R.string.automation_tree_missing_group, idLabel)
            val status = when {
                eval.missingGroup -> context.getString(R.string.automation_tree_group_missing)
                eval.truncated -> context.getString(R.string.automation_tree_group_truncated)
                eval.stable -> context.getString(R.string.automation_check)
                else -> context.getString(R.string.automation_cross)
            }
            val lines = mutableListOf("$indent$name ($status)")
            if (!eval.missingGroup && !eval.truncated) {
                eval.children.forEach { child ->
                    lines += treeLines(context, child, root = true, indent = "$indent  ")
                }
            }
            lines
        }
    }

    private fun conditionLine(context: Context, cond: ConditionResult): String {
        if (cond.unknown) {
            return "? ${ContextualDockSettings.conditionLabel(context, cond.condition)} (" +
                context.getString(R.string.automation_condition_unknown) + ")"
        }
        val mark = when {
            cond.stable -> context.getString(R.string.automation_check)
            cond.raw -> context.getString(R.string.automation_pending)
            else -> context.getString(R.string.automation_cross)
        }
        val delay = if (!cond.stable && cond.pendingUntilMs != null) {
            val until = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(cond.pendingUntilMs))
            " (" + context.getString(R.string.automation_waiting_until, until) + ")"
        } else ""
        return "$mark ${ContextualDockSettings.conditionLabel(context, cond.condition)}$delay"
    }

    private fun contextLabel(context: Context, status: ContextStatus): String = when {
        !status.enabled -> context.getString(R.string.automation_state_disabled)
        status.qualified && status.suppressedByRuleId == null -> context.getString(R.string.automation_state_active)
        status.qualified -> context.getString(R.string.automation_state_suppressed)
        else -> context.getString(R.string.automation_reason_conditions)
    }

    private fun reasonLabel(context: Context, reason: SceneInactiveReason): String = context.getString(
        when (reason) {
            SceneInactiveReason.DISABLED -> R.string.automation_state_disabled
            SceneInactiveReason.MANUAL_ONLY -> R.string.automation_reason_manual_only
            SceneInactiveReason.CONDITIONS_NOT_MET -> R.string.automation_reason_conditions
            SceneInactiveReason.DEACTIVATED -> R.string.automation_reason_deactivated
            SceneInactiveReason.EXPIRED -> R.string.automation_state_expired
            SceneInactiveReason.SCHEDULE_NOT_REACHED -> R.string.automation_reason_schedule_pending
            SceneInactiveReason.SCHEDULE_DISMISSED -> R.string.automation_reason_schedule_dismissed
        }
    )
}
