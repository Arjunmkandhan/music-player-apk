package com.example.musicplayer.download

// Context: Uses one spare media slot for a verified suffix of a slow unmetered song.

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

internal class AudioAcceleration(
    val unmetered: () -> Boolean,
    val pauseFor: (Long) -> Unit,
    val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
)

// The original GET stays usable until the entire second response has passed validation.
// Never wait for a slot or for a late second request. At most 2 MiB is held off disk.
internal class AudioTail private constructor(
    val offset: Long,
    private val call: Call,
    private val task: Deferred<ByteArray?>,
) {
    suspend fun ready(buffer: ByteArray, count: Int, downloaded: Long): ByteArray? {
        if (!task.isCompleted || task.isCancelled) return null
        val suffix = task.await() ?: return null
        // Verify the seam too. Some hosts return a matching length with the wrong offset.
        val overlap = (downloaded - offset).toInt()
        if (overlap !in 1..minOf(suffix.size, count)) return null
        for (index in 0 until overlap) {
            if (buffer[count - overlap + index] != suffix[index]) return null
        }
        return suffix
    }

    fun stop() {
        if (!task.isCompleted) {
            task.cancel()
            call.cancel()
        }
    }

    companion object {
        fun start(
            scope: CoroutineScope,
            policy: AudioAcceleration,
            slots: Semaphore,
            client: Call.Factory,
            original: Request,
            tag: String,
            total: Long,
            downloaded: Long,
            elapsedMs: Long,
        ): AudioTail? {
            val remaining = total - downloaded
            if (remaining < 2 * 1024 * 1024 || downloaded <= 0 || elapsedMs <= 0 ||
                remaining.toDouble() * elapsedMs / downloaded < 3500 ||
                slots.availablePermits < 3 || !policy.unmetered()
            ) return null

            // Leave a head start for connection setup. A late suffix is discarded.
            val size = minOf(2 * 1024 * 1024L, remaining * 2 / 5).toInt()
            val offset = total - size
            val request = original.newBuilder()
                .header("Range", "bytes=$offset-")
                .header("If-Range", tag)
                .build()
            val call = client.newCall(request)
            val task = scope.async(Dispatchers.IO) {
                if (!slots.tryAcquire()) return@async null
                try {
                    call.execute().use { response ->
                        if (response.code == 429) {
                            policy.pauseFor(RetryAfterParser.parseMillis(response.header("Retry-After")) ?: 60_000L)
                            return@use null
                        }
                        response.verifiedBytes(request, tag, offset, total, size)
                    }
                } catch (_: IOException) {
                    null
                } finally {
                    slots.release()
                }
            }
            return AudioTail(offset, call, task)
        }

        private fun Response.verifiedBytes(
            expected: Request,
            tag: String,
            start: Long,
            total: Long,
            size: Int,
        ): ByteArray? {
            val payload = body ?: return null
            if (code != 206 || request.url != expected.url || header("ETag") != tag ||
                header("Content-Range") != "bytes $start-${total - 1}/$total" ||
                !header("Content-Encoding", "identity").equals("identity", ignoreCase = true) ||
                payload.contentLength() != size.toLong() || !hasMediaContentType()
            ) return null
            val bytes = ByteArray(size)
            payload.source().readFully(bytes)
            return bytes.takeIf { payload.source().exhausted() }
        }
    }
}

internal fun Response.hasMediaContentType(): Boolean {
    val type = header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        ?: body?.contentType()?.let { "${it.type}/${it.subtype}" } ?: return true
    return !type.startsWith("text/") && type.substringAfter('/') !in
        setOf("json", "xml", "dash+xml", "vnd.apple.mpegurl", "x-mpegurl")
}
