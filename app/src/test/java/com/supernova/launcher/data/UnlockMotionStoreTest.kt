package com.supernova.launcher.data

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnlockMotionStoreTest {

    @Test
    fun defaultSettlesAtIdentity() {
        val frame = UnlockMotionStore.default().sample(incomingLane = true, progress = 1f)
        assertTrue(frame.isIdentity())
    }

    @Test
    fun rejectsOutgoingLane() {
        val badLane = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(channel = CustomTransition.Channel.ALPHA, from = 0f, value = 1f)
            ),
            outgoing = listOf(
                CustomTransition.Chip(channel = CustomTransition.Channel.ALPHA, from = 0f, value = 1f)
            )
        )
        assertNull(UnlockMotionStore.parse(CustomTransition.encode(badLane)))
    }

    @Test
    fun rejectsBadBlurRange() {
        val badBlur = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(
                    at = 0f, to = 1f,
                    channel = CustomTransition.Channel.BLUR,
                    from = 40f, value = 0f
                )
            )
        )
        assertNull(UnlockMotionStore.parse(CustomTransition.encode(badBlur)))
    }

    @Test
    fun rejectsNonIdentityAtSettled() {
        val unsettled = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(
                    at = 0f, to = 1f,
                    channel = CustomTransition.Channel.ALPHA,
                    from = 0f, value = 0.5f
                )
            )
        )
        assertNull(UnlockMotionStore.parse(CustomTransition.encode(unsettled)))
    }

    @Test
    fun roundTripsDefault() {
        val encoded = CustomTransition.encode(UnlockMotionStore.default())
        val parsed = UnlockMotionStore.parse(encoded)
        assertNotNull(parsed)
        assertTrue(parsed.sample(incomingLane = true, progress = 1f).isIdentity())
    }

    @Test
    fun everyLookSettlesAtIdentity() {
        UnlockMotionStore.looks().forEach { (name, look) ->
            val parsed = UnlockMotionStore.parse(CustomTransition.encode(look))
            assertNotNull(parsed, name)
            assertTrue(parsed.sample(incomingLane = true, progress = 1f).isIdentity(), name)
        }
    }
}
