package com.example.musicplayer.data.source

// Context: Extracts public YouTube playlist occurrences into the shared manifest.

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ContentNotSupportedException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Paginates YouTube and YouTube Music playlists using NewPipe's public playlist extractor.
 *
 * NewPipe's YouTube service is used for both youtube.com and music.youtube.com URLs. It does not
 * use Google sign-in, cookies, or API keys. The provider may still reject or change public pages.
 */
class NewPipePlaylistParser<Cursor>(
    override val provider: SourceProvider,
    private val pageSource: PlaylistPageSource<Cursor>,
    private val maxPages: Int = DEFAULT_MAX_PAGES,
) : PlaylistSourceParser {
    init {
        require(provider == SourceProvider.YOUTUBE || provider == SourceProvider.YOUTUBE_MUSIC) {
            "NewPipe playlist parser only supports YouTube and YouTube Music"
        }
        require(maxPages > 0)
    }

    override suspend fun parse(
        source: SourceUrlClassification.Playlist,
    ): PlaylistParseResult {
        if (source.provider != provider) {
            return failure(PlaylistSourceErrorType.UNSUPPORTED_SOURCE, "This parser handles $provider only.")
        }

        return try {
            val first = pageSource.fetchFirstPage(source.canonicalUrl)
            val metadata = first.metadata
                ?: return failure(PlaylistSourceErrorType.MALFORMED_RESPONSE, "Playlist metadata was missing.")

            val collected = mutableListOf<SourceTrackMetadata>()
            var declaredCount = first.declaredTrackCount
            var cursor = first.nextCursor
            var pageCount = 1
            var incompleteReason: ManifestIncompleteReason? = null
            val seenCursors = mutableSetOf<String>()

            fun collect(page: SourcePlaylistPage<Cursor>) {
                if (page.errors.isNotEmpty()) {
                    incompleteReason = ManifestIncompleteReason.PAGE_EXTRACTION_ERROR
                }
                if (page.tracks.isEmpty() && page.nextCursor != null) {
                    incompleteReason = ManifestIncompleteReason.EMPTY_PAGE_WITH_NEXT_CURSOR
                }
                collected += page.tracks
                if (declaredCount == null) declaredCount = page.declaredTrackCount
            }

            collect(first)
            while (cursor != null && incompleteReason == null) {
                if (!seenCursors.add(cursor.toString())) {
                    incompleteReason = ManifestIncompleteReason.PAGINATION_LOOP
                    break
                }
                if (pageCount >= maxPages || collected.count { it.isImportable() } >= MAX_REMOTE_PLAYLIST_TRACKS) {
                    incompleteReason = ManifestIncompleteReason.PAGINATION_LIMIT_REACHED
                    break
                }

                val page = try {
                    pageSource.fetchNextPage(source.canonicalUrl, cursor)
                } catch (error: IOException) {
                    if (collected.none { it.isImportable() }) throw error
                    incompleteReason = ManifestIncompleteReason.PAGE_EXTRACTION_ERROR
                    break
                }
                pageCount += 1
                collect(page)
                cursor = page.nextCursor
            }

            if (incompleteReason == null && declaredCount != null && collected.size != declaredCount) {
                incompleteReason = ManifestIncompleteReason.DECLARED_COUNT_MISMATCH
            }

            if (collected.isEmpty() && incompleteReason == null) {
                return failure(PlaylistSourceErrorType.EMPTY_PLAYLIST, "The playlist contains no tracks.")
            }

            val validTracks = collected.filter { it.isImportable() }
            if (validTracks.size != collected.size && incompleteReason == null) {
                incompleteReason = ManifestIncompleteReason.INVALID_TRACK_ENTRY
            }
            if (validTracks.size > MAX_REMOTE_PLAYLIST_TRACKS && incompleteReason == null) {
                incompleteReason = ManifestIncompleteReason.PAGINATION_LIMIT_REACHED
            }

            val duplicateOrdinals = mutableMapOf<String, Int>()
            val tracks = validTracks.take(MAX_REMOTE_PLAYLIST_TRACKS).mapIndexed { index, item ->
                val stableTrackIdentity = item.providerTrackId?.takeIf(String::isNotBlank)
                    ?: item.canonicalTrackUrl.orEmpty()
                val duplicateOrdinal = duplicateOrdinals.getOrDefault(stableTrackIdentity, 0)
                duplicateOrdinals[stableTrackIdentity] = duplicateOrdinal + 1
                PlaylistTrackOccurrence(
                    occurrenceKey = "${provider.name.lowercase()}:${source.playlistId}:$stableTrackIdentity:$duplicateOrdinal",
                    sourcePosition = index,
                    providerTrackId = item.providerTrackId,
                    title = item.title,
                    creator = item.creator,
                    durationMs = item.durationMs?.takeIf { it >= 0L },
                    canonicalTrackUrl = item.canonicalTrackUrl,
                )
            }

            val paginationComplete = cursor == null && incompleteReason == null
            val manifest = PlaylistManifest(
                identity = PlaylistSourceIdentity(provider, source.playlistId, source.canonicalUrl),
                metadata = metadata,
                tracks = tracks,
                declaredTrackCount = declaredCount,
                observedTrackCount = collected.size,
                paginationComplete = paginationComplete,
                completeness = if (paginationComplete) ManifestCompleteness.COMPLETE else ManifestCompleteness.INCOMPLETE,
                incompleteReason = incompleteReason,
            )

            if (incompleteReason == null) PlaylistParseResult.Complete(manifest)
            else PlaylistParseResult.Incomplete(manifest, incompleteReason)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: ReCaptchaException) {
            failure(PlaylistSourceErrorType.RATE_LIMITED, error.message ?: "Provider rate limited the request.")
        } catch (error: ContentNotAvailableException) {
            failure(PlaylistSourceErrorType.PRIVATE_OR_UNAVAILABLE, error.message ?: "Playlist is private or unavailable.")
        } catch (error: ContentNotSupportedException) {
            failure(PlaylistSourceErrorType.UNSUPPORTED_SOURCE, error.message ?: "Playlist type is not supported.")
        } catch (error: IOException) {
            failure(PlaylistSourceErrorType.NETWORK, error.message ?: "Network request failed.")
        } catch (error: Exception) {
            failure(PlaylistSourceErrorType.EXTRACTION_FAILED, error.message ?: "Playlist extraction failed.")
        } catch (error: LinkageError) {
            failure(PlaylistSourceErrorType.EXTRACTION_FAILED, "Remote extractor is incompatible with this Android runtime.")
        }
    }

    private fun failure(type: PlaylistSourceErrorType, message: String) =
        PlaylistParseResult.Failure(PlaylistSourceError(type, message))

    private fun SourceTrackMetadata.isImportable(): Boolean =
        title.isNotBlank() && (!providerTrackId.isNullOrBlank() || !canonicalTrackUrl.isNullOrBlank())

    companion object {
        private const val DEFAULT_MAX_PAGES = 500
    }
}

