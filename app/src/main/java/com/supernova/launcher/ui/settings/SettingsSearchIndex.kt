@file:Suppress(
    "LongParameterList", "CyclomaticComplexMethod", "ComplexCondition",
    "ReturnCount", "LoopWithTooManyJumpStatements"
)

package com.supernova.launcher.ui.settings

import android.content.Context
import androidx.annotation.StringRes
import com.supernova.launcher.R
import com.supernova.launcher.data.LauncherPrefs
import com.supernova.launcher.ui.LauncherViewModel

// A flat, resolved-string index over every catalogue row, built once and
// searched by plain substring, word by word. Matching is title + section
// title, plus synonyms and the few extra words a row is given
// (SettingItem.searchableBy). Rows that match only with the help of their
// description line come after those (#218). A value search needs a
// setting-name anchor plus a match in the row's live displayed value, so a
// bare "on" never lists every enabled switch.
class SettingsSearchIndex internal constructor(val entries: List<Entry>) {

    class Entry(
        @StringRes val sectionTitleRes: Int,
        // The catalogue row the entry finds, for its title and visibility.
        val row: SettingItem,
        val sectionLabel: String,
        val itemLabel: String,
        // Lowercased "item section synonyms keywords" haystack.
        val haystack: String,
        // Whole-word tokens for anchoring a value search to a setting name.
        val titleWords: Set<String> = emptySet(),
        // The row's fixed description, as shown, or "" for none.
        val description: String = "",
        // The row's current displayed value/subtitle, lowercased; empty for
        // rows that have no value.
        val valueText: (LauncherPrefs) -> String = { "" }
    ) {
        @get:StringRes
        val itemTitleRes: Int get() = row.title

        internal val descriptionWords: List<String> =
            description.lowercase().split(WORD_BREAK).filter { it.isNotEmpty() }

        fun hiddenBy(prefs: LauncherPrefs): SettingItem.HiddenBy? = row.hiddenBy(prefs)

        internal fun describedBy(word: String): Boolean =
            word.length >= MIN_DESCRIPTION_WORD && word !in STOP_WORDS &&
                descriptionWords.any { it.startsWith(word) }

        internal fun valueContains(word: String, prefs: LauncherPrefs): Boolean {
            if (word.length < MIN_VALUE_WORD) return false
            val value = valueText(prefs)
            return value.isNotEmpty() && value.split(WORD_BREAK).any { it.startsWith(word) || it == word }
        }

        internal fun titleAnchors(word: String): Boolean {
            if (word in PURE_VALUE_WORDS) return false
            return titleWords.any { it == word || (word.length >= MIN_ANCHOR_WORD && it.startsWith(word)) }
        }
    }

    class Hit(val entry: Entry, val byDescription: Boolean, val byValue: Boolean = false)

    fun search(query: String, prefs: LauncherPrefs, limit: Int = Int.MAX_VALUE): List<Hit> {
        // Each word on its own, so "dock labels" finds the Dock page's Icon
        // labels: a row's title doesn't repeat its page's name.
        val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        if (words.size == 1 && words[0] in PURE_VALUE_WORDS) return emptyList()
        val byTitle = ArrayList<Hit>()
        val byDescription = ArrayList<Hit>()
        val byValue = ArrayList<Hit>()
        for (entry in entries) {
            val offered = entry.row.visibleIf(prefs)
            if (!offered) continue
            if (words.all { entry.haystack.contains(it) }) {
                byTitle.add(Hit(entry, byDescription = false))
                if (byTitle.size >= limit) break
            } else if (words.all { entry.haystack.contains(it) || entry.describedBy(it) }) {
                byDescription.add(Hit(entry, byDescription = true))
            } else if (words.any { entry.titleAnchors(it) } &&
                words.all { word ->
                    entry.haystack.contains(word) || entry.describedBy(word) || entry.valueContains(word, prefs)
                }
            ) {
                byValue.add(Hit(entry, byDescription = false, byValue = true))
            }
        }
        return (byTitle + byDescription + byValue).take(limit)
    }

