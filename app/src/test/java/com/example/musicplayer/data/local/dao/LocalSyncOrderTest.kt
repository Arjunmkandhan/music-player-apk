package com.example.musicplayer.data.local.dao

// Context: Tests deterministic folder reconciliation with manual overrides.

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalSyncOrderTest {
    @Test
    fun newTracksAppendWithoutResortingSurvivors() {
        assertEquals(listOf(3L, 1L, 2L, 4L), reconcileLocalSyncOrder(listOf(3L, 1L), listOf(1L, 2L, 3L, 2L, 4L), emptyList(), emptySet()))
    }

    @Test
    fun exclusionsWinAndManualAdditionsSurviveFolderRemoval() {
        assertEquals(listOf(8L, 3L), reconcileLocalSyncOrder(listOf(1L, 8L, 2L), listOf(1L, 3L), listOf(8L, 1L), setOf(1L)))
        assertEquals(listOf(8L), reconcileLocalSyncOrder(listOf(8L, 3L), emptyList(), listOf(8L), emptySet()))
    }

    @Test
    fun explicitlyRestoredTrackCanReturn() {
        assertEquals(listOf(2L, 1L), reconcileLocalSyncOrder(listOf(2L), listOf(1L, 2L), emptyList(), emptySet()))
    }
}
