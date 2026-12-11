package com.example.musicplayer.data.source

// Context: Checks supported, invalid and normalized provider links.

import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceUrlClassifierTest {

    @Test
    fun classifiesSpotifyTrackPlaylistAndEmbeddedLinks() {
        val track = SourceUrlClassifier.classify("https://open.spotify.com/track/1234567890123456789012?si=share")
        assertTrue(track is SourceUrlClassification.Track)
        assertEquals("1234567890123456789012", (track as SourceUrlClassification.Track).trackId)

        val playlist = SourceUrlClassifier.classify("https://open.spotify.com/embed/playlist/1234567890123456789012")
        assertTrue(playlist is SourceUrlClassification.Playlist)
        assertEquals("https://open.spotify.com/playlist/1234567890123456789012", (playlist as SourceUrlClassification.Playlist).canonicalUrl)
    }

    @Test
    fun acceptsSpotifyLocalePathAndRejectsUnsupportedResourceTypes() {
        val result = SourceUrlClassifier.classify(
            "https://open.spotify.com/intl-de/track/1234567890123456789012?si=abc",
        )
        assertTrue(result is SourceUrlClassification.Track)

        val album = SourceUrlClassifier.classify("https://open.spotify.com/album/1234567890123456789012")
        assertTrue(album is SourceUrlClassification.Unsupported)
    }

    @Test
    fun classifiesYoutubeWatchLinksRegardlessOfQueryParameterOrder() {
        val first = SourceUrlClassifier.classify(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&feature=share",
        )
        val reordered = SourceUrlClassifier.classify(
            "https://www.youtube.com/watch?feature=share&v=dQw4w9WgXcQ",
        )

        assertTrue(first is SourceUrlClassification.Track)
        assertEquals(first, reordered)
        assertEquals("dQw4w9WgXcQ", (first as SourceUrlClassification.Track).trackId)
    }

    @Test
    fun classifiesShortAndLocaleYoutubePaths() {
        val short = SourceUrlClassifier.classify("https://youtu.be/dQw4w9WgXcQ?t=30")
        val locale = SourceUrlClassifier.classify(
            "https://www.youtube.com/intl-en/shorts/dQw4w9WgXcQ",
        )

        assertTrue(short is SourceUrlClassification.Track)
        assertTrue(locale is SourceUrlClassification.Track)
        assertEquals(short, locale)
    }

    @Test
    fun distinguishesYoutubeMusicFromRegularYoutube() {
        val result = SourceUrlClassifier.classify(
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
        )

        assertTrue(result is SourceUrlClassification.Track)
        assertEquals(SourceProvider.YOUTUBE_MUSIC, result.provider)
    }

    @Test
    fun exposesExplicitChoiceWhenYoutubeUrlContainsVideoAndPlaylist() {
        val result = SourceUrlClassifier.classify(
            "https://www.youtube.com/watch?list=PL1234567890abcDEF&v=dQw4w9WgXcQ",
        )

        assertTrue(result is SourceUrlClassification.TrackWithPlaylistContext)
        val context = result as SourceUrlClassification.TrackWithPlaylistContext
        assertEquals("dQw4w9WgXcQ", context.trackId)
        assertEquals("PL1234567890abcDEF", context.playlistId)
        assertEquals(
            SourceUrlClassification.Playlist(
                SourceProvider.YOUTUBE,
                "PL1234567890abcDEF",
                "https://www.youtube.com/playlist?list=PL1234567890abcDEF",
            ),
            context.playlistForImport(),
        )

        // The same ambiguity can appear on /playlist URLs when a selected video is in context.
        val playlistPathContext = SourceUrlClassifier.classify(
            "https://www.youtube.com/playlist?list=PL1234567890abcDEF&v=dQw4w9WgXcQ",
        )
        assertTrue(playlistPathContext is SourceUrlClassification.TrackWithPlaylistContext)
    }

    @Test
    fun classifiesPlaylistLinksAndSystemGeneratedListsSeparately() {
        val playlist = SourceUrlClassifier.classify(
            "https://www.youtube.com/playlist?list=PL1234567890abcDEF",
        )
        assertTrue(playlist is SourceUrlClassification.Playlist)

        listOf("RD1234567890", "LM1234567890", "WL1234567890").forEach { listId ->
            val result = SourceUrlClassifier.classify(
                "https://www.youtube.com/playlist?list=$listId",
            )
            assertTrue("$listId should be a system list", result is SourceUrlClassification.SystemList)
        }
    }

    @Test
    fun rejectsDeceptiveHostsAndUnsupportedSchemes() {
        val deceptive = SourceUrlClassifier.classify("https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ")
        val suffix = SourceUrlClassifier.classify("https://notspotify.com/track/1234567890123456789012")
        val javascript = SourceUrlClassifier.classify("javascript:alert(1)")
        val ftp = SourceUrlClassifier.classify("ftp://youtube.com/watch?v=dQw4w9WgXcQ")

        assertTrue(deceptive is SourceUrlClassification.UnknownSource)
        assertTrue(suffix is SourceUrlClassification.UnknownSource)
        assertTrue(javascript is SourceUrlClassification.Malformed)
        assertTrue(ftp is SourceUrlClassification.Malformed)
    }

    @Test
    fun doesNotTreatArbitraryYoutubePathsAsVideoOrPlaylistLinks() {
        val arbitraryPath = SourceUrlClassifier.classify(
            "https://www.youtube.com/some-unrelated-route?v=dQw4w9WgXcQ",
        )
        val extraShortLinkPath = SourceUrlClassifier.classify(
            "https://youtu.be/dQw4w9WgXcQ/unexpected",
        )

        assertTrue(arbitraryPath is SourceUrlClassification.Unsupported)
        assertTrue(extraShortLinkPath is SourceUrlClassification.Unsupported)
    }

    @Test
    fun rejectsMalformedIdsCredentialsAndUnexpectedPorts() {
        val badVideoId = SourceUrlClassifier.classify("https://youtube.com/watch?v=too-short")
        val credentials = SourceUrlClassifier.classify(
            "https://user:password@youtube.com/watch?v=dQw4w9WgXcQ",
        )
        val port = SourceUrlClassifier.classify("https://youtube.com:8443/watch?v=dQw4w9WgXcQ")
        val malformed = SourceUrlClassifier.classify("https://%zz")

        assertTrue(badVideoId is SourceUrlClassification.Malformed)
        assertTrue(credentials is SourceUrlClassification.Malformed)
        assertTrue(port is SourceUrlClassification.Malformed)
        assertTrue(malformed is SourceUrlClassification.Malformed)
    }

    @Test
    fun resolvesSpotifyShareLinksWithinTheAllowedProviderHosts() = runBlocking {
        val resolver = FakeRedirectResolver(
            mapOf(
                "https://spotify.link/abc" to URI("https://open.spotify.com/playlist/1234567890123456789012"),
            ),
        )

        val result = SourceUrlClassifier.classifyShareLink("https://spotify.link/abc", resolver)

        assertTrue(result is SourceUrlClassification.Playlist)
        assertEquals(SourceProvider.SPOTIFY, result.provider)
    }

    @Test
    fun rejectsRedirectsToUntrustedHostsAndStopsAtTheConfiguredLimit() = runBlocking {
        val untrusted = SourceUrlClassifier.classifyShareLink(
            "https://spotify.link/abc",
            FakeRedirectResolver(mapOf("https://spotify.link/abc" to URI("https://evil.example/redirect"))),
        )
        val tooMany = SourceUrlClassifier.classifyShareLink(
            "https://spotify.link/abc",
            FakeRedirectResolver(
                mapOf(
                    "https://spotify.link/abc" to URI("https://spotify.link/step-2"),
                    "https://spotify.link/step-2" to URI("https://open.spotify.com/playlist/1234567890123456789012"),
                ),
            ),
            maxRedirects = 1,
        )

        assertTrue(untrusted is SourceUrlClassification.Unsupported)
        assertEquals(UnsupportedReason.REDIRECT_TARGET_NOT_ALLOWED, (untrusted as SourceUrlClassification.Unsupported).reason)
        assertEquals(UnsupportedReason.REDIRECT_LIMIT_EXCEEDED, (tooMany as SourceUrlClassification.Unsupported).reason)
    }

    @Test
    fun detectsRedirectLoopsAndUnresolvedShortLinks() = runBlocking {
        val loop = SourceUrlClassifier.classifyShareLink(
            "https://spotify.link/abc",
            FakeRedirectResolver(mapOf("https://spotify.link/abc" to URI("https://spotify.link/abc"))),
        )
        val unresolved = SourceUrlClassifier.classifyShareLink(
            "https://spotify.link/abc",
            FakeRedirectResolver(emptyMap()),
        )

        assertEquals(UnsupportedReason.REDIRECT_LOOP, (loop as SourceUrlClassification.Unsupported).reason)
        assertEquals(UnsupportedReason.SHORT_LINK_REQUIRES_RESOLUTION, (unresolved as SourceUrlClassification.Unsupported).reason)
    }

    private class FakeRedirectResolver(
        private val redirects: Map<String, URI>,
    ) : ShareLinkRedirectResolver {
        override suspend fun resolveNext(url: URI): URI? = redirects[url.toASCIIString()]
    }
}
