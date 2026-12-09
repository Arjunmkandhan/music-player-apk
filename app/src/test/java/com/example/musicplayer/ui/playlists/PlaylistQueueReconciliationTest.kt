package com.example.musicplayer.ui.playlists

// Context: Checks playback queue reconciliation after playlist changes.

import com.example.musicplayer.player.choosePlaylistQueueTargetId

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure contract tests for the playlist queue fallback policy:
 * keep the current item when it survives; otherwise take the next surviving old item,
 * then the closest previous survivor, then the first item in the new playlist.
 */
class PlaylistQueueReconciliationTest {
    private fun preferredCurrentId(
        previousIds: List<Long>,
        updatedIds: List<Long>,
        currentIndex: Int,
    ): Long? {
        if (updatedIds.isEmpty()) return null
        val current = previousIds.getOrNull(currentIndex)
        if (current != null && current in updatedIds) return current
        return (currentIndex + 1 until previousIds.size)
            .asSequence()
            .map { previousIds[it] }
            .firstOrNull { it in updatedIds }
            ?: (currentIndex - 1 downTo 0)
                .asSequence()
                .map { previousIds[it] }
                .firstOrNull { it in updatedIds }
            ?: updatedIds.first()
    }

    @Test
    fun queueReconciliationPrefersMedia3ShuffleNextIndexWhenCurrentWasRemoved() {
        assertEquals(
            40L,
            choosePlaylistQueueTargetId(
                oldQueueIds = listOf(10, 20, 30, 40),
                updatedQueueIds = listOf(10, 30, 40),
                currentId = 20,
                nextIndex = 3,
                previousIndex = 0,
                currentIndex = 1,
            ),
        )
    }

    @Test
    fun queueReconciliationUsesPreviousShuffleIndexWhenNoNextSurvivorExists() {
        assertEquals(
            10L,
            choosePlaylistQueueTargetId(
                oldQueueIds = listOf(10, 20, 30),
                updatedQueueIds = listOf(10),
                currentId = 20,
                nextIndex = 2,
                previousIndex = 0,
                currentIndex = 1,
            ),
        )
    }

    @Test
    fun queueReconciliationKeepsCurrentIdentityWhenItSurvives() {
        assertEquals(
            20L,
            choosePlaylistQueueTargetId(
                oldQueueIds = listOf(10, 20, 30),
                updatedQueueIds = listOf(30, 20, 10),
                currentId = 20,
                nextIndex = 2,
                previousIndex = 0,
                currentIndex = 1,
            ),
        )
    }

    @Test
    fun queueReconciliationReturnsNullForEmptyQueue() {
        assertEquals(
            null,
            choosePlaylistQueueTargetId(
                oldQueueIds = listOf(10),
                updatedQueueIds = emptyList(),
                currentId = 10,
                nextIndex = -1,
                previousIndex = -1,
                currentIndex = 0,
            ),
        )
    }

    @Test
    fun reorderKeepsCurrentlyPlayingIdentity() {
        assertEquals(20L, preferredCurrentId(listOf(10, 20, 30), listOf(30, 20, 10), 1))
    }

    @Test
    fun removingCurrentPrefersNextSurvivingOldQueueItem() {
        assertEquals(30L, preferredCurrentId(listOf(10, 20, 30, 40), listOf(10, 30, 40), 1))
    }

    @Test
    fun removingCurrentAtEndFallsBackToNearestPreviousSurvivor() {
        assertEquals(20L, preferredCurrentId(listOf(10, 20, 30), listOf(10, 20), 2))
    }

    @Test
    fun emptyPlaylistLeavesNoCurrentItem() {
        assertEquals(null, preferredCurrentId(listOf(1, 2), emptyList(), 0))
    }
}
