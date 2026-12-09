package com.example.musicplayer.data.source

// Context: Fetches public Spotify track metadata for link import.

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Reads only Spotify's public oEmbed endpoint; no login, cookies, or API credentials are used. */
class SpotifyTrackMetadataRepository(
    private val client: OkHttpClient = defaultClient,
) {
    suspend fun getTrack(trackId: String): Result<SpotifyTrackMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            require(trackId.matches(Regex("[A-Za-z0-9]{22}"))) { "Spotify track ID is invalid." }
            val trackUrl = "https://open.spotify.com/track/$trackId"
            val encodedUrl = URLEncoder.encode(trackUrl, StandardCharsets.UTF_8.name())
            val request = Request.Builder()
                .url("https://open.spotify.com/oembed?url=$encodedUrl")
                .header("Accept", "application/json")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException(
                        when (response.code) {
                            401, 403 -> "Spotify did not make this track available publicly."
                            404 -> "Spotify track was not found."
                            429 -> "Spotify is temporarily rate limiting requests. Try again shortly."
                            else -> "Spotify metadata request failed (HTTP ${response.code})."
                        },
                    )
                }
                val body = response.body?.string().orEmpty()
                require(body.isNotBlank()) { "Spotify returned an empty metadata response." }
                SpotifyTrackMetadataParser.parse(trackId, body).getOrThrow()
            }
        }.onFailure { error ->
            if (error is CancellationException) throw error
        }
    }

    companion object {
        private val defaultClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
