package com.example.musicplayer.data.source

// Context: Checks the playlist import size boundary.

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistImportLimitTest {
    private fun manifest(count: Int, declared: Int? = count) = PlaylistManifest(
        identity = PlaylistSourceIdentity(
            provider = SourceProvider.YOUTUBE,
            playlistId = "playlist",
            canonicalUrl = "https://youtube.com/playlist?list=playlist",
        ),
        metadata = PlaylistMetadata("Playlist", null, null),
        tracks = (0 until count).map { index ->
            PlaylistTrackOccurrence("track-$index", index, "id-$index", "Track $index", null, null, null)
        },
        declaredTrackCount = declared,
        observedTrackCount = count,
        paginationComplete = true,
        completeness = ManifestCompleteness.COMPLETE,
    )

    @Test
    fun acceptsExactlyOneHundredTracks() {
        assertFalse(manifest(100).exceedsCurrentImportLimit())
    }

    @Test
    fun rejectsManifestWithMoreThanOneHundredObservedTracks() {
        assertTrue(manifest(101).exceedsCurrentImportLimit())
    }

    @Test
    fun rejectsManifestWhoseDeclaredTotalExceedsOneHundredEvenIfEmbedOnlyReturnedOneHundred() {
        assertTrue(manifest(100, declared = 145).exceedsCurrentImportLimit())
    }
}
