package com.example.musicplayer.data.youtube

// Context: Reads the consenting user's channel independently of public media extraction.

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class ChannelProfile(
    val title: String,
    val handle: String?,
    val picture: String?,
    val subscribers: Long?,
    val videos: Long?,
    val channelId: String? = null,
)

internal const val CHANNEL_SCOPE = "https://www.googleapis.com/auth/youtube.readonly"

internal object YouTubeAccountRepository {
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).callTimeout(15, TimeUnit.SECONDS).build()
    }

    suspend fun channel(token: String): ChannelProfile? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://youtube.googleapis.com/youtube/v3/channels?mine=true&part=snippet,statistics" +
                "&fields=items(id,snippet(title,customUrl,thumbnails(medium(url))),statistics(subscriberCount,hiddenSubscriberCount,videoCount))")
            .header("Authorization", "Bearer $token")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ChannelRequestFailure(response.code)
            parseChannel(response.body?.string() ?: throw IOException())
        }
    }
}

internal class ChannelRequestFailure(val status: Int) : IOException()

internal fun parseChannel(body: String): ChannelProfile? {
    val items = requireNotNull(JsonParser.parseString(body).asJsonObject.getAsJsonArray("items"))
    val channel = items.firstOrNull()?.asJsonObject ?: return null
    val info = requireNotNull(channel.getAsJsonObject("snippet"))
    val stats = channel.getAsJsonObject("statistics")
    val picture = info.getAsJsonObject("thumbnails")?.getAsJsonObject("medium")?.get("url")?.asString
    return ChannelProfile(
        title = requireNotNull(info.get("title")?.asString?.takeIf { it.isNotBlank() }),
        handle = info.get("customUrl")?.asString?.takeIf { it.isNotBlank() },
        picture = picture?.takeIf { it.startsWith("https://") },
        subscribers = stats?.get("subscriberCount")?.asString?.toLongOrNull()
            ?.takeUnless { stats?.get("hiddenSubscriberCount")?.asBoolean == true },
        videos = stats?.get("videoCount")?.asString?.toLongOrNull(),
        channelId = channel.get("id")?.takeIf { it.isJsonPrimitive }?.asString,
    )
}
