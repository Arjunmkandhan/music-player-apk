package com.example.musicplayer.download

// Context: Carries current per-item transfer progress between WorkManager and the playlist UI.

internal enum class BatchTransferPhase { PREPARING, FILE, VIDEO, AUDIO, PROCESSING }

internal data class BatchTransferProgress(
    val attempt: Int,
    val phase: BatchTransferPhase,
    val bytes: Long = 0,
    val totalBytes: Long = 0,
    val bytesPerSecond: Long = 0,
) {
    val fraction: Float?
        get() = totalBytes.takeIf { it > 0 }?.let { (bytes.toDouble() / it).coerceIn(0.0, 1.0).toFloat() }
}

internal const val KEY_BATCH_TRANSFERS = "batch_transfers"

// Negative marker cannot be a Room item ID. Older in-flight snapshots have five fields.
private const val WITH_SPEED = -1L

internal fun Map<Long, BatchTransferProgress>.encodeTransfers(): LongArray =
    (listOf(WITH_SPEED) + flatMap { (itemId, progress) ->
        listOf(itemId, progress.attempt.toLong(), progress.phase.ordinal.toLong(),
            progress.bytes, progress.totalBytes, progress.bytesPerSecond)
    }).toLongArray()

internal fun LongArray.decodeTransfers(): Map<Long, BatchTransferProgress> {
    val withSpeed = firstOrNull() == WITH_SPEED
    val width = if (withSpeed) 6 else 5
    return drop(if (withSpeed) 1 else 0).chunked(width).mapNotNull { fields ->
        if (fields.size != width) return@mapNotNull null
        val phase = BatchTransferPhase.entries.getOrNull(fields[2].toInt()) ?: return@mapNotNull null
        fields[0] to BatchTransferProgress(fields[1].toInt(), phase, fields[3], fields[4], fields.getOrNull(5) ?: 0)
    }.toMap()
}
