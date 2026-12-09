package com.example.musicplayer.download

// Context: Derives aggregate job completion from item outcomes.

import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobStatus

/**
 * A batch with playable successes and failed/manual items is partial success, not total failure.
 * FAILED is reserved for a batch where no item succeeded and at least one item failed.
 */
internal fun resolveBatchJobFinalStatus(items: List<BatchJobItemEntity>): BatchJobStatus {
    val succeededCount = items.count { it.status == BatchJobItemStatus.SUCCEEDED }
    val failedCount = items.count {
        it.status == BatchJobItemStatus.FAILED || it.status == BatchJobItemStatus.CANCELLED
    }
    val awaitingSelectionCount = items.count {
        it.status == BatchJobItemStatus.AWAITING_SELECTION
    }

    return when {
        succeededCount == 0 && failedCount > 0 ->
            BatchJobStatus.FAILED
        failedCount > 0 || awaitingSelectionCount > 0 ->
            BatchJobStatus.COMPLETED_WITH_ERRORS
        else -> BatchJobStatus.COMPLETED
    }
}
