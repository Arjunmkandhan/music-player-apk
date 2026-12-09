package com.example.musicplayer.data.local.dao

// Context: Checks complete unique permutation validation.

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistOrderValidatorTest {
    @Test
    fun acceptsCompletePermutation() {
        assertTrue(isValidPlaylistOrder(listOf(1, 2, 3), listOf(3, 1, 2)))
    }

    @Test
    fun rejectsMissingTrack() {
        assertFalse(isValidPlaylistOrder(listOf(1, 2, 3), listOf(1, 2)))
    }

    @Test
    fun rejectsDuplicateTrack() {
        assertFalse(isValidPlaylistOrder(listOf(1, 2, 3), listOf(1, 1, 3)))
    }

    @Test
    fun rejectsUnknownTrack() {
        assertFalse(isValidPlaylistOrder(listOf(1, 2, 3), listOf(1, 2, 4)))
    }

    @Test
    fun acceptsEmptyPlaylist() {
        assertTrue(isValidPlaylistOrder(emptyList(), emptyList()))
    }
}
