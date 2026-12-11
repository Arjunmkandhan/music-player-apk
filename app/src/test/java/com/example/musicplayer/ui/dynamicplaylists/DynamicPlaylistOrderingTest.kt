package com.example.musicplayer.ui.dynamicplaylists

// Context: Checks remote occurrence ordering policy.

import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class DynamicPlaylistOrderingTest {
    @Test
    fun sourceSortUsesProviderOrder() {
        val result = sortDynamicPlaylistEntries(entries(), DynamicPlaylistSort.SOURCE)
        assertEquals(listOf(2L, 3L, 1L), result.map { it.entryId })
    }

    @Test
    fun customSortUsesPersistedOrder() {
        val result = sortDynamicPlaylistEntries(entries(), DynamicPlaylistSort.CUSTOM)
        assertEquals(listOf(3L, 1L, 2L), result.map { it.entryId })
    }

    @Test
    fun metadataSortLeavesStoredPositionsAndUsesSourceOrderForTies() {
        val input = entries()
        val sorted = sortDynamicPlaylistEntries(input, DynamicPlaylistSort.TITLE)
        assertEquals(listOf(2L, 1L, 3L), sorted.map { it.entryId })
        assertEquals(listOf(3L, 1L, 2L), sortDynamicPlaylistEntries(sorted, DynamicPlaylistSort.CUSTOM).map { it.entryId })

        val tied = input.map { it.copy(title = "Same title") }
        assertEquals(
            listOf(2L, 3L, 1L),
            sortDynamicPlaylistEntries(tied, DynamicPlaylistSort.TITLE, descending = true).map { it.entryId },
        )
    }

    @Test
    fun unknownDurationsSortLastAndCreatorSortIsCaseInsensitive() {
        val values = entries()
        assertEquals(
            listOf(2L, 1L, 3L),
            sortDynamicPlaylistEntries(values, DynamicPlaylistSort.ARTIST).map { it.entryId },
        )
        assertEquals(
            listOf(2L, 1L, 3L),
            sortDynamicPlaylistEntries(values, DynamicPlaylistSort.DURATION).map { it.entryId },
        )
    }

    @Test
    fun recentAlbumAndDurationUseLinkedMetadataAndKeepUnknownValuesLast() {
        val values = entries().map { it.copy(mediaId = it.entryId, durationMs = null) }
        val first = media(1).copy(album = "Zebra", dateAddedSec = 10, durationMs = 200)
        val second = media(2).copy(album = "alpha", dateAddedSec = 20, durationMs = 100)
        val indexed = mapOf(1L to first, 2L to second)
        assertEquals(listOf(2L, 1L, 3L), sortDynamicPlaylistEntries(values, DynamicPlaylistSort.RECENT, indexed).map { it.entryId })
        assertEquals(listOf(1L, 2L, 3L), sortDynamicPlaylistEntries(values, DynamicPlaylistSort.RECENT, indexed, descending = false).map { it.entryId })
        assertEquals(listOf(2L, 1L, 3L), sortDynamicPlaylistEntries(values, DynamicPlaylistSort.ALBUM, indexed).map { it.entryId })
        assertEquals(listOf(1L, 2L, 3L), sortDynamicPlaylistEntries(values, DynamicPlaylistSort.ALBUM, indexed, descending = true).map { it.entryId })
        assertEquals(listOf(1L, 2L, 3L), sortDynamicPlaylistEntries(values, DynamicPlaylistSort.DURATION, indexed, descending = true).map { it.entryId })
    }

    @Test
    fun playbackQueuePreservesRepeatedOccurrencesAndSkipsUnavailableFiles() {
        val displayed = listOf(
            entry(id = 11, source = 0, custom = 0, title = "First", creator = null, duration = 100L, mediaId = 7L),
            entry(id = 12, source = 1, custom = 1, title = "Repeated", creator = null, duration = 100L, mediaId = 7L),
            entry(id = 13, source = 2, custom = 2, title = "Not downloaded", creator = null, duration = null),
        )
        val media = media(7L)

        val queue = buildDynamicPlaylistPlaybackQueue(displayed, mapOf(7L to media), startEntryId = 12L)

        assertEquals(listOf(7L, 7L), queue.tracks.map { it.id })
        assertEquals(1, queue.startIndex)
    }

    @Test
    fun tappingUnavailableOccurrenceDoesNotStartAnUnrelatedTrack() {
        val queue = buildDynamicPlaylistPlaybackQueue(entries().map { it.copy(mediaId = it.entryId) }, mapOf(2L to media(2)), 1L)
        assertEquals(emptyList<MediaItemModel>(), queue.tracks)
    }

    private fun media(id: Long) = MediaItemModel(
            id = id,
            filePath = "/music/track.mp3",
            folderPath = "/music",
            title = "Track",
            artist = "Artist",
            album = "Album",
            durationMs = 100L,
            sizeBytes = 1000L,
            dateAddedSec = 1L,
            mediaType = MediaType.AUDIO,
        )

    private fun entries() = listOf(
        entry(id = 1, source = 2, custom = 1, title = "Beta", creator = "zeta", duration = 200L),
        entry(id = 2, source = 0, custom = 2, title = "alpha", creator = "Alpha", duration = 100L),
        entry(id = 3, source = 1, custom = 0, title = "Gamma", creator = null, duration = null),
    )

    private fun entry(
        id: Long,
        source: Int,
        custom: Int,
        title: String,
        creator: String?,
        duration: Long?,
        mediaId: Long? = null,
    ) = DynamicPlaylistEntryEntity(
        entryId = id,
        playlistId = 10,
        occurrenceKey = "occ-$id",
        providerTrackId = null,
        duplicateOrdinal = 0,
        sourcePosition = source,
        customPosition = custom,
        title = title,
        creator = creator,
        durationMs = duration,
        canonicalTrackUrl = null,
        matchSnapshotJson = null,
        mediaId = mediaId,
        state = DynamicPlaylistEntryState.ACTIVE,
        archivedAt = null,
        lastSeenInRemoteAt = 1,
    )
}
