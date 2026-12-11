package com.example.musicplayer.download

// Context: Carries current per-item transfer progress between WorkManager and the playlist UI.

internal enum class BatchTransferPhase { PREPARING, FILE, VIDEO, AUDIO, PROCESSING }

internal data class BatchTransferProgress(
    val attempt: Int,
    val phase: BatchTransferPhase,
    val bytes: Long = 0,
    val totalBytes: Long = 0,
) {
    val fraction: Float?
        get() = totalBytes.takeIf { it > 0 }?.let { (bytes.toDouble() / it).coerceIn(0.0, 1.0).toFloat() }
}

internal const val KEY_BATCH_TRANSFERS = "batch_transfers"

internal fun Map<Long, BatchTransferProgress>.encodeTransfers(): LongArray =
    flatMap { (itemId, progress) ->
        listOf(itemId, progress.attempt.toLong(), progress.phase.ordinal.toLong(), progress.bytes, progress.totalBytes)
    }.toLongArray()

internal fun LongArray.decodeTransfers(): Map<Long, BatchTransferProgress> =
    asList().chunked(5).mapNotNull { fields ->
        if (fields.size != 5) return@mapNotNull null
        val phase = BatchTransferPhase.entries.getOrNull(fields[2].toInt()) ?: return@mapNotNull null
        fields[0] to BatchTransferProgress(fields[1].toInt(), phase, fields[3], fields[4])
    }.toMap()
