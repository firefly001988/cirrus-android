package dev.cirrus.port.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FluentProgressRingTest {
    @Test fun indeterminateRingMatchesWinUiHalfTurnsAndLoopsAtTheSamePosition() {
        assertEquals(2_000, RING_DURATION_MS)
        assertEquals(0f, ringStart(0f), .001f)
        assertEquals(225f, ringStart(.25f), .001f)
        assertEquals(450f, ringStart(.5f), .001f)
        assertEquals(765f, ringStart(.75f), .001f)
        assertEquals(1080f, ringStart(1f), .001f)
        assertEquals(ringStart(0f), ringStart(1f) % 360f, .001f)
        assertEquals(ringSweep(0f), ringSweep(1f), .001f)
    }

    @Test fun arcGrowsToASemicircleAndShrinksWithoutReversingItsLeadingEdge() {
        assertEquals(90f, ringSweep(.25f), .001f)
        assertEquals(180f, ringSweep(.5f), .001f)
        var previous = 0f
        for (tick in 0..200) {
            val t = tick / 200f
            val sweep = ringSweep(t)
            assertEquals(sweep, ringSweep(1f - t), .001f)
            assertTrue(sweep > 0f && sweep <= 180f)
            val leading = ringStart(t) + sweep
            assertTrue(leading > previous)
            previous = leading
        }
    }
}
