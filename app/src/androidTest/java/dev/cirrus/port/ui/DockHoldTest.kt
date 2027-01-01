package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.Track
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DockHoldTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun scrubIsRelativeClampedAndCommittedOnceOrCancelled() {
        var preview: Long? = null
        val seeks = mutableListOf<Long>()
        var opens = 0
        var track by mutableLongStateOf(1L)
        ui.runOnIdle {
            ui.activity.setContent {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(280.dp, 64.dp).testTag("dock")
                        .holdToSeek(track, 100000, { 32000 }, { preview = it }, seeks::add)
                        .playerSwipe(opening = true) { opens++ }
                        .clickable { opens++ })
                }
            }
        }
        val dock = ui.onNodeWithTag("dock").assertIsDisplayed()
        fun start() {
            dock.performTouchInput { down(Offset(width * .2f, center.y)) }
            ui.mainClock.advanceTimeBy(800)
            ui.runOnIdle { assertEquals(32000L, preview) }
        }
        start()
        dock.performTouchInput { moveBy(Offset(width * .15f, 0f), 50) }
        ui.runOnIdle {
            assertTrue(preview!! in 46998L..47002L)
            assertTrue(seeks.isEmpty())
        }
        dock.performTouchInput { moveBy(Offset(width * .9f, -height * 2f), 80); up() }
        ui.runOnIdle {
            assertEquals(listOf(100000L), seeks)
            assertNull(preview)
        }
        start()
        dock.performTouchInput { moveBy(Offset(-width * .8f, 0f), 60); up() }
        start()
        dock.performTouchInput { up() }
        start()
        dock.performTouchInput { moveBy(Offset(width * .23f, 0f), 40); cancel() }
        start()
        ui.runOnIdle { track++ }
        dock.performTouchInput { up() }
        ui.runOnIdle {
            assertEquals(listOf(100000L, 0L), seeks)
            assertNull(preview)
            assertEquals(0, opens)
        }
        dock.performTouchInput { click() }
        dock.performTouchInput { swipe(center, Offset(center.x, -height.toFloat()), 180) }
        ui.runOnIdle { assertEquals(2, opens) }
    }

    @Test fun actualDockUsesHoverGeometryAndLeavesThePlayerClosed() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        ui.waitUntil(10_000) { model.playback.connected }
        val old = model.playback.onTrackChanged
        val sample = Track(9788, "Dock test", durationMs = 120000,
            coverUrl = "android.resource://dev.cirrus.port.debug/" + R.drawable.menu_browse)
        val dock = ui.onNodeWithContentDescription("打开播放页")
        try {
            ui.runOnIdle {
                model.push(Route.Settings)
                model.playback.onTrackChanged = null
                model.playback.queue.add(sample)
            }
            ui.mainClock.advanceTimeBy(1000)
            val art = ui.onNodeWithContentDescription(sample.name, useUnmergedTree = true)
            val small = art.fetchSemanticsNode().boundsInRoot.width
            dock.performTouchInput { down(Offset(20.dp.toPx(), center.y)) }
            ui.mainClock.advanceTimeBy(1250)
            val expanded = art.fetchSemanticsNode().boundsInRoot.width
            assertEquals(small + with(ui.density) { 20.dp.toPx() }, expanded, 2f)
            ui.onNodeWithContentDescription("播放进度").assertIsDisplayed()
            dock.performTouchInput { moveBy(Offset(width * .25f, -height * 2f), 60) }
            ui.waitForIdle()
            assertEquals(0L, model.playback.positionMs)
            ui.onNodeWithText("0:30 / 2:00", useUnmergedTree = true).assertIsDisplayed()
            ui.captureDeviceFrame("mini-hold", "updates")
            dock.performTouchInput { up() }
            ui.mainClock.advanceTimeBy(600)
            ui.runOnIdle {
                assertFalse(model.showPlayer)
                assertTrue(model.playback.positionMs in 29997L..30003L)
            }
            assertEquals(small, art.fetchSemanticsNode().boundsInRoot.width, 2f)
        } finally {
            ui.runOnIdle {
                model.showPlayer = false
                model.playback.queue.remove(sample)
                model.playback.onTrackChanged = old
                model.back()
            }
        }
    }
}
