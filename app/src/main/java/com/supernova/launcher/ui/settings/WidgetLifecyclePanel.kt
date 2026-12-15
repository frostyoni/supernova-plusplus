@file:Suppress("LongMethod", "MagicNumber", "MaxLineLength", "CyclomaticComplexMethod", "ReturnCount", "NestedBlockDepth")

package com.supernova.launcher.ui.settings

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.text.format.DateUtils
import com.supernova.launcher.R
import com.supernova.launcher.automation.AutomationEventSource
import com.supernova.launcher.automation.AutomationEventType
import com.supernova.launcher.automation.AutomationHistory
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

    private data class Entry(
        val title: String,
        val detail: String,
        val value: String,
        val ok: Boolean
    )

    fun show(context: Context, viewModel: LauncherViewModel) {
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
                    end = null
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

    private fun appendDetail(lines: MutableList<String>, detail: String) {
        detail.takeIf { it.isNotBlank() }?.let(lines::add)
    }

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
            if (item.itemType == ItemType.WIDGET) {
                when {
                    item.nativeWidgetKind.isNotEmpty() -> entries += Entry(
                        title = title,
                        detail = context.getString(R.string.widget_lifecycle_native_detail, item.nativeWidgetKind),
                        value = context.getString(R.string.widget_kind_native),
                        ok = true
                    )
                    item.appWidgetId == null && item.widgetStack.isEmpty() -> entries += Entry(
                        title = title,
                        detail = context.getString(R.string.widget_lifecycle_unbound_detail),
                        value = context.getString(R.string.widget_kind_placeholder),
                        ok = false
                    )
                    else -> {
                        val order = WidgetStacks.order(item)
                        val ids = order.mapNotNull { it.appWidgetId }
                        val missing = ids.count { info(it) == null }
                        val stacked = order.size > 1
                        val provider = order.firstOrNull()?.provider ?: item.widgetProvider
                        val detail = if (missing > 0) {
                            context.getString(R.string.widget_lifecycle_missing_provider, missing, ids.size)
                        } else {
                            providerLabel(provider, ids.firstOrNull())
                        }
                        entries += Entry(
                            title = title,
                            detail = detail,
                            value = if (stacked) context.getString(R.string.widget_kind_stack, order.size)
                            else context.getString(R.string.widget_kind_app),
                            ok = missing == 0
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
                    ) else context.getString(R.string.widget_lifecycle_missing_provider, 1, 1),
                    value = context.getString(R.string.widget_kind_popup),
                    ok = ok
                )
            }
        }
        feedCards.forEach { card ->
            val isWidget = card.featuredType == FeaturedType.WIDGET.name || card.appWidgetId != null
            if (!isWidget) return@forEach
            val id = card.appWidgetId
            val ok = id != null && info(id) != null
            entries += Entry(
                title = card.name.ifBlank { context.getString(R.string.widget) },
                detail = if (ok) context.getString(
                    R.string.widget_lifecycle_feed_detail, providerLabel(card.widgetProvider, id)
                ) else context.getString(R.string.widget_lifecycle_unbound_feed_detail),
                value = context.getString(R.string.widget_kind_feed),
                ok = ok
            )
        }
        if (searchBarWidgetId != 0) {
            val ok = info(searchBarWidgetId) != null
            entries += Entry(
                title = context.getString(R.string.widget_kind_search_bar),
                detail = if (ok) providerLabel(null, searchBarWidgetId)
                else context.getString(R.string.widget_lifecycle_missing_provider, 1, 1),
                value = context.getString(R.string.widget_kind_search_bar),
                ok = ok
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
