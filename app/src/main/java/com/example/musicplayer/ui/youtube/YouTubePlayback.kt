package com.example.musicplayer.ui.youtube

// Context: Selects playable streams and scopes saved position to a single video.

import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamOption

internal fun playbackOptions(streams: List<YouTubeStreamOption>): List<YouTubeStreamOption> =
    streams.filter { stream ->
        stream.streamUrl.isNotBlank() && when (stream.kind) {
            StreamKind.MUXED_VIDEO -> true
            StreamKind.VIDEO_ONLY -> !stream.pairedAudioUrl.isNullOrBlank()
            StreamKind.AUDIO_ONLY -> false
        }
    }.distinctBy { it.resolution ?: it.id }
        .sortedByDescending { it.resolution?.substringBefore("p")?.toIntOrNull() ?: 0 }

internal fun defaultPlayback(options: List<YouTubeStreamOption>): YouTubeStreamOption? =
    options.firstOrNull { it.resolution?.substringBefore("p") == "720" }
        ?: options.firstOrNull { it.kind == StreamKind.MUXED_VIDEO }
        ?: options.firstOrNull()

internal data class PlaybackCheckpoint(
    val videoUrl: String,
    val positionMs: Long = 0,
    val play: Boolean = true,
    val speed: Float = 1f,
) {
    fun forVideo(url: String) = if (url == videoUrl) this else PlaybackCheckpoint(url)
}