/** Stable cursor identity wrapper; NewPipe Page itself does not define value equality. */
data class NewPipePageCursor(
    val page: Page,
    private val identity: String,
) {
    override fun toString(): String = identity
}

/** Production NewPipe page source. Page is opaque to the shared paginator and test fakes. */
class NewPipePlaylistPageSource(
    private val service: StreamingService? = null,
) : PlaylistPageSource<NewPipePageCursor> {

    override suspend fun fetchFirstPage(playlistUrl: String): SourcePlaylistPage<NewPipePageCursor> =
        withContext(Dispatchers.IO) {
            com.example.musicplayer.data.youtube.YouTubeRepository.ensureNewPipeInitialized()
            val info = PlaylistInfo.getInfo(service ?: ServiceList.YouTube, playlistUrl)
            SourcePlaylistPage(
                metadata = PlaylistMetadata(
                    title = info.name.orEmpty(),
                    creator = info.uploaderName.orEmpty().ifBlank { null },
                    thumbnailUrl = info.thumbnails.firstOrNull()?.url,
                ),
                tracks = info.relatedItems.map { it.toSourceTrack() },
                declaredTrackCount = info.streamCount.takeIf { it >= 0L && it <= Int.MAX_VALUE }?.toInt(),
                nextCursor = info.nextPage?.toStableCursor(),
                errors = info.errors.map { it.message ?: it.javaClass.simpleName },
            )
        }

    override suspend fun fetchNextPage(
        playlistUrl: String,
        cursor: NewPipePageCursor,
    ): SourcePlaylistPage<NewPipePageCursor> = withContext(Dispatchers.IO) {
        com.example.musicplayer.data.youtube.YouTubeRepository.ensureNewPipeInitialized()
        val page = PlaylistInfo.getMoreItems(service ?: ServiceList.YouTube, playlistUrl, cursor.page)
        SourcePlaylistPage(
            tracks = page.items.filterIsInstance<StreamInfoItem>().map { it.toSourceTrack() },
            nextCursor = page.nextPage?.toStableCursor(),
            errors = page.errors.map { it.message ?: it.javaClass.simpleName },
        )
    }

    private fun Page.toStableCursor(): NewPipePageCursor {
        val identity = listOf(
            url.orEmpty(),
            id.orEmpty(),
            ids.orEmpty().joinToString(","),
            cookies.orEmpty().toSortedMap().entries.joinToString(",") { "${it.key}=${it.value}" },
            body?.contentHashCode()?.toString().orEmpty(),
        ).joinToString("|")
        return NewPipePageCursor(this, identity)
    }

    private fun StreamInfoItem.toSourceTrack(): SourceTrackMetadata {
        val trackUrl = url.orEmpty()
        return SourceTrackMetadata(
            providerTrackId = extractYoutubeId(trackUrl),
            title = name.orEmpty(),
            creator = uploaderName.orEmpty().ifBlank { null },
            durationMs = duration.takeIf { it >= 0L }?.times(1_000L),
            canonicalTrackUrl = trackUrl.takeIf(String::isNotBlank),
        )
    }

    private fun extractYoutubeId(url: String): String? {
        if (url.isBlank()) return null
        val queryId = Regex("[?&]v=([^&]+)").find(url)?.groupValues?.getOrNull(1)
        if (!queryId.isNullOrBlank()) return queryId
        return url.substringAfterLast('/').substringBefore('?').takeIf { it.length == 11 }
    }
}
