package com.example.musicplayer.data.youtube

// Context: Maps direct extractor audio streams to original-format choices without transcoding.

import com.example.musicplayer.data.local.AUDIO_EXTENSIONS
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod

internal fun audioFormatName(key: String): String = when (key) {
    "weba-opus" -> "WebM (Opus)"
    "weba-vorbis" -> "WebM (Vorbis)"
    "weba" -> "WebM audio"
    "opus" -> "Opus"
    else -> key.uppercase(Locale.ROOT)
}

// Keep the existing option and WorkManager contracts. WebM variants share a file suffix,
// so preserve the codec in their ID prefix instead of parsing a translated display label.
internal val YouTubeStreamOption.sourceAudioKey: String
    get() = if (extension == "weba") id.substringBefore('_') else extension

internal fun sourceAudioOptions(
    streams: List<AudioStream>,
    directFilesOnly: Boolean = true,
): List<YouTubeStreamOption> = streams.asSequence()
    .filter { it.isUrl && it.content.toHttpUrlOrNull() != null }
    .filter { !directFilesOnly || it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
    .mapIndexedNotNull { index, stream ->
        val format = stream.format ?: return@mapIndexedNotNull null
        if (!format.mimeType.startsWith("audio/")) return@mapIndexedNotNull null
        val ext = if (format.suffix == "webm") "weba" else format.suffix
        if (ext !in AUDIO_EXTENSIONS) return@mapIndexedNotNull null
        val key = when {
            ext != "weba" -> ext
            format == MediaFormat.WEBMA_OPUS || stream.codec.equals("opus", true) -> "weba-opus"
            stream.codec.equals("vorbis", true) -> "weba-vorbis"
            else -> "weba"
        }
        val rate = stream.averageBitrate.takeIf { it > 0 } ?: (stream.bitrate / 1000).coerceAtLeast(0)
        val track = stream.audioTrackName?.takeIf { it.isNotBlank() } ?: stream.audioLocale?.displayName
        val label = buildList {
            add(audioFormatName(key))
            if (rate > 0) add("$rate kbps")
            if (!track.isNullOrBlank()) add(track.take(80))
        }.joinToString(" · ")
        val prefix = if (ext == "weba") key else "audio"
        val trackId = stream.audioTrackId ?: stream.audioLocale?.toLanguageTag() ?: track
        val variant = trackId?.let { "_$it" }.orEmpty()
        YouTubeStreamOption(
            id = "${prefix}_${stream.itag}${variant}_$index",
            kind = StreamKind.AUDIO_ONLY,
            label = label,
            resolution = null,
            bitrateKbps = rate,
            extension = ext,
            sizeBytes = stream.itagItem?.contentLength?.coerceAtLeast(0L) ?: 0L,
            streamUrl = stream.content,
            pairedAudioUrl = null,
        )
    }
    .distinctBy { it.streamUrl }
    .sortedByDescending { it.bitrateKbps }
    .toList()
