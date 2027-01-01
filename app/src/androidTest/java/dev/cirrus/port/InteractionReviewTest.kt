package dev.cirrus.port

import android.content.ComponentName
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.platform.app.InstrumentationRegistry
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.player.PlaybackService
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Replays the reported interactions with a paused queue. No audio URL or account is required. */
@OptIn(ExperimentalTestApi::class)
class InteractionReviewTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val sample = Track(
        id = 301, name = "Night Window",
        artists = listOf(ArtistRef(1, "Cirrus"), ArtistRef(2, "Studio")),
        album = AlbumRef(id = 302, name = "Cloud Forms"),
        coverUrl = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art,
        durationMs = 180_000,
    )

    private fun frame(name: String, delta: Long) {
        ui.mainClock.advanceTimeBy(delta)
        ui.waitForIdle()
        ui.captureDeviceFrame(name, directoryName = "review")
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test
    fun oneTimelineFollowsTheArtwork() {
        val model = ui.runOnIdle { vm }
        ui.waitUntil(10_000) { model.playback.connected }
        // Keep a real, paused timeline while scrubbing. Clearing the session would
        // explicitly remove its queue and dock.
        val file = silentWav(ui.activity.cacheDir, seconds = (sample.durationMs / 1000).toInt())
        val controller = ui.runOnIdle {
            val token = SessionToken(ui.activity, ComponentName(ui.activity, PlaybackService::class.java))
            MediaController.Builder(ui.activity, token).buildAsync()
        }.get(10, TimeUnit.SECONDS)
        val previousListener = model.playback.onTrackChanged
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                model.push(Route.Settings)
                model.playback.queue.add(sample)
                model.playback.onTrackChanged = null
                controller.pause()
                controller.setMediaItem(
                    MediaItem.Builder().setMediaId(sample.id.toString()).setUri(android.net.Uri.fromFile(file)).build(),
                    54_000L,
                )
                controller.prepare()
            }
            ui.waitUntil(10_000) {
                model.playback.durationMs == sample.durationMs && model.playback.positionMs == 54_000L &&
                    model.playback.streamLabelFor(sample.id).isNotEmpty()
            }
            frame("bar-00-rest", 1000)
            val bar = ui.onNodeWithContentDescription("打开播放页")
            bar.performMouseInput { enter(center) }
            frame("bar-01-enter", 128)
            frame("bar-02-mid", 112)
            frame("bar-03-hover", 416)
            ui.runOnIdle { assertEquals(54_000L, model.playback.positionMs) }
            val timeline = ui.onNodeWithContentDescription("播放进度")
            timeline.assertIsDisplayed()
            val title = ui.onNodeWithText(sample.name, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val slider = timeline.fetchSemanticsNode().boundsInRoot
            assertEquals("Timeline and title must share a leading edge", title.left, slider.left, 1.5f)
            timeline.performMouseInput {
                moveTo(center.copy(x = width * 0.70f))
                press()
                release()
            }
            ui.mainClock.advanceTimeBy(112)
            ui.runOnIdle { assertEquals(0.70f, model.playback.positionMs.toFloat() / sample.durationMs, 0.02f) }
            ui.runOnIdle { model.playback.seekTo(54_000) }
            ui.mainClock.advanceTimeBy(500)
            bar.performMouseInput {
                moveTo(center.copy(y = -height.toFloat()))
                exit()
            }
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            frame("bar-04-return", 160)
            frame("bar-05-restored", 800)
            ui.onNodeWithContentDescription("播放进度").assertDoesNotExist()
            // Switch directions during the entrance. The slider must not remain clickable.
            bar.performMouseInput { enter(center) }
            ui.mainClock.advanceTimeBy(160)
            bar.performMouseInput { moveTo(center.copy(y = -height.toFloat())); exit() }
            ui.mainClock.advanceTimeBy(600)
            ui.onNodeWithContentDescription("播放进度").assertDoesNotExist()

            // The pointer may cross the entire surface boundary while still
            // seeking. Neither the hover geometry nor the seek target may collapse.
            bar.performMouseInput { enter(center) }
            ui.mainClock.advanceTimeBy(650)
            timeline.performMouseInput {
                moveTo(center)
                press()
                moveTo(center.copy(x = width * .65f), 50)
                moveTo(center.copy(x = width * .81f, y = -120.dp.toPx()), 50)
            }
            frame("bar-drag-outside", 650)
            assertEquals(slider, timeline.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
            timeline.performMouseInput { release() }
            frame("bar-release-outside", 650)
            timeline.assertDoesNotExist()
            ui.runOnIdle {
                assertEquals(.81f, model.playback.positionMs.toFloat() / sample.durationMs, .02f)
                assertFalse(model.showPlayer)
                assertFalse(model.playback.isPlaying)
            }
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                controller.clearMediaItems()
                controller.release()
                model.playback.onTrackChanged = previousListener
                model.playback.queue.clear()
            }
            file.delete()
        }
    }

    @Test
    fun comboSelectionAndDismissal() {
        val model = ui.runOnIdle { vm }
        val oldTheme = model.themeMode
        val oldFont = model.prefs.getString("display_font", null)
        try {
            ui.runOnIdle {
                model.updateThemeMode(ThemeMode.Light)
                model.push(Route.Settings)
            }
            ui.waitForIdle()
            val font = ui.onNodeWithText(oldFont ?: "HarmonyOS Sans SC")
            font.performScrollTo()
            ui.mainClock.autoAdvance = false
            font.performClick()
            ui.mainClock.advanceTimeBy(48)
            ui.waitForIdle()
            frame("combo-01-enter", 80)
            frame("combo-02-font", 336)
            ui.onNode(hasText(oldFont ?: "HarmonyOS Sans SC") and isSelected()).assertIsDisplayed()
            val other = if (oldFont == "默认字体") "HarmonyOS Sans SC" else "默认字体"
            ui.onNodeWithText(other).assertIsDisplayed().performClick()
            frame("combo-03-closing", 96)
            frame("combo-04-selected", 256)
            ui.onNodeWithText(other).assertIsDisplayed()
            ui.runOnIdle {
                assertTrue(model.prefs.getString("display_font", null) == other)
                model.updateThemeMode(ThemeMode.Dark)
            }
            frame("combo-05-dark", 720)
            val language = ui.onNodeWithText(model.prefs.getString("display_language", null) ?: "匹配系统设置（默认）")
            language.performClick()
            ui.mainClock.advanceTimeBy(48)
            ui.waitForIdle()
            frame("combo-06-language", 384)
            ui.onNodeWithText("简体中文").assertIsDisplayed()
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            frame("combo-07-exit", 96)
            frame("combo-08-dismissed", 280)
            ui.onNodeWithText("简体中文").assertDoesNotExist()
            ui.onNodeWithText("显示字体").assertExists()
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                model.updateDisplayFont(oldFont ?: "HarmonyOS Sans SC")
                model.prefs.edit().putString("display_font", oldFont).apply()
                model.updateThemeMode(oldTheme)
            }
        }
    }

    @Test
    fun trackMenuDismissesTogetherWithItsSubmenu() {
        val model = ui.runOnIdle { vm }
        val oldTheme = model.themeMode
        try {
            ui.mainClock.autoAdvance = false
            ui.runOnIdle {
                model.push(Route.Settings)
                model.updateThemeMode(ThemeMode.Dark)
            }
            frame("menu-00-base", 1000)
            fun openMenu() = ui.runOnIdle {
                val root = ui.activity.window.decorView
                val left = root.width * 0.36f
                val top = root.height * 0.22f
                model.openTrackMenu(sample, Rect(left, top, left + 40, top + 40), fromPlayer = true)
            }
            fun back() = ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            openMenu()
            frame("menu-01-opening", 80)
            frame("menu-02-open", 320)
            val item = ui.onNodeWithText("表演者")
            val rowTop = item.fetchSemanticsNode().boundsInRoot.top
            item.performClick()
            frame("menu-03-submenu", 350)
            val second = ui.onNodeWithText("Studio").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(rowTop + with(ui.density) { 34.dp.toPx() }, second.top, 2f)
            back()
            frame("menu-04-subclosing", 64)
            frame("menu-05-subclosed", 250)
            ui.onNodeWithText("Studio").assertDoesNotExist()
            back()
            frame("menu-06-exit", 64)
            assertEquals("No reverse translation during fade", rowTop, item.fetchSemanticsNode().boundsInRoot.top, 0.5f)
            frame("menu-07-exit", 80)
            frame("menu-08-dismissed", 208)
            ui.runOnIdle { assertNull(model.trackMenu) }
            openMenu()
            ui.mainClock.advanceTimeBy(64)
            back()
            ui.mainClock.advanceTimeBy(320)
            ui.runOnIdle { assertNull(model.trackMenu) }
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread { model.closeTrackMenu(); model.updateThemeMode(oldTheme) }
        }
    }

    @Test
    fun sideNavigationTransition() {
        val model = ui.runOnIdle { vm }
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { model.selectTab(AppTab.ForYou) }
        frame("rail-00-before", 900)
        val oldBounds = ui.onNode(hasText("个性推荐") and isSelected()).fetchSemanticsNode().boundsInRoot
        // Sample inside the highlight, well left of the icon. A transparent-black color tween
        // produces an intermediate dark patch even though neither endpoint is dark.
        fun swatch(): Float {
            val map = ui.onRoot().captureToImage().toPixelMap()
            val x = (oldBounds.left + oldBounds.width * 0.16f).toInt()
            val y = oldBounds.center.y.toInt()
            val color = map[x, y]
            return (color.red + color.green + color.blue) / 3
        }
        val before = swatch()
        val target = ui.onNodeWithText("音乐云盘")
        target.performTouchInput { down(center) }
        frame("rail-01-press", 176)
        target.performTouchInput { up() }
        frame("rail-02-switch", 64)
        val first = swatch()
        frame("rail-03-switch", 80)
        val second = swatch()
        frame("rail-04-switch", 32)
        frame("rail-05-selected", 480)
        val after = swatch()
        val range = (minOf(before, after) - 0.03f)..(maxOf(before, after) + 0.03f)
        assertTrue("Highlight flashed outside endpoint colors: $before $first $second $after",
            first in range && second in range)
        ui.onNode(hasText("音乐云盘") and isSelected()).assertIsDisplayed()
        ui.runOnIdle { assertTrue(model.currentTab == AppTab.CloudDrive) }
        ui.mainClock.autoAdvance = true
    }
}
