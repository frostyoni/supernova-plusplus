package com.supernova.launcher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BangMacrosTest {
    @Test
    fun parsesSceneAndFolderLines() {
        val macros = BangMacros.parseLines(
            """
            !work scene:Work
            !photos folder:Camera
            # comment
            badline
            !empty scene:
            """.trimIndent()
        )
        assertEquals(2, macros.size)
        assertEquals("work", macros[0].token)
        assertEquals(BangMacros.Macro.Kind.SCENE, macros[0].kind)
        assertEquals("Work", macros[0].target)
        assertEquals(BangMacros.Macro.Kind.FOLDER, macros[1].kind)
        assertEquals("Camera", macros[1].target)
    }

    @Test
    fun ignoresBlankAndHash() {
        assertTrue(BangMacros.parseLines("\n  \n#x\n").isEmpty())
        assertNull(BangMacros.parseLines("!x other:y").singleOrNull())
    }
}
