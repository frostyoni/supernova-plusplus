package com.supernova.launcher.ui

import android.appwidget.AppWidgetManager
import android.content.Context
import android.view.DragEvent
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.R
import com.supernova.launcher.data.AutoSurfaceStore
import com.supernova.launcher.data.ContextualDockStore
import com.supernova.launcher.data.LauncherItem
import com.supernova.launcher.data.WidgetStackMember
import com.supernova.launcher.data.WidgetStacks
import com.supernova.launcher.databinding.ItemStackMemberBinding
import com.supernova.launcher.ui.settings.ContextualDockSettings
import com.supernova.launcher.databinding.SheetStackManageBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

// Manage stack: every widget of a workspace stack in the order the cell
// swipes through, an arrow to move one and a button to take it out, and Add
// widget for one more. Nothing waits for a Save: each row writes at once and
// the list is drawn again from the model, so the sheet shows what the cell
// does.
class StackManageSheet private constructor(
    private val context: Context,
    private val viewModel: LauncherViewModel,
    private val widgets: WidgetController,
    private val itemId: String
) {

    private val binding = SheetStackManageBinding.inflate(LayoutInflater.from(context))
    private val inflater = LayoutInflater.from(context)
    private val manager = AppWidgetManager.getInstance(context)
    private val pm = context.packageManager
    private val dialog = Sheets.open(context)

    private fun open(scope: CoroutineScope) {
        dialog.setContentView(binding.root)
        binding.addWidget.setOnClickListener {
            // The picker opens over this sheet; a member it binds arrives in
            // the list above through the model.
            live()?.let(widgets::showPickerForStack)
        }
        dialog.show()
        // Every write lands in the model after the sheet opens, so the list
        // follows the model rather than the taps; the first emission draws it.
        val watching = scope.launch(start = CoroutineStart.LAZY) { viewModel.state.collect { render() } }
        dialog.setOnDismissListener { watching.cancel() }
        watching.start()
    }

    // Read live, so a write made a moment ago is what the next render lists.
    private fun live(): LauncherItem? =
        viewModel.state.value.model.items.firstOrNull { it.id == itemId }

    private fun render() {
        val current = live()
        // Gone from the model while the sheet was up (removed from another
        // window): there is nothing left to curate.
        if (current == null) {
            dialog.dismiss()
            return
        }
        val order = WidgetStacks.order(current)
        val empty = order.isEmpty()
        binding.stackTitle.text = context.getString(R.string.stack_manage_title, order.size)
        binding.stackScroll.visibility = if (empty) View.GONE else View.VISIBLE
        binding.stackEmpty.visibility = if (empty) View.VISIBLE else View.GONE
        // An empty stack has no widget to add beside: it is a cell to take
        // off the home screen.
        binding.addWidget.visibility = if (empty) View.GONE else View.VISIBLE
        val canAdd = StackManageRows.canAdd(order.size)
        binding.addWidget.isEnabled = canAdd
        binding.addWidget.alpha = if (canAdd) 1f else DISABLED_ALPHA
        binding.addWidgetHint.text = if (canAdd) {
            context.getString(R.string.stack_manage_add_desc)
        } else {
            context.getString(R.string.stack_manage_full, WidgetStacks.MAX_MEMBERS)
        }
        bindRows(current, order)
    }

    private fun bindRows(current: LauncherItem, order: List<WidgetStackMember>) {
        binding.stackRows.removeAllViews()
        StackManageRows.rows(order.size, current.widgetStackFront).forEach { row ->
            val rowView = ItemStackMemberBinding.inflate(inflater, binding.stackRows, false)
            bindRow(rowView, order[row.index], row, canPop = order.size > 1)
            binding.stackRows.addView(rowView.root)
        }
    }

    private fun bindRow(
        rowView: ItemStackMemberBinding,
        member: WidgetStackMember,
        row: StackManageRows.Row,
        canPop: Boolean
    ) {
        val info = member.appWidgetId?.let { id -> runCatching { manager.getAppWidgetInfo(id) }.getOrNull() }
        // A widget whose provider is gone keeps its row: it can still be
        // moved out of the way and removed.
        val icon = info?.let { info ->
            runCatching { info.loadIcon(context, context.resources.displayMetrics.densityDpi) }.getOrNull()
        }
            ?: AppCompatResources.getDrawable(context, R.drawable.ic_menu_widgets)
        rowView.memberIcon.setImageDrawable(icon)
        val label = info?.let { info -> runCatching { info.loadLabel(pm) }.getOrNull() }
        rowView.memberLabel.text = label?.toString()?.takeIf { it.isNotBlank() }
            ?: member.provider.ifBlank { context.getString(R.string.widget) }
        rowView.memberFront.visibility = if (row.front) View.VISIBLE else View.GONE
        rowView.memberFront.text = context.getString(R.string.stack_manage_front)
        rowView.memberSurface.text = surfaceLabel(member)
        rowView.memberSurface.setOnClickListener { chooseSurfaceRule(member) }
        rowView.memberText.setOnClickListener { chooseSurfaceRule(member) }
        // The ends of the list cannot move outward.
        rowView.memberMoveUp.isEnabled = row.canMoveUp
        rowView.memberMoveUp.alpha = if (row.canMoveUp) 1f else DISABLED_ALPHA
        rowView.memberMoveUp.setOnClickListener {
            viewModel.moveStackMember(itemId, row.index, row.index - 1)
        }
        rowView.memberMoveDown.isEnabled = row.canMoveDown
        rowView.memberMoveDown.alpha = if (row.canMoveDown) 1f else DISABLED_ALPHA
        rowView.memberMoveDown.setOnClickListener {
            viewModel.moveStackMember(itemId, row.index, row.index + 1)
        }
        // Pop out keeps the widget alive on a free home cell; Remove deletes it.
        rowView.memberPopOut.isEnabled = canPop
        rowView.memberPopOut.alpha = if (canPop) 1f else DISABLED_ALPHA
        rowView.memberPopOut.setOnClickListener {
            viewModel.extractStackMember(itemId, row.index) { ok ->
                if (!ok) {
                    android.widget.Toast.makeText(
                        context, R.string.widget_pop_out_no_room, android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
        rowView.memberRemove.setOnClickListener {
            // The id the stack drops is deleted here, or the orphan sweep
            // finds a widget nothing points at.
            viewModel.removeStackMemberAt(itemId, row.index) { freed ->
                freed?.let(widgets::releaseWidgetId)
            }
        }
        // Drag the handle onto another row to reorder; arrows stay for a11y.
        rowView.memberDrag.setOnLongClickListener { handle ->
            val shadow = View.DragShadowBuilder(rowView.root)
            handle.startDragAndDrop(
                android.content.ClipData.newPlainText("stack", row.index.toString()),
                shadow,
                row.index,
                0
            )
            true
        }
        rowView.root.setOnDragListener { _, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> true
                DragEvent.ACTION_DROP -> {
                    val from = event.localState as? Int ?: return@setOnDragListener false
                    if (from != row.index) {
                        viewModel.moveStackMember(itemId, from, row.index)
                    }
                    true
                }
                DragEvent.ACTION_DRAG_ENDED -> true
                else -> true
            }
        }
    }

    private fun surfaceKey(member: WidgetStackMember): String = AutoSurfaceStore.memberKey(itemId, member)

    private fun surfaceLabel(member: WidgetStackMember): String {
        val ruleId = AutoSurfaceStore.link(context, surfaceKey(member))
        val rule = ContextualDockStore.rules(context).firstOrNull { it.id == ruleId }
            ?: return context.getString(R.string.auto_surface_link_none)
        return context.getString(
            R.string.auto_surface_link,
            ContextualDockSettings.rulePickerLabel(context, rule, ContextualDockStore.rules(context))
        )
    }

    // Pick the contextual rule this member comes forward for; it applies at once.
    private fun chooseSurfaceRule(member: WidgetStackMember) {
        val key = surfaceKey(member)
        val rules = ContextualDockStore.rules(context)
        if (rules.isEmpty()) {
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.auto_surface_pick_title)
                .setMessage(R.string.auto_surface_no_contexts)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val labels = (listOf(context.getString(R.string.auto_surface_never)) +
            rules.map { ContextualDockSettings.rulePickerLabel(context, it, rules) }).toTypedArray()
        val checked = rules.indexOfFirst { it.id == AutoSurfaceStore.link(context, key) } + 1
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.auto_surface_pick_title)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val picked = rules.getOrNull(which - 1)?.id
                AutoSurfaceStore.setLink(context, key, picked)
                dialog.dismiss()
                if (picked != null && !ContextualDockStore.isEnabled(context)) {
                    android.widget.Toast.makeText(
                        context, R.string.auto_surface_needs_context, android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                widgets.refreshStackFronts()
                render()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    companion object {
        fun show(
            context: Context,
            scope: CoroutineScope,
            viewModel: LauncherViewModel,
            widgets: WidgetController,
            item: LauncherItem
        ) = StackManageSheet(context, viewModel, widgets, item.id).open(scope)

        private const val DISABLED_ALPHA = 0.4f
    }
}
