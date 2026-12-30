package dev.cirrus.port.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FluentContrastTest {
    private fun checkContrast(foreground: Color, background: Color, minimum: Float) {
        assertEquals(1f, foreground.alpha, 0f)
        assertEquals(1f, background.alpha, 0f)
        val a = foreground.luminance() + .05f
        val b = background.luminance() + .05f
        val ratio = maxOf(a, b) / minOf(a, b)
        assertTrue("$foreground against $background was $ratio, expected >= $minimum", ratio >= minimum)
    }

    @Test fun ordinaryThemesKeepTheCirrusAccentAndTranslucentFills() {
        val light = cirrusColors(dark = false, highContrast = false)
        val dark = cirrusColors(dark = true, highContrast = false)
        assertEquals(Color(0xFF005FB8), light.accent)
        assertEquals(Color(0xFF60CDFF), dark.accent)
        assertEquals(Color(0xB3FFFFFF), light.controlFill)
        assertEquals(Color(0x0FFFFFFF), dark.controlFill)
        assertEquals(Color(0xE4000000), light.textPrimary)
        assertEquals(Color(0xC5FFFFFF), dark.textSecondary)
    }

    @Test fun contrastSurfacesKeepAllSemanticForegroundsLegible() {
        for (dark in listOf(false, true)) with(cirrusColors(dark, highContrast = true)) {
            val surfaces = listOf(
                mica, card, cardFill, cardSecondary, cardTertiary, controlFill,
                controlFillSecondary, controlFillTertiary, flyout, selectedRail,
            )
            for (background in surfaces) {
                for (fg in listOf(textPrimary, textSecondary, textTertiary, accent, error, success)) {
                    checkContrast(fg, background, 7f)
                }
                checkContrast(textDisabled, background, 4.5f)
                for (edge in listOf(cardStroke, stroke, controlStroke, strongStroke, strongStrokeDisabled)) {
                    checkContrast(edge, background, 3f)
                }
            }
            checkContrast(badgeText, badge, 7f)
        }
    }

    @Test fun contrastButtonsKeepLegibleTextAtRestOnHoverOnPressAndWhenDisabled() {
        for (dark in listOf(false, true)) with(cirrusColors(dark, highContrast = true)) {
            for ((pressed, hovered) in listOf(false to false, false to true, true to true)) {
                val fg = if (pressed) onAccentPressed else onAccent
                checkContrast(fg, buttonFill(true, pressed, hovered, primary = true), 7f)
                checkContrast(fg, buttonFill(true, pressed, hovered, red = true), 7f)
                checkContrast(textSecondary, buttonFill(true, pressed, hovered), 7f)
                checkContrast(fg, selectionFill(true, true, pressed, hovered), 7f)
            }
            checkContrast(onAccentDisabled, accentDisabled, 4.5f)
            checkContrast(textDisabled, controlFillDisabled, 4.5f)
        }
    }
}
