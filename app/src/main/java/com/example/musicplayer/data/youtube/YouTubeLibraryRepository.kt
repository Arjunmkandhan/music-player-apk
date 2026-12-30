package com.example.musicplayer.data.youtube

// Context: Documented YouTube account APIs; tokens stay in memory and never reach extraction or playback.

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal const val YOUTUBE_WRITE_SCOPE = "https://www.googleapis.com/auth/youtube.force-ssl"

internal enum class LibrarySection(val label: String) {
    PLAYLISTS("Playlists"), SUBSCRIPTIONS("Subscriptions"), LIKED("Liked videos"),
    UPLOADS("Subscription uploads"), PLAYLIST_ITEMS("Playlist videos"),
}

internal data class LibraryEntry(
    val id: String,
    val title: String,
    val description: String = "",
    val privacy: String = "",
    val videoId: String? = null,
    val channelId: String? = null,
    val publishedAt: String = "",
    val defaultLanguage: String? = null,
    val tags: List<String> = emptyList(),
)
internal data class LibraryPage(
    val entries: List<LibraryEntry> = emptyList(),
    val next: String? = null,
    val previous: String? = null,
)

internal fun JsonObject.string(name: String): String? =
    get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
internal fun JsonObject.obj(name: String): JsonObject? = get(name)?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonObject.array(name: String): JsonArray =
    get(name)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()

