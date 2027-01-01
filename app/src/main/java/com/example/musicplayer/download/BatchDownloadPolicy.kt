package com.example.musicplayer.download

// Context: Selects compatible batch formats and refreshes rejected media URLs once.

import com.example.musicplayer.data.youtube.sourceAudioKey
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import java.io.IOException

internal class BatchMediaUrlRejected(val statusCode: Int) :
    IOException("The media host rejected this stream (HTTP $statusCode).")

internal class BatchFormatUnavailable :
    IOException("No compatible stream is available for the requested format.")

/** Resolve again only when the media host rejects a URL that may have expired. */
internal suspend fun <T> transferBatchStream(
    resolve: suspend () -> YouTubeStreamOption,
    transfer: suspend (YouTubeStreamOption) -> T,
): T {
    val initial = resolve()
    return try {
        transfer(initial)
    } catch (rejected: BatchMediaUrlRejected) {
        val refreshed = resolve()
        if (refreshed.streamUrl == initial.streamUrl &&
            refreshed.pairedAudioUrl == initial.pairedAudioUrl
        ) {
            throw rejected
        }
        transfer(refreshed)
    }
}

private val resolutionPattern = Regex("(\\d{3,4})p", RegexOption.IGNORE_CASE)

private fun YouTubeStreamOption.height(): Int =
    resolution?.let { resolutionPattern.find(it)?.groupValues?.get(1)?.toInt() } ?: 0

internal fun selectBatchStream(
    options: List<YouTubeStreamOption>,
    preference: String,
): YouTubeStreamOption? {
    val compatible = options.filter { option ->
        DownloadFilePublisher.supportsExtension(option.extension) &&
            (option.kind != StreamKind.VIDEO_ONLY ||
                (option.extension.equals("mp4", ignoreCase = true) && !option.pairedAudioUrl.isNullOrBlank()))
    }
    compatible.firstOrNull { it.id == preference }?.let { return it }

    val height = resolutionPattern.find(preference)?.groupValues?.get(1)?.toInt()
    if (height != null || preference.startsWith("video", ignoreCase = true) ||
        preference.equals("mp4", ignoreCase = true)
    ) {
        val mp4 = compatible.filter {
            it.kind != StreamKind.AUDIO_ONLY && it.extension.equals("mp4", ignoreCase = true)
        }.sortedByDescending { it.height() }
        if (height == null) return mp4.firstOrNull()
        return mp4.firstOrNull { it.height() in 1..height }
            ?: mp4.lastOrNull { it.height() > 0 }
            ?: mp4.firstOrNull()
    }

    val audio = compatible.filter { it.kind == StreamKind.AUDIO_ONLY }.sortedByDescending { it.bitrateKbps }
    if (preference.startsWith("source:") || preference.startsWith("prefer:")) {
        val key = preference.substringAfter(':')
        return audio.firstOrNull { it.sourceAudioKey == key }
            ?: if (preference.startsWith("prefer:")) audio.firstOrNull() else null
    }
    // Old jobs saved a preference with fallback, including Opus inside WebM.
    val preferredExtension = when {
        preference.equals("m4a", ignoreCase = true) || preference.startsWith("audio_m4a", ignoreCase = true) -> "m4a"
        preference.equals("opus", ignoreCase = true) || preference.startsWith("audio_opus", ignoreCase = true) -> "opus"
        else -> null
    }
    if (preferredExtension != null) {
        return audio.firstOrNull {
            it.extension.equals(preferredExtension, ignoreCase = true) ||
                (preferredExtension == "opus" && it.sourceAudioKey == "weba-opus")
        }
            ?: audio.firstOrNull()
    }
    return audio.firstOrNull() ?: compatible.filter { it.kind == StreamKind.MUXED_VIDEO }.maxByOrNull { it.bitrateKbps }
}

// Count occurrences, not bitrate variants. Only retain keys when checking a large playlist.
internal fun audioKeys(options: List<YouTubeStreamOption>): Set<String> =
    options.filter { it.kind == StreamKind.AUDIO_ONLY && DownloadFilePublisher.supportsExtension(it.extension) }
        .mapTo(linkedSetOf()) { it.sourceAudioKey }

internal fun audioCoverage(tracks: List<Set<String>>): Map<String, Int> =
    tracks.flatten().groupingBy { it }.eachCount()
