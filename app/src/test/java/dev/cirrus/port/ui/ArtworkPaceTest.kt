package dev.cirrus.port.ui

import dev.cirrus.port.PlaylistLibrary
import dev.cirrus.port.data.PlaylistRef
import org.junit.Assert.*
import org.junit.Test

class ArtworkPaceTest {
    @Test fun sidebarLookAheadSkipsHeadingsAndTracksSectionFolding() {
        val library = PlaylistLibrary(
            created = listOf(PlaylistRef(1, "A", "first"), PlaylistRef(2, "B", "second")),
            collected = listOf(PlaylistRef(3, "C", "saved")),
        )
        fun slots(created: Int, saved: Int) = (0..5).map { library.quickCover(it, created, saved) }
        assertEquals(listOf("", "", "first", "second", "", "saved"), slots(3, 1))
        assertEquals(listOf("", "", "first", "", "saved", ""), slots(2, 1))
        assertEquals(listOf("", "", "saved", "", "", ""), slots(0, 1))
        assertTrue(slots(0, 0).all { it.isEmpty() })
    }

    @Test fun normalizedVelocityIsIndependentOfRefreshRateAndScreenSize() {
        for (hz in listOf(60, 90, 120, 144)) {
            val step = 1000f / hz
            for ((screens, expected) in listOf(
                .5f to ArtworkPace.Slow, 2f to ArtworkPace.Cruise,
                5f to ArtworkPace.Fast, 15f to ArtworkPace.Transit,
            )) {
                val speed = ArtworkVelocity()
                repeat(hz) { speed.sample(screens / hz, step, scrolling = true) }
                assertEquals(expected, speed.pace)
                assertEquals(screens, speed.speed, .01f)
                assertEquals(1, speed.direction)
                assertEquals(screens, speed.distanceSinceTurn, .01f)
                speed.sample(-screens / hz, step, scrolling = true)
                assertEquals(-1, speed.direction)
                assertEquals(screens / hz, speed.distanceSinceTurn, .01f)
                assertEquals(expected, speed.pace)
                speed.sample(0f, step, scrolling = false)
                assertEquals(ArtworkPace.Rest, speed.pace)
                assertEquals(0, speed.direction)
            }
        }
    }

    @Test fun speedBandsHaveDifferentEntryAndExitThresholds() {
        val s = ArtworkVelocity()
        fun travel(v: Float) = repeat(35) { s.sample(v / 60, 1000f / 60, true) }
        travel(4f)
        travel(3f)
        assertEquals(ArtworkPace.Fast, s.pace)
        assertEquals(0f, s.horizon(1000, 200f), 0f)
        travel(2f)
        assertEquals(ArtworkPace.Cruise, s.pace)
        travel(3f)
        assertEquals(ArtworkPace.Cruise, s.pace)
        travel(9f)
        travel(6.5f)
        assertEquals(ArtworkPace.Transit, s.pace)
        travel(5f)
        assertEquals(ArtworkPace.Fast, s.pace)
        travel(.5f)
        assertEquals(ArtworkPace.Slow, s.pace)
        travel(1f)
        assertEquals(ArtworkPace.Slow, s.pace)
    }

    @Test fun inertiaReopensAdmissionBeforeTheGestureEnds() {
        val s = ArtworkVelocity()
        s.sample(.24f, 16f, true)
        assertEquals(ArtworkPace.Transit, s.pace)
        s.sample(0f, 16f, true)
        assertEquals(ArtworkPace.Transit, s.pace)
        repeat(6) { s.sample(.008f, 16f, true) }
        assertTrue(s.pace.parallel > 0)
        repeat(8) { s.sample(.008f, 16f, true) }
        assertEquals(ArtworkPace.Slow, s.pace)
        val near = s.horizon(800, 80f)
        assertTrue(near > 0f)
        assertTrue(s.horizon(800, 210f) > near)
        assertTrue(s.horizon(800, 5000f) <= 360f)
        repeat(25) { s.sample(0f, 16f, true) }
        assertEquals(0f, s.horizon(800, 120f), .01f)
    }

    @Test fun slowReadsSelectTheNearestViableRowWithoutOpeningTheWholeList() {
        for (direction in listOf(-1f, 1f)) {
            val speed = ArtworkVelocity()
            speed.sample(.136f * direction, 16f, scrolling = true)
            val reach = speed.horizon(1044, 120f, budget = 2)
            val skip = speed.rowsToSkip(1.21f, 16f, viewport = 1044, gap = 30, stride = 90)
            assertEquals(3, skip)
            assertTrue(30 + skip * 90 < reach)
            assertEquals(0, speed.rowsToSkip(.6f, 16f, 1044, 30, 90))
            // A request too slow even for the entire lead window falls
            // outside the viewport's admission check and cannot be issued.
            assertTrue(30 + speed.rowsToSkip(1.9f, 16f, 1044, 30, 90) * 90 > reach)
        }
    }

    @Test fun twoColdStartsCannotCloseTheRestOfAHealthyFling() {
        val latency = ArtworkLatency()
        repeat(5) { latency.record(8f) }
        latency.record(224f)
        latency.record(245f)
        assertTrue(latency.paintMs < 32f)
        repeat(5) { latency.record(110f) }
        assertTrue(latency.paintMs > 110f)
        latency.frameMs = 1000f / 120f
        assertEquals(110f + 1000f / 120f, latency.paintMs, .1f)
    }

    @Test fun prefetchEstimateAdaptsWithoutMakingOutliersUnbounded() {
        val latency = ArtworkLatency()
        val default = latency.leadMs
        repeat(8) { latency.record(4f) }
        assertTrue(latency.leadMs < default)
        repeat(8) { latency.record(150f) }
        assertTrue(latency.leadMs > default)
        repeat(8) { latency.record(5000f) }
        assertTrue(latency.leadMs <= 240f)
    }
}
