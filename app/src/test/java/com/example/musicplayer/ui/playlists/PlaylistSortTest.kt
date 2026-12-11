package com.example.musicplayer.ui.playlists

// Context: Checks ordinary playlist sort behavior.

import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistModel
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

    @Test
    fun collectionLastModifiedSortUsesUpdatedAtRatherThanCreatedAt() {
        val playlists = listOf(
            PlaylistModel(1, "Alpha", 5, createdAt = 100, updatedAt = 300),
            PlaylistModel(2, "Beta", 3, createdAt = 200, updatedAt = 100),
            PlaylistModel(3, "Gamma", 1, createdAt = 300, updatedAt = 200),
        )
        assertEquals(
            listOf(2L, 3L, 1L),
            sortLocalPlaylists(playlists, "LAST_MODIFIED", descending = false).map { it.playlistId },
        )
        assertEquals(
            listOf(1L, 3L, 2L),
            sortLocalPlaylists(playlists, "LAST_MODIFIED", descending = true).map { it.playlistId },
        )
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
