package com.example.musicplayer.download

// Context: Transfers batch media into staging files and classifies HTTP failures.

import com.example.musicplayer.data.youtube.OkHttpDownloader
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Request

internal class TransientBatchDownloadException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

internal class RateLimitedDownloadException(
    message: String,
    val retryAfterMs: Long? = null,
    val alreadyPaused: Boolean = false,
) : IOException(message)

// Bound open media responses across jobs, including single downloads. Extraction has its own gate.
private val mediaSlots = Semaphore(5)

private data class ResumePoint(val offset: Long, val total: Long, val tag: String)

/** Both workers supply a private staging file. Only a validated, complete response can leave it behind. */
internal suspend fun downloadBatchMedia(
    client: Call.Factory,
    url: String,
    target: File,
    acceleration: AudioAcceleration? = null,
    onBytes: suspend (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    checkActive: () -> Unit,
) {
    var completed = false
    try {
        mediaSlots.withPermit {
            val resume = transferOnce(client, url, target, null, onBytes, checkActive, acceleration)
            if (resume != null) transferOnce(client, url, target, resume, onBytes, checkActive)
            checkActive()
            completed = true
        }
    } finally {
        if (!completed) target.delete()
    }
}

private suspend fun transferOnce(
    client: Call.Factory,
    url: String,
    target: File,
    resume: ResumePoint?,
    onBytes: suspend (Long, Long) -> Unit,
    checkActive: () -> Unit,
    acceleration: AudioAcceleration? = null,
): ResumePoint? = coroutineScope {
    checkActive()
    val request = Request.Builder().url(url)
        .header("User-Agent", OkHttpDownloader.DESKTOP_USER_AGENT)
        .header("Accept-Encoding", "identity")
        .apply {
            if (resume != null) {
                header("Range", "bytes=${resume.offset}-")
                header("If-Range", resume.tag)
            }
        }.build()
    val call = client.newCall(request)
    var tail: AudioTail? = null
    // Wake blocked socket reads when WorkManager stops the parent coroutine.
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            if (!this@coroutineScope.isActive) call.cancel()
        }
    }
    try {
        val response = try {
            call.execute()
        } catch (error: IOException) {
            this@coroutineScope.ensureActive()
            checkActive()
            throw TransientBatchDownloadException("Media request failed.", error)
        }
        response.use {
            when (it.code) {
                403, 410 -> throw BatchMediaUrlRejected(it.code)
                408, in 500..599 -> throw TransientBatchDownloadException("HTTP ${it.code} while downloading media.")
                429 -> throw RateLimitedDownloadException(
                    "HTTP 429 from media host.", RetryAfterParser.parseMillis(it.header("Retry-After")),
                )
                416 -> throw TransientBatchDownloadException("Media host rejected the requested byte range.")
                200, 206 -> Unit
                else -> throw IOException("HTTP ${it.code} while downloading media.")
            }
            val body = it.body ?: throw TransientBatchDownloadException("Media host returned an empty response.")
            if (!it.hasMediaContentType()) {
                throw IOException("Media host did not return a direct media file.")
            }
            if (it.code == 200 && it.header("Content-Range") != null) {
                throw TransientBatchDownloadException("Unexpected byte range on a full response.")
            }
            if (!it.header("Content-Encoding", "identity").equals("identity", ignoreCase = true)) {
                throw IOException("Unsupported media content encoding.")
            }
            val length = body.contentLength()
            val tag = it.header("ETag")
            // A full 200 in response to If-Range means replace, never append.
            val append = resume?.takeIf { response.code == 206 }
            val start = append?.offset ?: 0L
            val total = append?.total ?: length
            if (it.code == 206 && (total <= start ||
                    it.header("Content-Range") != "bytes $start-${total - 1}/$total" ||
                    (length >= 0 && length != total - start) ||
                    (append != null && (tag != append.tag || target.length() != start)))) {
                throw TransientBatchDownloadException("Media host returned an inconsistent byte range.")
            }
            val canResume = resume == null && total > 0 && tag != null &&
                tag.length >= 2 && tag.startsWith('"') && tag.endsWith('"')
            var candidate = acceleration?.takeIf { _ ->
                canResume && response.code == 200 && total in 2_097_152L..33_554_432L &&
                    response.header("Accept-Ranges").equals("bytes", ignoreCase = true)
            }
            val started = candidate?.nowMs?.invoke() ?: 0L
            var downloaded = start
            if (start == 0L) onBytes(0L, total)
            val input = body.byteStream()
            FileOutputStream(target, append != null).use { file ->
                val output = BufferedOutputStream(file, 128 * 1024)
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    checkActive()
                    val count = try {
                        input.read(buffer)
                    } catch (error: IOException) {
                        this@coroutineScope.ensureActive()
                        checkActive()
                        if (canResume && downloaded in 1 until total) {
                            output.flush()
                            return@coroutineScope ResumePoint(downloaded, total, requireNotNull(tag))
                        }
                        throw TransientBatchDownloadException("Media stream was interrupted.", error)
                    }
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    downloaded += count
                    candidate?.let { policy ->
                        val elapsed = policy.nowMs() - started
                        if (elapsed >= 750L) {
                            candidate = null
                            tail = AudioTail.start(
                                this@coroutineScope, policy, mediaSlots, client, response.request,
                                requireNotNull(tag), total, downloaded, elapsed,
                            )
                        }
                    }
                    val extra = tail
                    if (extra != null && downloaded > extra.offset) {
                        val suffix = extra.ready(buffer, count, downloaded)
                        extra.stop()
                        tail = null
                        if (suffix != null && downloaded < total) {
                            checkActive()
                            val skip = (downloaded - extra.offset).toInt()
                            output.write(suffix, skip, suffix.size - skip)
                            downloaded = total
                            // Avoid draining the unused remainder on HTTP/1 connection close.
                            call.cancel()
                            onBytes(downloaded, total)
                            break
                        }
                    }
                    onBytes(downloaded, total)
                }
                output.flush()
                if (canResume && downloaded in 1 until total) {
                    return@coroutineScope ResumePoint(downloaded, total, requireNotNull(tag))
                }
                if (downloaded <= 0L || (total >= 0L && downloaded != total)) {
                    throw TransientBatchDownloadException("Media transfer ended before all bytes arrived.")
                }
                file.fd.sync()
            }
            null
        }
    } finally {
        tail?.stop()
        watcher.cancel()
    }
}
