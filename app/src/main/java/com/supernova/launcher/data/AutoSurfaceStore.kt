package com.supernova.launcher.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.util.Calendar

// The backup form: the switch and the links. Usage counts stay on the device.
@Serializable
data class AutoSurfaceBackup(
    val enabled: Boolean = false,
    val links: Map<String, String> = emptyMap()
)

// Auto-surface settings, kept apart from LauncherPrefs. Opens are counted
// per app and hour band from this launcher only; the last pick per stack is
// what makes a member come forward once per moment, so a manual swipe holds.
object AutoSurfaceStore {
    private const val PREFS = "auto_surface"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LINKS = "links"
    private const val OPENS = "opens:"
    private const val LAST = "last:"

    private val json = Json { ignoreUnknownKeys = true }
    private val linkMap = MapSerializer(String.serializer(), String.serializer())

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, on).apply()
    }

    fun recordOpen(context: Context, packageName: String) {
        if (!isEnabled(context)) return
        val key = OPENS + packageName + ":" + band(now())
        val count = prefs(context).getInt(key, 0)
        prefs(context).edit().putInt(key, count + 1).apply()
    }

    // Each stack member's link, keyed by the stack and the member's provider.
    fun memberKey(itemId: String, member: WidgetStackMember): String =
        itemId + "|" + member.provider.ifBlank { member.appWidgetId?.toString().orEmpty() }

    fun links(context: Context): Map<String, String> = readLinks(prefs(context).getString(KEY_LINKS, null))

    fun link(context: Context, key: String): String? = links(context)[key]

    fun setLink(context: Context, key: String, ruleId: String?) {
        val next = links(context).toMutableMap()
        if (ruleId == null) next.remove(key) else next[key] = ruleId
        prefs(context).edit().putString(KEY_LINKS, json.encodeToString(linkMap, next)).apply()
    }

    // Drop every stack link that pointed at a deleted context.
    fun unlinkRule(context: Context, ruleId: String) {
        val next = links(context).filterValues { it != ruleId }
        prefs(context).edit().putString(KEY_LINKS, json.encodeToString(linkMap, next)).apply()
    }

    // The member to bring forward for a stack now, or null when the front stays.
    // Records the pick, so the same moment brings the member forward only once.
    fun pickFront(context: Context, item: LauncherItem, ruleId: String?, hour: Int): Int? {
        if (!isEnabled(context)) return null
        val order = WidgetStacks.order(item)
        if (order.size < 2) return null
        val band = WidgetStacks.band(hour)
        val saved = links(context)
        val scores = order.map { member ->
            val linked = ruleId != null && saved[memberKey(item.id, member)] == ruleId
            (if (linked) WidgetStacks.LINKED_SCORE else 0) + opens(context, member, band)
        }
        val front = WidgetStacks.clampFront(order.size, item.widgetStackFront)
        val index = WidgetStacks.surfaceIndex(scores, front) ?: return null
        val key = memberKey(item.id, order[index])
        val last = prefs(context).getString(LAST + item.id, null)
        if (last == key) return null
        prefs(context).edit().putString(LAST + item.id, key).apply()
        return index
    }

    fun raw(context: Context): String =
        json.encodeToString(AutoSurfaceBackup.serializer(), AutoSurfaceBackup(isEnabled(context), links(context)))

    // A backup from before this feature (or unreadable) leaves the settings alone.
    fun restore(context: Context, raw: String) {
        val backup = runCatching { json.decodeFromString(AutoSurfaceBackup.serializer(), raw) }.getOrNull() ?: return
        setEnabled(context, backup.enabled)
        prefs(context).edit().putString(KEY_LINKS, json.encodeToString(linkMap, backup.links)).apply()
    }

    private fun opens(context: Context, member: WidgetStackMember, band: Int): Int {
        val packageName = member.provider.substringBefore('/')
        return if (packageName.isEmpty()) 0 else prefs(context).getInt(OPENS + packageName + ":" + band, 0)
    }

    private fun readLinks(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString(linkMap, raw) }.getOrDefault(emptyMap())
    }

    private fun band(hour: Int): Int = WidgetStacks.band(hour)

    private fun now(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
}
