package com.supernova.launcher.data.imports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupInspectorTest {

    @Test
    fun reportsUnknownSectionsAndSettings() {
        val raw = """
            {
              "version": 1,
              "exportedAtEpochMs": 1,
              "model": {},
              "prefs": {"gridRows": 5, "futureSetting": true},
              "futureSection": {"x": 1}
            }
        """.trimIndent()
        val report = BackupInspector.inspect(raw)
        assertNotNull(report)
        assertEquals(listOf("futureSection"), report!!.unknownTopLevel)
        assertEquals(listOf("futureSetting"), report.unknownPrefs)
        assertFalse(report.clean)
        assertTrue(report.recognizedPrefs >= 1)
    }

    @Test
    fun aRecognizedBackupIsClean() {
        val raw = """
            {
              "exportedAtEpochMs": 1,
              "model": {},
              "prefs": {"gridRows": 5},
              "automation": "{}"
            }
        """.trimIndent()
        val report = BackupInspector.inspect(raw)!!
        assertTrue(report.unknownTopLevel.isEmpty())
        assertTrue(report.unknownPrefs.isEmpty())
        assertEquals(1, report.version)
    }

    @Test
    fun invalidJsonReturnsNull() {
        assertEquals(null, BackupInspector.inspect("not json"))
    }
}
