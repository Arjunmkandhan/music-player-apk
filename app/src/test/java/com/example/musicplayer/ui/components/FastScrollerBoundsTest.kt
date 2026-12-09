package com.example.musicplayer.ui.components

// Context: Checks fast-scroller index and bounds handling.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FastScrollerBoundsTest {
    @Test
    fun emptyListHasNoTarget() {
        assertNull(fastScrollerTargetIndex(0.5f, 0))
    }

    @Test
    fun targetClampsFractionAtBothEnds() {
        assertEquals(0, fastScrollerTargetIndex(-2f, 100))
        assertEquals(99, fastScrollerTargetIndex(2f, 100))
    }

    @Test
    fun middleFractionMapsIntoValidItemIndex() {
        assertEquals(49, fastScrollerTargetIndex(0.5f, 100))
    }

    @Test
    fun oneItemListAlwaysTargetsZero() {
        assertEquals(0, fastScrollerTargetIndex(1f, 1))
    }
}
