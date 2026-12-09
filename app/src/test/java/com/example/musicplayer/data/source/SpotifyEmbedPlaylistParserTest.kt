package com.example.musicplayer.data.source

// Context: Checks public Spotify embed playlist parsing.

import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyEmbedPlaylistParserTest {
    private val parser = SpotifyEmbedPlaylistParser()

    @Test
    fun parsesSpotifyEmbedPlaylistAndPreservesDuplicateOccurrences() {
        val html = embedHtml(
            """
            {
              "name": "Study Mix",
              "trackCount": 2,
              "owner": { "display_name": "Playlist Owner" },
              "trackList": [
                {
                  "uri": "spotify:track:1111111111111111111111",
                  "title": "Same Song",
                  "subtitle": "Artist A",
                  "duration_ms": 180000
                },
                {
                  "uri": "spotify:track:1111111111111111111111",
                  "title": "Same Song",
                  "subtitle": "Artist A",
                  "duration_ms": 180000
                }
              ]
            }
            """.trimIndent(),
        )

        val result = parser.parseEmbedHtml(html, spotifyPlaylist())
        assertTrue(result is PlaylistParseResult.Complete)
        val manifest = (result as PlaylistParseResult.Complete).manifest
        assertEquals("Study Mix", manifest.metadata.title)
        assertEquals("Playlist Owner", manifest.metadata.creator)
        assertEquals(2, manifest.observedTrackCount)
        assertEquals(0, manifest.tracks[0].sourcePosition)
        assertEquals(1, manifest.tracks[1].sourcePosition)
        assertEquals("Artist A", manifest.tracks[0].creator)
        assertEquals(180_000L, manifest.tracks[0].durationMs)
        assertTrue(manifest.tracks[0].occurrenceKey != manifest.tracks[1].occurrenceKey)
        assertEquals(
            "https://open.spotify.com/track/1111111111111111111111",
            manifest.tracks[0].canonicalTrackUrl,
        )
    }

    @Test
    fun duplicateOccurrenceKeysRemainStableWhenDistinctTracksReorder() {
        val trackA = """{"id":"1111111111111111111111","title":"A","url":"https://open.spotify.com/track/1111111111111111111111"}"""
        val trackB = """{"id":"2222222222222222222222","title":"B","url":"https://open.spotify.com/track/2222222222222222222222"}"""
        val before = parser.parseEmbedHtml(
            embedHtml("""{"name":"Playlist","trackCount":3,"trackList":[$trackA,$trackB,$trackA]}"""),
            spotifyPlaylist(),
        ) as PlaylistParseResult.Complete
        val after = parser.parseEmbedHtml(
            embedHtml("""{"name":"Playlist","trackCount":3,"trackList":[$trackB,$trackA,$trackA]}"""),
            spotifyPlaylist(),
        ) as PlaylistParseResult.Complete

        val beforeAKeys = before.manifest.tracks.filter { it.providerTrackId == "1111111111111111111111" }
            .map { it.occurrenceKey }
        val afterAKeys = after.manifest.tracks.filter { it.providerTrackId == "1111111111111111111111" }
            .map { it.occurrenceKey }

        assertEquals(beforeAKeys, afterAKeys)
        assertEquals(listOf(1, 2), after.manifest.tracks.filter {
            it.providerTrackId == "1111111111111111111111"
        }.map { it.sourcePosition })
    }

    @Test
    fun supportsAlternateEmbedTrackListAndWrappedTrackShape() {
        val html = embedHtml(
            """
            {
              "title": "Wrapped Playlist",
              "totalTracks": 1,
              "creatorName": "Curator",
              "tracks": {
                "items": [
                  {
                    "track": {
                      "id": "2222222222222222222222",
                      "name": "Wrapped Song",
                      "artists": [{ "name": "Artist B" }],
                      "duration": { "totalMilliseconds": 205000 }
                    }
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        val result = parser.parseEmbedHtml(html, spotifyPlaylist())
        assertTrue(result is PlaylistParseResult.Complete)
        val manifest = (result as PlaylistParseResult.Complete).manifest
        assertEquals("Wrapped Playlist", manifest.metadata.title)
        assertEquals("Curator", manifest.metadata.creator)
        assertEquals("Artist B", manifest.tracks.single().creator)
        assertEquals(205_000L, manifest.tracks.single().durationMs)
    }

    @Test
    fun neverTreatsOneHundredItemEmbedCapAsCompleteWhenPlaylistIsLarger() {
        val tracks = (0 until 100).joinToString(",") { index ->
            """{"id":"track$index","title":"Track $index","url":"https://open.spotify.com/track/track$index"}"""
        }
        val html = embedHtml(
            """{"name":"Large playlist","trackCount":150,"trackList":[$tracks]}""",
        )

        val result = parser.parseEmbedHtml(html, spotifyPlaylist())
        assertTrue(result is PlaylistParseResult.Incomplete)
        val incomplete = result as PlaylistParseResult.Incomplete
        assertEquals(ManifestIncompleteReason.EMBED_ITEM_CAP_REACHED, incomplete.reason)
        assertFalse(incomplete.manifest.paginationComplete)
        assertEquals(ManifestCompleteness.INCOMPLETE, incomplete.manifest.completeness)
        assertEquals(100, incomplete.manifest.observedTrackCount)
    }

    @Test
    fun exactlyOneHundredItemsWithUnknownTotalIsNotMisclassifiedAsCapReached() {
        val tracks = (0 until 100).joinToString(",") { index ->
            """{"id":"track$index","title":"Track $index","url":"https://open.spotify.com/track/track$index"}"""
        }
        val result = parser.parseEmbedHtml(
            embedHtml("""{"name":"Exactly one hundred","trackList":[$tracks]}"""),
            spotifyPlaylist(),
        ) as PlaylistParseResult.Incomplete
        assertEquals(ManifestIncompleteReason.UNKNOWN_TOTAL, result.reason)
        assertEquals(100, result.manifest.tracks.size)
    }

    @Test
    fun unknownTotalIsNeverReportedAsComplete() {
        val html = embedHtml(
            """
            {
              "name": "Unknown total",
              "trackList": [
                { "id": "3333333333333333333333", "title": "Track", "url": "https://open.spotify.com/track/3333333333333333333333" }
              ]
            }
            """.trimIndent(),
        )

        val result = parser.parseEmbedHtml(html, spotifyPlaylist())
        assertTrue(result is PlaylistParseResult.Incomplete)
        assertEquals(ManifestIncompleteReason.UNKNOWN_TOTAL, (result as PlaylistParseResult.Incomplete).reason)
    }

    @Test
    fun rejectsMalformedAndEmptyEmbedResponses() {
        val malformed = parser.parseEmbedHtml("<html>no page data</html>", spotifyPlaylist())
        val empty = parser.parseEmbedHtml(
            embedHtml("""{"name":"Empty","trackCount":0,"trackList":[]}"""),
            spotifyPlaylist(),
        )

        assertEquals(
            PlaylistSourceErrorType.MALFORMED_RESPONSE,
            (malformed as PlaylistParseResult.Failure).error.type,
        )
        assertEquals(
            PlaylistSourceErrorType.EMPTY_PLAYLIST,
            (empty as PlaylistParseResult.Failure).error.type,
        )
    }

    @Test
    fun mapsPrivateMissingAndRateLimitedHttpResponsesToTypedErrors() {
        val private = parser.httpFailure(403, null) as PlaylistParseResult.Failure
        val missing = parser.httpFailure(404, null) as PlaylistParseResult.Failure
        val rateLimited = parser.httpFailure(429, "17") as PlaylistParseResult.Failure

        assertEquals(PlaylistSourceErrorType.PRIVATE_OR_UNAVAILABLE, private.error.type)
        assertEquals(PlaylistSourceErrorType.NOT_FOUND, missing.error.type)
        assertEquals(PlaylistSourceErrorType.RATE_LIMITED, rateLimited.error.type)
        assertEquals(17L, rateLimited.error.retryAfterSeconds)
    }

    private fun spotifyPlaylist() = SourceUrlClassification.Playlist(
        provider = SourceProvider.SPOTIFY,
        playlistId = "1234567890123456789012",
        canonicalUrl = "https://open.spotify.com/playlist/1234567890123456789012",
    )

    private fun embedHtml(entityJson: String): String {
        val root = JsonObject().apply {
            add("props", JsonObject().apply {
                add("pageProps", JsonObject().apply {
                    add("state", JsonObject().apply {
                        add("data", JsonObject().apply {
                            add("entity", com.google.gson.JsonParser.parseString(entityJson))
                        })
                    })
                })
            })
        }
        return "<html><script id=\"__NEXT_DATA__\" type=\"application/json\">$root</script></html>"
    }
}
