package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.PlayerViewMode
import dev.cirrus.port.R
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Resize only the content, leaving the host emulator's configuration untouched. */
class PlayerLayoutTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val sample = Track(
        8077, "午后的航线 · Instrumental Mix", listOf(ArtistRef(91, "Cirrus Studio")),
        coverUrl = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art,
        durationMs = 3_810_000,
    )
    private fun checkLayout(w: Int, h: Int, font: Float = 1f, contrast: Boolean = false) {
        val model = ui.runOnIdle { vm }
        val initialMode = model.playerViewMode
        val listener = model.playback.onTrackChanged
        val screen = ui.onNodeWithTag("safe-display")
        fun frame(suffix: String) {
            ui.mainClock.advanceTimeBy(740)
            ui.captureDeviceFrame("panel-$w-$h-$suffix", "panels")
        }
        fun bounds(label: String): Rect =
            ui.onNodeWithContentDescription(label).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        try {
            ui.runOnIdle {
                model.playback.onTrackChanged = null
                model.playback.queue.add(sample)
                model.updatePlayerViewMode(PlayerViewMode.Lyrics)
                ui.activity.setContent {
                    BoxWithConstraints(
                        Modifier.fillMaxSize().background(Color(0xFFF1F3F6)).windowInsetsPadding(WindowInsets.safeDrawing),
                        contentAlignment = Alignment.Center,
                    ) {
                        val scale = minOf(constraints.maxWidth / w.toFloat(), constraints.maxHeight / h.toFloat())
                        CompositionLocalProvider(
                            LocalDensity provides Density(scale, font),
                            LocalAdvancedEffects provides false,
                            LocalHighTextContrast provides contrast,
                        ) {
                            Box(Modifier.size(w.dp, h.dp).testTag("safe-display")) {
                                PlayerScreen(model)
                            }
                        }
                    }
                }
            }
            ui.waitForIdle()
            frame("lyrics")
            val window = screen.fetchSemanticsNode().boundsInRoot
            val scale = window.width / w
            val art = bounds("播放页专辑封面")
            assertEquals("Keep the cover square", art.height, art.width, 1.5f)
            assertTrue("Keep the cover operable at $w × $h", art.width >= 39f * scale)
            val transport = listOf("切换播放模式", "上一曲", "播放", "下一曲", "音量").map(::bounds)
            for ((index, hit) in transport.withIndex()) {
                assertTrue("$w × $h command $index lost its hit target: $hit", hit.width >= 26f * scale)
                assertTrue(window.contains(hit.center))
                if (index > 0) assertTrue(transport[index - 1].right <= hit.left + 1f)
            }
            val fontButton = bounds("歌词字号")
            val modeButton = bounds("歌词显示模式")
            assertTrue("Mode button clipped or obscured at $w × $h", modeButton.height >= 39f * scale)
            assertTrue(fontButton.bottom < modeButton.top)
            assertEquals(fontButton.center.x, modeButton.center.x, 1.1f)
            assertFalse(art.overlaps(fontButton))
            assertFalse(bounds("播放队列").overlaps(modeButton))
            ui.onNodeWithContentDescription("播放队列").performClick()
            frame("queue")
            bounds("播放队列")
            ui.onNodeWithContentDescription("封面").performClick()
            frame("cover")
            val expanded = bounds("播放页专辑封面")
            assertTrue(expanded.width + 1f >= art.width)
            assertFalse(expanded.overlaps(bounds("播放")))
            bounds("歌词")
        } finally {
            ui.runOnUiThread {
                model.updatePlayerViewMode(initialMode)
                model.playback.queue.remove(sample)
                model.playback.onTrackChanged = listener
            }
        }
    }
    private fun checkQueueTransition(w: Int, h: Int, rtl: Boolean = false) {
        val model = ui.runOnIdle { vm }
        val initialMode = model.playerViewMode
        val listener = model.playback.onTrackChanged
        val next = sample.copy(id = 8078, name = "队列中的下一首")
        val sign = if (rtl) -1f else 1f
        fun lyrics() = ui.onNodeWithContentDescription("歌词字号").fetchSemanticsNode().positionInRoot
        fun song() = ui.onNodeWithText(next.name, useUnmergedTree = true).fetchSemanticsNode().positionInRoot
        fun switch(label: String) {
            ui.onNodeWithContentDescription(label).performClick()
            ui.mainClock.advanceTimeBy(80)
            ui.waitForIdle()
        }
        try {
            ui.runOnIdle {
                model.playback.onTrackChanged = null
                model.playback.queue.addAll(listOf(sample, next))
                model.updatePlayerViewMode(PlayerViewMode.Lyrics)
                ui.activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val scale = minOf(constraints.maxWidth / w.toFloat(), constraints.maxHeight / h.toFloat())
                        CompositionLocalProvider(
                            LocalDensity provides Density(scale),
                            LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                            LocalAdvancedEffects provides true,
                            LocalDirectionalListMotion provides true,
                        ) {
                            Box(Modifier.size(w.dp, h.dp)) { PlayerScreen(model) }
                        }
                    }
                }
            }
            ui.waitForIdle()
            ui.mainClock.autoAdvance = false
            val lyricsRest = lyrics()
            switch("播放队列")
            val exitingLyrics = lyrics()
            val enteringSong = song()
            if (!rtl) ui.captureDeviceFrame("queue-enter-$w-$h", "panels")
            ui.mainClock.advanceTimeBy(500)
            val songRest = song()
            assertEquals("Queue rows must not rise independently of the pane", songRest.y, enteringSong.y, 1f)
            assertTrue("Queue must enter from the end", (enteringSong.x - songRest.x) * sign > 1f)
            assertTrue("Lyrics must exit towards the start", (lyricsRest.x - exitingLyrics.x) * sign > 1f)
            switch("歌词")
            val enteringLyrics = lyrics()
            val exitingSong = song()
            if (!rtl) ui.captureDeviceFrame("queue-exit-$w-$h", "panels")
            assertEquals(songRest.y, exitingSong.y, 1f)
            assertEquals(lyricsRest.y, enteringLyrics.y, 1f)
            assertTrue("Queue must return towards the end", (exitingSong.x - songRest.x) * sign > 1f)
            assertTrue("Lyrics must return from the start", (lyricsRest.x - enteringLyrics.x) * sign > 1f)
            ui.mainClock.advanceTimeBy(500)
            assertEquals(lyricsRest.x, lyrics().x, 1f)
            ui.onNodeWithText(next.name).assertDoesNotExist()
            if (!rtl) {
                // The phone cover changes size and recentres its controls here.
                // The list itself must still travel horizontally.
                ui.onNodeWithContentDescription("封面").performClick()
                ui.mainClock.advanceTimeBy(500)
                val cover = ui.onNodeWithContentDescription("播放页专辑封面").fetchSemanticsNode().id
                ui.onNodeWithContentDescription("播放队列").performClick()
                ui.mainClock.advanceTimeBy(160)
                val fromCover = song()
                ui.mainClock.advanceTimeBy(400)
                assertEquals("Opening queue from cover", song().y, fromCover.y, 2f)
                assertTrue("Queue should slide in from the side", fromCover.x > song().x + 1f)
                ui.onNodeWithContentDescription("封面").performClick()
                ui.mainClock.advanceTimeBy(128)
                assertEquals("Returning from queue to cover", songRest.y, song().y, 2f)
                assertTrue("Queue should slide back out", song().x > songRest.x + 1f)
                ui.mainClock.advanceTimeBy(500)
                ui.onNodeWithText(next.name).assertDoesNotExist()
                assertEquals(cover, ui.onNodeWithContentDescription("播放页专辑封面").fetchSemanticsNode().id)
            }
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                model.updatePlayerViewMode(initialMode)
                model.playback.queue.removeAll(listOf(sample, next))
                model.playback.onTrackChanged = listener
            }
        }
    }

    @Test fun queueSlidesAsOnePaneOnTablet() = checkQueueTransition(1280, 760)
    @Test fun queueSlidesAsOnePaneOnPhone() = checkQueueTransition(390, 840)
    @Test fun queueStaysLevelOnTallPhone() = checkQueueTransition(430, 980)
    @Test fun queueStaysLevelInShortWindow() = checkQueueTransition(360, 496)
    @Test fun queueFollowsMirroredTabs() = checkQueueTransition(1280, 760, rtl = true)

    @Test fun smallPortrait() = checkLayout(320, 392)
    @Test fun shortLandscape() = checkLayout(568, 248)
    @Test fun wideLandscape() = checkLayout(786, 286)
    @Test fun narrowSplit() = checkLayout(345, 320)
    @Test fun largeTextAndContrast() = checkLayout(332, 540, 2f, true)
    @Test fun tablet() = checkLayout(1280, 760)
}
