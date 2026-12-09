package com.example.musicplayer.ui.playlists

// Context: Checks ordinary playlist sort behavior.

import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistSortTest {
    private val tracks = listOf(
        item(1, "Bravo", "Zed", 300, 900, 120_000),
        item(2, "alpha", "Amy", 100, 400, 60_000),
        item(3, "Charlie", "Max", 200, 700, 180_000),
    )

    @Test
    fun customSortPreservesPersistedPlaylistOrder() {
        assertEquals(listOf(1L, 2L, 3L), sortPlaylistTracks(tracks, PlaylistSortOrder.CUSTOM).map { it.id })
    }

    @Test
    fun titleAndArtistSortIgnoreCase() {
        assertEquals(listOf(2L, 1L, 3L), sortPlaylistTracks(tracks, PlaylistSortOrder.TITLE).map { it.id })
        assertEquals(listOf(2L, 3L, 1L), sortPlaylistTracks(tracks, PlaylistSortOrder.ARTIST).map { it.id })
    }

    @Test
    fun durationRecentAndSizeSortUseExpectedDescendingOrder() {
        assertEquals(listOf(3L, 1L, 2L), sortPlaylistTracks(tracks, PlaylistSortOrder.DURATION).map { it.id })
        assertEquals(listOf(1L, 3L, 2L), sortPlaylistTracks(tracks, PlaylistSortOrder.RECENT).map { it.id })
        assertEquals(listOf(1L, 3L, 2L), sortPlaylistTracks(tracks, PlaylistSortOrder.SIZE).map { it.id })
    }

    private fun item(id: Long, title: String, artist: String, recent: Long, size: Long, duration: Long) =
        MediaItemModel(
            id = id,
            filePath = "/Music/$title.mp3",
            folderPath = "/Music",
            title = title,
            artist = artist,
            album = "Album",
            durationMs = duration,
            sizeBytes = size,
            dateAddedSec = recent,
            mediaType = MediaType.AUDIO,
        )
}
