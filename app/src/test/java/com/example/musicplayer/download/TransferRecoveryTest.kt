package com.example.musicplayer.download

// Context: Exercises validated range recovery, restarts and cleanup without accessing providers.

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransferRecoveryTest {
    @get:Rule val files = TemporaryFolder()
    private val requests = mutableListOf<Request>()

    private fun client(
        firstTag: String = "\"v1\"",
        secondTag: String = firstTag,
        range: String = "bytes 3-5/6",
        status: Int = 206,
    ) = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        requests += request
        val first = requests.size == 1
        val bytes = when {
            first -> "abc"
            status == 200 -> "uvwxyz"
            else -> "def"
        }
        Response.Builder().protocol(Protocol.HTTP_1_1).request(request)
            .code(if (first) 200 else status).message("Fixture")
            .header("ETag", if (first) firstTag else secondTag)
            .apply { if (!first && status == 206) header("Content-Range", range) }
            .body(object : ResponseBody() {
                private val data = Buffer().writeUtf8(bytes)
                override fun contentType() = null
                override fun contentLength() = if (first) 6L else bytes.length.toLong()
                override fun source() = data
            }).build()
    }.build()

    private fun transfer(client: OkHttpClient): String {
        val target = files.newFile()
        try {
            runBlocking { downloadBatchMedia(client, "https://example.test/track", target) {} }
            return target.readText()
        } catch (error: IOException) {
            assertFalse(target.exists())
            throw error
        }
    }

    @Test fun resumesOnlyMissingBytes() {
        assertEquals("abcdef", transfer(client()))
        assertEquals(2, requests.size)
        assertEquals("bytes=3-", requests.last().header("Range"))
        assertEquals("\"v1\"", requests.last().header("If-Range"))
    }

    @Test fun ignoredRangeReplacesInsteadOfAppending() {
        assertEquals("uvwxyz", transfer(client(status = 200, secondTag = "\"v2\"")))
    }

    @Test fun rejectsChangedEntityAndIncorrectOffset() {
        assertThrows(IOException::class.java) { transfer(client(secondTag = "\"v2\"")) }
        assertEquals(2, requests.size)
        requests.clear()
        assertThrows(IOException::class.java) { transfer(client(range = "bytes 2-4/6")) }
        assertEquals(2, requests.size)
    }

    @Test fun weakValidatorDoesNotAllowAppend() {
        assertThrows(IOException::class.java) { transfer(client(firstTag = "W/\"v1\"")) }
        assertEquals(1, requests.size)
    }

    @Test fun noMoreRequestsAfterRateLimit() {
        assertThrows(RateLimitedDownloadException::class.java) { transfer(client(status = 429)) }
        assertEquals(2, requests.size)
    }

    @Test fun blocksHtmlAndPlaylistsEvenWhenHttpSucceeds() {
        for (type in listOf("text/html", "application/vnd.apple.mpegurl", "application/dash+xml")) {
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().protocol(Protocol.HTTP_1_1).request(chain.request())
                    .code(200).message("OK").body("response".toResponseBody(type.toMediaType())).build()
            }.build()
            assertThrows(IOException::class.java) { transfer(client) }
        }
    }

    @Test fun stoppingTheJobCancelsAnInFlightRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val target = files.newFile()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.complete(Unit)
            val deadline = System.nanoTime() + 5_000_000_000L
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
            throw IOException("stopped")
        }.build()
        val job = launch(Dispatchers.IO) {
            downloadBatchMedia(client, "https://example.test/blocked", target) {}
        }
        withTimeout(3000) {
            started.await()
            job.cancelAndJoin()
        }
        assertFalse(target.exists())
    }
}
