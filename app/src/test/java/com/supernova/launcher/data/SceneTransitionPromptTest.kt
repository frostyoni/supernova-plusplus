package com.supernova.launcher.data

import org.junit.Assert.assertTrue
import org.junit.Test

class SceneTransitionPromptTest {
    @Test
    fun promptAsksFirstAndDescribesSceneLanesAndSchema() {
        val prompt = SceneTransitionPrompt.build(CustomTransition(name = "Scene Flip"))

        assertTrue(prompt.contains("Before writing JSON, ask me"))
        assertTrue(prompt.contains("old home"))
        assertTrue(prompt.contains("new home"))
        assertTrue(prompt.contains("MOVE_X"))
        assertTrue(prompt.contains("PITCH"))
        assertTrue(prompt.contains("YAW"))
        assertTrue(prompt.contains("Scene Flip"))
    }
}
