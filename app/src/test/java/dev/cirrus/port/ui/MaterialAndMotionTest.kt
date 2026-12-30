package dev.cirrus.port.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MaterialAndMotionTest {
    @Test
    fun neutralWallpaperPreservesTheFallbackAndVividWallpaperChangesIt() {
        for (dark in listOf(true, false)) {
            val anchors = micaPalette(dark, emptyList())
            assertEquals(anchors, micaPalette(dark, listOf(Color.Black, Color.White, Color.Gray)))
            val vivid = micaPalette(dark, listOf(Color.Red, Color.Blue, Color.Green))
            assertTrue(anchors != vivid)
            val pixels = micaPixels(vivid)
            assertTrue(pixels.contentEquals(micaPixels(vivid)))
            assertEquals(MICA_GRID * MICA_GRID, pixels.size)
            assertTrue(pixels.all { it ushr 24 == 255 })
            for (pixel in pixels) {
                val lum = Color(pixel).luminance()
                val contrast = if (dark) 1.05f / (lum + 0.05f) else (lum + 0.05f) / 0.05f
                assertTrue(contrast >= 7f)
            }
            // A defocused field must not introduce hard stripes between swatches.
            for (y in 0 until MICA_GRID) for (x in 1 until MICA_GRID) {
                val i = y * MICA_GRID + x
                val jump = abs(Color(pixels[i]).luminance() - Color(pixels[i - 1]).luminance())
                assertTrue(jump < 0.025f)
            }
        }
    }

    @Test
    fun materialPolicyKeepsFractionalAnimationSpeedsAndRespectsAccessibility() {
        assertTrue(effectsAllowed(0.5f, powerSaver = false, highContrast = false))
        assertFalse(effectsAllowed(0f, powerSaver = false, highContrast = false))
        assertFalse(effectsAllowed(1f, powerSaver = true, highContrast = false))
        assertFalse(effectsAllowed(1f, powerSaver = false, highContrast = true))
    }

    @Test
    fun derivedAcrylicUsesNormalizedOpacityExactlyOnceAndClampsHsvValue() {
        val badge = AcrylicTint(Color.White, 0.6f, -1f, Color.White)
        assertEquals(0.678f, acrylicLuminosityAlpha(badge), 0.001f)
        assertEquals(0.965f, acrylicLuminosityColor(badge).red, 0.002f)
        assertEquals(0.125f, acrylicLuminosityColor(badge.copy(tint = Color.Black)).red, 0.002f)
        assertEquals(1f, acrylicLuminosityAlpha(badge.copy(tintOpacity = 1f)), 0.001f)
        assertEquals(0.85f, acrylicLuminosityColor(LightAcrylic).alpha, 0.002f)
    }

    @Test
    fun drawerReversalUsesTheRemainingDistanceWithTheUpstreamMinimum() {
        assertEquals(500, drawerDurationMs(1f))
        assertEquals(250, drawerDurationMs(0.5f))
        assertEquals(200, drawerDurationMs(0.15f))
        assertEquals(200, drawerDurationMs(0f))
        assertEquals(500, drawerDurationMs(1.01f))
    }

    @Test
    fun navigationMatchesWinUiSlideStoryboards() {
        assertEquals(150, SLIDE_NAV_EXIT_MS)
        assertEquals(300, SLIDE_NAV_MS)
        assertEquals(150.dp, SLIDE_NAV_EXIT_OFFSET)
        assertEquals(200.dp, SLIDE_NAV_ENTER_OFFSET)
        assertTrue(NAV_IN_CURVE.transform(0.5f) > 0.9f)
        assertTrue(NAV_OUT_CURVE.transform(0.5f) < 0.3f)
    }

    @Test
    fun compactOverlayAndWrappedControlsHaveIndependentBreakpoints() {
        assertFalse(supportsInlinePane(999.dp))
        assertTrue(supportsInlinePane(1000.dp))
        assertTrue(controlsInTitleBar(360.dp))
        assertFalse(controlsInTitleBar(540.dp))
        assertTrue(settingsWrap(475.dp))
        assertFalse(settingsWrap(476.dp))
        assertFalse(settingsShowIcon(285.dp))
        assertTrue(settingsShowIcon(286.dp))
    }

    @Test
    fun narrowDetailLeavesSpaceForTitleAndActions() {
        for (screen in listOf(320, 360, 392, 412, 480, 600)) {
            val width = screen.dp - RailWidthCompact
            assertTrue(usesNarrowDetailHeader(width))
            assertTrue(width - 48.dp - narrowCoverSize(width) - 12.dp >= 100.dp)
            assertTrue(width - 48.dp >= 192.dp)
        }
        assertFalse(usesNarrowDetailHeader(800.dp - RailWidthExpanded))
    }

    @Test
    fun flyoutsStayAlignedAndFlipAboveAnAnchorNearTheBottom() {
        var above = false
        val window = IntSize(500, 500)
        val popup = IntSize(200, 120)
        val placement = FlyoutPosition(4, alignEnd = false, preferAbove = false) { above = it }
        val top = IntRect(128, 20, 328, 52)
        assertEquals(IntOffset(128, 56), placement.calculatePosition(top, window, LayoutDirection.Ltr, popup))
        assertFalse(above)
        val bottom = IntRect(128, 420, 328, 452)
        assertEquals(IntOffset(128, 296), placement.calculatePosition(bottom, window, LayoutDirection.Ltr, popup))
        assertTrue(above)
        val right = IntRect(450, 128, 490, 168)
        assertEquals(IntOffset(300, 172), placement.calculatePosition(right, window, LayoutDirection.Ltr, popup))
        assertEquals(IntOffset(290, 172), placement.calculatePosition(right, window, LayoutDirection.Rtl, popup))
    }

    @Test
    fun comboAlignsItsSelectedRowWithTheControlAndClampsNearWindowEdges() {
        val placement = ComboPosition(center = 90, margin = 8)
        val popup = IntSize(200, 190)
        val window = IntSize(720, 480)
        val anchor = IntRect(300, 168, 500, 200)
        assertEquals(IntOffset(300, 94), placement.calculatePosition(anchor, window, LayoutDirection.Ltr, popup))
        val top = IntRect(4, 12, 204, 44)
        assertEquals(8, placement.calculatePosition(top, window, LayoutDirection.Ltr, popup).y)
        val bottom = IntRect(530, 432, 730, 464)
        assertEquals(IntOffset(520, 282), placement.calculatePosition(bottom, window, LayoutDirection.Rtl, popup))
        val shortWindow = IntSize(120, 120)
        assertEquals(IntOffset.Zero, placement.calculatePosition(anchor, shortWindow, LayoutDirection.Rtl, popup))
    }

    @Test
    fun nestedComboUsesTheParentsLiveWindowOffsetAndSafeArea() {
        val safe = IntRect(20, 60, 980, 720)
        var origin = IntOffset(550, 300)
        val placement = ComboPosition(center = 28, margin = 8, safeBounds = safe) { origin }
        val anchor = IntRect(80, 120, 280, 152)
        val child = IntSize(200, 104)
        // The immediate popup is much smaller than the application window.
        val parent = IntSize(396, 326)
        assertEquals(IntOffset(630, 408), placement.calculatePosition(anchor, parent, LayoutDirection.Ltr, child))
        assertEquals(IntOffset(650, 408),
            placement.calculatePosition(anchor, parent, LayoutDirection.Rtl, IntSize(180, 104)))
        origin = IntOffset(740, 570)
        assertEquals(IntOffset(780, 608), placement.calculatePosition(anchor, parent, LayoutDirection.Ltr, child))
        origin = IntOffset(-120, -140)
        assertEquals(IntOffset(20, 68), placement.calculatePosition(anchor, parent, LayoutDirection.Rtl, child))
    }

    @Test
    fun nestedViewportKeepsSelectionOnItsFieldWhenThereAreManyPresets() {
        val rows = List(28) { 48 }
        val first = comboViewport(rows, 0, 700, 4, 492)
        assertEquals(ComboViewport(200, 28, 0), first)
        val last = comboViewport(rows, 27, 700, 4, 208)
        assertEquals(ComboViewport(200, 172, 24 * 48), last)
        val middle = comboViewport(rows, 12, 700, 4, 220)
        assertEquals(220, middle.center)
        assertEquals(8 * 48, middle.scroll)
        assertEquals(680, middle.height)
        val bottom = comboViewport(rows, 0, 220, 4, 200)
        assertEquals(104, bottom.height)
    }

    @Test
    fun shortComboPopupShowsWholeRowsAroundTheSelection() {
        val rows = List(11) { 36 }
        for (selected in rows.indices) {
            val frame = comboViewport(rows, selected, limit = 347, padding = 4)
            assertEquals(9 * 36 + 8, frame.height)
            assertEquals(4 + selected * 36 + 18, frame.center + frame.scroll)
            assertTrue(frame.center in 22..frame.height - 22)
            assertEquals(0, frame.scroll % 36)
        }
        val varied = comboViewport(listOf(36, 36, 56, 36, 36), 2, 150, 4)
        assertEquals(ComboViewport(136, 68, 36), varied)
        assertEquals(548, comboViewport(List(30) { 36 }, 15, 1200, 4).height)
    }
    @Test
    fun controlsLiftInTheRailAndKeepTheWordmarkClear() {
        assertFalse(controlsAtTitleEnd(392.dp))
        assertTrue(controlsAtTitleEnd(391.dp))
        for (width in listOf(320, 411, 600, 1280, 1600)) {
            val initial = navigationPositions(width.dp, 0f, 0f, 1f)
            assertEquals(84.dp, initial.brand)
            for (i in 0..100) {
                val p = navigationPositions(width.dp, i / 100f, 0f, 1f)
                assertEquals(initial.avatar.x, p.avatar.x)
                assertTrue(p.brand >= p.back.x + 40.dp)
                assertTrue(p.avatar.y <= initial.avatar.y)
                val dx = (p.back.x - p.toggle.x).value
                val dy = (p.back.y - p.toggle.y).value
                assertTrue(dx * dx + dy * dy > 24f * 24f)
            }
            val left = navigationPositions(width.dp, 1f, 0f, 1f)
            assertEquals(0.dp, left.avatar.y)
            assertEquals(150.dp, left.brand)
            val right = navigationPositions(width.dp, 1f, 1f, 1f)
            assertEquals(width.dp - 54.dp, right.avatar.x)
            assertTrue(right.brand + 112.dp <= right.back.x)
        }
    }
}
