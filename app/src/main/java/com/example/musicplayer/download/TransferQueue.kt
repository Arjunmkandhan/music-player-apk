package com.example.musicplayer.download

// Context: Limits playlist work to a fixed pool and shares matching outputs within one worker pass.

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal suspend fun <T> processQueue(
    pending: List<T>,
    limit: Int,
    stopped: () -> Boolean,
    process: suspend (T) -> Unit,
) = coroutineScope {
    val next = AtomicInteger()
    repeat(minOf(pending.size, limit.coerceIn(1, 5))) {
        launch {
            while (!stopped()) {
                val index = next.getAndIncrement()
                if (index >= pending.size) break
                process(pending[index])
            }
        }
    }
}

internal data class TransferKey(val identity: String, val sourceUrl: String, val format: String)

internal class TransferOutputs {
    private class Slot {
        val mutex = Mutex()
        var output: File? = null
    }

    private val slots = ConcurrentHashMap<TransferKey, Slot>()

    // Store a file only after publication. Failed work can be retried by a later occurrence.
    suspend fun getOrPublish(key: TransferKey, valid: (File) -> Boolean, publish: suspend () -> File): File {
        val slot = slots.computeIfAbsent(key) { Slot() }
        return slot.mutex.withLock {
            slot.output?.takeIf(valid) ?: publish().also { slot.output = it }
        }
    }
}