internal fun parseLibraryPage(section: LibrarySection, root: JsonObject): LibraryPage {
    val entries = root.array("items").mapNotNull { raw ->
        val item = raw.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val id = item.string("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val snippet = item.obj("snippet") ?: return@mapNotNull null
        val resource = snippet.obj("resourceId")
        LibraryEntry(
            id = id, title = snippet.string("title") ?: "Unavailable",
            description = snippet.string("description").orEmpty(),
            privacy = item.obj("status")?.string("privacyStatus").orEmpty(),
            videoId = when (section) {
                LibrarySection.LIKED -> id
                LibrarySection.PLAYLIST_ITEMS, LibrarySection.UPLOADS -> resource?.string("videoId")
                else -> null
            },
            channelId = if (section == LibrarySection.SUBSCRIPTIONS) resource?.string("channelId")
                else snippet.string("channelId"),
            publishedAt = item.obj("contentDetails")?.string("videoPublishedAt")
                ?: snippet.string("publishedAt").orEmpty(),
            defaultLanguage = snippet.string("defaultLanguage"),
            tags = snippet.array("tags").mapNotNull { it.takeIf { value -> value.isJsonPrimitive }?.asString },
        )
    }
    return LibraryPage(entries, root.string("nextPageToken"), root.string("prevPageToken"))
}

internal fun validVideoId(value: String) = value.matches(Regex("[A-Za-z0-9_-]{11}"))
internal fun validChannelId(value: String) = value.matches(Regex("UC[A-Za-z0-9_-]{22}"))

internal object YouTubeLibraryRepository {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(15, TimeUnit.SECONDS).build()

    private suspend fun request(
        token: String, path: String, query: Map<String, String>,
        method: String = "GET", body: JsonObject? = null,
    ): JsonObject = withContext(Dispatchers.IO) {
        val url = HttpUrl.Builder().scheme("https").host("youtube.googleapis.com")
            .addPathSegments("youtube/v3").addPathSegments(path)
        query.forEach { (name, value) -> url.addQueryParameter(name, value) }
        val builder = Request.Builder().url(url.build()).header("Authorization", "Bearer $token")
        val payload = body?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType())
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(payload ?: ByteArray(0).toRequestBody())
            "PUT" -> builder.put(requireNotNull(payload))
            "DELETE" -> builder.delete()
            else -> error("Unsupported method")
        }
        client.newCall(builder.build()).execute().use { response ->
            ensureActive()
            if (!response.isSuccessful) throw ChannelRequestFailure(response.code)
            val text = response.body?.string().orEmpty()
            if (text.isBlank()) JsonObject() else JsonParser.parseString(text).asJsonObject
        }
    }

    suspend fun page(
        token: String, section: LibrarySection, pageToken: String? = null, playlistId: String? = null,
    ): LibraryPage {
        val query = mutableMapOf("part" to "snippet", "maxResults" to "25")
        if (pageToken != null) query["pageToken"] = pageToken
        val path = when (section) {
            LibrarySection.PLAYLISTS -> {
                query["mine"] = "true"; query["part"] = "snippet,status"; "playlists"
            }
            LibrarySection.SUBSCRIPTIONS -> { query["mine"] = "true"; "subscriptions" }
            LibrarySection.LIKED -> { query["myRating"] = "like"; "videos" }
            LibrarySection.PLAYLIST_ITEMS -> {
                query["playlistId"] = requireNotNull(playlistId)
                query["part"] = "snippet,contentDetails"; "playlistItems"
            }
            LibrarySection.UPLOADS -> return uploads(token, pageToken)
        }
        return parseLibraryPage(section, request(token, path, query))
    }

    /** Chronological within each bounded group of ten subscriptions, not the official YouTube feed. */
    private suspend fun uploads(token: String, pageToken: String?): LibraryPage {
        val q = mutableMapOf("part" to "snippet", "mine" to "true", "maxResults" to "10")
        if (pageToken != null) q["pageToken"] = pageToken
        val subs = parseLibraryPage(LibrarySection.SUBSCRIPTIONS, request(token, "subscriptions", q))
        val ids = subs.entries.mapNotNull { it.channelId }.distinct()
        if (ids.isEmpty()) return LibraryPage(next = subs.next, previous = subs.previous)
        val channels = request(token, "channels", mapOf("part" to "contentDetails", "id" to ids.joinToString(",")))
        val playlists = channels.array("items").mapNotNull { element ->
            element.takeIf { it.isJsonObject }?.asJsonObject?.obj("contentDetails")
                ?.obj("relatedPlaylists")?.string("uploads")
        }.distinct()
        val videos = coroutineScope {
            val permits = Semaphore(3)
            playlists.map { playlist ->
                async {
                    permits.withPermit {
                        val result = request(token, "playlistItems", mapOf(
                            "part" to "snippet,contentDetails", "playlistId" to playlist, "maxResults" to "3",
                        ))
                        parseLibraryPage(LibrarySection.UPLOADS, result).entries
                    }
                }
            }.awaitAll().flatten()
        }
        return LibraryPage(videos.distinctBy { it.videoId ?: it.id }.sortedByDescending { it.publishedAt },
            subs.next, subs.previous)
    }

    suspend fun createPlaylist(token: String, title: String, description: String, privacy: String) {
        require(title.isNotBlank() && title.length <= 150 && description.length <= 5000)
        require(privacy in listOf("private", "unlisted", "public"))
        val payload = playlistBody(title, description, privacy)
        request(token, "playlists", mapOf("part" to "snippet,status"), "POST", payload)
    }

    suspend fun editPlaylist(token: String, entry: LibraryEntry, title: String, description: String, privacy: String) {
        require(title.isNotBlank() && title.length <= 150 && description.length <= 5000)
        require(privacy in listOf("private", "unlisted", "public"))
        // Read fresh metadata to avoid erasing optional writable fields from a stale list.
        val fresh = parseLibraryPage(LibrarySection.PLAYLISTS, request(token, "playlists",
            mapOf("part" to "snippet,status", "id" to entry.id))).entries.singleOrNull()
            ?: throw IOException("Playlist not available")
        val payload = playlistBody(title, description, privacy).apply {
            addProperty("id", fresh.id)
            val snippet = requireNotNull(obj("snippet"))
            fresh.defaultLanguage?.let { snippet.addProperty("defaultLanguage", it) }
            if (fresh.tags.isNotEmpty()) snippet.add("tags", JsonArray().apply { fresh.tags.forEach { add(it) } })
        }
        request(token, "playlists", mapOf("part" to "snippet,status"), "PUT", payload)
    }

    private fun playlistBody(title: String, description: String, privacy: String) = JsonObject().apply {
        add("snippet", JsonObject().apply { addProperty("title", title.trim()); addProperty("description", description) })
        add("status", JsonObject().apply { addProperty("privacyStatus", privacy) })
    }

    suspend fun addVideo(token: String, playlistId: String, videoId: String) {
        require(validVideoId(videoId))
        request(token, "playlistItems", mapOf("part" to "snippet"), "POST", JsonObject().apply {
            add("snippet", JsonObject().apply {
                addProperty("playlistId", playlistId)
                add("resourceId", JsonObject().apply { addProperty("kind", "youtube#video"); addProperty("videoId", videoId) })
            })
        })
    }

    suspend fun removeVideo(token: String, itemId: String) {
        request(token, "playlistItems", mapOf("id" to itemId), "DELETE")
    }

    suspend fun subscribe(token: String, channelId: String) {
        require(validChannelId(channelId))
        request(token, "subscriptions", mapOf("part" to "snippet"), "POST", JsonObject().apply {
            add("snippet", JsonObject().apply {
                add("resourceId", JsonObject().apply { addProperty("kind", "youtube#channel"); addProperty("channelId", channelId) })
            })
        })
    }

    suspend fun unsubscribe(token: String, subscriptionId: String) {
        request(token, "subscriptions", mapOf("id" to subscriptionId), "DELETE")
    }

    suspend fun videoChannel(token: String, videoId: String): String {
        require(validVideoId(videoId))
        val video = request(token, "videos", mapOf("part" to "snippet", "id" to videoId)).array("items")
            .firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
        return video?.obj("snippet")?.string("channelId") ?: throw IOException("Channel not available")
    }

    suspend fun rate(token: String, videoId: String, rating: String) {
        require(validVideoId(videoId) && rating in listOf("like", "dislike", "none"))
        request(token, "videos/rate", mapOf("id" to videoId, "rating" to rating), "POST")
    }

    suspend fun getRating(token: String, videoId: String): String {
        require(validVideoId(videoId))
        val item = request(token, "videos/getRating", mapOf("id" to videoId)).array("items")
            .firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
        return item?.string("rating") ?: throw IOException("Rating not available")
    }
}
