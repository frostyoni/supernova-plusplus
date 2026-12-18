package com.supernova.launcher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class LocaleCoverageTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val entry = Regex("""<string\s+name="([^"]+)"([^>]*)>""")
    private val pluralEntry = Regex("""<plurals\s+name="([^"]+)"""")
    private val localeFolder = Regex("""values-[a-z]{2,3}(?:-r[A-Z]{2})?""")

    private fun stringKeys(file: File): Set<String> {
        if (!file.isFile) return emptySet()
        return entry.findAll(file.readText())
            .filterNot { it.groupValues[2].contains("translatable=\"false\"") }
            .map { it.groupValues[1] }
            .toSet()
    }

    private fun pluralKeys(file: File): Set<String> {
        if (!file.isFile) return emptySet()
        return pluralEntry.findAll(file.readText()).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun everyStringAndPluralHasATranslationOrExplicitEnglishFallback() {
        val baseStrings = stringKeys(File(res, "values/strings.xml"))
        val basePlurals = pluralKeys(File(res, "values/strings.xml"))
        val locales = res.listFiles().orEmpty()
            .map { it.name }
            .filter { localeFolder.matches(it) }
        assertTrue("no locale folders found", locales.isNotEmpty())
        for (locale in locales) {
            val dir = File(res, locale)
            val strings = stringKeys(File(dir, "strings.xml")) +
                stringKeys(File(dir, "strings_fallback.xml"))
            val plurals = pluralKeys(File(dir, "strings.xml")) +
                pluralKeys(File(dir, "strings_fallback.xml"))
            val missingStrings = baseStrings - strings
            val missingPlurals = basePlurals - plurals
            assertTrue(
                "$locale has ${missingStrings.size} untranslated strings without fallback: " +
                    missingStrings.take(5),
                missingStrings.isEmpty()
            )
            assertTrue(
                "$locale has ${missingPlurals.size} untranslated plurals without fallback: " +
                    missingPlurals.take(5),
                missingPlurals.isEmpty()
            )
        }
    }
}
