package com.supernova.launcher.data

import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionPromptTest {
    @Test
    fun promptAsksFirstAndDescribesTheSupportedSchema() {
        val prompt = TransitionPrompt.build(CustomTransition(name = "My Move"))

        assertTrue(prompt.contains("Before writing JSON, ask me"))
        assertTrue(prompt.contains("MOVE_X"))
        assertTrue(prompt.contains("ROLL"))
        assertTrue(prompt.contains("BLUR"))
        assertTrue(prompt.contains("Z:"))
        assertTrue(prompt.contains("EASE_IN_OUT"))
        assertTrue(prompt.contains("at most 64 chips"))
        assertTrue(prompt.contains("My Move"))
    }
}
