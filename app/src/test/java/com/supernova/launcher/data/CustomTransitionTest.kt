package com.supernova.launcher.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CustomTransitionTest {

    @Test
    fun exampleRoundTrips() {
        val spec = CustomTransition.parse(CustomTransition.encode(CustomTransition.example))
            ?: error("the example did not parse")
        assertEquals("Nod", spec.name)
        assertEquals(CustomTransition.example.incoming.size, spec.incoming.size)
        assertEquals(CustomTransition.example.outgoing.size, spec.outgoing.size)
    }

    @Test
    fun movesAreFractionsAndReachTheirValues() {
        val spec = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(
                    0f, 1f, CustomTransition.Channel.MOVE_X, 1f, 0f, CustomTransition.Ease.LINEAR
                )
            )
        )
        assertEquals(1f, spec.sample(incomingLane = true, progress = 0f).moveX)
        assertEquals(0.5f, spec.sample(incomingLane = true, progress = 0.5f).moveX)
        assertEquals(0f, spec.sample(incomingLane = true, progress = 1f).moveX)
    }

    @Test
    fun aChipDoesNothingBeforeItStartsAndHoldsItsEnd() {
        val spec = CustomTransition(
            outgoing = listOf(
                CustomTransition.Chip(
                    0.4f, 0.8f, CustomTransition.Channel.ALPHA, 1f, 0f, CustomTransition.Ease.LINEAR
                )
            )
        )
        assertEquals(1f, spec.sample(incomingLane = false, progress = 0.2f).alpha)
        assertEquals(0f, spec.sample(incomingLane = false, progress = 1f).alpha)
    }

    @Test
    fun easingShapesTheMiddle() {
        val spec = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(
                    0f, 1f, CustomTransition.Channel.ROLL, 0f, 40f, CustomTransition.Ease.EASE_OUT
                )
            )
        )
        // Ease out reaches three quarters at the half, not one half.
        assertEquals(30f, spec.sample(incomingLane = true, progress = 0.5f).roll)
    }

    @Test
    fun additiveChipsStack() {
        val spec = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(
                    0f, 1f, CustomTransition.Channel.MOVE_X, 0.2f, 0.2f, add = true
                ),
                CustomTransition.Chip(
                    0f, 1f, CustomTransition.Channel.MOVE_X, 0.3f, 0.3f, add = true
                )
            )
        )
        assertEquals(0.5f, spec.sample(incomingLane = true, progress = 0.7f).moveX, 0.0001f)
    }

    @Test
    fun theExampleSettlesAtRest() {
        // The incoming page must end upright and in place; the outgoing one
        // gone, so the wrapper's reset at the neighbour slot is invisible.
        val arriving = CustomTransition.example.sample(incomingLane = true, progress = 1f)
        assertEquals(0f, arriving.moveX, 0.0001f)
        assertEquals(0f, arriving.roll, 0.0001f)
        assertEquals(1f, arriving.scale, 0.0001f)
        assertEquals(0f, CustomTransition.example.sample(incomingLane = false, progress = 1f).alpha, 0.0001f)
    }

    @Test
    fun blurAndDepthAreFloatsAndReachTheirValues() {
        val spec = CustomTransition(
            incoming = listOf(
                CustomTransition.Chip(0f, 1f, CustomTransition.Channel.BLUR, 0f, 8f),
                CustomTransition.Chip(0f, 1f, CustomTransition.Channel.Z, 0f, 40f)
            )
        )
        val frame = spec.sample(incomingLane = true, progress = 0.5f)
        assertEquals(4f, frame.blur, 0.0001f)
        assertEquals(20f, frame.z, 0.0001f)
    }

    @Test
    fun blurAndDepthOutsideTheirRangesAreRejected() {
        assertNull(
            CustomTransition(
                incoming = listOf(CustomTransition.Chip(0f, 1f, CustomTransition.Channel.BLUR, 0f, 25f))
            ).validated()
        )
        assertNull(
            CustomTransition(
                incoming = listOf(CustomTransition.Chip(0f, 1f, CustomTransition.Channel.Z, 0f, 201f))
            ).validated()
        )
    }

    @Test
    fun oldVersionOneSpecsStillParse() {
        val old = """{"version":1,"name":"Old","incoming":[
            {"at":0.0,"to":1.0,"channel":"ALPHA","from":1.0,"value":0.0}
        ]}"""
        assertEquals("Old", CustomTransition.parse(old)?.name)
    }

    @Test
    fun presetsRoundTripAsOneList() {
        val list = listOf(TransitionPresets.nod, TransitionPresets.pop, TransitionPresets.spin)
        assertEquals(list, CustomTransition.parseList(CustomTransition.encodeList(list)))
    }

    @Test
    fun aBadPresetIsDroppedRatherThanTheList() {
        val good = CustomTransition.encode(TransitionPresets.pop)
        val bad = """{"version":1,"name":"Bad","incoming":[{"at":0.5,"to":0.5,"channel":"ALPHA","from":1,"value":0}]}"""
        assertEquals(listOf(TransitionPresets.pop), CustomTransition.parseList("[$good,$bad]"))
    }

    @Test
    fun invalidSpecsAreRejected() {
        assertNull(CustomTransition.parse("{"))
        assertNull(
            CustomTransition.parse(
                """{"name":"Bad","incoming":[{"at":0.5,"to":0.5,"channel":"ALPHA","from":1,"value":0}]}"""
            )
        )
        assertNull(
            CustomTransition.parse(
                """{"name":"Bad","incoming":[{"at":0.2,"to":1.5,"channel":"ALPHA","from":1,"value":0}]}"""
            )
        )
    }

    @Test
    fun drawerAndFolderOpenMotionLooksParseAndValidate() {
        DrawerMotionStore.looks().forEach { (name, spec) ->
            val parsed = DrawerMotionStore.parse(CustomTransition.encode(spec))
            assertEquals(spec.name, parsed?.name, "Drawer look $name should parse")
        }
        FolderOpenMotionStore.looks().forEach { (name, spec) ->
            val parsed = FolderOpenMotionStore.parse(CustomTransition.encode(spec))
            assertEquals(spec.name, parsed?.name, "Folder open look $name should parse")
        }
        val nonIdentityEnd = CustomTransition.encode(
            CustomTransition(
                name = "Bad",
                incoming = listOf(
                    CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 0f, 0.5f)
                )
            )
        )
        assertNull(DrawerMotionStore.parse(nonIdentityEnd))
        assertNull(FolderOpenMotionStore.parse(nonIdentityEnd))

        val withOutgoing = CustomTransition.encode(
            DrawerMotionStore.rise().copy(
                outgoing = listOf(
                    CustomTransition.Chip(0f, 1f, CustomTransition.Channel.ALPHA, 1f, 0f)
                )
            )
        )
        assertNull(DrawerMotionStore.parse(withOutgoing))
        assertNull(FolderOpenMotionStore.parse(withOutgoing))

        val validCustomDuration = CustomTransition.encode(DrawerMotionStore.rise().copy(durationMs = 1500))
        assertEquals(1500, DrawerMotionStore.parse(validCustomDuration)?.durationMs)
        val tooLong = CustomTransition.encode(DrawerMotionStore.rise().copy(durationMs = 5001))
        assertNull(DrawerMotionStore.parse(tooLong))
        assertNull(FolderOpenMotionStore.parse(tooLong))
        val tooShort = CustomTransition.encode(DrawerMotionStore.rise().copy(durationMs = 10))
        assertNull(DrawerMotionStore.parse(tooShort))
    }
}
