package com.supernova.launcher.search

enum class LocalBang(val tokens: Set<String>, val providers: Set<String>) {
    APPS(setOf("apps", "a"), setOf(AppSearchProvider.ID)),
    FOLDERS(setOf("folder", "folders", "fol", "f"), setOf(FolderSearchProvider.ID)),
    CONTACTS(setOf("contacts", "contact", "con", "c"), setOf(ContactSearchProvider.ID)),
    SHORTCUTS(setOf("shortcuts", "shortcut", "s"), setOf(ShortcutSearchProvider.ID)),
    CARDS(setOf("cards", "card"), setOf(CardSearchProvider.ID)),
    CALC(setOf("calc", "calculator"), setOf(MathSearchProvider.ID)),
    SETTINGS(setOf("settings"), emptySet()),
    SCENES(setOf("scenes", "scene"), emptySet()),
    // Jump to a home page (1-based) or open the Pages sheet when empty.
    PAGE(setOf("page", "p"), emptySet()),
    // Find a home widget by name and land on its page.
    WIDGET(setOf("widget", "w"), emptySet());

    companion object {
        @Suppress("ReturnCount")
        fun parse(query: String, enabled: Boolean): Parsed? {
            if (!enabled) return null
            val text = query.trimStart()
            if (!text.startsWith('!')) return null
            val separator = text.indexOf(' ')
            val token = (if (separator < 0) text.drop(1) else text.substring(1, separator)).lowercase()
            val rest = if (separator < 0) "" else text.substring(separator + 1)
            val bang = entries.firstOrNull { token in it.tokens } ?: return null
            return Parsed(bang, rest)
        }
    }

    data class Parsed(val bang: LocalBang, val query: String)
}
