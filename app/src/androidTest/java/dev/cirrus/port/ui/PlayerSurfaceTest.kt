package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.PlayerViewMode
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.ThemeMode
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.player.TonePanel
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.Track
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PlayerSurfaceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]

    private fun frame(name: String, ms: Long = 500) {
        ui.mainClock.advanceTimeBy(ms)
        ui.waitForIdle()
        ui.captureDeviceFrame(name, "surfaces")
    }

    private fun screenBounds(node: SemanticsNodeInteraction): Rect {
        val target = node.fetchSemanticsNode()
        val c = target.layoutInfo.coordinates
        return ui.runOnIdle {
            val root = c.localToScreen(Offset.Zero) - c.localToRoot(Offset.Zero)
            target.boundsInRoot.translate(root)
        }
    }

    @Test fun tinyProgressStaysInsideBothRoundTracks() {
        val model = ui.runOnIdle { vm }
        ui.waitUntil(10000) { model.playback.connected }
        val track = Track(98L, "Morning Light", durationMs = 268000L)
        val background = Color(0xff18212b)
        val miniBackground = Color(0xfff7f8f9)
        ui.runOnIdle {
            model.playback.seekTo(0)
            ui.activity.setContent {
                CirrusTheme {
                    Column(
                        Modifier.fillMaxSize().background(background).windowInsetsPadding(WindowInsets.safeDrawing)
                            .padding(horizontal = 18.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        PlayerTimeline(model, track, Modifier, Color.Gray, Color.White)
                        Spacer(Modifier.height(26.dp))
                        Box(Modifier.fillMaxWidth().background(miniBackground, CardShape).padding(12.dp)) {
                            PlayerTimeline(model, track, Modifier, Color.LightGray, Color.Blue,
                                mini = miniTimelineGeometry(48.dp, 1f))
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        try {
            val tracks = ui.onAllNodesWithContentDescription("播放进度")
            val rail = with(ui.density) { 16.dp.toPx() }
            val painted = mutableListOf<Pair<Int, Int>>()
            for (i in 0..1) {
                val slider = tracks[i]
                val label = if (i == 0) "full" else "mini"
                ui.runOnIdle { model.playback.seekTo(0) }
                slider.performTouchInput { down(center) }
                try {
                    frame("$label-zero")
                    val base = slider.captureToImage().toPixelMap()
                    val position = (track.durationMs * rail * .20f / base.width).toLong()
                    ui.runOnIdle { model.playback.seekTo(position) }
                    frame("$label-small")
                    val early = slider.captureToImage().toPixelMap()
                    ui.runOnIdle { model.playback.seekTo(track.durationMs / 2) }
                    frame("$label-half")
                    val half = slider.captureToImage().toPixelMap()
                    val y = base.height / 2
                    fun changed(x: Int, row: Int) = kotlin.math.abs(base[x, row].red - early[x, row].red) > .07f
                    val first = (0 until (rail * .4f).toInt())
                    val rows = (0 until base.height).count { row -> first.any { changed(it, row) } }
                    painted += rows to first.count { changed(it, y) }
                    assertTrue(kotlin.math.abs(base[base.width/4, y].red - half[base.width/4, y].red) > .18f)
                    assertEquals(base[base.width*3/4, y].red, half[base.width*3/4, y].red, .015f)
                } finally {
                    slider.performTouchInput { cancel() }
                    ui.mainClock.advanceTimeBy(500)
                }
            }
            for ((height, width) in painted) {
                assertTrue("missing start: $painted", width > 0)
                assertTrue("a dot instead of a slice: $painted", height > width * 2)
                assertTrue("square start: $painted vs $rail", height < rail * .86f)
            }
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread { model.playback.seekTo(0) }
        }
    }

    @Test fun playerNoticeSamplesOnlyTheCoveredRegion() {
        val model = ui.runOnIdle { vm }
        var effects by mutableStateOf(true)
        var contrast by mutableStateOf(false)
        var surrounding by mutableStateOf(Color(0xff63384c))
        var covered by mutableStateOf(Color(0xff16795b))
        ui.runOnIdle {
            ui.activity.setContent {
                CompositionLocalProvider(LocalAdvancedEffects provides effects, LocalHighTextContrast provides contrast) {
                    CirrusTheme(darkTheme = false) {
                        NoticeWindow(model) {
                            if (model.showPlayer) Box(
                                Modifier.fillMaxSize().background(surrounding).windowInsetsPadding(WindowInsets.safeDrawing),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Box(Modifier.width(220.dp).height(80.dp).background(covered))
                            }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                model.showPlayer = true
                model.showToast("歌词 · 翻译")
            }
            frame("notice-player")
            val label = ui.onNodeWithText("歌词 · 翻译").assertIsDisplayed()
            fun shade(): Color {
                val box = label.fetchSemanticsNode().boundsInRoot
                val screen = ui.onRoot().captureToImage().toPixelMap()
                val x = (box.right + with(ui.density) { 5.dp.toPx() }).toInt()
                return screen[x, box.center.y.toInt()]
            }
            val dark = shade()
            assertTrue("local green should tint notice: $dark", dark.green > dark.red + .05f)
            ui.runOnIdle {
                surrounding = Color(0xffde6235)
                model.updatePlayerAmbient(List(4) { surrounding })
                model.showToast("歌词 · 翻译")
            }
            frame("notice-outside")
            val same = shade()
            assertEquals(dark.red, same.red, .015f)
            assertEquals(dark.green, same.green, .015f)
            ui.runOnIdle {
                covered = Color(0xffde6235)
                model.showToast("歌词 · 翻译")
            }
            frame("notice-warm")
            val warm = shade()
            assertTrue("underlying region should change the tint: $dark to $warm", warm.red > dark.red + .05f)
            ui.runOnIdle { effects = false }
            frame("notice-solid")
            assertEquals(cirrusColors(true, false).flyout.red, shade().red, .015f)
            ui.runOnIdle { contrast = true }
            frame("notice-contrast")
            assertEquals(Color.Black.red, shade().red, .015f)
            ui.runOnIdle {
                effects = true
                contrast = false
                model.showPlayer = false
            }
            frame("notice-shell")
            val light = shade()
            assertTrue("player $dark / window $light", dark.green < .5f && light.green > .7f)
            ui.mainClock.advanceTimeBy(3000)
            label.assertDoesNotExist()
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                model.showPlayer = false
                model.updatePlayerAmbient(emptyList())
                model.toastMessage = null
            }
        }
    }

    @Test fun playerAudioAndLyricsKeepTheCurrentWindowAndTheme() {
        val model = ui.runOnIdle { vm }
        val track = Track(
            id = 302L, name = "Morning Light",
            artists = listOf(ArtistRef(82L, "Cirrus Studio")),
            coverUrl = "android.resource://dev.cirrus.port.debug/" + R.drawable.menu_browse,
            durationMs = 268000,
        )
        val listener = model.playback.onTrackChanged
        val mode = model.playerViewMode
        val theme = model.themeMode
        val wasDynamic = model.dynamicBackground
        try {
            ui.waitUntil(10000) { model.playback.connected }
            ui.runOnIdle {
                model.push(Route.Settings)
                model.updateThemeMode(ThemeMode.Light)
                model.updatePlayerViewMode(PlayerViewMode.Lyrics)
                model.updateDynamicBackground(true)
                model.playback.onTrackChanged = null
                model.playback.queue.add(track)
            }
            ui.onNodeWithContentDescription("打开播放页").performTouchInput {
                click(Offset(24.dp.toPx(), center.y))
            }
            ui.waitForIdle()
            ui.onNodeWithContentDescription("播放页专辑封面").assertIsDisplayed()
            ui.waitUntil(7000) { model.playerAmbientColors.isNotEmpty() }
            ui.mainClock.autoAdvance = false
            ui.runOnIdle { model.showToast("歌词 · 翻译") }
            frame("player")
            ui.onNodeWithText("歌词 · 翻译").assertIsDisplayed()
            ui.runOnIdle { model.showToast("歌词 · 原文") }
            frame("player-switch")
            ui.onNodeWithText("歌词 · 翻译").assertDoesNotExist()
            ui.onNodeWithText("歌词 · 原文").assertIsDisplayed()
            ui.mainClock.advanceTimeBy(3200)
            ui.mainClock.autoAdvance = true
            ui.onNodeWithText("歌词 · 原文").assertDoesNotExist()
            ui.onNodeWithContentDescription("音量").performClick()
            ui.waitUntil(8000) { !model.audio.loading }
            frame("player-audio")
            val oldOutput = model.audio.outputId
            if (model.audio.devices.size > 1) {
                val output = ui.onNodeWithContentDescription("首选输出设备").performScrollTo()
                val bounds = screenBounds(output)
                val name = model.audio.devices.first { it.id == oldOutput }.name
                output.performClick()
                frame("player-output")
                val selected = ui.onNode(isSelected() and hasText(name))
                val b = screenBounds(selected)
                assertEquals("player field $bounds, menu $b", bounds.left, b.left, 2f)
                assertEquals(bounds.width, b.width, 2f)
                assertTrue("player row $b overlaps $bounds", b.overlaps(bounds))
                selected.performClick()
                ui.waitForIdle()
                selected.assertDoesNotExist()
            }
            if (model.audio.tones != null) {
                val field = ui.onNodeWithContentDescription("均衡器").performScrollTo()
                val face = screenBounds(field)
                field.performClick()
                frame("player-preset")
                val selected = ui.onNode(isSelected() and hasAnyAncestor(isPopup()) and hasClickAction())
                val preset = model.audio.tones
                if (preset?.selection == TonePanel.OFF) {
                    val b = screenBounds(selected)
                    assertEquals("preset field $face, menu $b", face.left, b.left, 2f)
                    assertEquals(face.width, b.width, 2f)
                    assertTrue("preset row $b must stay at $face", b.overlaps(face))
                }
                preset?.presets?.lastOrNull()?.let { last ->
                    ui.onAllNodes(hasText(last) and hasAnyAncestor(isPopup())).onLast()
                        .performScrollTo().assertIsDisplayed()
                    frame("preset-end")
                }
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                ui.waitForIdle()
                field.assertIsDisplayed()
                assertEquals(preset?.selection, model.audio.tones?.selection)
            }
            assertEquals(oldOutput, model.audio.outputId)
            assertFalse(model.playback.isPlaying)
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                model.showPlayer = false
                model.toastMessage = null
                model.playback.queue.remove(track)
                model.playback.onTrackChanged = listener
                model.updatePlayerViewMode(mode)
                model.updateDynamicBackground(wasDynamic)
                model.updateThemeMode(theme)
            }
        }
    }

    private fun openLightPanel(model: CirrusViewModel) {
        ui.waitUntil(10000) { model.playback.connected }
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = false) {
                    MicaBackground {
                        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(24.dp),
                            contentAlignment = Alignment.BottomEnd) {
                            AudioPanelButton(model, false, Color.Black, 36.dp)
                        }
                    }
                }
            }
        }
        ui.onNodeWithContentDescription("音量").performClick()
        ui.waitUntil(8000) { !model.audio.loading }
    }

    @Test fun volumeRevealsTheSameRoundedTrackFromZeroToFull() {
        val model = ui.runOnIdle { vm }
        val initial = model.audio.volume
        try {
            openLightPanel(model)
            val slider = ui.onNodeWithContentDescription("应用音量").assertIsDisplayed()
            val thickness = with(ui.density) { 14.dp.toPx() }
            val radius = (thickness * .5f).toInt()
            fun level(value: Int) = slider.run {
                performSemanticsAction(SemanticsActions.SetProgress) { it(value.toFloat()) }
                frame("volume-$value")
                // The system window can still be moving after Compose is idle.
                // Check the rail's vertical position at its midpoint independently
                // of the horizontal fill being tested.
                lateinit var pixels: PixelMap
                ui.waitUntil(5_000) {
                    pixels = captureToImage().toPixelMap()
                    val x = pixels.width / 2
                    val top = pixels.height / 2 - radius
                    val bottom = pixels.height / 2 + radius
                    pixels[x, top - 2].red - pixels[x, top + 2].red > .05f &&
                        pixels[x, bottom + 2].red - pixels[x, bottom - 2].red > .05f
                }
                pixels
            }
            val zero = level(0)
            val low = level(1)
            val full = level(100)
            // Read the blue foreground in each frame independently. A pixel
            // difference between two popup frames includes background motion.
            fun filled(pixel: Color) = pixel.blue - pixel.red > .16f
            assertFalse("non-empty mute", (0 until zero.width).any { filled(zero[it, zero.height / 2]) })
            val width = (0 until low.width).count { filled(low[it, low.height / 2]) }
            val height = (0 until low.height).count { row -> (0..width.coerceAtMost(low.width - 1)).any { filled(low[it, row]) } }
            assertEquals("1% fill", low.width * .01f, width.toFloat(), 1.5f)
            assertTrue("volume dot or square: $width × $height", height > width * 2 && height < thickness * .96f)
            for (col in listOf(1, full.width / 2, full.width - 2)) {
                assertTrue("unfilled volume at $col", filled(full[col, full.height / 2]))
            }
        } finally {
            ui.runOnUiThread { model.audio.changeVolume(initial) }
        }
    }

    @Test fun nestedOutputMenuIsAnchoredToItsFieldOnScreen() {
        val model = ui.runOnIdle { vm }
        openLightPanel(model)
        frame("panel")
        val field = ui.onNodeWithContentDescription("首选输出设备")
        field.performScrollTo().assertIsDisplayed()
        if (model.audio.devices.size < 2) {
            field.assertIsNotEnabled()
            return
        }
        val current = model.audio.outputId
        val title = model.audio.devices.first { it.id == current }.name
        val button = screenBounds(field)
        field.performClick()
        frame("panel-output")
        val row = ui.onNode(isSelected() and hasText(title)).assertIsDisplayed()
        val selected = screenBounds(row)
        assertEquals("field $button, menu $selected", button.left, selected.left, 2f)
        assertEquals(button.width, selected.width, 2f)
        assertTrue("selected row must overlap the trigger", selected.overlaps(button))
        assertEquals(button.center.y, selected.center.y, 2f)
        row.performClick()
        ui.waitForIdle()
        row.assertDoesNotExist()
        field.assertIsDisplayed()
        assertEquals(current, model.audio.outputId)
    }
}
