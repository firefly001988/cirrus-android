package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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

    @Test fun cornerMaskSurvivesTheLastFrameAndRetracesOnReverse() {
        val motion = PlayerTransition().apply { connected = true }
        val background = Color(0xFF144A71)
        val corners = PlayerCorners(70f, 44f, 0f, 54f)
        ui.runOnUiThread {
            ui.activity.setContent {
                Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(268.dp, 220.dp).testTag("frame")) {
                        Box(Modifier.fillMaxSize().onSizeChanged {
                            motion.bar = Rect(.2f * it.width, .66f * it.height, .8f * it.width, .84f * it.height)
                        }.playerReveal(motion, corners, keepDock = true).background(Color.White))
                    }
                }
            }
        }
        val frame = ui.onNodeWithTag("frame")
        for (progress in listOf(.998f, 1f, .998f)) {
            ui.runOnIdle { runBlocking { motion.progress.snapTo(progress) } }
            ui.waitForIdle()
            val pixels = frame.captureToImage().toPixelMap()
            val w = pixels.width - 1
            val h = pixels.height - 1
            assertEquals("round top left at $progress", background.red, pixels[14,14].red, .03f)
            assertEquals("round top right at $progress", background.red, pixels[w-8,8].red, .03f)
            assertEquals("round bottom left at $progress", background.red, pixels[8,h-8].red, .03f)
            assertTrue("square bottom right at $progress", pixels[w-4,h-4].red > .98f)
            // Test the unequal radii as well as the presence of a corner.
            assertTrue("smaller top right at $progress", pixels[w-16,16].red > .98f)
            assertTrue("solid centre at $progress", pixels[w/2,h/2].red > .98f)
            if (progress == 1f) ui.captureDeviceFrame("system-corners", "connection")
        }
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
