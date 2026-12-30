package dev.cirrus.port.ui

import dev.cirrus.port.data.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the GlidyScroller / SyncLyrics formulas ported into LyricsView.kt. */
class LyricsAnimationTest {
    private val heights = IntArray(8) { 100 }
    private val offsets = FloatArray(8) { it * 130f } // 100 * 1.03 + 24 ≈ 127 → 130
    private val contentLength = 910f + 100f * 1.03f // offsets.last + heights.last * GLIDY_SCALE
    private val viewportH = 600

    private fun lines() = listOf(
        LyricLine(0L, "a", "", 1000L),
        LyricLine(1000L, "b", "", 1000L),
        LyricLine(2000L, "c", "", 1000L),
        LyricLine(3000L, "d", "", 1000L),
    )

    @Test
    fun elementCenterUsesCeilingOfDoubleIndex() {
        // GlidyScroller.GetElementOffset: realIdx = Ceiling(idx*2); half = realIdx/2.
        assertEquals(50f, elementCenter(0f, offsets, heights, contentLength), 0.01f)
        assertEquals(50f, elementCenter(0.5f, offsets, heights, contentLength), 0.01f) // gap 0.5 → item 0
        assertEquals(180f, elementCenter(1f, offsets, heights, contentLength), 0.01f)
        assertEquals(180f, elementCenter(1.5f, offsets, heights, contentLength), 0.01f) // gap 1.5 → item 1
        assertEquals(570f, elementCenter(4f, offsets, heights, contentLength), 0.01f)
    }

    @Test
    fun activeLineAnchorsAtItselfAndClarityCenterIsItsCenter() {
        val focus = lyricFocusAt(lines(), 1200L, offsets, heights, viewportH, contentLength)
        assertEquals(1, focus.active)
        assertEquals(1f, focus.minIndex, 0.01f)
        assertEquals(1, focus.anchor)
        assertEquals(180f, focus.clarityCenter, 0.01f)
        // below = min(contentLength - newOffset, viewportH * 0.618), above = viewportH - below
        assertEquals(600f * 0.618f, focus.below, 0.01f)
        assertEquals(600f * 0.382f, focus.above, 0.01f)
    }

    @Test
    fun gapAnchorsAtNextLineButKeepsPreviousCenterForClarity() {
        // All durations are 1000 ms starting at 0/1000/2000/3000, so there is no gap here.
        // Build a gap by shortening the first line's duration.
        val gapped = listOf(
            LyricLine(0L, "a", "", 500L),
            LyricLine(1000L, "b", "", 1000L),
            LyricLine(2000L, "c", "", 1000L),
            LyricLine(3000L, "d", "", 1000L),
        )
        val focus = lyricFocusAt(gapped, 700L, offsets, heights, viewportH, contentLength)
        assertEquals(-1, focus.active)
        assertEquals(0.5f, focus.minIndex, 0.01f)
        assertEquals(1, focus.anchor) // Ceiling(0.5) = 1 → scroll starts before the line activates
        assertEquals(50f, focus.clarityCenter, 0.01f) // GetElementOffset(0.5) → item 0 centre
    }

    @Test
    fun targetOffsetIsItemCenterMinusGoldenRatioAnchor() {
        val maxOffset = contentLength - viewportH
        val target = lyricTargetOffset(2, offsets, heights, viewportH, maxOffset)
        // centre of item 2 = 260 + 50 = 310; viewportH * 0.382 = 229.2
        assertEquals(310f - viewportH * 0.382f, target, 0.01f)
    }

    @Test
    fun clarityMatchesUpstreamQuadraticFalloff() {
        val focus = lyricFocusAt(lines(), 1200L, offsets, heights, viewportH, contentLength)
        assertEquals(1f, lyricClarity(1, focus, offsets, heights, contentLength, viewportH), 0.001f)

        // i > min → x = (GetElementOffset(i) - newOffset) / below, opacity = 0.7(1-x)^2 + 0.1
        val x2 = (310f - 180f) / focus.below
        val expected2 = 0.7f * (1f - x2) * (1f - x2) + 0.1f
        assertEquals(
            expected2,
            lyricClarity(2, focus, offsets, heights, contentLength, viewportH),
            0.001f,
        )
        // i < min → x = (newOffset - GetElementOffset(i+1)) / above
        val x0 = (180f - 180f) / focus.above
        val expected0 = 0.7f * (1f - x0) * (1f - x0) + 0.1f
        assertEquals(
            expected0,
            lyricClarity(0, focus, offsets, heights, contentLength, viewportH),
            0.001f,
        )
        assertTrue(
            lyricClarity(3, focus, offsets, heights, contentLength, viewportH) <
                lyricClarity(2, focus, offsets, heights, contentLength, viewportH)
        )
    }

    @Test
    fun glideUsesCompositionEaseOutNotLinear() {
        // LyricsPanel.swift: UnitCurve.bezier(0.41, 0.52, 0, 0.94) — "Composition's default
        // key-frame easing, which the WinUI scroller's animations use". v1.3/v1.4 used
        // LinearEasing, which produced a constant per-frame offset on device.
        val e = COMPOSITION_EASING
        assertEquals(0f, e.transform(0f), 0.001f)
        assertEquals(1f, e.transform(1f), 0.001f)
        // Ease-out: the first quarter of the duration covers far more than a quarter of the glide.
        assertTrue("ease-out must lead", e.transform(0.25f) > 0.25f)
        assertTrue(e.transform(0.5f) > 0.7f)
        // Monotonic and decreasing velocity (first half travels further than the second half).
        assertTrue(e.transform(0.5f) > 1f - e.transform(0.5f))
        assertTrue(e.transform(0.25f) > e.transform(0.5f) - e.transform(0.25f))
    }

    @Test
    fun activeSpringIsSlowerThanTheOldSnap() {
        // LyricLineView.swift: .spring(duration: 0.6, bounce: 0.1) on isActive, and
        // .spring(duration: 0.25) on clarity. v1.4 used ≈150 ms / 200 ms critically damped springs.
        val scale = ACTIVE_SPRING
        val clarity = CLARITY_SPRING
        assertTrue(scale is androidx.compose.animation.core.SpringSpec)
        assertTrue(clarity is androidx.compose.animation.core.SpringSpec)
        val s = scale as androidx.compose.animation.core.SpringSpec
        val c = clarity as androidx.compose.animation.core.SpringSpec
        assertEquals(110f, s.stiffness, 1f)
        assertEquals(630f, c.stiffness, 1f)
        assertTrue("bounce 0.1 → slightly underdamped", s.dampingRatio < 1f)
        // stiffness = (2π / T)² ≈ 110 for 0.6 s, ≈ 631 for 0.25 s
        assertTrue(s.stiffness < c.stiffness)
    }
}
