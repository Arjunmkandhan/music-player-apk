package com.example.musicplayer.download

// Context: Checks optional playlist format coverage without queuing downloads or persisting signed URLs.

import android.content.Context
import com.example.musicplayer.data.source.MAX_REMOTE_PLAYLIST_TRACKS
import com.example.musicplayer.data.source.PlaylistManifest
import com.example.musicplayer.data.source.PlaylistTrackOccurrence
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.data.youtube.YouTubeRateLimitException
import com.example.musicplayer.data.youtube.YouTubeRepository
import com.example.musicplayer.data.youtube.YouTubeTrackMatchInput
import com.example.musicplayer.data.youtube.YouTubeTrackMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal data class PlaylistFormats(
    val checking: Boolean = false,
    val checked: Int = 0,
    val total: Int = 0,
    val unresolved: Int = 0,
    val counts: Map<String, Int> = emptyMap(),
    val paused: Boolean = false,
)

internal class PlaylistFormatCheck(private val context: Context) {
    private val youtube = YouTubeRepository()
    private val matcher = YouTubeTrackMatcher.using(youtube)

    suspend fun inspect(manifest: PlaylistManifest, progress: (Int) -> Unit): PlaylistFormats {
        val tracks = manifest.tracks.take(MAX_REMOTE_PLAYLIST_TRACKS)
        val cache = mutableMapOf<String, Set<String>>()
        val results = mutableListOf<Set<String>>()
        var unresolved = 0
        var paused = false
        for (track in tracks) {
            currentCoroutineContext().ensureActive()
            val identity = track.providerTrackId ?: track.canonicalTrackUrl ?: track.occurrenceKey
            val formats = cache[identity] ?: try {
                withContext(Dispatchers.IO) { probe(manifest.identity.provider, track) }?.also { cache[identity] = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RateLimitedDownloadException) {
                paused = true
                break
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                null
            }
            if (formats == null) unresolved++
            results.add(formats.orEmpty())
            progress(results.size)
        }
        return PlaylistFormats(
            checked = results.size, total = tracks.size, counts = audioCoverage(results),
            unresolved = unresolved, paused = paused,
        )
    }

    private suspend fun probe(provider: SourceProvider, track: PlaylistTrackOccurrence): Set<String>? =
        BatchProviderExtractionGate.mutex.withLock {
            val gate = BatchProviderExtractionGate
            if (gate.remainingCooldownMillis(context) > 0) throw RateLimitedDownloadException("Cooldown")
            try {
                val source = if (provider == SourceProvider.SPOTIFY) {
                    val input = YouTubeTrackMatchInput(track.providerTrackId, track.title, track.creator, track.durationMs)
                    matcher.findCandidates(input).getOrThrow().candidates.firstOrNull()
                        ?.takeIf { it.score >= PlaylistBatchWorker.MIN_AUTO_MATCH_SCORE }?.video?.url
                } else track.canonicalTrackUrl
                if (source.isNullOrBlank()) return@withLock null
                currentCoroutineContext().ensureActive()
                audioKeys(youtube.getStreamOptions(source, directFilesOnly = true).getOrThrow().streams)
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                val limited = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<ReCaptchaException>().firstOrNull() ?: throw error
                val retry = RetryAfterParser.parseMillis((limited as? YouTubeRateLimitException)?.retryAfter)
                gate.pauseFor(context, retry ?: 60_000L)
                throw RateLimitedDownloadException("Provider cooldown")
            }
        }
}
