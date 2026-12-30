package dev.cirrus.port.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** `Composition/AcrylicComposition.cs` + `Resources/Isolation.cs` parameter lock. */
class AcrylicCompositionTest {
    @Test
    fun upstreamConstantsArePreserved() {
        assertEquals(30f, ACRYLIC_BLUR_RADIUS_DP, 0.001f)
        assertEquals(0.02f, ACRYLIC_NOISE_OPACITY, 0.0001f)
        assertEquals(256, ACRYLIC_NOISE_SIZE)
        assertEquals(0x5EED, ACRYLIC_NOISE_SEED)
        assertEquals(500, ACRYLIC_TINT_TRANSITION_MS)
        assertEquals(167, ACRYLIC_SWITCH_MS)
        assertEquals(200, ACRYLIC_HEADER_COLLAPSE_MS)
        assertEquals(400, ACRYLIC_DIMENSION_MS)
        assertEquals(76.dp, ACRYLIC_HEADER_COLLAPSE_THRESHOLD)
    }

    @Test
    fun themeAwareAcrylicMatchesCompositionResourceExtensions() {
        assertEquals(0f, LightAcrylic.tintOpacity, 0.001f)
        assertEquals(0.85f, LightAcrylic.tintLuminosityOpacity, 0.001f)
        assertEquals(Color(0xFFF9F9F9), LightAcrylic.fallbackColor)
        assertEquals(0.15f, DarkAcrylic.tintOpacity, 0.001f)
        assertEquals(0.96f, DarkAcrylic.tintLuminosityOpacity, 0.001f)
        assertEquals(Color(0xFF2C2C2C), DarkAcrylic.fallbackColor)
        assertEquals(LightAcrylic, acrylicTintFor(false))
        assertEquals(DarkAcrylic, acrylicTintFor(true))
    }

    @Test
    fun tintOpacityModifierFollowsHsvCurve() {
        // 8-bit ARGB quantizes 0.5 to 128/255, so allow ±0.003 around the midpoint maximum.
        assertEquals(0.90f, acrylicTintOpacityModifier(Color(0.5f, 0.5f, 0.5f, 1f)), 0.003f)
        assertEquals(0.45f, acrylicTintOpacityModifier(Color.White), 0.001f)
        assertEquals(0.85f, acrylicTintOpacityModifier(Color.Black), 0.001f)
        assertEquals(0f, acrylicEffectiveTintAlpha(LightAcrylic), 0.001f)
        assertEquals(0.15f, acrylicEffectiveTintAlpha(DarkAcrylic), 0.001f)
        assertEquals(0.85f, acrylicLuminosityAlpha(LightAcrylic), 0.001f)
        assertEquals(0.96f, acrylicLuminosityAlpha(DarkAcrylic), 0.001f)
    }

    @Test
    fun noiseIsDeterministicAndSeeded() {
        val pixels = acrylicNoisePixels()
        assertEquals(256 * 256, pixels.size)
        assertTrue(pixels.contentEquals(acrylicNoisePixels()))
        assertTrue(pixels.any { (it and 0xFF) == 0 })
        assertTrue(pixels.any { (it and 0xFF) == 255 })
    }

    @Test
    fun screenSpaceDitherIsBoundedAndDeterministic() {
        val first = screenSpaceDither(12.5f, 34.5f, 0.75f)
        val second = screenSpaceDither(12.5f, 34.5f, 0.75f)
        assertEquals(3, first.size)
        for (i in 0 until 3) {
            assertEquals(first[i], second[i], 0f)
            assertTrue(abs(first[i]) <= 1f / 255f)
        }
    }
}
