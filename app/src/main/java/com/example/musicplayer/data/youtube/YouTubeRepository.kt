package com.example.musicplayer.data.youtube

// Context: YouTube extraction, search and stream-option retrieval.

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * Ad-free YouTube search and stream manifest repository backed by NewPipeExtractor 0.26.5.
 *
 * All network extraction calls are confined to [Dispatchers.IO] and return [Result] so callers
 * can render errors cleanly without crashing.
 */
class YouTubeRepository {

    // Initialize inside each extraction's IO/Result boundary, never during app launch.
    /**
     * Searches YouTube for [query] without API keys or quotas and returns playable video items.
     */
    suspend fun searchVideos(query: String): Result<List<YouTubeVideoItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureNewPipeInitialized()
                val trimmed = query.trim()
                if (trimmed.isEmpty()) return@runCatching emptyList()

                val youtube = ServiceList.YouTube
                val queryHandler = youtube.searchQHFactory.fromQuery(trimmed)
                val searchInfo = SearchInfo.getInfo(youtube, queryHandler)

                searchInfo.relatedItems
                    .filterIsInstance<StreamInfoItem>()
                    .filter { it.duration >= 0L } // Skip live-only / non-duration cards if desired.
                    .map { item -> item.toVideoItem() }
            }
        }

    /**
     * Loads popular/trending YouTube videos as an initial discovery feed when no search query
     * has been entered yet.
     */
    suspend fun getTrendingVideos(): Result<List<YouTubeVideoItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureNewPipeInitialized()
                val youtube = ServiceList.YouTube
                val kiosk = youtube.kioskList.defaultKioskExtractor
                kiosk.fetchPage()
                kiosk.initialPage.items
                    .filterIsInstance<StreamInfoItem>()
                    .map { item -> item.toVideoItem() }
            }
        }

    /**
     * Extracts muxed, adaptive video-only, and audio-only streams for [videoUrl].
     *
     * High-resolution adaptive video streams (>= 720p, and 480p video-only if present) are
     * automatically paired with the highest-bitrate M4A audio URL so [NativeMediaMuxer] can
     * produce a standalone MP4 file without re-encoding.
     */
    suspend fun getStreamOptions(videoUrl: String, directFilesOnly: Boolean = false): Result<YouTubeStreamBundle> =
        extract(videoUrl) { info -> streamOptions(info, videoUrl, directFilesOnly) }

    internal data class WatchOptions(val playback: YouTubeStreamBundle, val downloads: YouTubeStreamBundle)

    // Build both views from a single extraction. A manifest URL is playable but cannot be saved as media.
    internal suspend fun watchOptions(videoUrl: String): Result<WatchOptions> = extract(videoUrl) { info ->
        WatchOptions(
            playback = streamOptions(info, videoUrl, directFilesOnly = false),
            downloads = streamOptions(info, videoUrl, directFilesOnly = true),
        )
    }

    private suspend fun <T> extract(videoUrl: String, map: (StreamInfo) -> T): Result<T> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureNewPipeInitialized()
                map(StreamInfo.getInfo(ServiceList.YouTube, videoUrl))
            }
        }

    private fun streamOptions(info: StreamInfo, videoUrl: String, directFilesOnly: Boolean): YouTubeStreamBundle {
        val videoItem = YouTubeVideoItem(
            videoId = info.id.orEmpty(),
            url = info.url.orEmpty().ifBlank { videoUrl },
            title = info.name.orEmpty().ifBlank { "YouTube Video" },
            uploaderName = info.uploaderName.orEmpty().ifBlank { "YouTube" },
            durationSec = info.duration.coerceAtLeast(0L),
            viewCount = info.viewCount.coerceAtLeast(0L),
            thumbnailUrl = bestThumbnailUrl(info.thumbnails),
        )

        fun isAvailable(stream: Stream) = stream.isUrl && stream.content.isNotBlank() &&
            (!directFilesOnly || stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP)

        val audioStreams = info.audioStreams
            .filter(::isAvailable)
            .sortedByDescending { it.averageBitrate }

        // MP4 muxing requires a compatible AAC/M4A audio track. Never pair a WebM/Opus
        // stream with MP4 video; fall back to a muxed stream if no M4A track exists.
        val bestM4aAudioUrl = audioStreams
            .firstOrNull { it.format == MediaFormat.M4A }
            ?.content

        val options = mutableListOf<YouTubeStreamOption>()

        // 1. Muxed streams (typically <= 360p MP4 with audio already embedded).
        info.videoStreams
            .filter(::isAvailable)
            .sortedByDescending { it.height }
            .forEachIndexed { index, stream ->
                val ext = stream.format?.suffix ?: "mp4"
                val res = stream.getResolution().orEmpty().ifBlank { "${stream.height}p" }
                options += YouTubeStreamOption(
                    id = "muxed_${stream.itag}_$index",
                    kind = StreamKind.MUXED_VIDEO,
                    label = "$res ${ext.uppercase()} (Muxed)",
                    resolution = res,
                    bitrateKbps = (stream.bitrate / 1000).coerceAtLeast(0),
                    extension = ext,
                    sizeBytes = stream.itagItem?.contentLength?.coerceAtLeast(0L) ?: 0L,
                    streamUrl = stream.content,
                    pairedAudioUrl = null,
                )
            }

        // 2. Adaptive video-only streams — pick best MP4/H.264-compatible stream per resolution.
        val bestByResolution = info.videoOnlyStreams
            .filter(::isAvailable)
            .groupBy { it.height }
            .toSortedMap(compareByDescending { it })

        if (bestM4aAudioUrl != null) {
            bestByResolution.forEach { (height, candidates) ->
                if (height < 480) return@forEach
                val preferred = selectBestAdaptiveVideo(candidates) ?: return@forEach
                val resLabel = preferred.getResolution().orEmpty().ifBlank { "${height}p" }
                val friendlyTag = when {
                    height >= 2160 -> "$resLabel (4K)"
                    height >= 1440 -> "$resLabel (2K)"
                    else -> resLabel
                }
                val ext = preferred.format?.suffix ?: "mp4"
                options += YouTubeStreamOption(
                    id = "video_${preferred.itag}_$height",
                    kind = StreamKind.VIDEO_ONLY,
                    label = "$friendlyTag ${ext.uppercase()}",
                    resolution = resLabel,
                    bitrateKbps = (preferred.bitrate / 1000).coerceAtLeast(0),
                    extension = ext,
                    sizeBytes = preferred.itagItem?.contentLength?.coerceAtLeast(0L) ?: 0L,
                    streamUrl = preferred.content,
                    pairedAudioUrl = bestM4aAudioUrl,
                )
            }
        }

        // 3. Audio-only streams (M4A and Opus/WebM sorted by bitrate descending).
        audioStreams.forEachIndexed { index, stream ->
            options += stream.toAudioOption(index)
        }

        return YouTubeStreamBundle(video = videoItem, streams = options)
    }

    private fun selectBestAdaptiveVideo(candidates: List<VideoStream>): VideoStream? {
        // Android's MP4 MediaMuxer cannot reliably remux VP9/AV1 or WebM tracks without
        // re-encoding. Offer adaptive video only when the container and codec are compatible.
        return candidates
            .filter { stream ->
                val codec = stream.codec.orEmpty()
                stream.format == MediaFormat.MPEG_4 &&
                    (codec.contains("avc", ignoreCase = true) ||
                        codec.contains("h264", ignoreCase = true) ||
                        codec.contains("hevc", ignoreCase = true))
            }
            .sortedWith(
                compareByDescending<VideoStream> { it.codec?.contains("avc", ignoreCase = true) == true }
                    .thenByDescending { it.fps }
                    .thenByDescending { it.bitrate },
            )
            .firstOrNull()
    }

    private fun AudioStream.toAudioOption(index: Int): YouTubeStreamOption {
        val ext = when (format) {
            MediaFormat.M4A -> "m4a"
            MediaFormat.WEBMA_OPUS, MediaFormat.OPUS -> "opus"
            else -> format?.suffix ?: "m4a"
        }
        val kbps = averageBitrate.takeIf { it > 0 } ?: (bitrate / 1000).coerceAtLeast(0)
        val formatName = if (ext == "opus") "OPUS" else ext.uppercase()
        val label = if (kbps > 0) "$formatName $kbps kbps" else formatName
        return YouTubeStreamOption(
            id = "audio_${itag}_$index",
            kind = StreamKind.AUDIO_ONLY,
            label = label,
            resolution = null,
            bitrateKbps = kbps,
            extension = ext,
            sizeBytes = itagItem?.contentLength?.coerceAtLeast(0L) ?: 0L,
            streamUrl = content,
            pairedAudioUrl = null,
        )
    }

    private fun StreamInfoItem.toVideoItem(): YouTubeVideoItem {
        val rawUrl = url.orEmpty()
        return YouTubeVideoItem(
            videoId = extractVideoId(rawUrl),
            url = rawUrl,
            title = name.orEmpty().ifBlank { "Untitled Video" },
            uploaderName = uploaderName.orEmpty().ifBlank { "Unknown Channel" },
            durationSec = duration.coerceAtLeast(0L),
            viewCount = viewCount.coerceAtLeast(0L),
            thumbnailUrl = bestThumbnailUrl(thumbnails),
        )
    }

    private fun bestThumbnailUrl(thumbnails: List<Image>): String =
        thumbnails.maxByOrNull { it.width * it.height }?.url.orEmpty()

    private fun extractVideoId(url: String): String {
        val vParam = url.substringAfter("v=", "")
        if (vParam.isNotEmpty()) return vParam.substringBefore("&")
        return url.substringAfterLast("/").substringBefore("?").ifBlank { url.hashCode().toString() }
    }

    companion object {
        @Volatile
        private var initialized = false

        fun ensureNewPipeInitialized() {
            if (!initialized) {
                synchronized(this) {
                    if (!initialized) {
                        NewPipe.init(OkHttpDownloader.instance)
                        initialized = true
                    }
                }
            }
        }
    }
}
