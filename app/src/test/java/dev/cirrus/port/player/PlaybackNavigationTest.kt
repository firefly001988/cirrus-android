package dev.cirrus.port.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Locks the requirement that "previous" never restarts the current track: it either moves to the
 * previous queue entry or does nothing at all.
 */
class PlaybackNavigationTest {

    @Test
    fun previousNeverTargetsTheCurrentTrack() {
        assertEquals(0, PlaybackNavigation.previousIndex(1))
        assertEquals(3, PlaybackNavigation.previousIndex(4))
        assertNull(PlaybackNavigation.previousIndex(0))
        assertNull(PlaybackNavigation.previousIndex(-1))
    }

    @Test
    fun nextNeverTargetsTheCurrentTrack() {
        assertEquals(1, PlaybackNavigation.nextIndex(0, 5))
        assertEquals(4, PlaybackNavigation.nextIndex(3, 5))
        assertNull(PlaybackNavigation.nextIndex(4, 5))
        assertNull(PlaybackNavigation.nextIndex(0, 0))
    }
}
