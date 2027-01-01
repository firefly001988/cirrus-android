package dev.cirrus.port.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientShaderTest {
    @Test
    fun waveUsesABoundedBufferInEitherOrientation() {
        for (software in listOf(true, false)) {
            val phone = isolationFieldSize(1080, 2400, software)
            val tablet = isolationFieldSize(3200, 2000, software)
            val edge = if (software) 128 else 384
            assertEquals(edge, phone.height)
            assertEquals(edge, tablet.width)
            assertEquals(.45f, phone.width.toFloat() / phone.height, .005f)
            assertEquals(.625f, tablet.height.toFloat() / tablet.width, .005f)
            assertEquals(72, isolationFieldSize(72, 100, software).width)
            assertEquals(1, isolationFieldSize(0, 0, software).height)
        }
    }

    private fun defaultColors(): Array<FloatArray> = Array(4) { index ->
        val color = DefaultAmbientPalette[index]
        floatArrayOf(color.l, color.a, color.b)
    }

    @Test
    fun isolationFieldMovesWithPlaybackTime() {
        val colors = defaultColors()
        val first = renderIsolationFrame(colors, time = 1.25f, width = 24, height = 36)
        val second = renderIsolationFrame(colors, time = 3.75f, width = 24, height = 36)
        assertEquals(24 * 36, first.size)
        assertFalse("the Isolation field should advance while playing", first.contentEquals(second))
        assertTrue("all pixels are opaque", first.all { (it ushr 24) == 0xFF })
    }

    @Test
    fun paletteExtractionProducesFourClusters() {
        val samples = ArrayList<OklabColor>()
        val rgbSeeds = listOf(
            floatArrayOf(0.9f, 0.1f, 0.1f),
            floatArrayOf(0.1f, 0.8f, 0.2f),
            floatArrayOf(0.15f, 0.25f, 0.85f),
            floatArrayOf(0.86f, 0.82f, 0.25f),
        )
        for (seed in rgbSeeds) {
            val lab = srgbToOklab(seed[0], seed[1], seed[2])
            for (i in 0 until 20) {
                samples.add(OklabColor(lab.l + i * 0.0002f, lab.a, lab.b))
            }
        }
        val palette = extractPalette(samples, 4)
        assertNotNull(palette)
        assertEquals(4, palette!!.size)
        assertTrue("red cluster", palette.any { it.a > 0.1f })
        assertTrue("green cluster", palette.any { it.a < -0.1f })
        assertTrue("blue cluster", palette.any { it.b < -0.1f })
        assertTrue("yellow cluster", palette.any { it.b > 0.1f })
    }

    @Test
    fun onlyALateVisibleFirstPaletteNeedsAnExtraBlend() {
        val target = List(4) { OklabColor(.16f, .01f, -.04f) }
        for (visible in listOf(false, true)) {
            val state = AmbientRenderState()
            val from = state.snapshot()[0][0]
            state.stepColors(0L)
            state.applyTarget(target, "cover", 100_000_000L, visible)
            assertEquals(visible, state.stepColors(100_000_000L))
            assertEquals(if (visible) from else .16f, state.snapshot()[0][0], .001f)
            state.stepColors(250_000_000L)
            assertEquals(if (visible) (from + .16f) / 2 else .16f, state.snapshot()[0][0], .001f)
            state.stepColors(400_000_000L)
            assertEquals(.16f, state.snapshot()[0][0], .001f)
            assertFalse(state.stepColors(410_000_000L))
        }
        val ready = AmbientRenderState()
        ready.applyTarget(target, "warm", 0L, true)
        assertFalse(ready.stepColors(0L))
        assertEquals(.16f, ready.snapshot()[0][0], .001f)
    }

    @Test
    fun paletteOrderMovesEachColourToItsNearestSlot() {
        val current = defaultColors()
        val reversed = DefaultAmbientPalette.reversed()
        val ordered = bestAmbientOrder(reversed, current)
        assertEquals(DefaultAmbientPalette, ordered)
        assertEquals(0f, ambientTransitionFactor(0f))
        assertTrue(ambientTransitionFactor(2.1f) > 0.99f)
    }
}
