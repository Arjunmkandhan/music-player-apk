package com.example.musicplayer.data.source

// Context: Checks public Spotify track metadata parsing.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyTrackMetadataParserTest {
    @Test
    fun parsesTitleArtistAndSecureThumbnail() {
        val result = SpotifyTrackMetadataParser.parse(
            "0123456789012345678901",
            """{"title":"Midnight City","author_name":"M83","thumbnail_url":"https://i.scdn.co/image/test"}""",
        )

        val metadata = result.getOrThrow()
        assertEquals("Midnight City", metadata.title)
        assertEquals("M83", metadata.artist)
        assertEquals("https://i.scdn.co/image/test", metadata.thumbnailUrl)
    }

    @Test
    fun rejectsMissingTitle() {
        val result = SpotifyTrackMetadataParser.parse(
            "0123456789012345678901",
            """{"author_name":"M83"}""",
        )

        assertTrue(result.isFailure)
    }

    @Test
    fun ignoresInsecureThumbnail() {
        val metadata = SpotifyTrackMetadataParser.parse(
            "0123456789012345678901",
            """{"title":"Song","author_name":"Artist","thumbnail_url":"http://example.test/image.jpg"}""",
        ).getOrThrow()

        assertNull(metadata.thumbnailUrl)
    }
}
