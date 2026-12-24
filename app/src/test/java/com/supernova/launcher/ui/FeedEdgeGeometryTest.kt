package com.supernova.launcher.ui

import com.supernova.launcher.data.FeedEdgeSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedEdgeGeometryTest {

    @Test
    fun leftAndRightEdgesMirrorTheSheetAndGutter() {
        assertEquals(-100f, FeedEdgeGeometry.closedTranslation(100, FeedEdgeSide.LEFT), 0f)
        assertEquals(100f, FeedEdgeGeometry.closedTranslation(100, FeedEdgeSide.RIGHT), 0f)
        assertEquals(1f, FeedEdgeGeometry.inwardSign(FeedEdgeSide.LEFT), 0f)
        assertEquals(-1f, FeedEdgeGeometry.inwardSign(FeedEdgeSide.RIGHT), 0f)
        assertTrue(FeedEdgeGeometry.atEdge(10f, 100, 20, FeedEdgeSide.LEFT))
        assertFalse(FeedEdgeGeometry.atEdge(90f, 100, 20, FeedEdgeSide.LEFT))
        assertTrue(FeedEdgeGeometry.atEdge(90f, 100, 20, FeedEdgeSide.RIGHT))
        assertFalse(FeedEdgeGeometry.atEdge(10f, 100, 20, FeedEdgeSide.RIGHT))
    }

    @Test
    fun progressAndOpenDecisionUseTheChosenEdge() {
        assertEquals(0f, FeedEdgeGeometry.progress(-100f, 100), 0f)
        assertEquals(1f, FeedEdgeGeometry.progress(0f, 100), 0f)
        assertEquals(0.5f, FeedEdgeGeometry.progress(50f, 100), 0f)
        assertEquals(0.5f, FeedEdgeGeometry.progress(-50f, 100), 0f)
        assertTrue(
            FeedEdgeGeometry.shouldOpen(false, 100f, -20f, FeedEdgeSide.RIGHT, 0.2f, 10f, 0.5f)
        )
        assertFalse(
            FeedEdgeGeometry.shouldOpen(false, 100f, -20f, FeedEdgeSide.LEFT, 0.9f, 10f, 0.5f)
        )
        assertTrue(FeedEdgeGeometry.shouldOpen(true, 0f, 0f, FeedEdgeSide.RIGHT, 0f, 10f, 0.5f))
        assertFalse(FeedEdgeGeometry.shouldOpen(true, 100f, 0f, FeedEdgeSide.RIGHT, 1f, 10f, 0.5f))
    }
}
