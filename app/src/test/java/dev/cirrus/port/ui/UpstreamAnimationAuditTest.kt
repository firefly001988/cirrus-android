package dev.cirrus.port.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Locks the full-sweep animation parameters translated from the Windows Cirrus source. */
class UpstreamAnimationAuditTest {

    @Test
    fun headerParallaxClampMatchesUpstreamViews() {
        assertEquals(76.dp.value, PARALLAX_HEADER_MAX.value, 0.001f)
    }

    @Test
    fun pointerPressScaleMatchesButtonStyles() {
        assertEquals(100, PRESS_MS)
        assertEquals(0.96f, PRESS_SCALE, 0.0001f)
    }

    @Test
    fun slideNavigationTransitionsArePopulated() {
        assertEquals(300, SLIDE_NAV_MS)
        assertTrue(slideNavigationEnter(true).toString().isNotBlank())
        assertTrue(slideNavigationExit(false).toString().isNotBlank())
        assertTrue(slideNavigationEnter(true) !== androidx.compose.animation.EnterTransition.None)
        assertTrue(slideNavigationExit(false) !== androidx.compose.animation.ExitTransition.None)
        assertEquals(300, LIST_ENTER_MS)
        assertTrue(listEntry().toString().isNotBlank())
    }

    @Test
    fun miniPlayerHoverAndGlidySliderSpringMatchUpstream() {
        assertEquals(500, MINI_HOVER_ENTER_MS)
        assertEquals(400, MINI_HOVER_EXIT_MS)
        assertEquals(68f / 48f, MINI_HOVER_ART_SCALE, 0.0001f)
        assertEquals(-20.dp.value, MINI_HOVER_ART_OFFSET_Y.value, 0.001f)
        assertEquals(20.dp.value, MINI_HOVER_INFO_OFFSET_X.value, 0.001f)
        assertEquals(150, GLIDY_SLIDER_SPRING_PERIOD_MS)
        assertEquals(0.8f, GLIDY_SLIDER_SPRING_DAMPING, 0.0001f)
    }
}
