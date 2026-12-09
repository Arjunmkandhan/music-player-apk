package com.example.musicplayer.data.youtube

// Context: Checks imported-track candidate scoring and ranking.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking

class YouTubeTrackMatcherTest {

    @Test
    fun normalizesCasePunctuationAndDiacritics() {
        val source = input(title = "Beyoncé — Halo!")
        val candidate = video(id = "halo", title = "Beyonce Halo")

        val ranked = matcher().rankCandidates(source, listOf(candidate))

        assertEquals(1.0, ranked.single().titleSimilarity, 0.0)
    }

    @Test
    fun durationSimilarityUsesDocumentedBoundaries() {
        val source = input(durationMs = 100_000L)
        val expected = listOf(
            102L to 1.0,
            105L to 0.9,
            110L to 0.75,
            120L to 0.5,
            130L to 0.25,
            131L to 0.0,
        )

        expected.forEach { (seconds, score) ->
            val candidate = matcher().rankCandidates(
                source,
                listOf(video(id = "duration-$seconds", durationSec = seconds)),
            ).single()
            assertEquals("duration=$seconds", score, candidate.durationSimilarity!!, 0.000001)
        }
    }

    @Test
    fun titleArtistAndDurationAllContributeToCandidateScore() {
        val source = input(title = "Ocean Eyes", artist = "Billie Eilish", durationMs = 200_000L)
        val exact = video(
            id = "exact",
            title = "Ocean Eyes",
            uploader = "Billie Eilish",
            durationSec = 200L,
        )
        val wrongArtist = video(
            id = "wrong-artist",
            title = "Ocean Eyes",
            uploader = "Another Artist",
            durationSec = 200L,
        )
        val wrongDuration = video(
            id = "wrong-duration",
            title = "Ocean Eyes",
            uploader = "Billie Eilish",
            durationSec = 260L,
        )

        val ranked = matcher().rankCandidates(source, listOf(wrongDuration, wrongArtist, exact))

        assertEquals("exact", ranked.first().candidateId)
        assertTrue(ranked[0].score > ranked[1].score)
        assertTrue(ranked[1].score > ranked[2].score)
    }

    @Test
    fun penalizesLiveCoverRemixSlowedAndKaraokeCandidates() {
        val source = input(title = "Ocean Eyes", artist = "Billie Eilish", durationMs = 200_000L)
        val clean = video(id = "clean", title = "Ocean Eyes", uploader = "Billie Eilish", durationSec = 200L)
        val variants = listOf(
            video(id = "live", title = "Ocean Eyes Live", uploader = "Billie Eilish", durationSec = 200L),
            video(id = "cover", title = "Ocean Eyes Cover", uploader = "Billie Eilish", durationSec = 200L),
            video(id = "remix", title = "Ocean Eyes Remix", uploader = "Billie Eilish", durationSec = 200L),
            video(id = "slowed", title = "Ocean Eyes Slowed", uploader = "Billie Eilish", durationSec = 200L),
            video(id = "karaoke", title = "Ocean Eyes Karaoke", uploader = "Billie Eilish", durationSec = 200L),
        )

        val ranked = matcher().rankCandidates(source, listOf(clean) + variants)
        val cleanScore = ranked.first { it.candidateId == "clean" }.score

        variants.forEach { variant ->
            val candidate = ranked.first { it.candidateId == variant.videoId }
            assertTrue("${variant.videoId} should be penalized", candidate.score < cleanScore)
            assertEquals(1, candidate.negativeSignals.size)
        }
    }

    @Test
    fun sourceMetadataContainingLiveOrRemixDoesNotPenalizeLegitimateVersions() {
        val source = input(title = "Ocean Eyes Live Remix", artist = "Billie Eilish")
        val candidate = video(
            id = "live-remix",
            title = "Ocean Eyes Live Remix",
            uploader = "Billie Eilish",
        )

        val result = matcher().rankCandidates(source, listOf(candidate)).single()

        assertTrue(result.negativeSignals.isEmpty())
    }

    @Test
    fun officialAudioAndTopicSignalsAddPositiveEvidence() {
        val source = input(title = "Ocean Eyes", artist = "Billie Eilish")
        val ordinary = video(id = "ordinary", title = "Ocean Eyes", uploader = "Billie Eilish", durationSec = 210L)
        val officialTopic = video(
            id = "official-topic",
            title = "Ocean Eyes (Official Audio)",
            uploader = "Billie Eilish - Topic",
            durationSec = 210L,
        )

        val ranked = matcher().rankCandidates(source, listOf(ordinary, officialTopic))

        assertEquals("official-topic", ranked.first().candidateId)
        assertTrue(ranked.first().positiveSignals.contains(YouTubeMatchSignal.OFFICIAL_AUDIO))
        assertTrue(ranked.first().positiveSignals.contains(YouTubeMatchSignal.TOPIC_CHANNEL))
    }

