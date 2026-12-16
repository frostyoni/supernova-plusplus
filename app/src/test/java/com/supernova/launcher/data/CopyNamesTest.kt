package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CopyNamesTest {
    @Test
    fun uniqueAppendsSuffixOnlyWhenNameIsTaken() {
        assertEquals("Car copy", CopyNames.unique("Car copy", listOf("Work", "Home")))
        assertEquals("Car copy 2", CopyNames.unique("Car copy", listOf("Car copy")))
        assertEquals(
            "Car copy 3",
            CopyNames.unique("Car copy", listOf(" car COPY ", "Car copy 2"))
        )
        assertEquals("Car copy", CopyNames.unique("Car copy", emptyList()))
    }
}
