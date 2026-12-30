package com.example.musicplayer.ui.youtube

// Context: Guards playback track selection and per-video resume behavior.

import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import org.junit.Assert.*
import org.junit.Test

class YouTubePlaybackTest {
    private val muxed = YouTubeStreamOption(
        "muxed", StreamKind.MUXED_VIDEO, "360p mp4", "360p", 0, "mp4", 0, "video", null,
    )
    private val hd = muxed.copy(id = "adaptive", kind = StreamKind.VIDEO_ONLY, resolution = "720p60",
        pairedAudioUrl = "audio")

    @Test fun audioOnlyAndUnpairedOptionsRemainDownloadOnly() {
        val options = listOf(muxed.copy(kind = StreamKind.AUDIO_ONLY), hd.copy(pairedAudioUrl = " "),
            muxed.copy(streamUrl = ""))
        assertNull(defaultPlayback(playbackOptions(options)))
        assertEquals(3, options.size)
    }

    @Test fun deduplicatesQualityAndSelectsHdThenMuxed() {
        val high = hd.copy(id = "high", resolution = "1080p")
        val choices = playbackOptions(listOf(muxed, hd, high, hd.copy(id = "duplicate")))
        assertEquals(listOf(high, hd, muxed), choices)
        assertEquals(hd, defaultPlayback(choices))
        assertEquals(muxed, defaultPlayback(listOf(high, muxed)))
    }

    @Test fun identicalStreamIdsAcrossVideosDoNotSharePosition() {
        val paused = PlaybackCheckpoint("first", 12_000, false, 1.5f)
        assertEquals(paused, paused.forVideo("first"))
        assertEquals(PlaybackCheckpoint("second"), paused.forVideo("second"))
    }
}
