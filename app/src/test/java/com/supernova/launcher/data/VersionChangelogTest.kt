package com.supernova.launcher.data

import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionChangelogTest {

    private fun sourceFile(path: String): File {
        val candidates = listOf(File(path), File("app/$path"), File("../$path"))
        return candidates.firstOrNull { it.isFile } ?: error("Missing test input: $path")
    }

    @Test
    fun versionCodeHasAChangelogEntry() {
        val gradle = sourceFile("app/build.gradle.kts").readText()
        val match = Regex("""versionCode\s*=\s*(\d+)""").find(gradle)
        assertNotNull("app/build.gradle.kts must declare versionCode", match)
        val code = match!!.groupValues[1]
        val changelog = sourceFile("fastlane/metadata/android/en-US/changelogs/$code.txt")
        val notes = changelog.readText().trim()
        assertTrue("changelog $code.txt is empty", notes.isNotEmpty())
        assertTrue("changelog $code.txt is over 500 characters", notes.length <= 500)
    }
}
