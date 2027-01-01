package com.example.musicplayer.download

// Context: Selects compatible stream options when retrying downloads.

import com.example.musicplayer.data.youtube.sourceAudioKey
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamOption

data class DownloadRetryRequest(
    val sourceVideoUrl: String?,
    val streamId: String?,
    val streamKind: StreamKind?,
    val extension: String,
    val title: String,
    val label: String,
)

internal fun selectRetryOption(
    request: DownloadRetryRequest,
    options: List<YouTubeStreamOption>,
): YouTubeStreamOption? {
    val kind = request.streamKind ?: return null
    val sameKind = options.filter { it.kind == kind && it.extension == request.extension }
    val exactMatch = sameKind.singleOrNull { it.id == request.streamId }
    if (exactMatch != null) return exactMatch

    val stableId = request.streamId?.substringBeforeLast('_')
    if (!stableId.isNullOrBlank()) {
        val stableMatch = sameKind.singleOrNull { it.id.substringBeforeLast('_') == stableId }
        if (stableMatch != null) return stableMatch
    }

    // Build 9 did not record track IDs and saved WebM Opus under the .opus suffix.
    // Only migrate an old request if the itag still identifies exactly one compatible track.
    if (kind == StreamKind.AUDIO_ONLY) {
        val itag = legacyAudioId.matchEntire(request.streamId.orEmpty())?.groupValues?.get(1) ?: return null
        return options.singleOrNull {
            it.kind == kind && it.id.substringAfter('_').substringBefore('_') == itag &&
                (it.extension == request.extension || (request.extension == "opus" && it.sourceAudioKey == "weba-opus"))
        }
    }
    return null
}

private val legacyAudioId = Regex("audio_([0-9]+)_[0-9]+")
