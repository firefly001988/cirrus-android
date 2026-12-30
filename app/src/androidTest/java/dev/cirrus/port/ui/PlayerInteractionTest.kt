package dev.cirrus.port.ui

import android.content.ComponentName
import android.media.AudioManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.PlayerViewMode
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.player.PlaybackService
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Real activities with local cover data only. No media is requested or played. */
@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class PlayerInteractionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val sample = Track(
        9025L, "Cloud Atlas", artists = listOf(ArtistRef(8,"Cirrus Studio")),
        coverUrl = "android.resource://dev.cirrus.port.debug/" + R.drawable.menu_browse,
        durationMs = 3_664_000L,
    )

    private fun frame(key: String, ms: Long = 488) {
        ui.mainClock.advanceTimeBy(ms)
        ui.captureDeviceFrame(key, "player-controls")
    }

    @Test fun rangeExposesProgressAndSupportsKeyboardSeekingAndDragPreview() {
        val model = ui.runOnIdle { vm }
        ui.waitUntil(10_000) { model.playback.connected }
        val mode = model.playerViewMode
        lateinit var inputMode: InputModeManager
        try {
            ui.runOnIdle {
                model.updatePlayerViewMode(PlayerViewMode.Lyrics)
                with(ui.activity.window) {
                    val bars = WindowCompat.getInsetsController(this, decorView)
                    bars.isAppearanceLightStatusBars = false
                    bars.isAppearanceLightNavigationBars = false
                }
                ui.activity.setContent {
                    CirrusTheme(darkTheme = true) {
                        inputMode = LocalInputModeManager.current
                        Box(
                            Modifier.fillMaxSize().background(Color(0xFF202937))
                                .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp),
                        ) {
                            PlayerCore(model,sample,1,Modifier.width(420.dp).align(Alignment.Center),"无损 · FLAC · 1698 kbps")
                        }
                    }
                }
            }
            val seek = ui.onNodeWithContentDescription("播放进度").assertIsDisplayed()
            ui.onNodeWithText("1:01:04").assertIsDisplayed()
            seek.performSemanticsAction(SemanticsActions.SetProgress) { it(30_000f) }
            ui.runOnIdle { assertEquals(30_000L,model.playback.positionMs) }
            seek.performSemanticsAction(SemanticsActions.RequestFocus)
            seek.performKeyInput { pressKey(Key.DirectionRight) }
            ui.runOnIdle { assertEquals(35_000L,model.playback.positionMs) }
            seek.performKeyInput { pressKey(Key.PageDown) }
            ui.runOnIdle { assertEquals(5000L,model.playback.positionMs) }
            frame("seek-keyboard")
            try {
                seek.performTouchInput {
                    down(Offset(width * .15f, center.y))
                    moveTo(Offset(width * .55f, center.y), 128)
                    moveTo(Offset(width * .60f, center.y), 96)
                }
                frame("seek-drag")
                assertEquals(5000L,model.playback.positionMs)
            } finally { seek.performTouchInput { up() } }
            ui.runOnIdle { assertEquals(sample.durationMs * .60,model.playback.positionMs.toDouble(),10_000.0) }
            frame("seek-settled")
            // Return to keyboard mode after the drag as a hardware user would.
            ui.runOnIdle { assertTrue(inputMode.requestInputMode(InputMode.Keyboard)) }
            ui.onRoot().performKeyInput { pressKey(Key.Tab) }
            val lyrics = ui.onNodeWithContentDescription("歌词")
            lyrics.performSemanticsAction(SemanticsActions.RequestFocus)
            lyrics.assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
            ui.onNodeWithContentDescription("播放队列").assertIsSelected()
            frame("segment-keys")
            ui.runOnIdle { assertFalse(model.playback.isPlaying) }
        } finally {
            ui.runOnUiThread { model.updatePlayerViewMode(mode) }
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun volumePanelControlsOnlyTheAppAndRestoresTheLastAudibleValue() {
        val model = ui.runOnIdle { vm }
        ui.waitUntil(10_000) { model.playback.connected }
        val audio = model.audio
        val previous = audio.volume
        val system = ui.activity.getSystemService(AudioManager::class.java)
        val systemLevel = system.getStreamVolume(AudioManager.STREAM_MUSIC)
        val controller = ui.runOnIdle {
            MediaController.Builder(ui.activity,SessionToken(ui.activity, ComponentName(ui.activity,PlaybackService::class.java)))
                .buildAsync()
        }.get(10,TimeUnit.SECONDS)
        val listener = model.playback.onTrackChanged
        try {
            ui.runOnIdle {
                model.push(Route.Settings)
                model.playback.onTrackChanged = null
                model.playback.queue.add(sample)
                audio.changeVolume(76)
                model.showPlayer = true
            }
            ui.waitForIdle()
            ui.onAllNodesWithContentDescription("音量").onLast().performClick()
            val amount = ui.onNodeWithContentDescription("应用音量").assertIsDisplayed()
            ui.onNodeWithText("首选输出设备").assertIsDisplayed()
            ui.waitUntil(7500) { !audio.loading }
            frame("full-audio")
            amount.performSemanticsAction(SemanticsActions.SetProgress) { it(36f) }
            ui.waitUntil(5000) { audio.volume == 36 }
            ui.onNodeWithText("36%").assertIsDisplayed()
            ui.onNodeWithContentDescription("静音").performClick()
            ui.onNodeWithText("0%").assertIsDisplayed()
            frame("audio-muted")
            ui.onNodeWithContentDescription("取消静音").performClick()
            ui.onNodeWithText("36%").assertIsDisplayed()
            ui.runOnIdle {
                assertEquals(.36f,controller.volume,.01f)
                assertEquals(systemLevel,system.getStreamVolume(AudioManager.STREAM_MUSIC))
                assertFalse(model.playback.isPlaying)
            }
            android.util.Log.i("CirrusAudioTest","bands=${audio.tones?.frequenciesHz} outputs=${audio.devices.size}")
            val panel = audio.tones
            if (panel != null) {
                val first = ui.onNodeWithContentDescription("${panel.frequenciesHz.first()} 赫兹")
                first.performSemanticsAction(SemanticsActions.SetProgress) { it(200f) }
                ui.waitUntil(5000) { audio.tones?.gains?.first() == 200 }
                frame("equalizer")
                ui.runOnIdle { audio.selectPreset(panel.selection) }
            }
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            ui.waitForIdle()
            amount.assertDoesNotExist()
            ui.runOnIdle { model.showPlayer = false }
            ui.waitForIdle()
            val bar = ui.onNodeWithContentDescription("打开播放页")
            if (bar.fetchSemanticsNode().boundsInRoot.width > with(ui.density) { 600.dp.toPx() }) {
                ui.onNodeWithContentDescription("音量").performClick()
                amount.assertIsDisplayed()
                frame("mini-audio")
            }
        } finally {
            ui.runOnUiThread {
                controller.release()
                audio.changeVolume(previous)
                model.showPlayer = false
                model.playback.onTrackChanged = listener
                model.playback.queue.remove(sample)
            }
        }
    }

    @Test fun tooltipWaitsForPointerAndDisappearsOnExitOrPress() {
        val model = ui.runOnIdle { vm }
        ui.runOnIdle { model.push(Route.Settings) }
        ui.waitForIdle()
        val menu = ui.onNodeWithContentDescription("返回上一页")
        val tip = ui.onNodeWithText("返回上一页", useUnmergedTree = true)
        ui.mainClock.autoAdvance = false
        try {
            menu.performMouseInput { enter(center) }
            ui.mainClock.advanceTimeBy(160)
            tip.assertDoesNotExist()
            ui.mainClock.advanceTimeBy(480)
            ui.waitForIdle()
            frame("title-hint", 336)
            tip.assertExists()
            menu.performMouseInput { moveTo(Offset(width * 2f, center.y)); exit() }
            ui.mainClock.advanceTimeBy(240)
            ui.waitForIdle()
            tip.assertDoesNotExist()
            menu.performTouchInput { click(center) }
            frame("title-hint-dismissed", 768)
            tip.assertDoesNotExist()
        } finally { ui.mainClock.autoAdvance = true }
    }
}
