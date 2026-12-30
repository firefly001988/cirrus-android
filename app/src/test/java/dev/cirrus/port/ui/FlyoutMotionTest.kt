package dev.cirrus.port.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the WinUI flyout motion constants. These mirror the upstream values so a
 * future "cleanup" cannot silently turn the menus back into instant pop-ins.
 */
class FlyoutMotionTest {

    @Test
    fun menuPopupThemeTransitionDurationsAreTheWinUiOnes() {
        // microsoft-ui-xaml: MenuPopupThemeTransition_Partial.h
        assertEquals(83, MENU_OPACITY_MS)
        assertEquals(250, MENU_OPEN_MS)
        // LayoutTransition_partial.cpp uses only the opacity transition for MenuFlyout unload.
        assertEquals(83, MENU_CLOSE_MS)
    }

    @Test
    fun revealDistanceMatchesTheRepositoryImplicitShowAnimations() {
        // AlbumDetailView.xaml: TranslationAnimation From="0,8,0" To="0"
        assertEquals(8.dp.value, FLYOUT_REVEAL.value, 0.001f)
    }

    @Test
    fun flyoutEasingIsCompositionDefaultEaseOutNotLinear() {
        val curve = FLYOUT_EASING
        assertEquals(0f, curve.transform(0f), 0.001f)
        assertEquals(1f, curve.transform(1f), 0.001f)
        val mid = curve.transform(0.5f)
        assertTrue("Composition easing must be ease-out, got $mid", mid > 0.6f)
        assertEquals(COMPOSITION_EASING.transform(0.25f), curve.transform(0.25f), 0.0001f)
    }

    @Test
    fun dismissalFreezesTheCurrentMenuPositionEvenWhenInterrupted() {
        val kind = PopupMotionKind.Menu
        for (step in 1..20) {
            val entered = popupFrame(kind, true, PopupFrame(0f, 0f), step / 20f)
            var previous = entered
            for (n in 0..60) {
                val exit = popupFrame(kind, false, entered, n / 60f)
                assertEquals(entered.reveal, exit.reveal, 0f)
                assertTrue(exit.opacity <= previous.opacity)
                previous = exit
            }
            assertEquals(0f, previous.opacity, 0f)
        }
    }

    @Test
    fun comboClipsMonotonicallyAndReopensFromItsPresentedFrame() {
        val kind = PopupMotionKind.ComboBox
        val full = PopupFrame(1f, 1f)
        var previous = full
        for (n in 0..167) {
            val exit = popupFrame(kind, false, full, n / 167f)
            assertTrue(exit.reveal in 0f..previous.reveal)
            assertTrue(exit.opacity in 0f..previous.opacity)
            if (n < 84) assertEquals(1f, exit.opacity, 0.001f)
            val reopened = popupFrame(kind, true, exit, 0f)
            assertEquals(exit, reopened)
            previous = exit
        }
        assertEquals(PopupFrame(0f, 0f), previous)
    }

    @Test
    fun comboBoxDropdownUsesWinUiPopupAndPillDurations() {
        // WinUI Common_themeresources_any.xaml + ComboBox_themeresources.xaml
        assertEquals(83, COMBO_OPACITY_MS)
        assertEquals(250, COMBO_OPEN_MS)
        assertEquals(167, COMBO_CLOSE_MS)
        assertEquals(167, COMBO_PILL_MS)
        assertEquals(0.625f, COMBO_PILL_MIN_SCALE, 0.0001f)
        // ControlFastOutSlowInKeySpline = 0,0,0,1 is a pure ease-out.
        assertEquals(0f, COMBO_EASING.transform(0f), 0.001f)
        assertEquals(1f, COMBO_EASING.transform(1f), 0.001f)
        assertTrue(COMBO_EASING.transform(0.5f) > 0.75f)
    }
}
