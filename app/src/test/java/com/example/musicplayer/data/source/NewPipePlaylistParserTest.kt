package com.example.musicplayer.data.source

// Context: Checks provider playlist parsing and occurrence handling.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.io.IOException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

class NewPipePlaylistParserTest {

    @Test
    fun paginatesAllPagesAndPreservesDuplicateTracksAsSeparateOccurrences() = runBlocking {
        val first = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("YT Playlist", "Creator", null),
            tracks = listOf(track("video000001", "First"), track("video000002", "Second")),
            declaredTrackCount = 3,
            nextCursor = "page-2",
        )
        val second = SourcePlaylistPage<String>(
            tracks = listOf(track("video000001", "First again")),
            nextCursor = null,
        )
        val parser = parser(SourceProvider.YOUTUBE, FakePageSource(first, mapOf("page-2" to second)))

        val result = parser.parse(youtubePlaylist())
        assertTrue(result is PlaylistParseResult.Complete)
        val manifest = (result as PlaylistParseResult.Complete).manifest
        assertEquals(3, manifest.tracks.size)
        assertEquals(listOf(0, 1, 2), manifest.tracks.map { it.sourcePosition })
        assertEquals(2, manifest.tracks.first().providerTrackId?.let { id ->
            manifest.tracks.count { it.providerTrackId == id }
        })
        assertTrue(manifest.tracks[0].occurrenceKey != manifest.tracks[2].occurrenceKey)
        assertEquals(3, manifest.declaredTrackCount)
        assertTrue(manifest.paginationComplete)
    }

    @Test
    fun occurrenceKeysRemainStableWhenPlaylistOrderChanges() = runBlocking {
        val a = track("video000001", "A")
        val b = track("video000002", "B")
        val before = parser(
            SourceProvider.YOUTUBE,
            FakePageSource(
                SourcePlaylistPage<String>(
                    metadata = PlaylistMetadata("Playlist", null, null),
                    tracks = listOf(a, b, a),
                    declaredTrackCount = 3,
                ),
                emptyMap(),
            ),
        ).parse(youtubePlaylist()) as PlaylistParseResult.Complete
        val after = parser(
            SourceProvider.YOUTUBE,
            FakePageSource(
                SourcePlaylistPage<String>(
                    metadata = PlaylistMetadata("Playlist", null, null),
                    tracks = listOf(b, a, a),
                    declaredTrackCount = 3,
                ),
                emptyMap(),
            ),
        ).parse(youtubePlaylist()) as PlaylistParseResult.Complete

        assertEquals(
            before.manifest.tracks.filter { it.providerTrackId == "video000001" }.map { it.occurrenceKey },
            after.manifest.tracks.filter { it.providerTrackId == "video000001" }.map { it.occurrenceKey },
        )
        assertEquals(
            listOf(1, 2),
            after.manifest.tracks.filter { it.providerTrackId == "video000001" }.map { it.sourcePosition },
        )
    }

    @Test
    fun supportsYoutubeMusicProviderIdentity() = runBlocking {
        val first = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Music playlist", "Music creator", null),
            tracks = listOf(track("music000001", "Song")),
            declaredTrackCount = 1,
        )
        val parser = parser(
            SourceProvider.YOUTUBE_MUSIC,
            FakePageSource(first, emptyMap()),
        )

        val result = parser.parse(youtubeMusicPlaylist())
        assertTrue(result is PlaylistParseResult.Complete)
        assertEquals(SourceProvider.YOUTUBE_MUSIC, (result as PlaylistParseResult.Complete).manifest.identity.provider)
    }

    @Test
    fun incompleteWhenDeclaredCountDoesNotMatchFetchedTracks() = runBlocking {
        val first = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Playlist", null, null),
            tracks = listOf(track("video000001", "Only one")),
            declaredTrackCount = 2,
        )
        val result = parser(
            SourceProvider.YOUTUBE,
            FakePageSource(first, emptyMap()),
        ).parse(youtubePlaylist())

        assertTrue(result is PlaylistParseResult.Incomplete)
        val incomplete = result as PlaylistParseResult.Incomplete
        assertEquals(ManifestIncompleteReason.DECLARED_COUNT_MISMATCH, incomplete.reason)
        assertFalse(incomplete.manifest.paginationComplete)
    }

    @Test
    fun incompleteWhenAnyPageReportsExtractionErrors() = runBlocking {
        val first = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Playlist", null, null),
            tracks = listOf(track("video000001", "First")),
            declaredTrackCount = 2,
            nextCursor = "page-2",
        )
        val second = SourcePlaylistPage<String>(
            tracks = listOf(track("video000002", "Second")),
            nextCursor = null,
            errors = listOf("one item could not be parsed"),
        )
        val result = parser(
            SourceProvider.YOUTUBE,
            FakePageSource(first, mapOf("page-2" to second)),
        ).parse(youtubePlaylist())

        assertTrue(result is PlaylistParseResult.Incomplete)
        assertEquals(ManifestIncompleteReason.PAGE_EXTRACTION_ERROR, (result as PlaylistParseResult.Incomplete).reason)
    }

    @Test
    fun incompleteWhenPageIsEmptyButAdvertisesAnotherCursor() = runBlocking {
        val first = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Playlist", null, null),
            tracks = emptyList(),
            declaredTrackCount = 2,
            nextCursor = "page-2",
        )
        val result = parser(
            SourceProvider.YOUTUBE,
            FakePageSource(first, emptyMap()),
        ).parse(youtubePlaylist())

        assertTrue(result is PlaylistParseResult.Incomplete)
        assertEquals(
            ManifestIncompleteReason.EMPTY_PAGE_WITH_NEXT_CURSOR,
            (result as PlaylistParseResult.Incomplete).reason,
        )
    }

    @Test
    fun detectsRepeatedCursorsAndPageLimit() = runBlocking {
        val first = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Playlist", null, null),
            tracks = listOf(track("video000001", "First")),
            nextCursor = "same",
        )
        val loopPage = SourcePlaylistPage<String>(
            tracks = listOf(track("video000002", "Second")),
            nextCursor = "same",
        )

        val loop = parser(
            SourceProvider.YOUTUBE,
            FakePageSource(first, mapOf("same" to loopPage)),
        ).parse(youtubePlaylist())
        val limited = NewPipePlaylistParser(
            SourceProvider.YOUTUBE,
            FakePageSource(first, mapOf("same" to loopPage)),
            maxPages = 1,
        ).parse(youtubePlaylist())

        assertTrue(loop is PlaylistParseResult.Incomplete)
        assertEquals(ManifestIncompleteReason.PAGINATION_LOOP, (loop as PlaylistParseResult.Incomplete).reason)
        assertTrue(limited is PlaylistParseResult.Incomplete)
        assertEquals(ManifestIncompleteReason.PAGINATION_LIMIT_REACHED, (limited as PlaylistParseResult.Incomplete).reason)
    }

    @Test
    fun stopsAtTheImportLimitWithoutFetchingAnotherPage() = runBlocking {
        val first = SourcePlaylistPage(
            metadata = PlaylistMetadata("Large playlist", null, null),
            tracks = List(MAX_REMOTE_PLAYLIST_TRACKS) { track("track$it", "Track $it") },
            declaredTrackCount = 1_000,
            nextCursor = "should-not-fetch",
        )

        val result = parser(SourceProvider.YOUTUBE, FakePageSource(first, emptyMap())).parse(youtubePlaylist())
        val partial = result as PlaylistParseResult.Incomplete
        assertEquals(ManifestIncompleteReason.PAGINATION_LIMIT_REACHED, partial.reason)
        assertEquals(MAX_REMOTE_PLAYLIST_TRACKS, partial.manifest.tracks.size)
        assertFalse(partial.manifest.allowsDestructiveArchival)
    }

    @Test
    fun aLaterNetworkFailureKeepsTheTracksAlreadyFetched() = runBlocking {
        val pages = object : PlaylistPageSource<String> {
            override suspend fun fetchFirstPage(playlistUrl: String) = SourcePlaylistPage(
                metadata = PlaylistMetadata("Partial playlist", null, null),
                tracks = listOf(track("track-one", "First track")),
                nextCursor = "next",
            )

            override suspend fun fetchNextPage(playlistUrl: String, cursor: String): SourcePlaylistPage<String> {
                throw java.io.IOException("Connection ended before the next page")
            }
        }

        val result = parser(SourceProvider.YOUTUBE, pages).parse(youtubePlaylist()) as PlaylistParseResult.Incomplete
        assertEquals(ManifestIncompleteReason.PAGE_EXTRACTION_ERROR, result.reason)
        assertEquals(listOf("First track"), result.manifest.tracks.map { it.title })
        assertFalse(result.manifest.allowsDestructiveArchival)
    }

    @Test
    fun rejectsEmptyPlaylistAndInvalidTrackEntries() = runBlocking {
        val empty = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Empty", null, null),
            tracks = emptyList(),
            declaredTrackCount = 0,
        )
        val invalid = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Invalid", null, null),
            tracks = listOf(SourceTrackMetadata(null, "Title without URL or ID", null, null, null)),
            declaredTrackCount = 1,
        )

        val emptyResult = parser(SourceProvider.YOUTUBE, FakePageSource(empty, emptyMap())).parse(youtubePlaylist())
        val invalidResult = parser(SourceProvider.YOUTUBE, FakePageSource(invalid, emptyMap())).parse(youtubePlaylist())

        assertEquals(PlaylistSourceErrorType.EMPTY_PLAYLIST, (emptyResult as PlaylistParseResult.Failure).error.type)
        assertTrue(invalidResult is PlaylistParseResult.Incomplete)
        assertEquals(ManifestIncompleteReason.INVALID_TRACK_ENTRY, (invalidResult as PlaylistParseResult.Incomplete).reason)
    }

    @Test
    fun skipsInvalidOccurrencesButKeepsValidTracksImportable() = runBlocking {
        val first = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Playlist", null, null),
            tracks = listOf(
                track("video000001", "Available"),
                SourceTrackMetadata(null, "", null, null, null),
            ),
            declaredTrackCount = 2,
        )
        val result = parser(SourceProvider.YOUTUBE, FakePageSource(first, emptyMap()))
            .parse(youtubePlaylist()) as PlaylistParseResult.Incomplete
        assertEquals(1, result.manifest.tracks.size)
        assertEquals(2, result.manifest.observedTrackCount)
        assertEquals(0, result.manifest.tracks.single().sourcePosition)
        assertEquals(ManifestIncompleteReason.INVALID_TRACK_ENTRY, result.reason)
    }

    @Test
    fun mapsPrivateAndRateLimitProviderExceptionsToTypedErrors() = runBlocking {
        val privateParser = parser(
            SourceProvider.YOUTUBE,
            ThrowingPageSource(ContentNotAvailableException("private playlist")),
        )
        val rateLimitedParser = parser(
            SourceProvider.YOUTUBE,
            ThrowingPageSource(ReCaptchaException("rate limited", "https://youtube.com/playlist")),
        )

        val privateResult = privateParser.parse(youtubePlaylist()) as PlaylistParseResult.Failure
        val rateLimitedResult = rateLimitedParser.parse(youtubePlaylist()) as PlaylistParseResult.Failure

        assertEquals(PlaylistSourceErrorType.PRIVATE_OR_UNAVAILABLE, privateResult.error.type)
        assertEquals(PlaylistSourceErrorType.RATE_LIMITED, rateLimitedResult.error.type)
    }

    @Test
    fun mapsNetworkFailureToTypedError() = runBlocking {
        val result = parser(
            SourceProvider.YOUTUBE,
            ThrowingPageSource(IOException("offline")),
        ).parse(youtubePlaylist())

        assertEquals(PlaylistSourceErrorType.NETWORK, (result as PlaylistParseResult.Failure).error.type)
    }

    @Test
    fun unknownDeclaredCountCanStillBeCompleteWhenProviderSignalsEndOfPagination() = runBlocking {
        val first = SourcePlaylistPage<String>(
            metadata = PlaylistMetadata("Playlist", null, null),
            tracks = listOf(track("video000001", "First")),
            declaredTrackCount = null,
            nextCursor = null,
        )
        val result = parser(
            SourceProvider.YOUTUBE,
            FakePageSource(first, emptyMap()),
        ).parse(youtubePlaylist())

        assertTrue(result is PlaylistParseResult.Complete)
    }

    private fun parser(
        provider: SourceProvider,
        source: PlaylistPageSource<String>,
    ) = NewPipePlaylistParser(provider, source)

    private fun track(id: String, title: String) = SourceTrackMetadata(
        providerTrackId = id,
        title = title,
        creator = "Uploader",
        durationMs = 120_000L,
        canonicalTrackUrl = "https://www.youtube.com/watch?v=$id",
    )

    private fun youtubePlaylist() = SourceUrlClassification.Playlist(
        provider = SourceProvider.YOUTUBE,
        playlistId = "PL1234567890abcDEF",
        canonicalUrl = "https://www.youtube.com/playlist?list=PL1234567890abcDEF",
    )

    private fun youtubeMusicPlaylist() = SourceUrlClassification.Playlist(
        provider = SourceProvider.YOUTUBE_MUSIC,
        playlistId = "PL1234567890abcDEF",
        canonicalUrl = "https://music.youtube.com/playlist?list=PL1234567890abcDEF",
    )

    private class ThrowingPageSource(
        private val error: Exception,
    ) : PlaylistPageSource<String> {
        override suspend fun fetchFirstPage(playlistUrl: String): SourcePlaylistPage<String> = throw error
        override suspend fun fetchNextPage(playlistUrl: String, cursor: String): SourcePlaylistPage<String> = throw error
    }

    private class FakePageSource(
        private val first: SourcePlaylistPage<String>,
        private val subsequent: Map<String, SourcePlaylistPage<String>>,
    ) : PlaylistPageSource<String> {
        override suspend fun fetchFirstPage(playlistUrl: String) = first

        override suspend fun fetchNextPage(
            playlistUrl: String,
            cursor: String,
        ) = subsequent[cursor] ?: error("Unexpected cursor: $cursor")
    }
}
