package com.example.musicplayer.data.youtube

// Context: Shared search and stream-selection models.

/**
 * Classifies how a YouTube stream is packaged so the downloader and player know whether
 * audio and video are already combined or must be muxed locally.
 */
enum class StreamKind {
    /** Container already includes both audio and video (typically <= 360p MP4). */
    MUXED_VIDEO,

    /** High-resolution adaptive video track (480p..2160p) that requires pairing with [YouTubeStreamOption.pairedAudioUrl]. */
    VIDEO_ONLY,

    /** Audio-only track in the container supplied by the source. */
    AUDIO_ONLY,
}

/**
 * Lightweight search/browse summary of a YouTube video extracted via NewPipeExtractor.
 * Matches the frozen contract in `SHARED.md`.
 */
data class YouTubeVideoItem(
    val videoId: String,
    val url: String,
    val title: String,
    val uploaderName: String,
    val durationSec: Long,
    val viewCount: Long,
    val thumbnailUrl: String,
)

/**
 * Downloadable or playable stream option for a YouTube video.
 * Matches the frozen contract in `SHARED.md`.
 */
data class YouTubeStreamOption(
    val id: String,
    val kind: StreamKind,
    val label: String,
    val resolution: String?,
    val bitrateKbps: Int,
    val extension: String,
    val sizeBytes: Long,
    val streamUrl: String,
    val pairedAudioUrl: String?,
)

/**
 * Complete stream manifest returned by [YouTubeRepository.getStreamOptions].
 */
data class YouTubeStreamBundle(
    val video: YouTubeVideoItem,
    val streams: List<YouTubeStreamOption>,
)
