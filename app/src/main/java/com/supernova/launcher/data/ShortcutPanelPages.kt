package com.supernova.launcher.data

// Shortcut panel page bookkeeping. feedShortcutApps remains the flat set of
// every selected app, so older builds and existing backups keep seeing them;
// feedShortcutAppPages holds "page|appKey" entries for the apps on pages
// after the first. A missing entry means page 0.
object ShortcutPanelPages {
    const val MAX_PAGES = 5
    private const val DELIMITER = '|'

    fun assignments(entries: Set<String>): Map<String, Int> = buildMap {
        entries.forEach { entry ->
            val split = entry.indexOf(DELIMITER)
            if (split <= 0) return@forEach
            val page = entry.substring(0, split).toIntOrNull() ?: return@forEach
            val key = entry.substring(split + 1)
            if (page > 0 && key.isNotEmpty()) put(key, page)
        }
    }

    fun pageOf(key: String, entries: Set<String>): Int = assignments(entries)[key] ?: 0

    fun appsOnPage(apps: Set<String>, entries: Set<String>, page: Int): Set<String> {
        val map = assignments(entries)
        return apps.filterTo(LinkedHashSet()) { (map[it] ?: 0) == page }
    }

    // Replaces one page's selection without disturbing pages the checklist did
    // not show. Selecting an app that lives on another page moves it here.
    fun replacePage(
        apps: Set<String>,
        entries: Set<String>,
        page: Int,
        selected: Set<String>
    ): Pair<Set<String>, Set<String>> {
        val map = assignments(entries).toMutableMap()
        val current = appsOnPage(apps, entries, page)
        val nextApps = apps.toMutableSet()
        nextApps.removeAll(current)
        selected.forEach { key ->
            nextApps.add(key)
            if (page == 0) map.remove(key) else map[key] = page
        }
        return nextApps to encode(nextApps, map)
    }

    fun moveApp(
        apps: Set<String>,
        entries: Set<String>,
        key: String,
        page: Int
    ): Pair<Set<String>, Set<String>> {
        if (key !in apps) return apps to entries
        val map = assignments(entries).toMutableMap()
        if (page <= 0) map.remove(key) else map[key] = page
        return apps to encode(apps, map)
    }

    fun removeApp(
        apps: Set<String>,
        entries: Set<String>,
        key: String
    ): Pair<Set<String>, Set<String>> {
        val nextApps = apps - key
        val map = assignments(entries) - key
        return nextApps to encode(nextApps, map)
    }

    private fun encode(apps: Set<String>, map: Map<String, Int>): Set<String> =
        apps.mapNotNullTo(LinkedHashSet()) { key ->
            map[key]?.takeIf { it > 0 }?.let { "$it$DELIMITER$key" }
        }
}
