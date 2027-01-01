package com.example.musicplayer.download

// Context: Verifies time-based progress, rate calculation and safe display for unknown lengths.

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferStatsTest {
    @Test fun throttlesFastStreamsAndUpdatesSlowOnes() {
        val meter = TransferMeter()
        val updates = (0..1024).mapNotNull { meter.sample(it * 65536L, 67108864L, it * 2L) }
        assertEquals(6, updates.size)
        assertEquals(32768000L, updates[1].bytesPerSecond)
        assertEquals(67108864L, updates.last().bytes)
        val slow = TransferMeter()
        slow.sample(0, -1, 0)
        val stats = requireNotNull(slow.sample(99, -1, 1000))
        assertEquals(99L, stats.bytesPerSecond)
        assertNull(stats.etaSeconds)
        assertNull(stats.percent)
        assertTrue(stats.details().contains("99 B/s"))
    }

    @Test fun roundsUpTimeRemainingAndResetsAfterRestart() {
        val meter = TransferMeter()
        meter.sample(0, 3001, 0)
        val update = requireNotNull(meter.sample(1000, 3001, 1000))
        assertEquals(3L, update.etaSeconds)
        assertEquals(33, update.percent)
        assertEquals(0L, meter.sample(0, 3001, 1001)?.bytesPerSecond)
        assertNull(meter.sample(1, 3001, 1002))
    }

    @Test fun legacySnapshotsKeepItemIdentityAndNoSpeed() {
        val legacy = longArrayOf(6, 2, 1, 15, 20)
        assertEquals(0L, legacy.decodeTransfers()[6L]?.bytesPerSecond)
        val current = mapOf(6L to BatchTransferProgress(2, BatchTransferPhase.FILE, 15, 20, 1024))
        assertEquals(current, current.encodeTransfers().decodeTransfers())
    }
}