    companion object {

        private val WORD_BREAK = Regex("[^\\p{L}\\p{N}]+")

        // Short and filler words would pull in most descriptions.
        private const val MIN_DESCRIPTION_WORD = 3
        private const val MIN_VALUE_WORD = 1
        private const val MIN_ANCHOR_WORD = 3
        private val STOP_WORDS = setOf(
            "the", "and", "for", "you", "your", "its", "with", "from",
            "when", "while", "into", "onto", "are", "will", "than", "then"
        )
        private val PURE_VALUE_WORDS = setOf("on", "off", "enabled", "disabled", "true", "false", "yes", "no")

        // Common names people type for a setting that its own title doesn't
        // spell out. Kept at the index boundary so the catalogue stays light.
        private val SYNONYMS: Map<Int, String> = mapOf(
            R.string.animation_speed to "animation motion speed animations duration",
            R.string.animation_speed_custom to "animation motion speed custom duration",
            R.string.theme_mode to "dark mode light mode theme night day",
            R.string.theme_schedule_times to "dark mode light mode schedule theme night day",
            R.string.icon_size to "icon size app icon size shortcut size",
            R.string.dock_icon_scale to "dock icon size icon size",
            R.string.drawer_icon_scale to "drawer icon size app drawer icon size icon size",
            R.string.folder_icon_scale to "folder icon size icon size",
            R.string.glass_blur to "blur glass frost folder dock window",
            R.string.drawer_bg_blur to "background blur folder blur glass blur feed blur drawer blur",
            R.string.folder_mode to "folder window mode folder blur folder glass"
        )

        // Built from the declarative catalogue with inert Actions: the index
        // needs only titles and visibility, never behavior. Every row is
        // indexed; search() drops the ones visibleIf rules out, and keeps
        // the ones a setting hides, to name that setting (#126, #133).
        fun build(context: Context, viewModel: LauncherViewModel): SettingsSearchIndex {
            val actions = SettingsCatalogue.Actions()
            val sections = SettingsCatalogue.sections(context, viewModel, actions) +
                SettingsCatalogue.styleSection(context, viewModel, actions)
            val entries = buildList {
                for (section in sections) {
                    val sectionLabel = context.getString(section.title)
                    for (item in section.items) {
                        // Preview headers carry no title and aren't rows;
                        // group labels and accordion toggles aren't settings.
                        if (item.title == 0) continue
                        if (item is SettingItem.Header || item is SettingItem.Accordion) continue
                        // A row's inner controls are listed under their own
                        // names but lead to the row that holds them; the
                        // row's description is the row's own, not theirs.
                        val keywords = if (item.keywords != 0) context.getString(item.keywords).lowercase() else ""
                        val extra = SYNONYMS[item.title].orEmpty()
                        val description = item.searchDescription.takeIf { it != 0 }?.let(context::getString).orEmpty()
                        val valueProvider = valueProvider(item)
                        for (titleRes in listOf(item.title) + item.searchTitles) {
                            val itemLabel = context.getString(titleRes)
                            val haystack = "${itemLabel.lowercase()} ${sectionLabel.lowercase()} $keywords $extra"
                            val titleWords = haystack.split(WORD_BREAK).filter { it.isNotEmpty() }.toSet()
                            add(
                                Entry(
                                    sectionTitleRes = section.title,
                                    row = item,
                                    sectionLabel = sectionLabel,
                                    itemLabel = itemLabel,
                                    haystack = haystack,
                                    titleWords = titleWords,
                                    description = if (titleRes == item.title) description else "",
                                    valueText = valueProvider
                                )
                            )
                        }
                    }
                }
            }
            return SettingsSearchIndex(entries)
        }

        private fun valueProvider(item: SettingItem): (LauncherPrefs) -> String = when (item) {
            is SettingItem.Slider -> { prefs ->
                val value = item.get(prefs)
                "${item.display(value)} $value".lowercase()
            }
            is SettingItem.Toggle -> { prefs ->
                if (item.get(prefs)) "on enabled true 1" else "off disabled false 0"
            }
            is SettingItem.Row -> { prefs ->
                item.subtitle(prefs)?.toString().orEmpty().lowercase()
            }
            is SettingItem.SectionLink -> { prefs ->
                item.subtitle(prefs)?.toString().orEmpty().lowercase()
            }
            is SettingItem.LabelGroup -> { prefs ->
                "${item.sizeDisplay(item.size(prefs))} ${item.font(prefs)}".lowercase()
            }
            else -> { _ -> "" }
        }
    }
}
