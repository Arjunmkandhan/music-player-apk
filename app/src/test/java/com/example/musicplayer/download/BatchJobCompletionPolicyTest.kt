package com.example.musicplayer.download

// Context: Checks aggregate completion outcomes from item states.

import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class BatchJobCompletionPolicyTest {
    @Test
    fun partialSuccessWithFailedItemsIsCompletedWithErrors() {
        assertEquals(
            BatchJobStatus.COMPLETED_WITH_ERRORS,
            resolveBatchJobFinalStatus(listOf(item(1, BatchJobItemStatus.SUCCEEDED), item(2, BatchJobItemStatus.FAILED))),
        )
    }

    @Test
    fun allFailedItemsProduceFailedStatus() {
        assertEquals(
            BatchJobStatus.FAILED,
            resolveBatchJobFinalStatus(listOf(item(1, BatchJobItemStatus.FAILED), item(2, BatchJobItemStatus.FAILED))),
        )
    }

    @Test
    fun manualSelectionNeededIsCompletedWithErrorsEvenBeforeAnySuccess() {
        assertEquals(
            BatchJobStatus.COMPLETED_WITH_ERRORS,
            resolveBatchJobFinalStatus(listOf(item(1, BatchJobItemStatus.AWAITING_SELECTION))),
        )
    }

    @Test
    fun partialSuccessWithManualSelectionIsCompletedWithErrors() {
        assertEquals(
            BatchJobStatus.COMPLETED_WITH_ERRORS,
            resolveBatchJobFinalStatus(
                listOf(item(1, BatchJobItemStatus.SUCCEEDED), item(2, BatchJobItemStatus.AWAITING_SELECTION)),
            ),
        )
    }

    @Test
    fun allSuccessfulItemsProduceCompletedStatus() {
        assertEquals(
            BatchJobStatus.COMPLETED,
            resolveBatchJobFinalStatus(listOf(item(1, BatchJobItemStatus.SUCCEEDED))),
        )
    }

    private fun item(id: Long, status: BatchJobItemStatus) = BatchJobItemEntity(
        jobId = "job",
        entryId = id,
        status = status,
        attemptCount = 0,
        lastErrorCode = null,
        lastErrorMessage = null,
        nextRetryAt = null,
        selectedVideoId = null,
        selectedVideoCanonicalUrl = null,
        formatPreference = null,
        outputMediaId = null,
        outputPath = null,
    )
}
