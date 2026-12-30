package dev.cirrus.port.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the continuous white-to-black foreground ramp used by the player queue so the contrast
 * follows the flowing artwork background gradually instead of snapping at a hard threshold.
 */
class ForegroundContrastTest {

    @Test
    fun darkRampIsSmoothAndMonotonic() {
        assertEquals(0f, foregroundDarkness(0.30f), 0.0001f)
        assertEquals(0f, foregroundDarkness(0.50f), 0.0001f)
        assertEquals(1f, foregroundDarkness(0.74f), 0.0001f)
        assertEquals(1f, foregroundDarkness(0.90f), 0.0001f)
        assertEquals(0.5f, foregroundDarkness(0.62f), 0.0001f)
        var prev = -1f
        for (step in 0..100) {
            val lightness = 0.40f + step * 0.004f
            val value = foregroundDarkness(lightness)
            assertTrue(value >= prev)
            assertTrue(value in 0f..1f)
            prev = value
        }
    }
}
