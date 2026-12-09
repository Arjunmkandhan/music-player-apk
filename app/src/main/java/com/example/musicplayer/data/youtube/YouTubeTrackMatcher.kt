package com.example.musicplayer.data.youtube

// Context: Ranks YouTube candidates against imported track metadata.

import com.google.gson.Gson
import java.text.Normalizer
import java.util.Locale

/**
 * Metadata for a source track that needs a YouTube candidate.
 *
 * This is deliberately metadata-only: matching never resolves stream URLs or starts a download.
 */
data class YouTubeTrackMatchInput(
    val sourceTrackId: String?,
    val title: String,
    val artist: String?,
    val durationMs: Long?,
)

enum class YouTubeMatchSignal {
    OFFICIAL_AUDIO,
    TOPIC_CHANNEL,
    LIVE,
    COVER,
    REMIX,
    SLOWED,
    KARAOKE,
}

enum class YouTubeMatchSelectionMode {
    SUGGESTED,
    MANUAL,
}

/**
 * Persistable ranked candidate. The nested video summary contains only stable metadata, never
 * expiring googlevideo stream URLs.
 */
data class YouTubeMatchCandidate(
    val candidateId: String,
    val video: YouTubeVideoItem,
    val score: Double,
    val titleSimilarity: Double,
    val artistSimilarity: Double?,
    val durationSimilarity: Double?,
    val durationDeltaMs: Long?,
    val positiveSignals: List<YouTubeMatchSignal>,
    val negativeSignals: List<YouTubeMatchSignal>,
)

/**
 * Serializable snapshot for a source track. The top-ranked candidate is only a suggestion;
 * a download must still be initiated by a separate user-created job.
 */
data class YouTubeMatchSnapshot(
    val source: YouTubeTrackMatchInput,
    val candidates: List<YouTubeMatchCandidate>,
    val selectedCandidateId: String? = candidates.firstOrNull()?.candidateId,
    val selectionMode: YouTubeMatchSelectionMode = YouTubeMatchSelectionMode.SUGGESTED,
) {
    /** Records an explicit user override and rejects IDs outside this candidate set. */
    fun selectCandidate(candidateId: String): YouTubeMatchSnapshot {
        require(candidates.any { it.candidateId == candidateId }) {
            "Candidate is not part of this match result."
        }
        return copy(
            selectedCandidateId = candidateId,
            selectionMode = YouTubeMatchSelectionMode.MANUAL,
        )
    }

    /** Clears the manual override and returns to the deterministic top-ranked suggestion. */
    fun clearManualSelection(): YouTubeMatchSnapshot = copy(
        selectedCandidateId = candidates.firstOrNull()?.candidateId,
        selectionMode = YouTubeMatchSelectionMode.SUGGESTED,
    )
}

/** Gson-backed persistence boundary for candidate snapshots stored by later batch-job work. */
class YouTubeMatchSnapshotCodec(
    private val gson: Gson = Gson(),
) {
    fun encode(snapshot: YouTubeMatchSnapshot): String = gson.toJson(snapshot)

    fun decode(json: String): YouTubeMatchSnapshot =
        requireNotNull(gson.fromJson(json, YouTubeMatchSnapshot::class.java)) {
            "Match snapshot JSON was empty."
        }
}

/**
 * Deterministic metadata matcher. Search is injected so scoring tests stay hermetic; production
 * callers can use [using] to reuse the existing YouTubeRepository search implementation.
 */
