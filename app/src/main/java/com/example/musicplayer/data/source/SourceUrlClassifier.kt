package com.example.musicplayer.data.source

// Context: Classifies supported public provider URLs before import.

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * A provider-neutral description of a supported public media source.
 *
 * This layer only interprets the URL. It does not prove that the remote resource is public,
 * available, or extractable; provider adapters must verify those facts before importing it.
 */
enum class SourceProvider {
    SPOTIFY,
    YOUTUBE,
    YOUTUBE_MUSIC,
}

sealed interface SourceUrlClassification {
    val provider: SourceProvider?

    data class Track(
        override val provider: SourceProvider,
        val trackId: String,
        val canonicalUrl: String,
    ) : SourceUrlClassification

    data class Playlist(
        override val provider: SourceProvider,
        val playlistId: String,
        val canonicalUrl: String,
    ) : SourceUrlClassification

    /**
     * YouTube watch URLs can contain both v= and list=. The caller must ask the user whether
     * they intended the individual video or the playlist context; silently choosing is unsafe.
     */
    data class TrackWithPlaylistContext(
        override val provider: SourceProvider,
        val trackId: String,
        val playlistId: String,
        val trackUrl: String,
        val playlistUrl: String,
    ) : SourceUrlClassification

    data class SystemList(
        override val provider: SourceProvider,
        val listId: String,
        val canonicalUrl: String,
    ) : SourceUrlClassification

    data class Unsupported(
        override val provider: SourceProvider?,
        val reason: UnsupportedReason,
        val originalUrl: String,
    ) : SourceUrlClassification

    data class UnknownSource(
        val host: String?,
    ) : SourceUrlClassification {
        override val provider: SourceProvider? = null
    }

    data class Malformed(
        val reason: MalformedReason,
    ) : SourceUrlClassification {
        override val provider: SourceProvider? = null
    }
}

/** The Import Playlist screen explicitly asks for the playlist part of a watch link. */
internal fun SourceUrlClassification.playlistForImport(): SourceUrlClassification.Playlist? = when (this) {
    is SourceUrlClassification.Playlist -> this
    is SourceUrlClassification.TrackWithPlaylistContext ->
        SourceUrlClassification.Playlist(provider, playlistId, playlistUrl)
    else -> null
}

enum class UnsupportedReason {
    UNSUPPORTED_RESOURCE_TYPE,
    SHORT_LINK_REQUIRES_RESOLUTION,
    REDIRECT_LIMIT_EXCEEDED,
    REDIRECT_TARGET_NOT_ALLOWED,
    REDIRECT_LOOP,
}

enum class MalformedReason {
    EMPTY_INPUT,
    INVALID_URL,
    UNSUPPORTED_SCHEME,
    CREDENTIALS_NOT_ALLOWED,
    INVALID_PORT,
    INVALID_RESOURCE_ID,
}

/**
 * Resolves one HTTP redirect hop. Implementations must not automatically follow redirects:
 * the classifier validates every returned URL before asking for the next hop.
 *
 * Keeping this interface injected makes URL classification deterministic and lets the HTTP
 * implementation apply explicit timeouts and redirect limits in a later provider task.
 */
fun interface ShareLinkRedirectResolver {
    suspend fun resolveNext(url: URI): URI?
}

/**
 * Performs exactly one redirect hop. Automatic redirects are disabled so the classifier can
 * validate the Location host before any subsequent request is made.
 */
class OkHttpShareLinkRedirectResolver(
    private val client: OkHttpClient = defaultClient,
) : ShareLinkRedirectResolver {
    override suspend fun resolveNext(url: URI): URI? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url.toASCIIString())
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (response.code !in 300..399) return@withContext null
            val location = response.header("Location") ?: return@withContext null
            runCatching { url.resolve(location) }.getOrNull()
        }
    }

    companion object {
        private val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }
}

object SourceUrlClassifier {
    private val spotifyHosts = setOf("open.spotify.com", "spotify.com", "www.spotify.com", "spotify.link")
    private val youtubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be")
    private val youtubeMusicHosts = setOf("music.youtube.com")
    private val redirectHosts = setOf("spotify.link")

