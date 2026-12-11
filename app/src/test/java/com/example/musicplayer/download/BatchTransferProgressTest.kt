package com.example.musicplayer.download

// Context: Verifies per-item transfer snapshots and reporting for known and unknown lengths.

import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchTransferProgressTest {
    @Test
    fun keepsConcurrentItemsAndAttemptsIndependent() {
        val first = BatchTransferProgress(1, BatchTransferPhase.FILE, 2, 10)
        val second = BatchTransferProgress(2, BatchTransferPhase.AUDIO, 30, -1)
        val active = mutableMapOf(12L to first, 50L to second)
        assertEquals(active, active.encodeTransfers().decodeTransfers())
        assertEquals(0.2f, first.fraction ?: -1f, 0.001f)
        assertNull(second.fraction)

        active.remove(12L)
        assertEquals(mapOf(50L to second), active.encodeTransfers().decodeTransfers())
    }

    @Test
    fun reportsCumulativeBytesWhileStreamingWithOrWithoutContentLength() = runBlocking {
        val bytes = ByteArray(180_000) { 1 }
        for (expectedLength in listOf(bytes.size.toLong(), -1L)) {
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body(object : ResponseBody() {
                        private val buffer = Buffer().write(bytes)
                        override fun contentType() = null
                        override fun contentLength() = expectedLength
                        override fun source() = buffer
                    }).build()
            }.build()
            val target = Files.createTempFile("batch-transfer", ".part").toFile()
            try {
                val updates = mutableListOf<Pair<Long, Long>>()
                downloadBatchMedia(
                    client, "https://example.com/audio", target,
                    onBytes = { written, total -> updates += written to total },
                    checkActive = {},
                )
                assertEquals(0L to expectedLength, updates.first())
                assertTrue(updates.any { it.first in 1 until bytes.size.toLong() })
                assertEquals(bytes.size.toLong() to expectedLength, updates.last())
                assertEquals(bytes.size.toLong(), target.length())
            } finally {
                target.delete()
            }
        }
    }
}
