package dev.cirrus.port.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import org.junit.Assert.*
import org.junit.Test

class ConnectedMotionTest {
    @Test fun wholeBarExpandsWhileTheCoverFollowsAnEaseInOutCurve() {
        for (size in listOf(Size(320f, 740f), Size(1280f, 800f), Size(3392f, 2400f))) {
            val bar = Rect(16f, size.height - 76f, size.width - 16f, size.height - 16f)
            val mini = Rect(Offset(22f, size.height - 70f), Size(48f, 48f))
            val side = minOf(size.width, size.height) * .45f
            val expanded = Rect(Offset(size.width * .18f, 110f), Size(side, side))
            assertEquals(bar, playerWindowAt(bar, size, 0f))
            assertEquals(Rect(Offset.Zero, size), playerWindowAt(bar, size, 1f))
            assertEquals(mini, artworkAt(mini, expanded, -1f))
            assertEquals(expanded, artworkAt(mini, expanded, 2f))
            var last = 0f
            for (i in 0..100) {
                val t = i / 100f
                val progress = PlayerOpenEase.transform(t)
                val frame = artworkAt(mini, expanded, progress)
                val reverse = artworkAt(mini, expanded, 1f - PlayerCloseEase.transform(1f - t))
                assertEquals(frame.center.x, reverse.center.x, .01f)
                assertEquals(frame.center.y, reverse.center.y, .01f)
                val crop = playerWindowAt(bar, size, progress)
                assertTrue(crop.left <= frame.left && crop.right >= frame.right)
                assertTrue(crop.top <= frame.top && crop.bottom >= frame.bottom)
                val blend = artworkTintFraction(crop, size)
                assertTrue(blend >= last)
                last = blend
            }
            val delta = expanded.width - mini.width
            assertTrue(artworkAt(mini, expanded, PlayerOpenEase.transform(.25f)).width < mini.width + delta * .25f)
            assertTrue(artworkAt(mini, expanded, PlayerOpenEase.transform(.75f)).width > mini.width + delta * .75f)
        }
    }

    @Test fun movingFrameStartsGentlyAndFinishesFlushWithTheScreen() {
        assertEquals(0f, windowExpansion(0f), .0001f)
        assertEquals(1f, windowExpansion(1f), .0001f)
        assertTrue("Avoid a sudden launch", windowExpansion(PlayerOpenEase.transform(.05f)) < .01f)
        assertTrue("Decelerate at the far edge", windowExpansion(PlayerOpenEase.transform(.95f)) > .99f)
        assertEquals(8f, revealRadiusDp(0f), .001f)
        assertEquals(20f, revealRadiusDp(.5f), .001f)
        assertEquals(0f, revealRadiusDp(1f), .001f)
        assertEquals(0f, miniHandoff(0f), .001f)
        assertEquals(0f, miniHandoff(.0064f), .001f)
        assertEquals(.5f, miniHandoff(.1764f), .001f)
        assertEquals(1f, miniHandoff(.5776f), .001f)
        assertTrue(miniHandoff(.3481f) in .70f..0.95f)
        assertTrue(miniHandoff(.0625f) in .05f..0.30f)
        for (i in 0..100) {
            val t = i / 100f
            assertEquals(1f, smoothReveal(t) + smoothReveal(1f - t), .0001f)
            assertTrue(revealRadiusDp(windowExpansion(t)) in 0f..21f)
        }
    }

    @Test fun systemCornersGuideTheMovingFrameButNeverClipFullscreen() {
        val screen = PlayerCorners(88f, 90f, 52f, 0f)
        assertEquals(screen, resolvePlayerCorners(screen, 16f, false))
        assertEquals(PlayerCorners.uniform(16f), resolvePlayerCorners(null, 16f, false))
        assertEquals(PlayerCorners.uniform(16f), resolvePlayerCorners(PlayerCorners.Square, 16f, false))
        assertEquals(PlayerCorners.Square, resolvePlayerCorners(null, 16f, true))
        assertEquals(PlayerCorners.uniform(16f), revealCorners(0f, 2f, screen))
        val moving = revealCorners(.8f, 2f, screen)
        assertTrue(moving.topRight > moving.topLeft)
        assertTrue(moving.topLeft > moving.bottomRight && moving.bottomRight > moving.bottomLeft)
        for (target in listOf(screen, PlayerCorners.uniform(16f), PlayerCorners.uniform(600f), PlayerCorners.Square)) {
            val almost = revealCorners(.9999f, 2f, target)
            assertEquals(0f, almost.topLeft, .05f)
            assertEquals(0f, almost.bottomRight, .05f)
            assertEquals(PlayerCorners.Square, revealCorners(1f, 2f, target))
            assertEquals(PlayerCorners.Square, revealCorners(1.1f, 2f, target))
        }
        assertEquals(PlayerCorners(40f, 40f, 40f, 0f), screen.fit(Size(80f, 200f)))
        for (index in 0..100) {
            val t = index / 100f
            val dockAlpha = 1f - miniHandoff(t)
            assertTrue(dockAlpha in 0f..1f)
            if (index > 0) assertTrue(dockAlpha <= 1f - miniHandoff((index - 1) / 100f))
        }
    }

