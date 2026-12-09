package com.example.musicplayer.data.youtube

// Context: Bridges NewPipe network requests to OkHttp.

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request as OkHttpRequest
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NewPipeRequest
import org.schabi.newpipe.extractor.downloader.Response as NewPipeResponse
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal class YouTubeRateLimitException(url: String, val retryAfter: String?) :
    ReCaptchaException("YouTube rate limited the request (HTTP 429).", url)

/**
 * OkHttp 4.12.0 implementation of NewPipeExtractor's [Downloader].
 *
 * Initialized once at process startup in `MusicPlayerApplication.onCreate()` via
 * `NewPipe.init(OkHttpDownloader.instance)`. Shares a single [OkHttpClient] connection pool
 * across extraction requests to minimize socket overhead.
 */
class OkHttpDownloader private constructor(
    val client: OkHttpClient,
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: NewPipeRequest): NewPipeResponse {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val dataToSend = request.dataToSend()

        val requestBody = when {
            dataToSend != null -> dataToSend.toRequestBody(null)
            httpMethod.equals("POST", ignoreCase = true) ||
                httpMethod.equals("PUT", ignoreCase = true) -> ByteArray(0).toRequestBody(null)
            else -> null
        }

        val builder = OkHttpRequest.Builder()
            .url(url)
            .method(httpMethod, requestBody)
            .header("User-Agent", DESKTOP_USER_AGENT)

        request.headers().forEach { (headerName, headerValues) ->
            builder.removeHeader(headerName)
            headerValues.forEach { value ->
                builder.addHeader(headerName, value)
            }
        }

        client.newCall(builder.build()).execute().use { response ->
            if (response.code == HTTP_TOO_MANY_REQUESTS) {
                throw YouTubeRateLimitException(url, response.header("Retry-After"))
            }
            val bodyString = response.body?.string().orEmpty()
            val latestUrl = response.request.url.toString()
            return NewPipeResponse(
                response.code,
                response.message,
                response.headers.toMultimap(),
                bodyString,
                latestUrl,
            )
        }
    }

    companion object {
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val TIMEOUT_SECONDS = 30L
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
        }

        val instance: OkHttpDownloader by lazy {
            OkHttpDownloader(sharedClient)
        }
    }
}
