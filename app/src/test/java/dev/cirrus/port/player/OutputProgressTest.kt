package dev.cirrus.port.player

import org.junit.Assert.*
import org.junit.Test

class OutputProgressTest {
    @Test fun starvationDoesNotSkipTheSilentIntervalOrResetTwice() {
        val probe = OutputProgress()
        probe.lastPcmMs = 950
        assertFalse(probe.stalled(1000, 9000, 60000))
        assertFalse(probe.stalled(3000, 11000, 60000))
        assertTrue(probe.stalled(4000, 12000, 60000))
        assertEquals(9000L, probe.resumeAtMs)
        probe.reset() // Reprepare and discontinuity callbacks
        probe.lastPcmMs = 4500
        assertFalse(probe.stalled(5000, 13000, 60000))
        assertFalse(probe.stalled(9000, 17000, 60000))
        probe.reset(newItem = true)
        assertFalse(probe.stalled(9100, 100, 60000))
        assertTrue(probe.stalled(12300, 3300, 60000))
    }

    @Test fun frozenAndRepeatedClocksRecoverWithoutAdvancingPastTheStall() {
        val probe = OutputProgress()
        probe.lastPcmMs = 1100
        for (i in 0..2) assertFalse(probe.stalled(1200L + 750L * i, 107000L, 292000))
        assertTrue(probe.stalled(3450L, 107000L, 292000))
        assertEquals(107000L, probe.resumeAtMs)

        probe.reset(newItem = true)
        val readings = listOf(107000L, 108000L, 109000L, 107000L, 108000L, 107000L, 107000L)
        for ((i, pos) in readings.withIndex()) {
            probe.lastPcmMs = i * 750L
            assertEquals(i == readings.lastIndex, probe.stalled(i * 750L, pos, 292000))
        }
        assertEquals(107000L, probe.resumeAtMs)
    }

    @Test fun quietFramesPauseSeekAndEndOfStreamAreNotOutputFailures() {
        val probe = OutputProgress()
        repeat(60) { i ->
            probe.lastPcmMs = i * 500L // Includes PCM with all samples zero.
            assertFalse(probe.stalled(i * 500L, i * 500L, 60000))
        }
        // Service stops scheduling callbacks while paused.
        probe.reset()
        assertFalse(probe.stalled(38000, 29500, 60000))
        probe.reset()
        assertFalse(probe.stalled(45000, 49000, 60000))
        probe.reset()
        assertFalse(probe.stalled(46000, 55200, 60000))
        assertFalse(probe.stalled(50000, 59100, 60000))
        probe.lastPcmMs = -1L
        assertFalse(probe.stalled(55000, 54000, 60000))
    }
}
