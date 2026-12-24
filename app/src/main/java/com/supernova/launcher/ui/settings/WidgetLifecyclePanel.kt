@file:Suppress("LongMethod", "MagicNumber", "MaxLineLength", "CyclomaticComplexMethod", "ReturnCount", "NestedBlockDepth")

package com.supernova.launcher.ui.settings

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.supernova.launcher.LauncherActivity
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationEventSource
import com.supernova.launcher.automation.AutomationEventType
import com.supernova.launcher.automation.AutomationHistory
import com.supernova.launcher.data.ContainerType
import com.supernova.launcher.data.ItemType
import com.supernova.launcher.data.WidgetStacks
import com.supernova.launcher.feed.FeaturedType
import com.supernova.launcher.ui.LauncherViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Phase B widget lifecycle monitor: current widget bindings (with missing
// providers called out) plus meaningful lifecycle events from the shared
// automation history. Never lists routine widget refreshes.
object WidgetLifecyclePanel {

    private enum class EntryKind {
        NATIVE,
        WIDGET,
        PLACEHOLDER,
        POPUP,
        FEED,
        PANEL,
        SEARCH_BAR
    }

    private data class Entry(
        val title: String,
        val detail: String,
        val value: String,
        val ok: Boolean,
        val kind: EntryKind,
        val itemId: String? = null,
        val cardId: String? = null,
        val page: Int? = null,
        val providerPackage: String? = null
    )

    fun show(
        context: Context,
        viewModel: LauncherViewModel,
        actions: SettingsCatalogue.Actions = SettingsCatalogue.Actions()
    ) {
        val state = viewModel.state.value
        val entries = inspect(context, state.model.items, state.prefs.searchBarWidgetId, state.model.feedCards)
        val broken = entries.count { !it.ok }
        val sheet = AutomationUi.sheet(
            context,
            R.string.automation_widget_lifecycle,
            buildString {
                append(
                    context.resources.getQuantityString(
                        R.plurals.widget_lifecycle_count, entries.size, entries.size
                    )
                )
                if (broken > 0) {
                    append(" · ")
                    append(
                        context.resources.getQuantityString(
                            R.plurals.widget_lifecycle_attention_count, broken, broken
                        )
                    )
                }
            }
        )
        sheet.section(R.string.widget_lifecycle_current)
        if (broken > 0) {
            sheet.note(context.getString(R.string.widget_lifecycle_broken_note))
        }
        if (entries.isEmpty()) {
            sheet.note(context.getString(R.string.widget_lifecycle_none))
        } else {
            entries.sortedBy { it.ok }.forEach { entry ->
                sheet.row(
                    title = entry.title,
                    subtitle = entry.detail,
                    icon = if (entry.ok) R.drawable.ic_menu_widgets else R.drawable.ic_settings_warn,
                    iconColor = if (entry.ok) AutomationUi.mutedColor(context) else AutomationUi.warnColor(context),
                    value = entry.value,
                    valueColor = if (entry.ok) null else AutomationUi.warnColor(context),
                    end = if (entry.ok) null else R.drawable.ic_settings_chevron,
                    onClick = if (entry.ok) {
                        null
                    } else {
                        {
                            sheet.dialog.dismiss()
                            showFixSheet(context, viewModel, actions, entry)
                        }
                    }
                )
            }
        }
        sheet.section(R.string.widget_lifecycle_events)
        val events = AutomationHistory.events(context)
            .filter { it.source == AutomationEventSource.WIDGET }
            .takeLast(30)
            .reversed()
        if (events.isEmpty()) {
            sheet.note(context.getString(R.string.widget_lifecycle_events_empty))
        } else {
            val now = System.currentTimeMillis()
            val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(now))
            events.forEach { event ->
                val stamp = if (SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(event.atMs)) == today) {
                    timeFormat.format(Date(event.atMs))
                } else {
                    SimpleDateFormat("MMM d HH:mm", Locale.getDefault()).format(Date(event.atMs))
                }
                val relative = DateUtils.getRelativeTimeSpanString(
                    event.atMs, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE
                ).toString()
                val lines = buildList {
                    appendDetail(this, event.detail)
                    add("$stamp · $relative")
                }
                val ok = event.type != AutomationEventType.FAILED &&
                    event.type != AutomationEventType.SUPPRESSED
                sheet.row(
                    title = event.title,
                    subtitle = lines.joinToString("\n"),
                    icon = if (ok) R.drawable.ic_menu_widgets else R.drawable.ic_settings_warn,
                    iconColor = if (ok) AutomationUi.mutedColor(context) else AutomationUi.warnColor(context),
                    value = eventTypeLabel(context, event.type),
                    valueColor = if (ok) null else AutomationUi.warnColor(context),
                    end = null
                )
            }
        }
        sheet.primaryButton(R.string.ok) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun showFixSheet(
        context: Context,
        viewModel: LauncherViewModel,
        actions: SettingsCatalogue.Actions,
        entry: Entry
    ) {
        val sheet = AutomationUi.sheetText(context, entry.title, entry.detail)
        var count = 0
        fun actionRow(
            @StringRes title: Int,
            @StringRes subtitle: Int,
            @DrawableRes icon: Int,
            warn: Boolean = false,
            onClick: () -> Unit
        ) {
            count++
            sheet.row(
                title = context.getString(title),
                subtitle = context.getString(subtitle),
                icon = icon,
                iconColor = if (warn) AutomationUi.warnColor(context) else AutomationUi.mutedColor(context),
                onClick = {
                    sheet.dialog.dismiss()
                    onClick()
                }
            )
        }

        entry.itemId?.let { itemId ->
            actionRow(
                R.string.widget_lifecycle_fix_show_home,
                R.string.widget_lifecycle_fix_show_home_subtitle,
                R.drawable.ic_menu_home
            ) { showOnHome(context, entry.page) }
            if (entry.kind == EntryKind.WIDGET || entry.kind == EntryKind.PLACEHOLDER) {
                actionRow(
                    R.string.widget_lifecycle_fix_remove_widget,
                    R.string.widget_lifecycle_fix_remove_widget_subtitle,
                    R.drawable.ic_menu_remove,
                    warn = true
                ) {
                    confirmAction(
                        context = context,
                        title = context.getString(R.string.widget_lifecycle_fix_remove_widget),
                        message = context.getString(R.string.widget_lifecycle_fix_remove_widget_confirm),
                        toast = R.string.widget_lifecycle_removed
                    ) { viewModel.removeItem(itemId) }
                }
            }
            if (entry.kind == EntryKind.POPUP) {
                actionRow(
                    R.string.widget_lifecycle_fix_clear_popup,
                    R.string.widget_lifecycle_fix_clear_popup_subtitle,
                    R.drawable.ic_menu_remove,
                    warn = true
                ) {
                    confirmAction(
                        context = context,
                        title = context.getString(R.string.widget_lifecycle_fix_clear_popup),
                        message = context.getString(R.string.widget_lifecycle_fix_clear_popup_confirm),
                        toast = R.string.widget_lifecycle_popup_cleared
                    ) { viewModel.clearPopupWidget(itemId) }
                }
            }
        }
        entry.providerPackage?.let { pkg ->
            if (isInstalled(context, pkg)) {
                actionRow(
                    R.string.widget_lifecycle_fix_app_info,
                    R.string.widget_lifecycle_fix_app_info_subtitle,
                    R.drawable.ic_menu_info
                ) { openAppInfo(context, pkg) }
            }
        }
        when (entry.kind) {
            EntryKind.FEED -> entry.cardId?.let { cardId ->
                actionRow(
                    R.string.widget_lifecycle_fix_remove_feed,
                    R.string.widget_lifecycle_fix_remove_feed_subtitle,
                    R.drawable.ic_menu_remove,
                    warn = true
                ) {
                    confirmAction(
                        context = context,
                        title = context.getString(R.string.widget_lifecycle_fix_remove_feed),
                        message = context.getString(R.string.widget_lifecycle_fix_remove_feed_confirm),
                        toast = R.string.widget_lifecycle_feed_removed
                    ) { viewModel.removeFeedCard(cardId) }
                }
            }
            EntryKind.PANEL -> entry.cardId?.let { cardId ->
                actionRow(
                    R.string.widget_lifecycle_fix_remove_panel,
                    R.string.widget_lifecycle_fix_remove_panel_subtitle,
                    R.drawable.ic_menu_remove,
                    warn = true
                ) {
                    confirmAction(
                        context = context,
                        title = context.getString(R.string.widget_lifecycle_fix_remove_panel),
                        message = context.getString(R.string.widget_lifecycle_fix_remove_panel_confirm),
                        toast = R.string.widget_lifecycle_panel_removed
                    ) { viewModel.removeFeedCard(cardId) }
                }
            }
            EntryKind.SEARCH_BAR -> actionRow(
                R.string.widget_lifecycle_fix_open_search,
                R.string.widget_lifecycle_fix_open_search_subtitle,
                R.drawable.ic_menu_settings
            ) { actions.openSection(R.string.settings_section_search) }
            else -> Unit
        }
        if (count == 0) {
            sheet.note(context.getString(R.string.widget_lifecycle_fix_none))
        }
        sheet.primaryButton(R.string.cancel) { sheet.dialog.dismiss() }
        sheet.show()
    }

    private fun confirmAction(
        context: Context,
        title: String,
        message: String,
        @StringRes toast: Int,
        action: () -> Unit
    ) {
        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.remove) { _, _ ->
                action()
                Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showOnHome(context: Context, page: Int?) {
        val launcher = LauncherActivity.live()
        if (launcher == null) {
            Toast.makeText(context, R.string.widget_lifecycle_home_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        launcher.landOnHiddenPage(page ?: 0)
        (context as? Activity)?.finish()
    }

    private fun isInstalled(context: Context, packageName: String): Boolean =
        runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.isSuccess

    private fun openAppInfo(context: Context, packageName: String) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        )
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure {
                Toast.makeText(context, R.string.widget_lifecycle_open_app_failed, Toast.LENGTH_SHORT).show()
            }
    }

    private fun appendDetail(lines: MutableList<String>, detail: String) {
        detail.takeIf { it.isNotBlank() }?.let(lines::add)
    }

    private fun providerPackage(provider: String?): String? =
        provider?.substringBefore('/')?.takeIf { it.isNotBlank() }

    private fun inspect(
        context: Context,
        items: List<com.supernova.launcher.data.LauncherItem>,
        searchBarWidgetId: Int,
        feedCards: List<com.supernova.launcher.feed.FeedCard>
    ): List<Entry> {
        val manager = AppWidgetManager.getInstance(context)
        fun info(id: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(id) }.getOrNull()
        fun providerLabel(provider: String?, id: Int?): String {
            val label = id?.let(::info)?.let { info ->
                runCatching { info.loadLabel(context.packageManager).toString() }.getOrNull()
            }
            if (!label.isNullOrBlank()) return label
            val raw = provider.orEmpty()
            if (raw.isBlank()) return context.getString(R.string.widget)
            val pkg = raw.substringBefore('/')
            return pkg.substringAfterLast('.').ifBlank { pkg }
        }

        val entries = mutableListOf<Entry>()
        for (item in items) {
            val title = item.label.ifBlank { context.getString(R.string.widget) }
            val homePage = item.page.takeIf { item.container == ContainerType.WORKSPACE }
            if (item.itemType == ItemType.WIDGET) {
                when {
                    item.nativeWidgetKind.isNotEmpty() -> entries += Entry(
                        title = title,
                        detail = context.getString(R.string.widget_lifecycle_native_detail, item.nativeWidgetKind),
                        value = context.getString(R.string.widget_kind_native),
                        ok = true,
                        kind = EntryKind.NATIVE
                    )
                    item.appWidgetId == null && item.widgetStack.isEmpty() -> entries += Entry(
                        title = title,
                        detail = context.getString(R.string.widget_lifecycle_unbound_detail),
                        value = context.getString(R.string.widget_kind_placeholder),
                        ok = false,
                        kind = EntryKind.PLACEHOLDER,
                        itemId = item.id,
                        page = homePage
                    )
                    else -> {
                        val order = WidgetStacks.order(item)
                        val ids = order.mapNotNull { it.appWidgetId }
                        val missingMember = order.firstOrNull { it.appWidgetId?.let(::info) == null }
                        val missing = ids.count { info(it) == null }
                        val stacked = order.size > 1
                        val provider = if (missing > 0) {
                            missingMember?.provider ?: item.widgetProvider
                        } else {
                            order.firstOrNull()?.provider ?: item.widgetProvider
                        }
                        val detail = if (missing > 0) {
                            context.getString(R.string.widget_lifecycle_missing_widget, missing, ids.size)
                        } else {
                            providerLabel(provider, ids.firstOrNull())
                        }
                        entries += Entry(
                            title = title,
                            detail = detail,
                            value = if (stacked) context.getString(R.string.widget_kind_stack, order.size)
                            else context.getString(R.string.widget_kind_app),
                            ok = missing == 0,
                            kind = EntryKind.WIDGET,
                            itemId = item.id,
                            page = homePage,
                            providerPackage = providerPackage(provider).takeIf { missing > 0 }
                        )
                    }
                }
            }
            item.popupWidget?.let { popup ->
                val id = popup.appWidgetId
                val ok = id != null && info(id) != null
                val popupLabel = providerLabel(popup.provider, id)
                entries += Entry(
                    title = item.label.ifBlank { popupLabel },
                    detail = if (ok) context.getString(
                        R.string.widget_lifecycle_popup_detail,
                        popupLabel
                    ) else context.getString(R.string.widget_lifecycle_missing_widget, 1, 1),
                    value = context.getString(R.string.widget_kind_popup),
                    ok = ok,
                    kind = EntryKind.POPUP,
                    itemId = item.id,
                    page = homePage,
                    providerPackage = providerPackage(popup.provider).takeIf { !ok }
                )
            }
        }
        feedCards.forEach { card ->
            val isWidget = card.featuredType == FeaturedType.WIDGET.name || card.appWidgetId != null
            if (!isWidget) return@forEach
            val id = card.appWidgetId
            val ok = id != null && info(id) != null
            val panel = card.shortcutPanel
            entries += Entry(
                title = card.name.ifBlank { context.getString(R.string.widget) },
                detail = when {
                    panel && ok -> context.getString(
                        R.string.widget_lifecycle_panel_detail, providerLabel(card.widgetProvider, id)
                    )
                    panel -> context.getString(R.string.widget_lifecycle_unbound_panel_detail)
                    ok -> context.getString(
                        R.string.widget_lifecycle_feed_detail, providerLabel(card.widgetProvider, id)
                    )
                    else -> context.getString(R.string.widget_lifecycle_unbound_feed_detail)
                },
                value = context.getString(if (panel) R.string.widget_kind_panel else R.string.widget_kind_feed),
                ok = ok,
                kind = if (panel) EntryKind.PANEL else EntryKind.FEED,
                cardId = card.id,
                providerPackage = providerPackage(card.widgetProvider).takeIf { !ok }
            )
        }
        if (searchBarWidgetId != 0) {
            val ok = info(searchBarWidgetId) != null
            entries += Entry(
                title = context.getString(R.string.widget_kind_search_bar),
                detail = if (ok) providerLabel(null, searchBarWidgetId)
                else context.getString(R.string.widget_lifecycle_missing_widget, 1, 1),
                value = context.getString(R.string.widget_kind_search_bar),
                ok = ok,
                kind = EntryKind.SEARCH_BAR
            )
        }
        return entries
    }

    private fun eventTypeLabel(context: Context, type: AutomationEventType): String = context.getString(
        when (type) {
            AutomationEventType.TRIGGERED -> R.string.automation_event_triggered
            AutomationEventType.EVALUATED -> R.string.automation_event_evaluated
            AutomationEventType.QUALIFIED -> R.string.automation_event_qualified
            AutomationEventType.SELECTED -> R.string.automation_event_selected
            AutomationEventType.APPLIED -> R.string.automation_event_applied
            AutomationEventType.FAILED -> R.string.automation_event_failed
            AutomationEventType.SUPPRESSED -> R.string.automation_event_suppressed
        }
    )
}
