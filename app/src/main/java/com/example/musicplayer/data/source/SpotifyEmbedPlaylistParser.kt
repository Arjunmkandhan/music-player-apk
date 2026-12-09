package com.example.musicplayer.data.source

// Context: Extracts public Spotify playlist occurrences from embed metadata.

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Reads Spotify's public embed page only. It deliberately does not extract the anonymous web-player
 * token or call undocumented/private Spotify APIs. The embed response is capped at about 100 items;
 * a capped or count-unknown response is returned as INCOMPLETE, never as a complete playlist.
 */
class SpotifyEmbedPlaylistParser : PlaylistSourceParser {
    private val client: OkHttpClient = defaultClient

    override val provider: SourceProvider = SourceProvider.SPOTIFY

    override suspend fun parse(
        source: SourceUrlClassification.Playlist,
    ): PlaylistParseResult {
        if (source.provider != SourceProvider.SPOTIFY) {
            return failure(PlaylistSourceErrorType.UNSUPPORTED_SOURCE, "Only Spotify playlists are supported.")
        }

        return try {
            withContext(Dispatchers.IO) {
                val embedUrl = "https://open.spotify.com/embed/playlist/${source.playlistId}"
                val request = Request.Builder()
                    .url(embedUrl)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
                    )
                    .get()
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext httpFailure(response.code, response.header("Retry-After"))
                    }
                    val html = response.body?.string().orEmpty()
                    if (html.isBlank()) {
                        return@withContext failure(
                            PlaylistSourceErrorType.MALFORMED_RESPONSE,
                            "Spotify returned an empty embed document.",
                        )
                    }
                    parseEmbedHtml(html, source)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure(PlaylistSourceErrorType.NETWORK, error.message ?: "Spotify embed request failed.")
        }
    }

    internal fun parseEmbedHtml(
        html: String,
        source: SourceUrlClassification.Playlist,
    ): PlaylistParseResult {
        val json = NEXT_DATA_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: return failure(
                PlaylistSourceErrorType.MALFORMED_RESPONSE,
                "Spotify embed document did not contain its expected page data.",
            )

        val root = try {
            JsonParser.parseString(json).asJsonObject
        } catch (_: Exception) {
            return failure(PlaylistSourceErrorType.MALFORMED_RESPONSE, "Spotify embed page data was invalid JSON.")
        }

        val entity = findEntity(root)
            ?: return failure(
                PlaylistSourceErrorType.MALFORMED_RESPONSE,
                "Spotify embed page did not contain a recognizable playlist entity.",
            )
        val title = entity.firstString("name", "title").orEmpty()
        if (title.isBlank()) {
            return failure(PlaylistSourceErrorType.MALFORMED_RESPONSE, "Spotify playlist title was missing.")
        }

        val rawItems = findTrackArray(entity)
            ?: return failure(PlaylistSourceErrorType.MALFORMED_RESPONSE, "Spotify embed did not contain a track list.")
        val declaredCount = findDeclaredCount(entity)
        val metadata = PlaylistMetadata(
            title = title,
            creator = findCreator(entity),
            thumbnailUrl = findThumbnail(entity),
        )

        if (rawItems.size() == 0) {
            return if (declaredCount == 0) {
                failure(PlaylistSourceErrorType.EMPTY_PLAYLIST, "The Spotify playlist contains no tracks.")
            } else {
                incomplete(
                    source,
                    metadata,
                    emptyList(),
                    declaredCount,
                    ManifestIncompleteReason.DECLARED_COUNT_MISMATCH,
                )
            }
        }

        val occurrences = mutableListOf<PlaylistTrackOccurrence>()
        val duplicateOrdinals = mutableMapOf<String, Int>()
        var invalidTrack = false
        rawItems.forEachIndexed { index, element ->
            val track = unwrapTrack(element)
            val mapped = track?.toOccurrence(source.playlistId, index, duplicateOrdinals)
            if (mapped == null) {
                invalidTrack = true
            } else {
                occurrences += mapped
            }
        }

        val importableOccurrences = occurrences.mapIndexed { position, occurrence ->
            occurrence.copy(sourcePosition = position)
        }
        val reason = when {
            invalidTrack -> ManifestIncompleteReason.INVALID_TRACK_ENTRY
            (declaredCount != null && declaredCount > EMBED_ITEM_CAP) ||
                rawItems.size() > EMBED_ITEM_CAP ->
                ManifestIncompleteReason.EMBED_ITEM_CAP_REACHED
            declaredCount == null -> ManifestIncompleteReason.UNKNOWN_TOTAL
            declaredCount != rawItems.size() -> ManifestIncompleteReason.DECLARED_COUNT_MISMATCH
            else -> null
        }

        return if (reason == null) {
            PlaylistParseResult.Complete(
                PlaylistManifest(
                    identity = PlaylistSourceIdentity(provider, source.playlistId, source.canonicalUrl),
                    metadata = metadata,
                    tracks = importableOccurrences,
                    declaredTrackCount = declaredCount,
                    observedTrackCount = rawItems.size(),
                    paginationComplete = true,
                    completeness = ManifestCompleteness.COMPLETE,
                ),
            )
        } else {
            incomplete(source, metadata, importableOccurrences, declaredCount, reason, rawItems.size())
        }
    }

    internal fun httpFailure(code: Int, retryAfter: String?): PlaylistParseResult {
        val retrySeconds = retryAfter?.toLongOrNull()?.coerceAtLeast(0L)
        return when (code) {
            401, 403 -> failure(
                PlaylistSourceErrorType.PRIVATE_OR_UNAVAILABLE,
                "Spotify did not make this playlist available through its public embed.",
            )
            404 -> failure(PlaylistSourceErrorType.NOT_FOUND, "Spotify playlist was not found.")
            429 -> PlaylistParseResult.Failure(
                PlaylistSourceError(
                    PlaylistSourceErrorType.RATE_LIMITED,
                    "Spotify rate limited the public embed request.",
                    retrySeconds,
                ),
            )
            in 500..599 -> failure(PlaylistSourceErrorType.NETWORK, "Spotify returned HTTP $code.")
            else -> failure(PlaylistSourceErrorType.EXTRACTION_FAILED, "Spotify returned HTTP $code.")
        }
    }


    private fun incomplete(
        source: SourceUrlClassification.Playlist,
        metadata: PlaylistMetadata,
        tracks: List<PlaylistTrackOccurrence>,
        declaredCount: Int?,
        reason: ManifestIncompleteReason,
        observedCount: Int = tracks.size,
    ): PlaylistParseResult.Incomplete {
        val manifest = PlaylistManifest(
            identity = PlaylistSourceIdentity(provider, source.playlistId, source.canonicalUrl),
            metadata = metadata,
            tracks = tracks,
            declaredTrackCount = declaredCount,
            observedTrackCount = observedCount,
            paginationComplete = false,
            completeness = ManifestCompleteness.INCOMPLETE,
            incompleteReason = reason,
        )
        return PlaylistParseResult.Incomplete(manifest, reason)
    }

    private fun failure(type: PlaylistSourceErrorType, message: String) =
        PlaylistParseResult.Failure(PlaylistSourceError(type, message))

    private fun findEntity(root: JsonObject): JsonObject? {
        val pageState = root.objectAt("props", "pageProps", "state", "data")
        pageState?.getAsJsonObject("entity")?.let { return it }
        return findObjectWithTrackList(root)
    }

    private fun findObjectWithTrackList(element: JsonElement): JsonObject? {
        if (element.isJsonObject) {
            val obj = element.asJsonObject
            if (obj.has("trackList") || obj.has("tracks")) return obj
            obj.entrySet().forEach { (_, value) ->
                findObjectWithTrackList(value)?.let { return it }
            }
        } else if (element.isJsonArray) {
            element.asJsonArray.forEach { value ->
                findObjectWithTrackList(value)?.let { return it }
            }
        }
        return null
    }

    private fun findTrackArray(entity: JsonObject): JsonArray? {
        val direct = entity.get("trackList")
        if (direct?.isJsonArray == true) return direct.asJsonArray
        if (direct?.isJsonObject == true) {
            direct.asJsonObject.get("items")?.takeIf { it.isJsonArray }?.let { return it.asJsonArray }
        }

        val tracks = entity.get("tracks")
        if (tracks?.isJsonArray == true) return tracks.asJsonArray
        if (tracks?.isJsonObject == true) {
            tracks.asJsonObject.get("items")?.takeIf { it.isJsonArray }?.let { return it.asJsonArray }
        }
        return entity.get("items")?.takeIf { it.isJsonArray }?.asJsonArray
    }

    private fun findDeclaredCount(entity: JsonObject): Int? {
        val trackList = entity.getAsJsonObjectOrNull("trackList")
        val tracks = entity.getAsJsonObjectOrNull("tracks")
        return entity.firstInt("trackCount", "totalTracks", "total")
            ?: trackList?.firstInt("total", "count")
            ?: tracks?.firstInt("total", "count")
    }

    private fun findCreator(entity: JsonObject): String? {
        val owner = entity.getAsJsonObjectOrNull("owner")
            ?: entity.getAsJsonObjectOrNull("creator")
        return owner?.firstString("display_name", "name", "username")
            ?: entity.firstString("creatorName", "subtitle")
    }

    private fun findThumbnail(entity: JsonObject): String? {
        val coverArt = entity.getAsJsonObjectOrNull("coverArt")
        val sources = coverArt?.get("sources")
        if (sources?.isJsonArray == true) {
            val first = sources.asJsonArray.firstOrNull()
            if (first?.isJsonObject == true) {
                first.asJsonObject.firstString("url")?.let { return it }
            }
        }
        val images = entity.get("images")
        if (images?.isJsonArray == true) {
            val first = images.asJsonArray.firstOrNull()
            if (first?.isJsonObject == true) return first.asJsonObject.firstString("url")
        }
        return null
    }

    private fun unwrapTrack(element: JsonElement): JsonObject? {
        if (!element.isJsonObject) return null
        val obj = element.asJsonObject
        return obj.getAsJsonObjectOrNull("track")
            ?: obj.getAsJsonObjectOrNull("item")
            ?: obj
    }

    private fun JsonObject?.getAsJsonObjectOrNull(name: String): JsonObject? =
        this?.get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.objectAt(vararg path: String): JsonObject? {
        var current: JsonObject = this
        path.forEach { key ->
            val next = current.get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
            current = next
        }
        return current
    }

    private fun JsonObject.firstString(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                ?.takeIf(String::isNotBlank)
        }

    private fun JsonObject.firstInt(vararg keys: String): Int? =
        keys.firstNotNullOfOrNull { key ->
            get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                ?.asInt?.takeIf { it >= 0 }
        }

    private fun JsonObject.toOccurrence(
        playlistId: String,
        position: Int,
        duplicateOrdinals: MutableMap<String, Int>,
    ): PlaylistTrackOccurrence? {
        val title = firstString("title", "name") ?: return null
        val uri = firstString("uri", "trackUri")
        val trackId = firstString("id")
            ?: uri?.takeIf { it.startsWith("spotify:track:") }?.substringAfterLast(':')
        val canonicalUrl = firstString("url")
            ?: getAsJsonObjectOrNull("external_urls")?.firstString("spotify")
            ?: trackId?.let { "https://open.spotify.com/track/$it" }
        if (trackId.isNullOrBlank() && canonicalUrl.isNullOrBlank()) return null

        val artist = firstString("subtitle", "artist", "artistName")
            ?: artistsText(get("artists"))
        val duration = firstDurationMs()
        val identity = trackId ?: canonicalUrl.orEmpty()
        val duplicateOrdinal = duplicateOrdinals.getOrDefault(identity, 0)
        duplicateOrdinals[identity] = duplicateOrdinal + 1
        return PlaylistTrackOccurrence(
            occurrenceKey = "spotify:$playlistId:$identity:$duplicateOrdinal",
            sourcePosition = position,
            providerTrackId = trackId,
            title = title,
            creator = artist,
            durationMs = duration,
            canonicalTrackUrl = canonicalUrl,
        )
    }

    private fun JsonObject.firstDurationMs(): Long? {
        firstLong("duration_ms", "durationMs")?.let { return it }
        val duration = get("duration")
        if (duration?.isJsonPrimitive == true && duration.asJsonPrimitive.isNumber) {
            return duration.asLong.takeIf { it >= 0L }
        }
        if (duration?.isJsonObject == true) {
            return duration.asJsonObject.firstLong("totalMilliseconds", "milliseconds")
        }
        return null
    }

    private fun JsonObject.firstLong(vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { key ->
            get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                ?.asLong?.takeIf { it >= 0L }
        }

    private fun artistsText(element: JsonElement?): String? {
        if (element == null || !element.isJsonArray) return null
        return element.asJsonArray.mapNotNull { artist ->
            when {
                artist.isJsonPrimitive && artist.asJsonPrimitive.isString -> artist.asString
                artist.isJsonObject -> artist.asJsonObject.firstString("name")
                else -> null
            }
        }.filter(String::isNotBlank).joinToString(", ").ifBlank { null }
    }

    companion object {
        private const val EMBED_ITEM_CAP = 100
        private val NEXT_DATA_REGEX = Regex(
            "<script[^>]*id=[\"']__NEXT_DATA__[\"'][^>]*>(.*?)</script>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )

        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(20, TimeUnit.SECONDS)
                .build()
        }
    }
}