class YouTubeTrackMatcher(
    private val searchVideos: suspend (String) -> Result<List<YouTubeVideoItem>>,
) {
    /**
     * Search YouTube and return the top [maxCandidates] ranked metadata candidates.
     * This function does not select a stream, fetch an expiring media URL, or enqueue a download.
     */
    suspend fun findCandidates(
        source: YouTubeTrackMatchInput,
        maxCandidates: Int = DEFAULT_MAX_CANDIDATES,
    ): Result<YouTubeMatchSnapshot> {
        require(maxCandidates > 0) { "maxCandidates must be greater than zero." }
        if (source.title.isBlank()) {
            return Result.failure(IllegalArgumentException("Source track title must not be blank."))
        }

        return searchVideos(buildSearchQuery(source)).mapCatching { videos ->
            YouTubeMatchSnapshot(
                source = source,
                candidates = rankCandidates(source, videos).take(maxCandidates),
            )
        }
    }

    /**
     * Ranks already-fetched candidates. Duplicate video IDs are collapsed, and all tie-breakers
     * are explicit so identical input always produces identical output.
     */
    fun rankCandidates(
        source: YouTubeTrackMatchInput,
        videos: List<YouTubeVideoItem>,
    ): List<YouTubeMatchCandidate> {
        val sourceTitleTokens = tokens(source.title)
        if (sourceTitleTokens.isEmpty()) return emptyList()

        return videos
            .distinctBy { candidateId(it) }
            .map { video -> scoreCandidate(source, sourceTitleTokens, video) }
            .sortedWith(
                compareByDescending<YouTubeMatchCandidate> { it.score }
                    .thenByDescending { it.titleSimilarity }
                    .thenByDescending { it.artistSimilarity ?: -1.0 }
                    .thenBy { it.durationDeltaMs ?: Long.MAX_VALUE }
                    .thenBy { it.candidateId }
                    .thenBy { it.video.url },
            )
    }

    private fun scoreCandidate(
        source: YouTubeTrackMatchInput,
        sourceTitleTokens: Set<String>,
        video: YouTubeVideoItem,
    ): YouTubeMatchCandidate {
        val candidateTitleTokens = tokens(video.title)
        val titleSimilarity = jaccard(sourceTitleTokens, candidateTitleTokens)

        val sourceArtistTokens = tokens(source.artist.orEmpty())
        val artistSimilarity = sourceArtistTokens.takeIf { it.isNotEmpty() }?.let { artistTokens ->
            maxOf(
                jaccard(artistTokens, tokens(video.uploaderName)),
                jaccard(artistTokens, tokens(video.title)),
            )
        }

        val sourceDuration = source.durationMs?.takeIf { it > 0L }
        val candidateDuration = video.durationSec.takeIf { it > 0L }?.times(1_000L)
        val durationDelta = if (sourceDuration != null && candidateDuration != null) {
            kotlin.math.abs(sourceDuration - candidateDuration)
        } else {
            null
        }
        val durationSimilarity = if (sourceDuration != null && durationDelta != null) {
            durationSimilarity(sourceDuration, durationDelta)
        } else {
            null
        }

        val positiveSignals = buildList {
            val title = normalizeText(video.title)
            val uploader = normalizeText(video.uploaderName)
            if (Regex("\\bofficial\\s+(audio|song)\\b").containsMatchIn(title)) {
                add(YouTubeMatchSignal.OFFICIAL_AUDIO)
            }
            if (uploader.endsWith(" topic") || uploader == "topic") {
                add(YouTubeMatchSignal.TOPIC_CHANNEL)
            }
        }

        val sourceTerms = tokens(source.title + " " + source.artist.orEmpty())
        val candidateText = tokens(video.title + " " + video.uploaderName)
        val negativeSignals = NEGATIVE_TERMS.mapNotNull { (term, signal) ->
            if (term in candidateText && term !in sourceTerms) signal else null
        }

        val weightedParts = buildList {
            add(titleSimilarity to TITLE_WEIGHT)
            if (artistSimilarity != null) add(artistSimilarity to ARTIST_WEIGHT)
            if (durationSimilarity != null) add(durationSimilarity to DURATION_WEIGHT)
        }
        val totalWeight = weightedParts.sumOf { it.second }
        val baseScore = weightedParts.sumOf { it.first * it.second } / totalWeight
        val positiveBonus = positiveSignals.size * POSITIVE_SIGNAL_BONUS
        val negativePenalty = negativeSignals.sumOf { signal -> NEGATIVE_PENALTIES.getValue(signal) }
        val finalScore = (baseScore + positiveBonus - negativePenalty).coerceIn(0.0, 1.0)

        return YouTubeMatchCandidate(
            candidateId = candidateId(video),
            video = video,
            score = finalScore,
            titleSimilarity = titleSimilarity,
            artistSimilarity = artistSimilarity,
            durationSimilarity = durationSimilarity,
            durationDeltaMs = durationDelta,
            positiveSignals = positiveSignals,
            negativeSignals = negativeSignals,
        )
    }

    private fun buildSearchQuery(source: YouTubeTrackMatchInput): String =
        listOfNotNull(
            source.title.trim().takeIf(String::isNotEmpty),
            source.artist?.trim()?.takeIf(String::isNotEmpty),
        ).joinToString(" ")

    private fun candidateId(video: YouTubeVideoItem): String =
        video.videoId.takeIf(String::isNotBlank) ?: video.url

    private fun durationSimilarity(sourceDurationMs: Long, deltaMs: Long): Double {
        val differenceRatio = deltaMs.toDouble() / sourceDurationMs.toDouble()
        return when {
            differenceRatio <= 0.02 -> 1.0
            differenceRatio <= 0.05 -> 0.9
            differenceRatio <= 0.10 -> 0.75
            differenceRatio <= 0.20 -> 0.5
            differenceRatio <= 0.30 -> 0.25
            else -> 0.0
        }
    }

    private fun tokens(value: String): Set<String> =
        normalizeText(value)
            .split(WHITESPACE)
            .filter { it.isNotBlank() && it !in IGNORED_TOKENS }
            .toSet()

    private fun normalizeText(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return decomposed
            .replace(DIACRITICS, "")
            .lowercase(Locale.ROOT)
            .replace("&", " and ")
            .replace(NON_ALPHANUMERIC, " ")
            .trim()
            .replace(WHITESPACE, " ")
    }

    private fun jaccard(left: Set<String>, right: Set<String>): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val intersection = left.intersect(right).size.toDouble()
        val union = left.union(right).size.toDouble()
        return intersection / union
    }

    companion object {
        const val DEFAULT_MAX_CANDIDATES = 5

        fun using(repository: YouTubeRepository): YouTubeTrackMatcher =
            YouTubeTrackMatcher(repository::searchVideos)

        private const val TITLE_WEIGHT = 0.65
        private const val ARTIST_WEIGHT = 0.20
        private const val DURATION_WEIGHT = 0.15
        private const val POSITIVE_SIGNAL_BONUS = 0.05

        private val NEGATIVE_PENALTIES = mapOf(
            YouTubeMatchSignal.LIVE to 0.18,
            YouTubeMatchSignal.COVER to 0.22,
            YouTubeMatchSignal.REMIX to 0.15,
            YouTubeMatchSignal.SLOWED to 0.18,
            YouTubeMatchSignal.KARAOKE to 0.22,
        )

        private val NEGATIVE_TERMS = listOf(
            "live" to YouTubeMatchSignal.LIVE,
            "cover" to YouTubeMatchSignal.COVER,
            "remix" to YouTubeMatchSignal.REMIX,
            "slowed" to YouTubeMatchSignal.SLOWED,
            "karaoke" to YouTubeMatchSignal.KARAOKE,
        )

        private val IGNORED_TOKENS = setOf(
            "official", "audio", "video", "lyrics", "lyric", "hd", "hq", "4k",
            "topic", "full", "visualizer", "visualiser",
        )

        private val DIACRITICS = Regex("\\p{Mn}+")
        private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
        private val WHITESPACE = Regex("\\s+")
    }

}
