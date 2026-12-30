package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class TimelineReadoutTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val label = "无损 · FLAC · 1698 kbps"
    private val sample = Track(31, "Daylight", listOf(ArtistRef(7, "Cirrus Studio")), durationMs = 207_000L)
    private val timeline get() = ui.onNodeWithContentDescription("播放进度")
    private data class Layout(
        val start: Rect, val quality: Rect?, val end: Rect, val play: Rect,
        val rail: Rect, val lowerEdge: Float, val thickness: Float,
    )
    private fun readLayout(withQuality: Boolean = true): Layout {
        ui.waitForIdle()
        val bounds = timeline.fetchSemanticsNode().boundsInRoot
        val pixels = timeline.captureToImage().toPixelMap()
        val stripe = (0 until pixels.height).filter { pixels[pixels.width * 3 / 4, it].red > .19f }
        assertTrue("The timeline is not visible", stripe.isNotEmpty())
        return Layout(
            ui.onNodeWithText("0:00").fetchSemanticsNode().boundsInRoot,
            if (withQuality) ui.onNodeWithText(label).fetchSemanticsNode().boundsInRoot else null,
            ui.onNodeWithText("3:27").fetchSemanticsNode().boundsInRoot,
            ui.onNodeWithContentDescription("播放").fetchSemanticsNode().boundsInRoot,
            bounds, bounds.top + stripe.last() + 1f, stripe.size.toFloat(),
        )
    }

    private fun verify(level: Int) {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        ui.waitUntil(10000) { model.playback.connected }
        var quality by mutableStateOf(label)
        ui.runOnIdle {
            with(ui.activity.window) {
                val bars = WindowCompat.getInsetsController(this, decorView)
                bars.isAppearanceLightStatusBars = false
                bars.isAppearanceLightNavigationBars = false
            }
            model.playback.seekTo(0)
            ui.activity.setContent {
                CirrusTheme(true) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF191E2A)).padding(horizontal = 12.dp)) {
                        PlayerCore(model, sample, level, Modifier.width(400.dp).align(Alignment.Center), quality)
                    }
                }
            }
        }
        ui.waitForIdle()
        val step = with(ui.density) { 4.dp.toPx() }
        val base = readLayout()
        fun check(frame: Layout) {
            val dy = base.start.top - frame.start.top
            assertEquals(dy, base.end.top - frame.end.top, 1f)
            assertEquals(dy, base.quality!!.top - frame.quality!!.top, 1f)
            assertEquals(base.play, frame.play)
            assertEquals(base.rail, frame.rail)
            assertEquals(step, frame.start.top - frame.lowerEdge, 1.6f)
            assertEquals(frame.rail.center.x, frame.quality.center.x, 1.5f)
            assertTrue(frame.start.right < frame.quality.left && frame.quality.right < frame.end.left)
        }
        check(base)
        assertEquals(2f * step, base.thickness, 1.6f)
        ui.captureDeviceFrame("timeline-$level-rest", "corrections")
        ui.mainClock.autoAdvance = false
        try {
            try {
                timeline.performTouchInput { down(center) }
                ui.mainClock.advanceTimeBy(48)
                val moving = readLayout()
                check(moving)
                assertTrue("The labels should start moving with the bar", moving.start.top < base.start.top)
                ui.captureDeviceFrame("timeline-$level-mid", "corrections")
                ui.mainClock.advanceTimeBy(432)
                val pressed = readLayout()
                check(pressed)
                assertEquals(step, base.start.top - pressed.start.top, 1f)
                assertEquals(step * 4, pressed.thickness, 1.6f)
                ui.captureDeviceFrame("timeline-$level-held", "corrections")
            } finally { timeline.performTouchInput { cancel() } }
            ui.mainClock.advanceTimeBy(500)
            val released = readLayout()
            assertEquals(base, released)
            ui.runOnIdle { quality = "" }
            ui.mainClock.advanceTimeBy(64)
            ui.onNodeWithText(label).assertDoesNotExist()
            timeline.performMouseInput { enter(center) }
            ui.mainClock.advanceTimeBy(420)
            val hover = readLayout(false)
            assertEquals(step, base.start.top - hover.start.top, 1f)
            assertEquals(step, base.end.top - hover.end.top, 1f)
            timeline.performMouseInput { moveTo(center.copy(y = -height.toFloat()), 64L) }
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            timeline.performMouseInput { exit() }
            ui.mainClock.advanceTimeBy(500)
            val rest = readLayout(false)
            assertEquals(base.start, rest.start)
            assertEquals(base.end, rest.end)
            ui.runOnIdle { assertEquals(0L, model.playback.positionMs) }

            // Hold the thumb well away from zero, then inspect the first
            // released frames before a stale idle spring could catch up.
            timeline.performTouchInput {
                down(center.copy(x = width * .10f))
                moveTo(center.copy(x = width * .65f), 96)
                moveTo(center.copy(x = width * .75f), 64)
            }
            ui.mainClock.advanceTimeBy(320)
            timeline.performTouchInput { up() }
            repeat(3) {
                ui.mainClock.advanceTimeByFrame()
                ui.waitForIdle()
                val pixels = timeline.captureToImage().toPixelMap()
                val probe = pixels.width * 6 / 10
                assertTrue("Committed fill snapped back on release", (0 until pixels.height).any {
                    pixels[probe, it].red > .48f
                })
            }
            ui.runOnIdle { assertEquals(sample.durationMs * .75, model.playback.positionMs.toDouble(), 1500.0) }
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun wideReadoutTravelsWithThePaintedEdgeAndReturns() = verify(0)
    @Test fun shortReadoutTravelsWithThePaintedEdgeAndReturns() = verify(2)
}
