package com.example.musicplayer.ui.dynamicplaylists

// Context: Display ordering policy for remote playlist occurrences.

import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.MediaItemModel

/** Playlist order is persistent; metadata sorts are temporary views and never rewrite either order. */
enum class DynamicPlaylistSort {
    PLAYLIST,
    TITLE,
    CREATOR,
    DURATION,
}

fun sortDynamicPlaylistEntries(
    entries: List<DynamicPlaylistEntryEntity>,
    orderedEnabled: Boolean,
    sort: DynamicPlaylistSort,
): List<DynamicPlaylistEntryEntity> = when (sort) {
    DynamicPlaylistSort.PLAYLIST -> if (orderedEnabled) {
        entries.sortedWith(compareBy<DynamicPlaylistEntryEntity> { it.sourcePosition }.thenBy { it.entryId })
    } else {
        entries.sortedWith(compareBy<DynamicPlaylistEntryEntity> { it.customPosition }.thenBy { it.entryId })
    }
    DynamicPlaylistSort.TITLE -> entries.sortedWith(
        compareBy<DynamicPlaylistEntryEntity> { it.title.lowercase() }
            .thenBy { it.sourcePosition }
            .thenBy { it.entryId },
    )
    DynamicPlaylistSort.CREATOR -> entries.sortedWith(
        compareBy<DynamicPlaylistEntryEntity> { it.creator.orEmpty().lowercase() }
            .thenBy { it.title.lowercase() }
            .thenBy { it.sourcePosition }
            .thenBy { it.entryId },
    )
    DynamicPlaylistSort.DURATION -> entries.sortedWith(
        compareBy<DynamicPlaylistEntryEntity> { it.durationMs ?: Long.MAX_VALUE }
            .thenBy { it.title.lowercase() }
            .thenBy { it.entryId },
    )
}

data class DynamicPlaylistPlaybackQueue(
    val tracks: List<MediaItemModel>,
    val startIndex: Int,
)

/** Maps displayed occurrences to local files without collapsing repeated media references. */
fun buildDynamicPlaylistPlaybackQueue(
    displayedEntries: List<DynamicPlaylistEntryEntity>,
    mediaById: Map<Long, MediaItemModel>,
    startEntryId: Long? = null,
): DynamicPlaylistPlaybackQueue {
    val playablePairs = displayedEntries.mapNotNull { entry ->
        val media = entry.mediaId?.let(mediaById::get) ?: return@mapNotNull null
        entry.entryId to media
    }
    val startIndex = startEntryId?.let { requested ->
        playablePairs.indexOfFirst { it.first == requested }.takeIf { it >= 0 }
    } ?: 0
    return DynamicPlaylistPlaybackQueue(
        tracks = playablePairs.map { it.second },
        startIndex = startIndex.coerceIn(0, (playablePairs.size - 1).coerceAtLeast(0)),
    )
}