    private val spotifyIdPattern = Regex("[A-Za-z0-9]{22}")
    private val youtubeVideoIdPattern = Regex("[A-Za-z0-9_-]{11}")
    private val youtubeListIdPattern = Regex("[A-Za-z0-9_-]{6,128}")
    private val localePrefixPattern = Regex("intl-[a-z]{2}(?:-[a-z]{2})?", RegexOption.IGNORE_CASE)

    /** Classifies a direct URL without performing network access. */
    fun classify(input: String): SourceUrlClassification {
        val parsed = parseAndValidate(input)
            ?: return parseFailure(input)
        val provider = providerFor(parsed.host)
            ?: return SourceUrlClassification.UnknownSource(parsed.host)

        if (parsed.host in redirectHosts) {
            return SourceUrlClassification.Unsupported(
                provider = provider,
                reason = UnsupportedReason.SHORT_LINK_REQUIRES_RESOLUTION,
                originalUrl = parsed.uri.toASCIIString(),
            )
        }

        return classifyResolved(parsed, provider)
    }

    /**
     * Resolves known short/share links one hop at a time.
     *
     * Every redirect must remain on an allowlisted host belonging to the same provider.
     * Unknown/external redirect targets are rejected rather than followed.
     */
    suspend fun classifyShareLink(
        input: String,
        redirectResolver: ShareLinkRedirectResolver,
        maxRedirects: Int = DEFAULT_MAX_REDIRECTS,
    ): SourceUrlClassification {
        val parsedInput = parseAndValidate(input)
            ?: return parseFailure(input)
        val initialProvider = providerFor(parsedInput.host)
            ?: return SourceUrlClassification.UnknownSource(parsedInput.host)

        if (parsedInput.host !in redirectHosts) {
            return classifyResolved(parsedInput, initialProvider)
        }

        val redirectLimit = maxRedirects.coerceIn(1, MAX_ALLOWED_REDIRECTS)
        var current = parsedInput
        val visited = mutableSetOf(current.uri.normalize().toASCIIString())

        repeat(redirectLimit) {
            val nextUri = try {
                redirectResolver.resolveNext(current.uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (nextUri == null) {
                return SourceUrlClassification.Unsupported(
                    provider = initialProvider,
                    reason = UnsupportedReason.SHORT_LINK_REQUIRES_RESOLUTION,
                    originalUrl = parsedInput.uri.toASCIIString(),
                )
            }

            val next = parseAndValidate(nextUri.toASCIIString())
                ?: return SourceUrlClassification.Unsupported(
                    provider = initialProvider,
                    reason = UnsupportedReason.REDIRECT_TARGET_NOT_ALLOWED,
                    originalUrl = parsedInput.uri.toASCIIString(),
                )

            val nextProvider = providerFor(next.host)
            if (nextProvider != initialProvider) {
                return SourceUrlClassification.Unsupported(
                    provider = initialProvider,
                    reason = UnsupportedReason.REDIRECT_TARGET_NOT_ALLOWED,
                    originalUrl = parsedInput.uri.toASCIIString(),
                )
            }

            val normalized = next.uri.normalize().toASCIIString()
            if (!visited.add(normalized)) {
                return SourceUrlClassification.Unsupported(
                    provider = initialProvider,
                    reason = UnsupportedReason.REDIRECT_LOOP,
                    originalUrl = parsedInput.uri.toASCIIString(),
                )
            }

            if (next.host !in redirectHosts) {
                return classifyResolved(next, initialProvider)
            }
            current = next
        }

        return SourceUrlClassification.Unsupported(
            provider = initialProvider,
            reason = UnsupportedReason.REDIRECT_LIMIT_EXCEEDED,
            originalUrl = parsedInput.uri.toASCIIString(),
        )
    }

    private fun classifyResolved(
        parsed: ParsedUrl,
        provider: SourceProvider,
    ): SourceUrlClassification = when (provider) {
        SourceProvider.SPOTIFY -> classifySpotify(parsed)
        SourceProvider.YOUTUBE,
        SourceProvider.YOUTUBE_MUSIC -> classifyYouTube(parsed, provider)
    }

    private fun classifySpotify(parsed: ParsedUrl): SourceUrlClassification {
        val segments = pathSegments(parsed.uri.rawPath).dropLocalePrefix()
        val resourceIndex = if (segments.firstOrNull() == "embed") 1 else 0
        val resource = segments.getOrNull(resourceIndex)
        val id = segments.getOrNull(resourceIndex + 1)

        if (resource !in setOf("track", "playlist") || id == null || segments.size != resourceIndex + 2) {
            return SourceUrlClassification.Unsupported(
                provider = SourceProvider.SPOTIFY,
                reason = UnsupportedReason.UNSUPPORTED_RESOURCE_TYPE,
                originalUrl = parsed.uri.toASCIIString(),
            )
        }
        if (!spotifyIdPattern.matches(id)) {
            return SourceUrlClassification.Malformed(MalformedReason.INVALID_RESOURCE_ID)
        }

        return when (resource) {
            "track" -> SourceUrlClassification.Track(
                provider = SourceProvider.SPOTIFY,
                trackId = id,
                canonicalUrl = "https://open.spotify.com/track/$id",
            )
            else -> SourceUrlClassification.Playlist(
                provider = SourceProvider.SPOTIFY,
                playlistId = id,
                canonicalUrl = "https://open.spotify.com/playlist/$id",
            )
        }
    }

    private fun classifyYouTube(
        parsed: ParsedUrl,
        provider: SourceProvider,
    ): SourceUrlClassification {
        val segments = pathSegments(parsed.uri.rawPath).dropLocalePrefix()
        val query = parseQuery(parsed.uri.rawQuery)
        val videoIdFromQuery = query["v"]
        val listId = query["list"]

        // System-generated radio, mix, and personal lists are not stable public playlists.
        if (!listId.isNullOrBlank() && isSystemList(listId)) {
            return SourceUrlClassification.SystemList(
                provider = provider,
                listId = listId,
                canonicalUrl = canonicalPlaylistUrl(provider, listId),
            )
        }

        val pathHead = segments.firstOrNull().orEmpty()
        val queryRoute = pathHead in setOf("watch", "playlist")
        val shortLinkPath = parsed.host == "youtu.be" && segments.size == 1
        val pathVideoRoute = pathHead in setOf("shorts", "live", "embed", "v") && segments.size == 2

        if ((!videoIdFromQuery.isNullOrBlank() || !listId.isNullOrBlank()) &&
            parsed.host != "youtu.be" && !queryRoute
        ) {
            return SourceUrlClassification.Unsupported(
                provider = provider,
                reason = UnsupportedReason.UNSUPPORTED_RESOURCE_TYPE,
                originalUrl = parsed.uri.toASCIIString(),
            )
        }

        val videoId = when {
            parsed.host == "youtu.be" && shortLinkPath -> segments.firstOrNull()
            !videoIdFromQuery.isNullOrBlank() -> videoIdFromQuery
            pathVideoRoute -> segments.getOrNull(1)
            else -> null
        }

        if (parsed.host == "youtu.be" && !shortLinkPath) {
            return SourceUrlClassification.Unsupported(
                provider = provider,
                reason = UnsupportedReason.UNSUPPORTED_RESOURCE_TYPE,
                originalUrl = parsed.uri.toASCIIString(),
            )
        }

        if (!videoId.isNullOrBlank() && !youtubeVideoIdPattern.matches(videoId)) {
            return SourceUrlClassification.Malformed(MalformedReason.INVALID_RESOURCE_ID)
        }
        if (!listId.isNullOrBlank() && !youtubeListIdPattern.matches(listId)) {
            return SourceUrlClassification.Malformed(MalformedReason.INVALID_RESOURCE_ID)
        }

        if (!videoId.isNullOrBlank() && !listId.isNullOrBlank()) {
            return SourceUrlClassification.TrackWithPlaylistContext(
                provider = provider,
                trackId = videoId,
                playlistId = listId,
                trackUrl = canonicalTrackUrl(provider, videoId),
                playlistUrl = canonicalPlaylistUrl(provider, listId),
            )
        }
        if (!videoId.isNullOrBlank()) {
            return SourceUrlClassification.Track(
                provider = provider,
                trackId = videoId,
                canonicalUrl = canonicalTrackUrl(provider, videoId),
            )
        }
        if (!listId.isNullOrBlank()) {
            return SourceUrlClassification.Playlist(
                provider = provider,
                playlistId = listId,
                canonicalUrl = canonicalPlaylistUrl(provider, listId),
            )
        }

        // /playlist without a list ID, channel pages, and other non-track routes are not
        // silently interpreted as playlists.
        return SourceUrlClassification.Unsupported(
            provider = provider,
            reason = UnsupportedReason.UNSUPPORTED_RESOURCE_TYPE,
            originalUrl = parsed.uri.toASCIIString(),
        )
    }

    private data class ParsedUrl(
        val uri: URI,
        val host: String,
    )

    private fun parseAndValidate(input: String): ParsedUrl? {
        if (input.isBlank()) return null
        val uri = try {
            URI(input.trim())
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase(Locale.ROOT)?.removeSuffix(".") ?: return null
        if (host.isBlank()) return null

        val expectedPort = if (scheme == "http") 80 else 443
        if (uri.port != -1 && uri.port != expectedPort) return null

        return ParsedUrl(uri = uri, host = host)
    }

    private fun parseFailure(input: String): SourceUrlClassification.Malformed {
        if (input.isBlank()) return SourceUrlClassification.Malformed(MalformedReason.EMPTY_INPUT)
        val uri = try {
            URI(input.trim())
        } catch (_: Exception) {
            return SourceUrlClassification.Malformed(MalformedReason.INVALID_URL)
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        return when {
            scheme !in setOf("http", "https") ->
                SourceUrlClassification.Malformed(MalformedReason.UNSUPPORTED_SCHEME)
            uri.rawUserInfo != null ->
                SourceUrlClassification.Malformed(MalformedReason.CREDENTIALS_NOT_ALLOWED)
            uri.port != -1 && uri.port != if (scheme == "http") 80 else 443 ->
                SourceUrlClassification.Malformed(MalformedReason.INVALID_PORT)
            else -> SourceUrlClassification.Malformed(MalformedReason.INVALID_URL)
        }
    }

    private fun providerFor(host: String): SourceProvider? = when (host) {
        in spotifyHosts -> SourceProvider.SPOTIFY
        in youtubeHosts -> SourceProvider.YOUTUBE
        in youtubeMusicHosts -> SourceProvider.YOUTUBE_MUSIC
        else -> null
    }

    private fun pathSegments(rawPath: String?): List<String> =
        rawPath.orEmpty()
            .split('/')
            .filter(String::isNotBlank)
            .map { decode(it) }

    private fun List<String>.dropLocalePrefix(): List<String> =
        if (firstOrNull()?.let(localePrefixPattern::matches) == true) drop(1) else this

    private fun parseQuery(rawQuery: String?): Map<String, String> =
        rawQuery.orEmpty()
            .split('&')
            .filter(String::isNotBlank)
            .mapNotNull { pair ->
                val separator = pair.indexOf('=')
                if (separator < 0) return@mapNotNull null
                decode(pair.substring(0, separator)) to decode(pair.substring(separator + 1))
            }
            .toMap()

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    } catch (_: Exception) {
        value
    }

    private fun isSystemList(listId: String): Boolean =
        listId.startsWith("RD", ignoreCase = true) ||
            listId.startsWith("LM", ignoreCase = true) ||
            listId.startsWith("WL", ignoreCase = true)

    private fun canonicalTrackUrl(provider: SourceProvider, videoId: String): String =
        if (provider == SourceProvider.YOUTUBE_MUSIC) {
            "https://music.youtube.com/watch?v=$videoId"
        } else {
            "https://www.youtube.com/watch?v=$videoId"
        }

    private fun canonicalPlaylistUrl(provider: SourceProvider, listId: String): String =
        if (provider == SourceProvider.YOUTUBE_MUSIC) {
            "https://music.youtube.com/playlist?list=$listId"
        } else {
            "https://www.youtube.com/playlist?list=$listId"
        }

    private const val DEFAULT_MAX_REDIRECTS = 5
    private const val MAX_ALLOWED_REDIRECTS = 10
}
