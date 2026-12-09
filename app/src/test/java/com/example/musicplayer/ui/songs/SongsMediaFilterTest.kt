package com.example.musicplayer.ui.songs

// Context: Checks audio-only song projection.

import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import org.junit.Assert.assertEquals
import org.junit.Test

class SongsMediaFilterTest {
    @Test
    fun songsProjectionExcludesVideosButPreservesAudioOrder() {
        val audioOne = item(id = 1, type = MediaType.AUDIO, title = "Track A")
        val video = item(id = 2, type = MediaType.VIDEO, title = "Clip")
        val audioTwo = item(id = 3, type = MediaType.AUDIO, title = "Track B")

        assertEquals(
            listOf(audioOne, audioTwo),
            filterAudioItems(listOf(audioOne, video, audioTwo)),
        )
    }

    @Test
    fun songsProjectionReturnsEmptyWhenLibraryContainsOnlyVideos() {
        val video = item(id = 1, type = MediaType.VIDEO, title = "Clip")

        assertEquals(emptyList<MediaItemModel>(), filterAudioItems(listOf(video)))
    }

    private fun item(id: Long, type: MediaType, title: String) = MediaItemModel(
        id = id,
        filePath = "/storage/emulated/0/Media/$title",
        folderPath = "/storage/emulated/0/Media",
        title = title,
        artist = "",
        album = "",
        durationMs = 1_000L,
        sizeBytes = 100L,
        dateAddedSec = 1L,
        mediaType = type,
    )
}
