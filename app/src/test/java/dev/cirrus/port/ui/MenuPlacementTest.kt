package dev.cirrus.port.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuPlacementTest {
    private fun place(x: Int, end: Int, rtl: Boolean = false, sub: Int = 250) =
        menuSides(Rect(x.toFloat(), 12f, x + 32f, 44f), 8, end, 250, sub, 4, 8, rtl)

    @Test fun narrowWindowsKeepOneCardOnScreen() {
        val panel = place(155, 312)
        assertEquals(46, panel.left)
        assertTrue(panel.inline)
        assertEquals(panel.left, panel.childLeft)
        assertTrue(place(225, 599, sub = 290).inline)
    }

    @Test fun spaciousWindowsUseTheNearestFreeSide() {
        val trailing = place(64, 1200)
        assertFalse(trailing.inline)
        assertEquals(trailing.left + 254, trailing.childLeft)
        val flipped = place(1160, 1200)
        assertFalse(flipped.inline)
        assertEquals(flipped.left - 254, flipped.childLeft)
        val rtl = place(660, 1200, rtl = true)
        assertEquals(rtl.left - 254, rtl.childLeft)
        assertFalse(rtl.inline)
    }

    @Test fun commandFlyoutsFlipAtEitherEdgeAndCentreOnlyWhenNecessary() {
        val menu = FlyoutPosition(4, alignEnd = true, preferAbove = false) {}
        fun x(left: Int, window: Int = 412, width: Int = 200, rtl: Boolean = false) =
            menu.calculatePosition(
                IntRect(left, 100, left + 32, 132), IntSize(window, 600),
                if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, IntSize(width, 120),
            ).x
        assertEquals(86, x(86))
        assertEquals(124, x(292))
        assertEquals(124, x(292, rtl = true))
        assertEquals(35, x(144, window = 320, width = 250))
        assertEquals(8, x(0))
        assertEquals(0, x(12, window = 180))
        assertEquals(2, x(2, width = 32))
    }

    @Test fun cardsNeverEscapeTheirSafeEdgesOrPartiallyOverlap() {
        for (window in listOf(268, 320, 412, 518, 600, 840, 960, 1700)) {
            for (rtl in listOf(true, false)) for (x in 0..window step 7) {
                val p = place(x, window - 8, rtl)
                assertTrue(p.left in 8..window - 258)
                assertTrue(p.childLeft in 8..window - 258)
                if (p.inline) assertEquals(p.left, p.childLeft)
                else assertTrue(kotlin.math.abs(p.left - p.childLeft) >= 254)
            }
        }
    }
}
