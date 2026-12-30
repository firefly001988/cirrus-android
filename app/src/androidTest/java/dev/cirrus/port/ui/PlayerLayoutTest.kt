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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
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
    @Test fun smallPortrait() = checkLayout(320, 392)
    @Test fun shortLandscape() = checkLayout(568, 248)
    @Test fun wideLandscape() = checkLayout(786, 286)
    @Test fun narrowSplit() = checkLayout(345, 320)
    @Test fun largeTextAndContrast() = checkLayout(332, 540, 2f, true)
    @Test fun tablet() = checkLayout(1280, 760)
}
