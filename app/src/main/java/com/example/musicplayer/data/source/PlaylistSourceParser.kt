package com.example.musicplayer.data.source

// Context: Shared public playlist manifest and parser contracts.

/**
 * One normalized occurrence in a remote playlist.
 *
 * The same track may occur multiple times. [sourcePosition] and [occurrenceKey] identify each
 * occurrence independently; do not deduplicate these records by track ID or URL.
 */
data class PlaylistTrackOccurrence(
    val occurrenceKey: String,
    val sourcePosition: Int,
    val providerTrackId: String?,
    val title: String,
    val creator: String?,
    val durationMs: Long?,
    val canonicalTrackUrl: String?,
)

data class PlaylistMetadata(
    val title: String,
    val creator: String?,
    val thumbnailUrl: String?,
)

data class PlaylistSourceIdentity(
    val provider: SourceProvider,
    val playlistId: String,
    val canonicalUrl: String,
)

enum class ManifestCompleteness {
    COMPLETE,
    INCOMPLETE,
}

enum class ManifestIncompleteReason {
    UNKNOWN_TOTAL,
    EMBED_ITEM_CAP_REACHED,
    DECLARED_COUNT_MISMATCH,
    PAGE_EXTRACTION_ERROR,
    EMPTY_PAGE_WITH_NEXT_CURSOR,
    PAGINATION_LOOP,
    PAGINATION_LIMIT_REACHED,
    INVALID_TRACK_ENTRY,
}

data class PlaylistManifest(
    val identity: PlaylistSourceIdentity,
    val metadata: PlaylistMetadata,
    val tracks: List<PlaylistTrackOccurrence>,
    val declaredTrackCount: Int?,
    val observedTrackCount: Int,
    val paginationComplete: Boolean,
    val completeness: ManifestCompleteness,
    val incompleteReason: ManifestIncompleteReason? = null,
)

enum class PlaylistSourceErrorType {
    PRIVATE_OR_UNAVAILABLE,
    NOT_FOUND,
    RATE_LIMITED,
    NETWORK,
    MALFORMED_RESPONSE,
    UNSUPPORTED_SOURCE,
    EMPTY_PLAYLIST,
    EXTRACTION_FAILED,
}

data class PlaylistSourceError(
    val type: PlaylistSourceErrorType,
    val message: String,
    val retryAfterSeconds: Long? = null,
)

sealed interface PlaylistParseResult {
    data class Complete(val manifest: PlaylistManifest) : PlaylistParseResult
    data class Incomplete(
        val manifest: PlaylistManifest,
        val reason: ManifestIncompleteReason,
    ) : PlaylistParseResult
    data class Failure(val error: PlaylistSourceError) : PlaylistParseResult
}

const val MAX_REMOTE_PLAYLIST_TRACKS = 100

fun PlaylistManifest.exceedsCurrentImportLimit(): Boolean =
    tracks.size > MAX_REMOTE_PLAYLIST_TRACKS ||
        (declaredTrackCount ?: 0) > MAX_REMOTE_PLAYLIST_TRACKS

val PlaylistManifest.isImportable: Boolean
    get() = tracks.isNotEmpty()

val PlaylistManifest.allowsDestructiveArchival: Boolean
    get() = completeness == ManifestCompleteness.COMPLETE &&
        paginationComplete && incompleteReason == null &&
        tracks.size <= MAX_REMOTE_PLAYLIST_TRACKS

/** Provider-specific implementations return metadata only; stream URLs are never resolved here. */
interface PlaylistSourceParser {
    val provider: SourceProvider

    suspend fun parse(source: SourceUrlClassification.Playlist): PlaylistParseResult
}

data class SourcePlaylistPage<Cursor>(
    val metadata: PlaylistMetadata? = null,
    val tracks: List<SourceTrackMetadata>,
    val declaredTrackCount: Int? = null,
    val nextCursor: Cursor? = null,
    val errors: List<String> = emptyList(),
)

data class SourceTrackMetadata(
    val providerTrackId: String?,
    val title: String,
    val creator: String?,
    val durationMs: Long?,
    val canonicalTrackUrl: String?,
)

/**
 * Small boundary around paged providers. It makes pagination policy testable without HTTP or
 * NewPipe network calls and keeps the provider cursor opaque to the common parser.
 */
interface PlaylistPageSource<Cursor> {
    suspend fun fetchFirstPage(playlistUrl: String): SourcePlaylistPage<Cursor>
    suspend fun fetchNextPage(playlistUrl: String, cursor: Cursor): SourcePlaylistPage<Cursor>
}
