package com.example.musicplayer.data.source

// Context: Shared Spotify track metadata for public link import.

import com.google.gson.JsonParser

/** Public, non-authenticated metadata needed to match one Spotify track to YouTube. */
data class SpotifyTrackMetadata(
    val trackId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String?,
)

/** Parses Spotify's public oEmbed response; it never requests OAuth tokens or private APIs. */
object SpotifyTrackMetadataParser {
    fun parse(trackId: String, json: String): Result<SpotifyTrackMetadata> = runCatching {
        require(trackId.isNotBlank()) { "Spotify track ID is missing." }
        val root = JsonParser.parseString(json).asJsonObject
        val title = root.get("title")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
        val artist = root.get("author_name")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().trim()
        val thumbnail = root.get("thumbnail_url")?.takeIf { it.isJsonPrimitive }?.asString
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
        require(title.isNotBlank()) { "Spotify did not return a track title." }
        SpotifyTrackMetadata(
            trackId = trackId,
            title = title,
            artist = artist,
            thumbnailUrl = thumbnail,
        )
    }
}
