package dev.cirrus.port

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Test the Android activity itself with an unprepared, local artwork-only queue. */
class PlayerConnectionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val art = "android.resource://dev.cirrus.port.debug/" + R.drawable.menu_browse
    private val track = Track(
        801, "Cloud Atlas", listOf(ArtistRef(77, "Cirrus Studio")), AlbumRef(98, "Skyline", art), art, 172000,
    )
    private val mini get() = ui.onNodeWithContentDescription("打开播放页")
    private val large get() = ui.onNodeWithContentDescription("播放页专辑封面")

    private fun frame(name: String, delta: Long) {
        ui.mainClock.advanceTimeBy(delta)
        ui.waitForIdle()
        ui.captureDeviceFrame(name, "connection")
    }

    private fun bounds(node: SemanticsNodeInteraction): Rect {
        val c = node.fetchSemanticsNode().layoutInfo.coordinates
        return ui.runOnIdle {
            Rect(c.localToRoot(Offset.Zero), c.localToRoot(Offset(c.size.width.toFloat(), c.size.height.toFloat())))
        }
    }

    @Test fun coverAndGestureBothOpenAndReverseWithoutChangingTracks() {
        val model = ui.runOnIdle { vm }
        val oldMode = model.playerViewMode
        val oldMotion = model.connectedPlayerMotion
        val oldListener = model.playback.onTrackChanged
        val saver = model.batterySaver
        try {
            ui.runOnIdle {
                model.push(Route.Settings)
                model.updateBatterySaver(false)
                model.updateConnectedPlayerMotion(true)
                model.updatePlayerViewMode(PlayerViewMode.Lyrics)
                model.playback.onTrackChanged = null
                model.playback.queue.add(track)
            }
            ui.waitForIdle()
            ui.mainClock.autoAdvance = false
            frame("cover-00-mini", 1000)
            val artwork = ui.onNodeWithContentDescription(track.name, useUnmergedTree = true)
            val source = bounds(artwork)
            val id = artwork.fetchSemanticsNode().id
            mini.performTouchInput { click(Offset(24.dp.toPx(), center.y)) }
            frame("cover-start", 64)
            frame("cover-01-opening", 64)
            val early = bounds(large)
            frame("cover-blend", 64)
            frame("cover-02-half", 80)
            val mid = bounds(large)
            frame("cover-03-arriving", 96)
            frame("tint-mid", 64)
            frame("tint-late", 96)
            frame("cover-04-open", 176)
            val target = bounds(large)
            assertEquals("The same cover must stay mounted", id, artwork.fetchSemanticsNode().id)
            assertEquals(target.center.x, bounds(artwork).center.x, 1.5f)
            assertEquals(target.center.y, bounds(artwork).center.y, 1.5f)
            assertTrue("connected sizes $source $early $mid $target",
                source.width < early.width && early.width < mid.width && mid.width < target.width)
            assertTrue("cover moves up", source.center.y > mid.center.y && mid.center.y > target.center.y)
            large.performTouchInput { click(center) }
            frame("cover-05-close", 192)
            frame("cover-06-reverse", 144)
            val returning = bounds(large)
            assertTrue(returning.width in source.width..target.width)
            frame("return-01", 128)
            frame("return-02", 64)
            frame("return-03", 64)
            frame("return-04", 48)
            frame("cover-07-rest", 112)
            assertEquals("No replacement cover at rest", id, artwork.fetchSemanticsNode().id)
            assertEquals(source, bounds(artwork))
            large.assertDoesNotExist()
            mini.performTouchInput {
                val down = Offset(24.dp.toPx(), center.y)
                swipe(down, down.copy(y = down.y - 124.dp.toPx()), 260)
            }
            frame("cover-08-swipe", 680)
            large.assertIsDisplayed().performTouchInput { swipeDown() }
            frame("cover-09-dismissed", 680)
            large.assertDoesNotExist()
            ui.runOnIdle {
                assertFalse(model.showPlayer)
                assertEquals(track, model.currentTrack)
                assertFalse(model.playback.isPlaying)
                model.updateConnectedPlayerMotion(false)
                model.showPlayer = true
            }
            frame("legacy-opening", 208)
            val slide = bounds(large)
            assertEquals(target.width, slide.width, 2f)
            assertTrue(slide.top > target.top)
            frame("legacy-open", 512)
            large.performTouchInput { click(center) }
            frame("legacy-closing", 224)
            frame("legacy-closed", 512)
            large.assertDoesNotExist()
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                model.showPlayer = false
                model.playback.queue.remove(track)
                model.playback.onTrackChanged = oldListener
                model.updateConnectedPlayerMotion(oldMotion)
                model.updatePlayerViewMode(oldMode)
                model.updateBatterySaver(saver)
            }
        }
    }

    @Test fun coverRemainsVisibleAcrossLyricsAndQueueInBothDirections() {
        val model = ui.runOnIdle { vm }
        val originalMode = model.playerViewMode
        val connected = model.connectedPlayerMotion
        val oldListener = model.playback.onTrackChanged
        val saver = model.batterySaver
        ui.activity.withTestArtwork(512, 512) { url ->
            val sample = track.copy(coverUrl = url)
            try {
                ui.runOnIdle {
                    model.push(Route.Settings)
                    model.updateBatterySaver(false)
                    model.updateConnectedPlayerMotion(true)
                    model.updatePlayerViewMode(PlayerViewMode.Cover)
                    model.playback.onTrackChanged = null
                    model.playback.queue.add(sample)
                }
                // On narrow phones the centre of the bar can be a transport
                // button. Hit the same cover area at every screen width.
                mini.performTouchInput { click(Offset(24.dp.toPx(), center.y)) }
                ui.waitUntil(5_000) { ui.onAllNodesWithContentDescription("播放页专辑封面").fetchSemanticsNodes().isNotEmpty() }
                ui.waitForIdle()
                fun visible(): Boolean {
                    val pixels = large.captureToImage().toPixelMap()
                    val mid = pixels.height / 2
                    return listOf(1, 5, 9).all { pixels[pixels.width * it / 10, mid].isTestArtwork() }
                }
                ui.waitUntil(8_000) { visible() }
                ui.mainClock.autoAdvance = false
                val artwork = ui.onNodeWithContentDescription(track.name, useUnmergedTree = true)
                val id = artwork.fetchSemanticsNode().id
                val start = bounds(large)
                val progress = ui.onNodeWithContentDescription("播放进度")
                fun checkFrame(stage: String): Rect {
                    val hit = bounds(large)
                    val visual = bounds(artwork)
                    assertEquals("remounted at $stage", id, artwork.fetchSemanticsNode().id)
                    assertEquals("horizontal $stage", hit.center.x, visual.center.x, 1.5f)
                    assertEquals("vertical $stage", hit.center.y, visual.center.y, 1.5f)
                    assertTrue("blank cover at $stage, $visual", visual.width > 0f && visible())
                    val rail = bounds(progress)
                    val paint = rail.copy(top = rail.bottom - with(ui.density) { 8.dp.toPx() })
                    assertFalse("cover crosses progress at $stage, $visual vs $paint", visual.overlaps(paint))
                    return visual
                }
                fun change(label: String, key: String) {
                    val origin = bounds(artwork).center
                    ui.onNodeWithContentDescription(label).performClick()
                    val path = mutableListOf<Offset>()
                    var time = 0L
                    for (ms in listOf(16L, 32L, 48L, 64L, 112L, 192L, 320L, 416L, 560L)) {
                        ui.mainClock.advanceTimeBy(ms - time)
                        time = ms
                        ui.waitForIdle()
                        if (ms == 48L || ms == 112L || ms == 560L) ui.captureDeviceFrame("mode-$key-$ms", "connection")
                        path.add(checkFrame("$key +$ms").center)
                    }
                    // A one-frame jump to the target and back would reverse this path.
                    val distance = path.map { (it - path.last()).getDistance() }
                    assertTrue("$key jumps: $distance", distance.zipWithNext().all { (a, b) -> b < a + 3f })
                    val total = (origin - path.last()).getDistance()
                    assertTrue("$key skipped the start: $distance", distance[3] + 2f >= total * .60f)
                }
                change("歌词", "lyrics")
                change("封面", "from-lyrics")
                change("播放队列", "queue")
                change("封面", "from-queue")
                assertEquals(start, bounds(large))
                // A second press can arrive well before the first 400 ms move is finished.
                for (label in listOf("歌词", "封面", "播放队列", "封面")) {
                    ui.onNodeWithContentDescription(label).performClick()
                    ui.mainClock.advanceTimeBy(112)
                    ui.waitForIdle()
                    checkFrame("interrupted $label")
                }
                ui.mainClock.advanceTimeBy(500)
                ui.waitForIdle()
                assertEquals(start, checkFrame("rest"))
            } finally {
                ui.mainClock.autoAdvance = true
                ui.runOnUiThread {
                    model.showPlayer = false
                    model.playback.queue.remove(sample)
                    model.playback.onTrackChanged = oldListener
                    model.updateConnectedPlayerMotion(connected)
                    model.updatePlayerViewMode(originalMode)
                    model.updateBatterySaver(saver)
                }
            }
        }
    }

    @Test fun aLightPageAndDarkPlayerBlendProgressivelyInBothDirections() {
        val model = ui.runOnIdle { vm }
        val theme = model.themeMode
        val listener = model.playback.onTrackChanged
        val mode = model.playerViewMode
        val effects = model.batterySaver
        val connected = model.connectedPlayerMotion
        val ambient = model.dynamicBackground
        // The static material is nearly black. Sample a clear area of the
        // lyrics pane, away from both the travelling artwork and the text.
        fun sample(fullscreen: Boolean): Float {
            val pixels = ui.onRoot().captureToImage().toPixelMap()
            if (fullscreen) {
                // The background extends behind the system bars. The light settings
                // page must not show through any of the four physical corners.
                for (x in listOf(0, pixels.width - 1)) for (y in listOf(0, pixels.height - 1)) {
                    assertTrue("settings visible at ($x, $y)", pixels[x, y].green < .35f)
                }
            }
            val x = (pixels.width * .87f).toInt()
            val y = (pixels.height * .71f).toInt()
            return (-4..4).map { pixels[x + it, y].green }.average().toFloat()
        }
        fun ramp(opening: Boolean) {
            ui.mainClock.advanceTimeBy(if (opening) 272 else 64)
            val values = (0..13).map { i ->
                if (i > 0) ui.mainClock.advanceTimeBy(32)
                ui.waitForIdle()
                if (i in listOf(0, 3, 6, 9, 13)) {
                    val label = if (opening) "darken" else "lighten"
                    ui.captureDeviceFrame("$label-$i", "connection")
                }
                sample(fullscreen = opening && i == 13)
            }
            val ordered = if (opening) values else values.reversed()
            assertTrue("Both endpoints $ordered", ordered.first() > .85f && ordered.last() < .16f)
            assertTrue("Intermediate tones $ordered", ordered.count { it in .16f..0.86f } >= 5)
            assertTrue("No single jump $ordered", ordered.zipWithNext().all { (a, b) -> a - b in -.05f..0.19f })
        }
        try {
            ui.runOnIdle {
                model.push(Route.Settings)
                model.updateThemeMode(ThemeMode.Light)
                model.updateBatterySaver(false)
                model.updateConnectedPlayerMotion(true)
                model.updateDynamicBackground(false)
                model.updatePlayerViewMode(PlayerViewMode.Lyrics)
                model.playback.onTrackChanged = null
                model.playback.queue.add(track)
            }
            ui.waitForIdle()
            ui.mainClock.autoAdvance = false
            ui.mainClock.advanceTimeBy(1000)
            // The bar's geometric centre can be the Like button at 360 dp.
            mini.performTouchInput { click(Offset(24.dp.toPx(), center.y)) }
            ui.runOnIdle { assertTrue(model.showPlayer) }
            ramp(true)
            large.performTouchInput { click(center) }
            ramp(false)
            ui.mainClock.advanceTimeBy(400)
            mini.assertIsDisplayed()
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                model.showPlayer = false
                model.playback.queue.remove(track)
                model.playback.onTrackChanged = listener
                model.updateThemeMode(theme)
                model.updatePlayerViewMode(mode)
                model.updateDynamicBackground(ambient)
                model.updateConnectedPlayerMotion(connected)
                model.updateBatterySaver(effects)
            }
        }
    }

    @Test fun transitionChoicesAreIndependentAndPersisted() {
        val model = ui.runOnIdle { vm }
        val original = model.connectedPlayerMotion to model.directionalListMotion
        try {
            ui.runOnIdle {
                model.updateConnectedPlayerMotion(true)
                model.updateDirectionalListMotion(true)
                model.push(Route.Settings)
            }
            ui.onNodeWithText("设置").assertIsDisplayed()
            val list = ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("主题")))
            list.performScrollToIndex(1)
            ui.onNodeWithText("封面展开（默认）").performScrollTo().performClick()
            frame("motion-choice", 416)
            ui.onNodeWithText("上下滑动").performClick()
            ui.waitForIdle()
            assertFalse(model.prefs.getBoolean("connected_player_motion", true))
            assertTrue(model.directionalListMotion)
            ui.onNodeWithText("WinUI 3（默认）").performScrollTo().performClick()
            ui.onNodeWithText("经典淡入").performClick()
            ui.waitForIdle()
            assertFalse(model.prefs.getBoolean("directional_list_motion", true))
            ui.onNodeWithText("上下滑动").performScrollTo().performClick()
            ui.onNodeWithText("封面展开（默认）").performClick()
            ui.waitForIdle()
            assertTrue(model.connectedPlayerMotion)
            assertFalse(model.directionalListMotion)
        } finally {
            ui.runOnUiThread {
                model.updateConnectedPlayerMotion(original.first)
                model.updateDirectionalListMotion(original.second)
            }
        }
    }
}
