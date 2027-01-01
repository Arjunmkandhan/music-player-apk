package com.example.musicplayer.download

// Context: Simulates slow and fast audio, malformed range responses and delayed UI updates.

import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioTransferSpeedTest {
    @get:Rule val files = TemporaryFolder()
    private val data = ByteArray(4 * 1024 * 1024) { (it % 251).toByte() }
    private val offsets = CopyOnWriteArrayList<Int>()
    private var cooldown = 0L

    private fun runTransfer(
        slow: Boolean = true,
        unmetered: Boolean = true,
        tag: String = "\"original\"",
        ranges: Boolean = true,
        mode: String = "valid",
    ): Long = runBlocking(Dispatchers.IO) {
        val clock = AtomicLong()
        val target = files.newFile()
        val responded = CompletableDeferred<Unit>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val offset = request.header("Range")?.substringAfter('=')?.substringBefore('-')?.toInt()
            val response = Response.Builder().protocol(Protocol.HTTP_1_1).request(request)
                .header("ETag", tag).message("fixture")
            if (ranges) response.header("Accept-Ranges", "bytes")
            if (offset == null) {
                response.code(200).body(data.toResponseBody()).build()
            } else {
                offsets.add(offset)
                assertEquals(tag, request.header("If-Range"))
                val suffix = data.copyOfRange(offset, data.size)
                if (mode != "valid") suffix.fill(0)
                response.code(206).header("Content-Range", "bytes $offset-${data.lastIndex}/${data.size}")
                when (mode) {
                    "late" -> {
                        responded.complete(Unit)
                        val deadline = System.nanoTime() + 5_000_000_000L
                        while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
                        assertTrue(chain.call().isCanceled())
                        throw java.io.IOException("Cancelled")
                    }
                    "changed" -> response.header("ETag", "\"changed\"")
                    "wrong offset" -> response.header("Content-Range", "bytes 0-${suffix.lastIndex}/${data.size}")
                    "ignored" -> response.code(200)
                    "rate limited" -> response.code(429).header("Retry-After", "75")
                    "text" -> response.header("Content-Type", "text/html")
                }
                responded.complete(Unit)
                response.body(suffix.toResponseBody()).build()
            }
        }.build()
        var previous = 0L
        var largestStep = 0L
        downloadBatchMedia(
            client, "https://example.test/file", target,
            acceleration = AudioAcceleration({ unmetered }, { cooldown = it }, clock::get),
            onBytes = { n, _ ->
                assertTrue(n >= previous)
                largestStep = maxOf(largestStep, n - previous)
                previous = n
                clock.set(if (slow) n / 512 else n / 65536)
                if (slow && unmetered && ranges && tag.startsWith('"') && n == 1_048_576L) {
                    withTimeout(3000) { responded.await() }
                }
                if (responded.isCompleted && n in 1_048_576L..3_145_728L) kotlinx.coroutines.delay(2)
            },
            checkActive = {},
        )
        assertArrayEquals(data, target.readBytes())
        assertEquals(data.size.toLong(), previous)
        largestStep
    }

    @Test fun slowUnmeteredAudioUsesOneVerifiedSuffix() {
        assertTrue(runTransfer() > 1024 * 1024)
        assertEquals(1, offsets.size)
    }

    @Test fun fastMeteredUnsupportedAndWeaklyIdentifiedFilesStaySingleRequest() {
        runTransfer(slow = false)
        runTransfer(unmetered = false)
        runTransfer(ranges = false)
        runTransfer(tag = "W/\"v1\"")
        assertTrue(offsets.isEmpty())
    }

    @Test fun unusableOrRejectedSecondResponseCannotChangeTheSong() {
        for (mode in listOf("changed", "wrong offset", "ignored", "rate limited", "text", "corrupt", "late")) {
            assertTrue(runTransfer(mode = mode) <= 65536)
        }
        assertEquals(7, offsets.size)
        assertEquals(75_000L, cooldown)
    }

    @Test fun transferDoesNotWaitForNotificationBeforeReadingBytes() = runBlocking(Dispatchers.IO) {
        val uiStarted = CompletableDeferred<Unit>()
        val bodyFinished = CompletableDeferred<Unit>()
        val seen = mutableListOf<Long>()
        withTimeout(3000) {
            withTransferProgress(
                report = {
                    seen.add(it.bytes)
                    uiStarted.complete(Unit)
                    bodyFinished.await()
                },
            ) { update ->
                update(0, 10)
                uiStarted.await()
                update(10, 10)
                bodyFinished.complete(Unit)
            }
        }
        assertEquals(listOf(0L, 10L), seen)
    }

    @Test fun directoryCleanupIsBoundedAndEventuallyRunsAgain() {
        val dir = files.newFolder()
        val hour = 3_600_000L
        val now = hour * 24 * 15
        DownloadFilePublisher.cleanupAbandonedTemporaryFiles(dir, now)
        val abandoned = File(dir, ".musicplayer-test.part").apply { writeText("old"); setLastModified(1) }
        DownloadFilePublisher.cleanupAbandonedTemporaryFiles(dir, now + 1)
        assertTrue(abandoned.exists())
        DownloadFilePublisher.cleanupAbandonedTemporaryFiles(dir, now + hour)
        assertFalse(abandoned.exists())
    }
}
