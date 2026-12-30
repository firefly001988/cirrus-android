package dev.cirrus.port.ui

import android.content.Context
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.AppTab
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.KeyboardShortcuts
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.Track
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class NavigationInputTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private lateinit var mode: InputModeManager

    private fun installRoot(model: CirrusViewModel) {
        val window = ui.activity.window
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        ui.activity.setContent {
            mode = LocalInputModeManager.current
            CirrusApp(model) { status, nav ->
                bars.isAppearanceLightStatusBars = status
                bars.isAppearanceLightNavigationBars = nav
            }
        }
    }

    private fun shell(): CirrusViewModel {
        val model = ui.runOnIdle { vm.apply { push(Route.Settings) } }
        ui.runOnUiThread {
            ui.activity.setContent {
                mode = LocalInputModeManager.current
                CirrusTheme(false) {
                    MicaBackground {
                        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).testTag("shell")) {
                            NavigationShell(model, inline = false, titleControls = false, onCreatePlaylist = {})
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        return model
    }

    private fun frame(name: String, millis: Long) {
        ui.mainClock.advanceTimeBy(millis)
        ui.captureDeviceFrame(name, "navigation")
    }

    @Test fun edgeHoverCancelsIfTheMouseLeavesAndNeverPinsThePane() {
        val model = shell()
        val saved = model.prefs.getBoolean("sidebar_open", true)
        val root = ui.onNodeWithTag("shell")
        val playlist = ui.onNodeWithText("我喜欢的音乐")
        ui.mainClock.autoAdvance = false
        try {
            root.performTouchInput { down(Offset(4f, center.y)) }
            ui.mainClock.advanceTimeBy(384)
            root.performTouchInput { up() }
            playlist.assertDoesNotExist()
            root.performMouseInput { enter(Offset(4f, center.y)) }
            ui.mainClock.advanceTimeBy(128)
            root.performMouseInput { moveTo(center) }
            ui.mainClock.advanceTimeBy(528)
            playlist.assertDoesNotExist()
            root.performMouseInput { moveTo(Offset(4f, center.y)) }
            ui.mainClock.advanceTimeBy(240)
            playlist.assertDoesNotExist()
            frame("edge-opening", 192)
            frame("edge-open", 496)
            playlist.assertIsDisplayed()
            root.performMouseInput { moveTo(center); exit() }
            root.performTouchInput { click(Offset(center.x, 20f)) }
            frame("edge-return", 512)
            playlist.assertDoesNotExist()
            ui.runOnIdle {
                assertEquals(saved, model.prefs.getBoolean("sidebar_open", true))
                assertEquals(Route.Settings, model.backStack.last())
            }
        } finally { ui.mainClock.autoAdvance = true }
    }

    private fun focus(node: SemanticsNodeInteraction) {
        ui.runOnIdle { assertTrue(mode.requestInputMode(InputMode.Keyboard)) }
        node.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
    }

    @Test fun arrowKeysExploreDestinationsAndEnterNavigatesOnlyOnce() {
        val model = shell()
        val tab = model.currentTab
        val first = ui.onNodeWithText("搜索")
        focus(first)
        first.performKeyInput { pressKey(Key.MoveEnd) }
        val last = ui.onNodeWithText("音乐云盘").assertIsFocused()
        last.performKeyInput { pressKey(Key.DirectionUp) }
        val library = ui.onNode(hasText("我的收藏") and hasClickAction()).assertIsFocused()
        ui.runOnIdle {
            assertEquals(tab, model.currentTab)
            assertEquals(Route.Settings, model.backStack.last())
        }
        frame("rail-keyboard", 296)
        library.performKeyInput { pressKey(Key.Enter) }
        ui.waitForIdle()
        library.assertIsSelected()
        ui.runOnIdle {
            assertTrue(model.backStack.isEmpty())
            assertEquals(AppTab.Library, model.currentTab)
        }
    }

    @Test fun escapeClosesTheTemporaryPaneAndRestoresTheKeyboardAnchor() {
        val model = shell()
        val toggle = ui.onNodeWithContentDescription("展开侧栏")
        focus(toggle)
        toggle.performKeyInput { pressKey(Key.Spacebar) }
        ui.waitForIdle()
        val playlist = ui.onNodeWithText("我喜欢的音乐")
        playlist.assertIsDisplayed().assertIsFocused()
        ui.onNodeWithText("显示字体").assertDoesNotExist()
        frame("pane-keyboard", 296)
        playlist.performKeyInput { pressKey(Key.Escape) }
        ui.waitForIdle()
        playlist.assertDoesNotExist()
        toggle.assertIsFocused()
        ui.onNodeWithText("显示字体").assertExists()
        frame("toggle-restored", 296)
        ui.runOnIdle { assertEquals(Route.Settings, model.backStack.last()) }
    }

    @Test fun dismissingAccountMenuByKeyboardReturnsFocusToTheAvatar() {
        val model = ui.runOnIdle { vm.apply { push(Route.Settings) } }
        ui.runOnUiThread {
            installRoot(model)
        }
        ui.waitForIdle()
        val account = ui.onNodeWithContentDescription("账号")
        focus(account)
        account.performKeyInput { pressKey(Key.Enter) }
        ui.waitForIdle()
        val login = ui.onNodeWithText("登录")
        login.assertIsDisplayed().assertIsNotFocused()
        ui.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        login.assertIsFocused()
        login.performKeyInput { pressKey(Key.Escape) }
        ui.waitForIdle()
        login.assertDoesNotExist()
        account.assertIsFocused()
        frame("avatar-restored", 160)
        ui.runOnIdle { assertEquals(Route.Settings, model.backStack.last()) }
    }

    @Test fun keyboardCanOpenThePlayerAndReturnToTheMiniBarWithoutSelectingATrack() {
        val model = ui.runOnIdle { vm.apply { push(Route.Settings) } }
        val listener = model.playback.onTrackChanged
        val track = Track(
            1121L, "Morning Light", listOf(ArtistRef(95, "Cirrus Studio")),
            coverUrl = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art,
            durationMs = 92_000L,
        )
        try {
            ui.runOnIdle {
                model.playback.onTrackChanged = null
                model.playback.queue.add(track)
                installRoot(model)
            }
            ui.waitForIdle()
            val bar = ui.onNodeWithContentDescription("打开播放页")
            focus(bar)
            bar.performKeyInput { pressKey(Key.Enter) }
            ui.waitForIdle()
            val collapse = ui.onNodeWithContentDescription("收起播放页")
            collapse.assertIsDisplayed().assertIsFocused()
            frame("player-keyboard", 144)
            ui.onNodeWithContentDescription("打开播放页").assertDoesNotExist()
            collapse.performKeyInput { pressKey(Key.Spacebar) }
            ui.waitForIdle()
            collapse.assertDoesNotExist()
            bar.assertIsFocused()
            frame("mini-keyboard", 152)
            ui.runOnIdle {
                assertEquals(Route.Settings, model.backStack.last())
                assertFalse(model.playback.isPlaying)
            }
        } finally {
            ui.runOnUiThread {
                model.showPlayer = false
                model.playback.queue.remove(track)
                model.playback.onTrackChanged = listener
            }
        }
    }

    @Test fun holdingAnIconShowsItsNameWithoutInvokingItOrSwallowingTheNextTap() {
        val model = ui.runOnIdle { vm.apply { push(Route.Settings) } }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        val action = ui.onNodeWithContentDescription("返回上一页")
        val tip = ui.onNodeWithText("返回上一页", useUnmergedTree = true)
        try {
            try {
                action.performTouchInput { down(center) }
                ui.mainClock.advanceTimeBy(160)
                tip.assertDoesNotExist()
                frame("hold-hint", 1024)
                tip.assertIsDisplayed()
            } finally { action.performTouchInput { up() } }
            ui.mainClock.advanceTimeBy(160)
            tip.assertDoesNotExist()
            ui.runOnIdle { assertEquals(Route.Settings, model.backStack.last()) }
            action.performTouchInput { click(center) }
            ui.mainClock.advanceTimeBy(500)
            ui.runOnIdle { assertTrue(model.backStack.isEmpty()) }
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun hintReflectsTheNewShortcutWhileTheAccessibleNameStaysShort() {
        val model = ui.runOnIdle { vm.apply { push(Route.Settings) } }
        val prefs = ui.activity.getSharedPreferences("hint-test", Context.MODE_PRIVATE)
        val original = KeyboardShortcuts.current()
        val listener = model.playback.onTrackChanged
        val track = Track(1100L, "Cirrus Studio", durationMs = 62_000L)
        try {
            ui.runOnIdle {
                model.playback.onTrackChanged = null
                model.playback.queue.add(track)
            }
            ui.waitForIdle()
            ui.runOnIdle {
                KeyboardShortcuts.save(prefs, listOf(KeyboardShortcuts.Binding(
                    KeyboardShortcuts.ACTION_PREVIOUS, KeyEvent.KEYCODE_P, alt = true,
                )))
            }
            ui.mainClock.autoAdvance = false
            val prev = ui.onNodeWithContentDescription("上一曲")
            prev.performMouseInput { enter(center) }
            frame("shortcut-hint", 808)
            ui.onNodeWithText("上一曲 (Alt+P)", useUnmergedTree = true).assertIsDisplayed()
            prev.assertIsDisplayed()
            prev.performMouseInput { moveTo(Offset(center.x, -height.toFloat())); exit() }
            ui.mainClock.advanceTimeBy(180)
            ui.onNodeWithText("上一曲 (Alt+P)", useUnmergedTree = true).assertDoesNotExist()
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                KeyboardShortcuts.save(prefs, original)
                model.playback.queue.remove(track)
                model.playback.onTrackChanged = listener
            }
        }
    }
}
