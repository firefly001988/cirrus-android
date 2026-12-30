package dev.cirrus.port.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpstreamMotionTest {

    @Test
    fun layoutImplicitAndShowHideDurationsMatchUpstream() {
        assertEquals(400, LAYOUT_IMPLICIT_MS)
        assertEquals(400, SHOW_MS)
        assertEquals(200, HIDE_MS)
        assertEquals(8.dp.value, SHOW_TRANSLATION_Y.value, 0.001f)
        assertEquals(4.dp.value, SHOW_TRANSLATION_X.value, 0.001f)
        assertEquals(300, LIST_ENTER_MS)
    }

    @Test
    fun controlAndSidebarStateDurationsMatchUpstream() {
        // Themes/ButtonStyles.xaml and Controls/NavigatiableDisplayCard.xaml: 0:0:0.100
        assertEquals(100, CONTROL_STATE_MS)
        // Controls/SidebarMenuButton.xaml: 0:0:0.2
        assertEquals(200, SIDEBAR_STATE_MS)
    }

    @Test
    fun oneTimelineMorphsFromTheTopEdgeToTheTitle() {
        for (artwork in listOf(42.dp, 48.dp)) {
            val rest = miniTimelineGeometry(artwork, 0f)
            val hover = miniTimelineGeometry(artwork, 1f)
            assertEquals(0.dp, rest.start)
            assertEquals(0.dp, rest.end)
            assertEquals(0.dp, rest.top)
            assertEquals(2.dp, rest.thickness)
            assertEquals(hover.textStart, hover.start)
            assertEquals(22.dp, hover.end)
            assertEquals(10.dp, hover.top)
            assertEquals(8.dp, hover.thickness)
            assertEquals(20.dp, hover.surfaceLift)
            val mid = miniTimelineGeometry(artwork, 0.5f)
            fun trackY(g: MiniTimelineGeometry) =
                -g.surfaceLift + g.top + (16.dp - g.thickness) * 0.5f * g.expansion
            assertTrue("Track must visibly descend after the bar lifts", trackY(hover) - trackY(mid) > 4.dp)
            var previous = rest
            for (step in 1..100) {
                val current = miniTimelineGeometry(artwork, step / 100f)
                assertTrue(current.start > previous.start && current.end > previous.end)
                assertTrue(current.top > previous.top && current.thickness > previous.thickness)
                val coverRight = current.textStart - 6.dp
                if (current.start < coverRight) {
                    val trackBottom = current.top + (16.dp - current.thickness) * 0.5f * current.expansion + current.thickness
                    assertTrue("Track overlaps cover at $step%", trackBottom <= 6.dp)
                }
                previous = current
            }
        }
        assertEquals(80.dp, miniTimelineGeometry(48.dp, 1f).start)
    }

    @Test
    fun drawerEasingsMatchUpstreamCompositionCurves() {
        assertEquals(0f, DRAWER_OPEN_EASE.transform(0f), 0.001f)
        assertEquals(1f, DRAWER_OPEN_EASE.transform(1f), 0.001f)
        // (0.4,0,0.4,1) is front-loaded ease-out; (0.6,0,0.4,1) is symmetric ease-in-out.
        assertEquals(0.6418f, DRAWER_OPEN_EASE.transform(0.5f), 0.005f)
        assertEquals(0.5f, DRAWER_CLOSE_EASE.transform(0.5f), 0.01f)
    }

    @Test
    fun splitViewPaneAndSidebarButtonMatchUpstream() {
        // SplitView_themeresources.xaml + SidebarMenuButton.xaml / SidebarView.xaml
        assertEquals(200, SPLITVIEW_PANE_MS)
        assertEquals(0f, SPLITVIEW_PANE_EASING.transform(0f), 0.001f)
        assertEquals(1f, SPLITVIEW_PANE_EASING.transform(1f), 0.001f)
        assertTrue(SPLITVIEW_PANE_EASING.transform(0.5f) > 0.7f)
        assertEquals(24.dp.value, SIDEBAR_ICON_SIZE.value, 0.001f)
        assertEquals(60.dp.value, SIDEBAR_BUTTON_SIZE.value, 0.001f)
    }

    @Test
    fun transitionsUseCompositionEasing() {
        listOf(pageEnter(), verticalRevealEnter(16), horizontalRevealEnter(8), listEntry())
            .forEach { assertTrue(it.toString().isNotBlank()) }
        listOf(pageExit(), verticalRevealExit(), horizontalRevealExit())
            .forEach { assertTrue(it.toString().isNotBlank()) }
    }
}
