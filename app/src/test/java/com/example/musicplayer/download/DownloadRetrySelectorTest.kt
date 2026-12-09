package com.example.musicplayer.download

// Context: Checks compatible stream selection for retries.

import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DownloadRetrySelectorTest {

    @Test
    fun selectsTheSameFormatWithFreshUrlsForEveryStreamKind() {
        val muxed = option(
            id = "muxed_18_0",
            kind = StreamKind.MUXED_VIDEO,
            label = "360p MP4 (Muxed)",
            resolution = "360p",
            extension = "mp4",
            streamUrl = "https://fresh.example/muxed",
        )
        val videoOnly = option(
            id = "video_137_1080",
            kind = StreamKind.VIDEO_ONLY,
            label = "1080p MP4",
            resolution = "1080p",
            extension = "mp4",
            streamUrl = "https://fresh.example/video",
            pairedAudioUrl = "https://fresh.example/audio",
        )
        val audioOnly = option(
            id = "audio_140_0",
            kind = StreamKind.AUDIO_ONLY,
            label = "M4A 128 kbps",
            resolution = null,
            extension = "m4a",
            streamUrl = "https://fresh.example/audio-only",
        )
        val options = listOf(muxed, videoOnly, audioOnly)

        assertSame(muxed, selectRetryOption(retryRequest(muxed), options))
        assertSame(videoOnly, selectRetryOption(retryRequest(videoOnly), options))
        assertSame(audioOnly, selectRetryOption(retryRequest(audioOnly), options))
    }

    @Test
    fun matchesAudioFormatWhenItsListIndexChanges() {
        val selected = option(
            id = "audio_140_0",
            kind = StreamKind.AUDIO_ONLY,
            label = "M4A 128 kbps",
            resolution = null,
            extension = "m4a",
            streamUrl = "https://fresh.example/audio",
        )

        assertSame(
            selected,
            selectRetryOption(
                retryRequest(selected).copy(streamId = "audio_140_3"),
                listOf(selected),
            ),
        )
    }

    @Test
    fun doesNotSubstituteAnotherStreamWhenSelectedStreamIsUnavailable() {
        val selected = option(
            id = "video_137_1080",
            kind = StreamKind.VIDEO_ONLY,
            label = "1080p MP4",
            resolution = "1080p",
            extension = "mp4",
            streamUrl = "https://fresh.example/video",
        )
        val differentQuality = option(
            id = "video_999_1080",
            kind = StreamKind.VIDEO_ONLY,
            label = "1080p MP4",
            resolution = "1080p",
            extension = "mp4",
            streamUrl = "https://fresh.example/other-video",
        )

        assertNull(selectRetryOption(retryRequest(selected), listOf(differentQuality)))
    }

    private fun retryRequest(option: YouTubeStreamOption) = DownloadRetryRequest(
        sourceVideoUrl = "https://youtube.example/video",
        streamId = option.id,
        streamKind = option.kind,
        extension = option.extension,
        title = "Sample video",
        label = option.label,
    )

    private fun option(
        id: String,
        kind: StreamKind,
        label: String,
        resolution: String?,
        extension: String,
        streamUrl: String,
        pairedAudioUrl: String? = null,
    ) = YouTubeStreamOption(
        id = id,
        kind = kind,
        label = label,
        resolution = resolution,
        bitrateKbps = 128,
        extension = extension,
        sizeBytes = 100L,
        streamUrl = streamUrl,
        pairedAudioUrl = pairedAudioUrl,
    )
}
