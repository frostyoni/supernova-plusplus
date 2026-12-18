package com.supernova.launcher.data

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class BackupRulesTest {

    private fun sourceFile(path: String): File {
        val candidates = listOf(File(path), File("app/$path"), File("../$path"))
        return candidates.firstOrNull { it.isFile } ?: error("Missing test input: $path")
    }

    private fun xml(path: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(sourceFile(path)).documentElement

    private fun rules(parent: Element): Pair<Set<String>, Set<String>> {
        val includes = mutableSetOf<String>()
        val excludes = mutableSetOf<String>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val element = children.item(i) as? Element ?: continue
            val key = "${element.getAttribute("domain")}:${element.getAttribute("path")}"
            when (element.tagName) {
                "include" -> includes += key
                "exclude" -> excludes += key
            }
        }
        return includes to excludes
    }

    private val configPrefs = setOf(
        "automation_config.xml",
        "automation_macros.xml",
        "contextual_dock.xml",
        "saved_themes.xml",
        "custom_transition.xml",
        "drawer_motion.xml",
        "folder_open_motion.xml",
        "folder_motion.xml",
        "unlock_motion.xml",
        "animation_speed.xml",
        "auto_surface.xml",
        "bang_macros.xml",
        "scrubbed_timelines.xml"
    ).map { "sharedpref:$it" }.toSet()

    private val configFiles = setOf(
        "file:datastore/supernova_store.preferences_pb",
        "file:fonts/",
        "file:scene_layouts/",
        "file:scene_wallpapers/"
    )

    private val forbiddenPrefs = setOf(
        "automation_runtime.xml",
        "local_launch_usage.xml",
        "supernova_vitals.xml"
    ).map { "sharedpref:$it" }

    private val forbiddenFiles = listOf(
        "automation_history.json",
        "performance_history.json",
        "supernova_crash.log",
        "auto_backups/",
        "auto_backups",
        "automation_baseline.json",
        "automation_scene_baseline.json",
        "automation_scene_applied.json",
        "trial_active.json",
        "datastore/supernova_usage.preferences_pb"
    ).map { "file:$it" }

    @Test
    fun fullBackupRulesIncludeConfigurationAndExcludePrivateRuntimeData() {
        val (includes, excludes) = rules(xml("src/main/res/xml/backup_rules.xml"))
        assertTrue("missing config prefs: ${configPrefs - includes}", includes.containsAll(configPrefs))
        assertTrue("missing layout/scene files: ${configFiles - includes}", includes.containsAll(configFiles))
        assertFalse(includes.any { it in forbiddenPrefs })
        assertFalse(includes.any { it == "file:." || it == "sharedpref:." })
        forbiddenFiles.forEach { assertFalse(it, it in includes) }
        assertTrue("file:scene_wallpapers/__automation_baseline__.jpg" in excludes)
        assertTrue("file:scene_wallpapers/__scene_applied__.jpg" in excludes)
        assertTrue("file:scene_wallpapers/__scene_trial__.jpg" in excludes)
        assertTrue("file:scene_wallpapers/__scene_trial_applied__.jpg" in excludes)
        assertTrue("file:scene_wallpapers/__scene_end_undo__.jpg" in excludes)
        // Runtime files are not listed either; the whitelist keeps them out.
        forbiddenPrefs.forEach { assertFalse(it, it in includes) }
    }

    @Test
    fun dataExtractionRulesMatchBackupRulesForCloudAndDeviceTransfer() {
        val root = xml("src/main/res/xml/data_extraction_rules.xml")
        val cloud = root.getElementsByTagName("cloud-backup").item(0) as Element
        val transfer = root.getElementsByTagName("device-transfer").item(0) as Element
        val (fullIncludes, fullExcludes) = rules(xml("src/main/res/xml/backup_rules.xml"))
        listOf(cloud, transfer).forEach { section ->
            val (includes, excludes) = rules(section)
            assertEquals(section.tagName, fullIncludes, includes)
            assertEquals(section.tagName, fullExcludes, excludes)
        }
    }

    @Test
    fun manifestEnablesPredictiveBackAppWide() {
        val manifest = xml("src/main/AndroidManifest.xml")
        val androidNs = "http://schemas.android.com/apk/res/android"
        val app = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("true", app.getAttributeNS(androidNs, "enableOnBackInvokedCallback"))
    }

    @Test
    fun manifestUsesOnlyExemptImplicitActionsOnTheBackgroundReceiver() {
        val manifest = xml("src/main/AndroidManifest.xml")
        val androidNs = "http://schemas.android.com/apk/res/android"
        val app = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("@xml/backup_rules", app.getAttributeNS(androidNs, "fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", app.getAttributeNS(androidNs, "dataExtractionRules"))

        val receivers = manifest.getElementsByTagName("receiver")
        var automation: Element? = null
        for (i in 0 until receivers.length) {
            val receiver = receivers.item(i) as Element
            if (receiver.getAttributeNS(androidNs, "name") == ".automation.AutomationReceiver") {
                automation = receiver
            }
        }
        assertNotNull(automation)
        val actions = automation!!.getElementsByTagName("action")
            .let { list -> (0 until list.length).map { (list.item(it) as Element).getAttributeNS(androidNs, "name") } }
            .toSet()
        assertTrue("com.supernova.launcher.automation.TICK" in actions)
        assertTrue("android.intent.action.TIME_SET" in actions)
        assertTrue("android.intent.action.TIMEZONE_CHANGED" in actions)
        assertTrue("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" in actions)
        // Not implicit-broadcast exceptions on API 26+: registered dynamically.
        assertFalse("android.intent.action.ACTION_POWER_CONNECTED" in actions)
        assertFalse("android.intent.action.ACTION_POWER_DISCONNECTED" in actions)
        assertFalse("android.intent.action.DATE_CHANGED" in actions)
    }
}
