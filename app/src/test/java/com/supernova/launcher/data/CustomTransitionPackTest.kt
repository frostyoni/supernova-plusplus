package com.supernova.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomTransitionPackTest {
    @Test
    fun packRoundTripKeepsNamedSpecs() {
        val a = TransitionPresets.nod.copy(name = "Nod")
        val b = TransitionPresets.crossfade.copy(name = "Crossfade")
        val encoded = CustomTransition.encodeList(listOf(a, b))
        val parsed = CustomTransition.parseList(encoded)
        assertEquals(2, parsed.size)
        assertEquals("Nod", parsed[0].name)
        assertEquals("Crossfade", parsed[1].name)
        assertTrue(parsed[0].incoming.isNotEmpty() || parsed[0].outgoing.isNotEmpty())
    }
}
