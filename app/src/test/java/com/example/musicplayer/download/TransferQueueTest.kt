package com.example.musicplayer.download

// Context: Exercises bounded playlist dispatch and duplicate transfer reuse with deterministic fixtures.

import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferQueueTest {
    @Test fun hundredOccurrencesHaveBoundedWorkersAndSeparateResults() = runBlocking {
        val outputs = TransferOutputs()
        val results = mutableMapOf<Int, File>()
        var active = 0
        var peak = 0
        var transfers = 0
        processQueue((0 until 100).toList(), 3, { false }) { index ->
            active++
            peak = maxOf(active, peak)
            val key = TransferKey("track-${index / 2}", "source-${index / 2}", "m4a")
            results[index] = outputs.getOrPublish(key, { true }) {
                transfers++
                yield()
                File(key.identity)
            }
            active--
        }
        assertEquals(3, peak)
        assertEquals(50, transfers)
        assertEquals(100, results.size)
        results.forEach { (index, file) -> assertEquals("track-${index / 2}", file.name) }
    }

    @Test fun cooldownStopsDispatchingNewItems() = runBlocking {
        val handled = mutableListOf<Int>()
        processQueue((0 until 100).toList(), 5, { handled.size >= 3 }) { handled += it }
        assertEquals(listOf(0, 1, 2), handled)
    }

    @Test fun invalidOutputOrDifferentSelectionIsNotReused() = runBlocking {
        val outputs = TransferOutputs()
        val key = TransferKey("track", "video", "m4a")
        var count = 0
        suspend fun get(k: TransferKey, valid: Boolean = true) =
            outputs.getOrPublish(k, { valid }) { File("output-${++count}") }
        get(key)
        get(key, valid = false)
        get(key.copy(sourceUrl = "other"))
        get(key.copy(format = "mp4"))
        assertEquals(4, count)
    }
}