    @Test
    fun missingArtistAndDurationAreNeutralAndDoNotCrash() {
        val source = input(title = "Ocean Eyes", artist = null, durationMs = null)
        val candidate = video(id = "unknown-metadata", title = "Ocean Eyes", uploader = "Unknown", durationSec = 0L)

        val result = matcher().rankCandidates(source, listOf(candidate)).single()

        assertEquals(1.0, result.titleSimilarity, 0.0)
        assertNull(result.artistSimilarity)
        assertNull(result.durationSimilarity)
        assertNull(result.durationDeltaMs)
    }

    @Test
    fun equalScoresUseStableCandidateIdTieBreaker() {
        val source = input(artist = null, durationMs = null)
        val first = video(id = "video-b")
        val second = video(id = "video-a")

        val ranked = matcher().rankCandidates(source, listOf(first, second))

        assertEquals(listOf("video-a", "video-b"), ranked.map { it.candidateId })
        assertEquals(
            ranked.map { it.candidateId },
            matcher().rankCandidates(source, listOf(second, first)).map { it.candidateId },
        )
    }

    @Test
    fun duplicateVideoIdsAreCollapsed() {
        val source = input()
        val duplicate = video(id = "same-id")

        val ranked = matcher().rankCandidates(source, listOf(duplicate, duplicate))

        assertEquals(1, ranked.size)
    }

    @Test
    fun searchUsesTitleAndArtistAndReturnsOnlyRequestedTopCandidates() = runBlocking {
        var capturedQuery: String? = null
        val searchResults = listOf(
            video(id = "a", title = "Ocean Eyes", uploader = "Billie Eilish"),
            video(id = "b", title = "Ocean Eyes Live", uploader = "Billie Eilish"),
        )
        val matcher = YouTubeTrackMatcher { query ->
            capturedQuery = query
            Result.success(searchResults)
        }

        val result = matcher.findCandidates(input(), maxCandidates = 1).getOrThrow()

        assertEquals("Ocean Eyes Billie Eilish", capturedQuery)
        assertEquals(1, result.candidates.size)
        assertEquals("a", result.selectedCandidateId)
        assertEquals(YouTubeMatchSelectionMode.SUGGESTED, result.selectionMode)
    }

    @Test
    fun rejectsBlankTitlesAndNonPositiveCandidateLimits() = runBlocking {
        val matcher = matcher()

        assertTrue(matcher.findCandidates(input(title = "  ")).isFailure)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { matcher.findCandidates(input(), maxCandidates = 0) }
        }
        Unit
    }

    @Test
    fun searchFailureIsReturnedWithoutCreatingCandidates() = runBlocking {
        val matcher = YouTubeTrackMatcher { Result.failure(IllegalStateException("search failed")) }

        val result = matcher.findCandidates(input())

        assertTrue(result.isFailure)
        assertEquals("search failed", result.exceptionOrNull()?.message)
    }

    @Test
    fun manualCandidateOverrideCanBeResetToSuggestedCandidate() {
        val source = input()
        val ranked = matcher().rankCandidates(
            source,
            listOf(
                video(id = "suggested", title = "Ocean Eyes"),
                video(id = "manual", title = "Ocean Eyes Live"),
            ),
        )
        val suggested = YouTubeMatchSnapshot(source, ranked)
        val manuallySelected = suggested.selectCandidate("manual")

        assertEquals("manual", manuallySelected.selectedCandidateId)
        assertEquals(YouTubeMatchSelectionMode.MANUAL, manuallySelected.selectionMode)

        val reset = manuallySelected.clearManualSelection()
        assertEquals("suggested", reset.selectedCandidateId)
        assertEquals(YouTubeMatchSelectionMode.SUGGESTED, reset.selectionMode)
    }

    @Test
    fun manualOverrideRejectsCandidateOutsideSnapshot() {
        val snapshot = YouTubeMatchSnapshot(input(), matcher().rankCandidates(input(), listOf(video(id = "known"))))

        assertThrows(IllegalArgumentException::class.java) {
            snapshot.selectCandidate("unknown")
        }
    }

    @Test
    fun candidateSnapshotRoundTripsThroughGsonCodec() {
        val source = input()
        val candidates = matcher().rankCandidates(
            source,
            listOf(video(id = "one"), video(id = "two", title = "Ocean Eyes Live")),
        )
        val snapshot = YouTubeMatchSnapshot(source, candidates).selectCandidate("two")
        val codec = YouTubeMatchSnapshotCodec()

        val decoded = codec.decode(codec.encode(snapshot))

        assertEquals(snapshot, decoded)
    }

    private fun matcher() = YouTubeTrackMatcher { Result.success(emptyList()) }

    private fun input(
        title: String = "Ocean Eyes",
        artist: String? = "Billie Eilish",
        durationMs: Long? = 200_000L,
    ) = YouTubeTrackMatchInput(
        sourceTrackId = "spotify-track-1",
        title = title,
        artist = artist,
        durationMs = durationMs,
    )

    private fun video(
        id: String,
        title: String = "Ocean Eyes",
        uploader: String = "Billie Eilish",
        durationSec: Long = 200L,
    ) = YouTubeVideoItem(
        videoId = id,
        url = "https://www.youtube.com/watch?v=$id",
        title = title,
        uploaderName = uploader,
        durationSec = durationSec,
        viewCount = 10_000L,
        thumbnailUrl = "",
    )
}
