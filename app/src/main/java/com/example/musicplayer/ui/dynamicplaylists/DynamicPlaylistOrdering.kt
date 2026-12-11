package com.example.musicplayer.ui.dynamicplaylists

// Context: Display ordering policy for remote playlist occurrences.

import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.MediaItemModel

internal enum class DynamicPlaylistSort(val label: String, val defaultDescending: Boolean = false) {
    SOURCE("Source"),
    CUSTOM("Custom"),
    RECENT("Recent", defaultDescending = true),
    TITLE("Title"),
    ALBUM("Album"),
    ARTIST("Artist"),
    DURATION("Duration");

    val usesDirection get() = this != SOURCE && this != CUSTOM
}

internal fun DynamicPlaylistEntryEntity.displayArtist(media: MediaItemModel?): String? =
    creator?.takeIf { it.isNotBlank() }
        ?: media?.artist?.takeUnless { it.isBlank() || it.equals("Unknown artist", ignoreCase = true) }

internal fun DynamicPlaylistEntryEntity.displayDuration(media: MediaItemModel?): Long? =
    durationMs?.takeIf { it > 0 } ?: media?.durationMs?.takeIf { it > 0 }

/** Metadata sorting is a display order. Only the explicit reorder action writes custom positions. */
internal fun sortDynamicPlaylistEntries(
    entries: List<DynamicPlaylistEntryEntity>,
    sort: DynamicPlaylistSort,
    mediaById: Map<Long, MediaItemModel> = emptyMap(),
    descending: Boolean = sort.defaultDescending,
): List<DynamicPlaylistEntryEntity> {
    val sourceOrder = compareBy<DynamicPlaylistEntryEntity> { it.sourcePosition }.thenBy { it.entryId }
    val order = when (sort) {
        DynamicPlaylistSort.SOURCE -> sourceOrder
        DynamicPlaylistSort.CUSTOM -> compareBy<DynamicPlaylistEntryEntity> { it.customPosition }.then(sourceOrder)
        DynamicPlaylistSort.RECENT -> compareMetadata(descending) { mediaById[it.mediaId]?.dateAddedSec?.takeIf { date -> date > 0 } }
        DynamicPlaylistSort.TITLE -> compareMetadata(descending) { it.title.lowercase() }
        DynamicPlaylistSort.ALBUM -> compareMetadata(descending) {
            mediaById[it.mediaId]?.album?.takeUnless { name ->
                name.isBlank() || name.equals("Unknown album", ignoreCase = true)
            }?.lowercase()
        }
        DynamicPlaylistSort.ARTIST -> compareMetadata(descending) { it.displayArtist(mediaById[it.mediaId])?.lowercase() }
        DynamicPlaylistSort.DURATION -> compareMetadata(descending) { it.displayDuration(mediaById[it.mediaId]) }
    }
    return entries.sortedWith(order.then(sourceOrder))
}

private fun <T : Comparable<T>> compareMetadata(
    descending: Boolean,
    value: (DynamicPlaylistEntryEntity) -> T?,
): Comparator<DynamicPlaylistEntryEntity> {
    val knownValues = if (descending) reverseOrder<T>() else naturalOrder<T>()
    return compareBy(nullsLast(knownValues), value)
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
        playablePairs.indexOfFirst { it.first == requested }
    } ?: 0
    if (startIndex < 0) return DynamicPlaylistPlaybackQueue(emptyList(), 0)
    return DynamicPlaylistPlaybackQueue(
        tracks = playablePairs.map { it.second },
        startIndex = startIndex.coerceIn(0, (playablePairs.size - 1).coerceAtLeast(0)),
    )
}
