package com.example.musicplayer.download

// Context: Transfers batch media into staging files and classifies HTTP failures.

import com.example.musicplayer.data.youtube.OkHttpDownloader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import okhttp3.Call
import okhttp3.Request

internal class TransientBatchDownloadException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal class RateLimitedDownloadException(
    message: String,
    val retryAfterMs: Long? = null,
    val alreadyPaused: Boolean = false,
) : IOException(message)

/** Called on the worker's I/O dispatcher with a same-directory staging path. */
internal suspend fun downloadBatchMedia(
    client: Call.Factory,
    url: String,
    target: File,
    onBytes: suspend (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    checkActive: () -> Unit,
) {
    val request = Request.Builder().url(url).header("User-Agent", OkHttpDownloader.DESKTOP_USER_AGENT).build()
    var completed = false
    try {
        checkActive()
        val response = try {
            client.newCall(request).execute()
        } catch (error: IOException) {
            checkActive()
            throw TransientBatchDownloadException("Network request failed during batch download.", error)
        }

        response.use {
            when (it.code) {
                403, 410 -> throw BatchMediaUrlRejected(it.code)
                408, in 500..599 -> throw TransientBatchDownloadException("HTTP ${it.code} while downloading media.")
                429 -> throw RateLimitedDownloadException(
                    "HTTP 429 from media host.",
                    RetryAfterParser.parseMillis(it.header("Retry-After")),
                )
            }
            if (!it.isSuccessful) throw IOException("HTTP ${it.code} while downloading media.")
            val body = it.body ?: throw TransientBatchDownloadException("Media host returned an empty response.")
            val expectedLength = body.contentLength()
            if (it.code == 206 && (expectedLength <= 0 ||
                    it.header("Content-Range") != "bytes 0-${expectedLength - 1}/$expectedLength")) {
                throw TransientBatchDownloadException("Media host returned only part of the file.")
            }
            val contentType = body.contentType()
            if (contentType?.type == "text" || contentType?.subtype == "json") {
                throw IOException("Media host returned text instead of a playable file.")
            }
            var downloaded = 0L
            onBytes(downloaded, expectedLength)
            body.byteStream().use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkActive()
                        val count = try {
                            input.read(buffer)
                        } catch (error: IOException) {
                            checkActive()
                            throw TransientBatchDownloadException("Media stream was interrupted.", error)
                        }
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        onBytes(downloaded, expectedLength)
                    }
                    if (downloaded <= 0L || (expectedLength > 0L && downloaded != expectedLength)) {
                        throw TransientBatchDownloadException("Media transfer ended before all bytes arrived.")
                    }
                    output.fd.sync()
                }
            }
            checkActive()
        }
        completed = true
    } finally {
        if (!completed) target.delete()
    }
}
