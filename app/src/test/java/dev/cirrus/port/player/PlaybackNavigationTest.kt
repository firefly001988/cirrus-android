package dev.cirrus.port.player

import dev.cirrus.port.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the requirement that "previous" never restarts the current track: it either moves to the
 * previous queue entry or does nothing at all.
 */
class PlaybackNavigationTest {
    @Test fun blockedRowsDoNotShiftTheSelectedSongOrEnterTheQueue() {
        val blocked = Track(5, "Unavailable", copyrightUnavailable = true)
        val normal = Track(9, "Free")
        val vip = Track(10, "Member", fee = 1)
        val rows = listOf(blocked, normal, Track(0, "Invalid"), normal, vip)
        assertEquals(listOf(normal, vip) to 1, PlaybackNavigation.queueStart(rows, 4))
        assertEquals(listOf(normal, vip) to 0, PlaybackNavigation.queueStart(rows, 0))
        assertTrue(PlaybackNavigation.queueStart(listOf(blocked), 0).first.isEmpty())
    }

    @Test fun selectingARepeatedPlaylistResultStartsTheTappedSong() {
        val matches = listOf(31L, 31L, 47L, 55L).map { Track(it, "Song $it") }
        matches.forEachIndexed { index, selected ->
            val (queue, start) = PlaybackNavigation.queueStart(matches, index)
            assertEquals(listOf(31L, 47L, 55L), queue.map { it.id })
            assertEquals(selected.id, queue[start].id)
        }
    }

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
