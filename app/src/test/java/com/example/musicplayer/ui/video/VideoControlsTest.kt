package com.example.musicplayer.ui.video

// Context: Checks gesture classification, time-entry limits, subtitle timing and loop bounds.

import com.example.musicplayer.player.videoLoopRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoControlsTest {
    @Test
    fun classifiesDragsByDominantAxisAndHorizontalHalf() {
        assertEquals(VideoDrag.SEEK, videoDragFor(-20f, 5f, true))
        assertEquals(VideoDrag.BRIGHTNESS, videoDragFor(2f, -20f, true))
        assertEquals(VideoDrag.VOLUME, videoDragFor(2f, 20f, false))
    }

    @Test
    fun acceptsSecondsAndClockTimesAndRejectsInvalidInput() {
        assertEquals(90_000L, parseVideoTime("90"))
        assertEquals(90_000L, parseVideoTime("1:30"))
        assertEquals(3_723_000L, parseVideoTime(" 1:02:03 "))
        assertEquals("1:02:03", videoTime(3_723_000))
        for (invalid in listOf("", ":00", "-1", "1:60", "1:2:60", "1:2:3:4", "9999999999999999999")) {
            assertNull("Expected rejection of $invalid", parseVideoTime(invalid))
        }
    }

    @Test
    fun rejectsInvalidLoopsAndKeepsMarkerInsideDuration() {
        assertNull(videoLoopRange(2000, 1000, 4000))
        assertNull(videoLoopRange(800, 900, 4000))
        assertNull(videoLoopRange(1000, 4100, 4000))
        assertNull(videoLoopRange(Long.MAX_VALUE, Long.MIN_VALUE, 4000))
        assertNull(videoLoopRange(0, 2000, -1))
        assertEquals(1000L..3999L, videoLoopRange(1000, 4000, 4000))
    }

    @Test
    fun shiftsSubRipTimingAndLeavesCueTextAlone() {
        val cue = "1\n00:00:00,150 --> 00:00:01,300\nCaption 00:00:01,300\n"
        assertEquals("1\n00:00:00,650 --> 00:00:01,800\nCaption 00:00:01,300\n", shiftSubRip(cue, 500))
        assertEquals("1\n00:00:00,000 --> 00:00:01,100\nCaption 00:00:01,300\n", shiftSubRip(cue, -200))
    }
}
