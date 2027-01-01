package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.cirrus.port.MainActivity
import dev.cirrus.port.captureDeviceFrame
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import kotlin.math.roundToInt

/** A controlled white sheet on blue makes any hard cutoff or leaked
 * destination blending visible in the actual compositor output. */
class PlayerRevealTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun closingTransportFadesInBeforeTheFrameStops() {
        val motion = PlayerTransition().apply {
            connected = true
            bar = with(ui.density) { Rect(16.dp.toPx(), 150.dp.toPx(), 252.dp.toPx(), 210.dp.toPx()) }
        }
        ui.runOnUiThread {
            ui.activity.setContent {
                Box(Modifier.fillMaxSize().background(Color.Blue), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(268.dp, 220.dp).testTag("transport")) {
                        Box(Modifier.fillMaxSize().playerReveal(motion, keepDock = true)) {
                            Box(Modifier.playerFrame(motion, motion.bar).background(Color.White)) {
                                Box(Modifier.align(Alignment.BottomEnd).size(44.dp)
                                    .dockControls(motion).background(Color.Black))
                            }
                        }
                    }
                }
            }
        }
        val panel = ui.onNodeWithTag("transport")
        val inset = with(ui.density) { 22.dp.toPx() }
        // Read a pixel inside the moving black button, not the animation state.
        // A blank surface covering the dock a second time would fail this ramp.
        for ((progress, red) in listOf(
            .5776f to 1f, .3481f to .844f, .1764f to .5f, .0625f to .156f, .0064f to 0f, 0f to 0f,
        )) {
            ui.runOnIdle { runBlocking { motion.progress.snapTo(progress) } }
            val pixels = panel.captureToImage().toPixelMap()
            val size = Size(pixels.width.toFloat(), pixels.height.toFloat())
            val bounds = playerWindowAt(motion.bar, size, progress)
            val color = pixels[(bounds.right - inset).roundToInt(), (bounds.bottom - inset).roundToInt()]
            assertEquals("visible button at $progress", red, color.red, .035f)
        }
    }

    private fun assertFullCoverage(pixels: PixelMap, label: String) {
        val right = pixels.width - 1
        val bottom = pixels.height - 1
        for (x in 0..right) {
            assertTrue("$label leaks at x=$x", pixels[x, 0].red > .98f && pixels[x, bottom].red > .98f)
        }
        for (y in 0..bottom) {
            assertTrue("$label leaks at y=$y", pixels[0, y].red > .98f && pixels[right, y].red > .98f)
        }
    }

    @Test fun fullscreenCoversTheWindowEvenWithIncorrectOrChangingCornerInsets() {
        val motion = PlayerTransition().apply { connected = true }
        val corners = mutableStateOf(PlayerCorners(70f, 44f, 0f, 54f))
        val width = mutableStateOf(268.dp)
        ui.runOnUiThread {
            ui.activity.setContent {
                Box(Modifier.fillMaxSize().background(Color(0xFF144A71)), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width.value, 220.dp).testTag("frame")) {
                        Box(Modifier.fillMaxSize().onSizeChanged {
                            motion.bar = Rect(.2f * it.width, .66f * it.height, .8f * it.width, .84f * it.height)
                        }.playerReveal(motion, corners.value, keepDock = true).background(Color.White))
                    }
                }
            }
        }
        val frame = ui.onNodeWithTag("frame")
        fun at(progress: Float): PixelMap {
            ui.runOnIdle { runBlocking { motion.progress.snapTo(progress) } }
            ui.waitForIdle()
            return frame.captureToImage().toPixelMap()
        }
        // An asymmetric physical outline must still round the moving frame.
        val moving = at(.8f)
        val rect = playerWindowAt(motion.bar, Size(moving.width.toFloat(), moving.height.toFloat()), .8f)
        val x = rect.left.roundToInt() + 8
        val y = rect.top.roundToInt() + 8
        assertTrue("rounded reveal", moving[x, y].red < .15f)
        assertTrue("solid content", moving[moving.width / 2, moving.height / 2].red > .98f)
        ui.captureDeviceFrame("reveal-moving", "connection")
        assertFullCoverage(at(.9999f), "last moving pixel")
        val open = at(1f)
        ui.captureDeviceFrame("reveal-open", "connection")
        assertFullCoverage(open, "connected")
        assertFullCoverage(at(.9999f), "first reverse pixel")
        assertEquals(moving[x, y].red, at(.8f)[x, y].red, .02f)
        assertFullCoverage(at(1f), "reopened")

        // A resize or a late inset callback must not reinstate the mask.
        ui.runOnIdle { width.value = 198.dp; corners.value = PlayerCorners.uniform(220f) }
        ui.waitForIdle()
        assertFullCoverage(frame.captureToImage().toPixelMap(), "resized")
        ui.runOnIdle { corners.value = PlayerCorners.uniform(with(ui.density) { 8.dp.toPx() }) }
        assertFullCoverage(at(1f), "fallback")
    }

    @Test fun slideAndInstantOpenAlsoCoverTheEntireWindow() {
        val motion = PlayerTransition()
        ui.runOnUiThread {
            ui.activity.setContent {
                Box(Modifier.fillMaxSize().background(Color.Blue), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(238.dp, 208.dp).testTag("slide")) {
                        Box(Modifier.fillMaxSize().playerReveal(motion, PlayerCorners.uniform(72f)).background(Color.White))
                    }
                }
            }
        }
        val frame = ui.onNodeWithTag("slide")
        fun at(progress: Float): PixelMap {
            ui.runOnIdle { runBlocking { motion.progress.snapTo(progress) } }
            ui.waitForIdle()
            return frame.captureToImage().toPixelMap()
        }
        assertFullCoverage(at(1f), "instant")
        val mid = at(.6f)
        val y = (mid.height * .4f).roundToInt() + 6
        assertTrue(mid[6, y].red < .05f)
        assertTrue(mid[mid.width / 2, y].red > .98f)
        assertFullCoverage(at(.9999f), "last slide pixel")
        assertFullCoverage(at(1f), "slide")
    }

    @Test fun theMovingWindowFeathersAllFourEdgesAndOnlyWhileMoving() {
        val motion = PlayerTransition().apply { connected = true }
        val background = Color(0xFF144A71)
        ui.runOnUiThread {
            ui.activity.setContent {
                Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(268.dp, 220.dp).testTag("aperture")) {
                        Box(Modifier.fillMaxSize().onSizeChanged {
                            motion.bar = Rect(.2f * it.width, .66f * it.height, .80f * it.width, .84f * it.height)
                        }.playerReveal(motion).background(Color.White))
                    }
                }
            }
        }
        val aperture = ui.onNodeWithTag("aperture")
        fun at(progress: Float) = run {
            ui.runOnIdle { runBlocking { motion.progress.snapTo(progress) } }
            ui.waitForIdle()
            aperture.captureToImage().toPixelMap()
        }
        val start = at(0f)
        assertEquals(background.red, start[start.width/2, start.height*3/4].red, .03f)
        val p = .42f
        val half = at(p)
        ui.captureDeviceFrame("edge-mask", "connection")
        val window = playerWindowAt(motion.bar, Size(half.width.toFloat(), half.height.toFloat()), p)
        val radius = with(ui.density) { revealRadiusDp(windowExpansion(p)).dp.toPx() }
        val mid = window.center
        fun assertFeather(side: String, sample: (Float) -> Color) {
            val outside = sample(-3f)
            assertEquals("The underlying page must remain intact at $side", background.blue, outside.blue, .04f)
            val steps = listOf(.04f, .19f, .35f, .51f, .72f, 1.1f).map { sample(it * radius).red }
            assertTrue("$side outer edge $steps", steps.first() < .20f)
            assertTrue("$side intermediate opacity $steps", steps[2] in 0.30f..0.78f)
            assertTrue("$side sharp interior $steps", steps.last() > .98f)
            assertTrue("$side continuous ramp $steps", steps.zipWithNext().all { (a,b) -> a <= b + .015f })
        }
        fun color(x: Float, y: Float) = half[x.roundToInt(), y.roundToInt()]
        assertFeather("left") { color(window.left + it, mid.y) }
        assertFeather("right") { color(window.right - it, mid.y) }
        assertFeather("top") { color(mid.x, window.top + it) }
        assertFeather("bottom") { color(mid.x, window.bottom - it) }
        val inset = .22f * radius
        for (x in listOf(window.left + inset, window.right - inset)) {
            for (y in listOf(window.top + inset, window.bottom - inset)) {
                assertEquals("Corner at $x,$y", background.red, color(x,y).red, .04f)
            }
        }
        // A crossing at a straight/rounded join must not reveal a white
        // hairline. Compare the row/column with the same depth at mid-edge.
        for (depth in listOf(.04f, .16f, .27f)) {
            for (x in listOf(window.left + radius, window.right - radius)) {
                for (y in listOf(window.top + depth * radius, window.bottom - depth * radius)) {
                    for (dx in -2..2) assertEquals("Horizontal seam at $x", color(mid.x, y).red, color(x + dx, y).red, .05f)
                }
            }
            for (y in listOf(window.top + radius, window.bottom - radius)) {
                for (x in listOf(window.left + depth * radius, window.right - depth * radius)) {
                    for (dy in -2..2) assertEquals("Vertical seam at $y", color(x, mid.y).red, color(x, y + dy).red, .05f)
                }
            }
        }
        val full = at(1f)
        assertTrue(full[0,0].red > .98f && full[full.width - 1,full.height - 1].red > .98f)
        val reverse = at(p)
        val x = (window.left + .35f * radius).roundToInt()
        assertEquals(half[x,mid.y.roundToInt()].red, reverse[x,mid.y.roundToInt()].red, .025f)
        val closed = at(0f)
        assertEquals(background.blue, closed[0,0].blue, .03f)
    }
}