    @Test fun tintUsesAreaRatherThanTheClock() {
        val size = Size(100f, 200f)
        fun tint(f: Float) = artworkTintFraction(Rect(0f, 0f, 100f, 200f * f), size)
        assertEquals(0f, tint(.49f), .0001f)
        assertEquals(0f, tint(.5f), .0001f)
        assertEquals(.0490381f, tint(.625f), .0001f)
        assertEquals(.2071068f, tint(.75f), .0001f)
        assertEquals(.5f, tint(.875f), .0001f)
        assertTrue(tint(.9f) < 1f)
        assertEquals(1f, tint(1f), .0001f)
    }

    @Test fun brightPageToDarkArtworkUsesTheWholeSecondHalfOfCoverage() {
        val screen = Size(1200f, 800f)
        for (width in listOf(320f, 800f, 1150f)) {
            val bar = Rect(24f, 724f, 24f + width, 784f)
            fun tintAt(ms: Float): Float {
                val progress = PlayerOpenEase.transform(ms / CONNECTED_PLAYER_MS)
                return artworkTintFraction(playerWindowAt(bar, screen, progress), screen)
            }
            val samples = (0..37).map { tintAt(it * 1000f / 60f) }
            assertTrue(samples.zipWithNext().all { (a, b) -> b >= a && b - a < .09f })
            assertTrue(samples.count { it > .1f && it < .9f } >= 12)
            assertTrue(tintAt(.8f * CONNECTED_PLAYER_MS) in .74f..0.95f)
            assertEquals(1f, tintAt(CONNECTED_PLAYER_MS.toFloat()), .001f)
        }
    }

    @Test fun eachSystemBarTracksTheSurfaceDirectlyUnderItsIcons() {
        val frame = Rect(16f, 90f, 1064f, 2388f)
        assertTrue(darkSystemIconsAt(frame, .8f, 12f, 32f))
        assertTrue(darkSystemIconsAt(frame, .8f, 12f, 92f))
        assertFalse(darkSystemIconsAt(frame, .8f, 12f, 2360f))
        assertTrue(darkSystemIconsAt(frame, .1f, 12f, 2360f))
        assertFalse(darkSystemIconsAt(Rect(0f, 0f, 1080f, 2400f), 1f, 1f, 0f))
    }

    @Test fun eligibilityRequiresActualIntersectionEvenForPrefetchedContent() {
        fun inside(y: Float) = inViewport(Rect(0f, y, 75f, y + 40f), 150, 200)
        assertFalse(inside(-40f))
        assertTrue(inside(-39f))
        assertTrue(inside(199f))
        assertFalse(inside(200f))
        assertFalse(inViewport(Rect(150f, 0f, 220f, 10f), 150, 200))
        assertFalse(inViewport(Rect.Zero, 150, 200))
    }

    @Test fun backgroundClockLimitsWithoutDivisorRoundingOrCatchUpBursts() {
        for (display in listOf(60, 90, 120, 144)) {
            for (limit in listOf(0, 24, 30, 60, 90, 120)) {
                val clock = BackgroundFrameClock(limit)
                val count = (0 until display * 10).count {
                    clock.due(1_000_000_000L + it * 1_000_000_000L / display)
                }
                val expected = (if (limit == 0) display else minOf(limit, display)) * 10
                assertTrue("$display Hz limit $limit counted $count", kotlin.math.abs(count - expected) <= 1)
            }
        }
        val clock = BackgroundFrameClock(24)
        assertTrue(clock.due(1L))
        assertTrue(clock.due(10_000_000_000L))
        assertFalse(clock.due(10_001_000_000L))
    }

    @Test fun powerSavingProgressWakesAtWholeSecondsAndNeverPollsFasterOnAStall() {
        assertEquals(250L, progressDelayMs(3100, coarse = false))
        assertEquals(1000L, progressDelayMs(3000, coarse = true))
        assertEquals(850L, progressDelayMs(3150, coarse = true))
        assertEquals(250L, progressDelayMs(3999, coarse = true))
    }

    @Test fun cappedClockSleepsPastUnusedRefreshesAndKeepsItsOriginalDeadline() {
        val start = 1_000_000_000L
        val clock = BackgroundFrameClock(24)
        assertEquals(0L, clock.waitMillis(start))
        assertTrue(clock.due(start))
        // 120 Hz has four intervening refreshes before the first 24 fps frame.
        assertTrue(clock.waitMillis(start) in 34L..40L)
        assertFalse(clock.due(start + 33_333_333L))
        assertEquals(0L, clock.waitMillis(start + 41_666_666L))
        assertTrue(clock.due(start + 50_000_000L))
        assertTrue(clock.waitMillis(start + 50_000_000L) in 28L..33L)
        assertEquals(0L, clock.waitMillis(start + 99_000_000L))
        assertEquals(0L, BackgroundFrameClock(0).waitMillis(start))
    }

    @Test fun creditLinksAreBoundByIdEvenIfAllNamesMatch() {
        val label = creditLinks(
            listOf(ArtistRef(1, "C"), ArtistRef(0, "C"), ArtistRef(2, "C")),
            AlbumRef(3, "C"), TrackMetadata.Credits,
        ) {}
        assertEquals("C / C / C · C", label.text)
        val ranges = label.getLinkAnnotations(0, label.length)
        assertEquals(listOf(0, 8, 12), ranges.map { it.start })
        assertEquals(listOf(1, 9, 13), ranges.map { it.end })
    }
}
