package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderOpenTargetTest {
    @Test
    fun firstIsDefault() {
        assertEquals(0, FolderOpenTarget.resolve(0, 4))
    }

    @Test
    fun positionAndLastResolve() {
        assertEquals(2, FolderOpenTarget.resolve(2, 4))
        assertEquals(3, FolderOpenTarget.resolve(-1, 4))
    }

    @Test
    fun missingPositionFallsBackToFirst() {
        assertEquals(0, FolderOpenTarget.resolve(9, 4))
        assertEquals(-1, FolderOpenTarget.resolve(0, 0))
        assertEquals(-1, FolderOpenTarget.resolve(-1, 0))
    }
}
