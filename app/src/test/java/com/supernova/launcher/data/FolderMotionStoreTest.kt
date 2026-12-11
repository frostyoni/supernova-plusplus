package com.supernova.launcher.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FolderMotionStoreTest {

    @Test
    fun peaksMatchLinearPrefs() {
        val prefs = LauncherPrefs().withFolder {
            copy(nestedFolderZoom = 10, nestedFolderDim = 30, nestedFolderTilt = 8, nestedFolderBlur = 4)
        }
        val motion = FolderMotionStore.fromPrefs(prefs)
        val peaks = FolderMotionStore.peaks(motion)
        assertEquals(10, peaks.zoom)
        assertEquals(30, peaks.dim)
        assertEquals(8, peaks.tilt)
        assertEquals(4, peaks.blur)
    }

    @Test
    fun rejectsOutgoingOrForeignChannels() {
        val badLane = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(channel = CustomTransition.Channel.SCALE, from = 1f, value = 0.9f)
            ),
            outgoing = listOf(
                CustomTransition.Chip(channel = CustomTransition.Channel.SCALE, from = 1f, value = 0.9f)
            )
        )
        assertNull(FolderMotionStore.parse(CustomTransition.encode(badLane)))

        val badChannel = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(channel = CustomTransition.Channel.MOVE_X, from = 0f, value = 0f)
            )
        )
        assertNull(FolderMotionStore.parse(CustomTransition.encode(badChannel)))
    }

    @Test
    fun roundTripsAValidSpec() {
        val prefs = LauncherPrefs().withFolder { copy(nestedFolderZoom = 6, nestedFolderDim = 20) }
        val encoded = CustomTransition.encode(FolderMotionStore.fromPrefs(prefs))
        val parsed = FolderMotionStore.parse(encoded)
        assertNotNull(parsed)
        assertEquals(FolderMotionStore.peaks(FolderMotionStore.fromPrefs(prefs)), FolderMotionStore.peaks(parsed))
    }
}
