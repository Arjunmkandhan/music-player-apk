package com.example.musicplayer.download

// Context: Samples one stream's byte counts on a monotonic clock for cards and notifications.

import java.util.Locale
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal data class TransferStats(val bytes: Long, val total: Long, val bytesPerSecond: Long) {
    val percent: Int?
        get() = if (total > 0) (bytes.toDouble() / total * 100).toInt().coerceIn(0, 100) else null

    val etaSeconds: Long?
        get() = if (bytesPerSecond > 0 && total > bytes) (total - bytes - 1) / bytesPerSecond + 1 else null

    fun details(): String = buildString {
        append(transferSize(bytes))
        if (total > 0) append(" / ${transferSize(total)}")
        if (bytesPerSecond > 0) append(" · ${transferSize(bytesPerSecond)}/s")
        etaSeconds?.let { seconds ->
            val time = when {
                seconds >= 3600 -> "${seconds / 3600}h ${seconds / 60 % 60}m"
                seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
                else -> "${seconds}s"
            }
            append(" · ~$time left")
        }
    }
}

internal fun transferSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1_048_576 -> String.format(Locale.ROOT, "%.1f KiB", bytes / 1024.0)
    bytes < 1_073_741_824 -> String.format(Locale.ROOT, "%.1f MiB", bytes / 1_048_576.0)
    else -> String.format(Locale.ROOT, "%.2f GiB", bytes / 1_073_741_824.0)
}

internal class TransferMeter {
    private var lastMs = 0L
    private var lastBytes = -1L
    private var speed = 0L

    fun sample(bytes: Long, total: Long, nowMs: Long): TransferStats? {
        val elapsed = nowMs - lastMs
        if (lastBytes < 0 || bytes == 0L || bytes < lastBytes) {
            speed = 0L
        } else if (elapsed >= 500L) {
            val rate = ((bytes - lastBytes) * 1000.0 / elapsed).toLong()
            speed = if (speed == 0L) rate else (speed * 0.65 + rate * 0.35).toLong()
        } else if (total <= 0 || bytes != total) {
            return null
        }
        lastMs = nowMs
        lastBytes = bytes
        return TransferStats(bytes, total, speed)
    }
}

// Only the latest sample matters if a WorkManager write is slow. Join before the
// next phase so a delayed update can never overwrite processing or completion.
internal suspend fun withTransferProgress(
    report: suspend (TransferStats) -> Unit,
    transfer: suspend (update: (Long, Long) -> Unit) -> Unit,
) = coroutineScope {
    val updates = Channel<TransferStats>(Channel.CONFLATED)
    val meter = TransferMeter()
    launch { for (sample in updates) report(sample) }
    try {
        transfer { bytes, total ->
            meter.sample(bytes, total, System.nanoTime() / 1_000_000L)?.let { updates.trySend(it) }
        }
    } finally {
        updates.close()
    }
}
