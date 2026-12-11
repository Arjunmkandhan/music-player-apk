package com.example.musicplayer.download

// Context: Reproduces rejected and incomplete batch transfers with deterministic HTTP responses.

import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BatchDownloadPolicyTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun rejectedUrlGetsOneFreshExtractionAndOnlyPublishesCompleteBytes() {
        val target = files.newFile("staged")
        val bytes = byteArrayOf(1, 2, 3, 4)
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            requests += path
            val status = if (path == "/stale") 403 else 200
            response(chain, status, bytes.toResponseBody("audio/mp4".toMediaType()))
        }.build()
        var resolutions = 0

        runBlocking {
            transferBatchStream(
                resolve = { option(if (++resolutions == 1) "stale" else "fresh") },
                transfer = { downloadBatchMedia(client, it.streamUrl, target) {} },
            )
        }

        assertEquals(2, resolutions)
        assertEquals(listOf("/stale", "/fresh"), requests)
        assertArrayEquals(bytes, target.readBytes())
    }

    @Test
    fun identicalRefreshedUrlIsNotRequestedTwice() {
        var resolutions = 0
        var transfers = 0
        val rejection = assertThrows(BatchMediaUrlRejected::class.java) {
            runBlocking {
                transferBatchStream(
                    resolve = { resolutions++; option("same") },
                    transfer = { transfers++; throw BatchMediaUrlRejected(403) },
                )
            }
        }
        assertEquals(403, rejection.statusCode)
        assertEquals(2, resolutions)
        assertEquals(1, transfers)
    }

    @Test
    fun cooldownIsPassedToTheWorkerWithoutAnotherExtraction() {
        val target = files.newFile("rate-limited")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain, 429, "".toResponseBody()).newBuilder().header("Retry-After", "75").build()
        }.build()
        var resolutions = 0
        val limited = assertThrows(RateLimitedDownloadException::class.java) {
            runBlocking {
                transferBatchStream(
                    resolve = { resolutions++; option("limited") },
                    transfer = { downloadBatchMedia(client, it.streamUrl, target) {} },
                )
            }
        }
        assertEquals(75_000L, limited.retryAfterMs)
        assertEquals(1, resolutions)
        assertFalse(target.exists())
    }

    @Test
    fun interruptedAndCancelledTransfersRemoveTheStagingFile() {
        val short = files.newFile("short")
        val cancelled = files.newFile("cancelled")
        val shortResponse = OkHttpClient.Builder().addInterceptor { chain ->
            val body = object : ResponseBody() {
                override fun contentType(): MediaType? = null
                override fun contentLength() = 10L
                override fun source() = Buffer().writeByte(1)
            }
            response(chain, 200, body)
        }.build()
        val completeResponse = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain, 200, byteArrayOf(1, 2, 3).toResponseBody())
        }.build()
        assertThrows(TransientBatchDownloadException::class.java) {
            runBlocking { downloadBatchMedia(shortResponse, option("short").streamUrl, short) {} }
        }
        var checks = 0
        assertThrows(CancellationException::class.java) {
            runBlocking {
                downloadBatchMedia(completeResponse, option("cancelled").streamUrl, cancelled) {
                    if (++checks == 3) throw CancellationException()
                }
            }
        }
        assertFalse(short.exists())
        assertFalse(cancelled.exists())
    }

    @Test
    fun rejectsPartialContentEvenWhenResponseLengthMatches() {
        val target = files.newFile("partial")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain, 206, byteArrayOf(1, 2).toResponseBody())
                .newBuilder().header("Content-Range", "bytes 0-1/10").build()
        }.build()
        assertThrows(TransientBatchDownloadException::class.java) {
            runBlocking { downloadBatchMedia(client, option("partial").streamUrl, target) {} }
        }
        assertFalse(target.exists())
    }

    @Test
    fun keepsRequestedAudioAndChoosesCompatibleVideoResolution() {
        val preferredAudio = option("m4a")
        val fasterAudio = option("opus", extension = "opus", bitrate = 160)
        val unsupportedAudio = option("unknown", extension = "bin", bitrate = 300)
        val muxed = option("muxed", kind = StreamKind.MUXED_VIDEO, height = "720p", extension = "mp4")
        val adaptive = option("adaptive", kind = StreamKind.VIDEO_ONLY, height = "1080p60", extension = "mp4", pairedAudio = preferredAudio.streamUrl)
        val webm = option("webm", kind = StreamKind.MUXED_VIDEO, height = "2160p", extension = "webm")
        val streams = listOf(preferredAudio, fasterAudio, unsupportedAudio, muxed, adaptive, webm)
        assertEquals(preferredAudio, selectBatchStream(streams, "m4a"))
        assertEquals(fasterAudio, selectBatchStream(streams, "opus"))
        assertEquals(fasterAudio, selectBatchStream(streams, "audio_best"))
        assertEquals(adaptive, selectBatchStream(streams, "mp4"))
        assertEquals(muxed, selectBatchStream(streams, "video_720p"))
        assertNull(selectBatchStream(listOf(webm), "mp4"))
    }

    private fun response(chain: okhttp3.Interceptor.Chain, code: Int, body: ResponseBody): Response =
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code)
            .message("Fixture response").body(body).build()

    private fun option(
        name: String,
        kind: StreamKind = StreamKind.AUDIO_ONLY,
        height: String? = null,
        extension: String = "m4a",
        bitrate: Int = 128,
        pairedAudio: String? = null,
    ) = YouTubeStreamOption(name, kind, name, height, bitrate, extension, 0L, "https://example.test/$name", pairedAudio)
}
