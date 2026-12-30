package dev.cirrus.port

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal fun AndroidComposeTestRule<*, MainActivity>.captureDeviceFrame(name: String, directoryName: String) {
    if (InstrumentationRegistry.getArguments().getString("capture") != "true") return
    waitForIdle()
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    // Advancing the Compose clock updates semantics before SurfaceFlinger presents the frame.
    // Wait for a real GPU commit instead of depending on emulator speed and a fixed delay.
    if (Build.VERSION.SDK_INT >= 29) {
        val committed = CountDownLatch(1)
        runOnUiThread {
            val root = activity.window.decorView
            if (root.isHardwareAccelerated) {
                root.viewTreeObserver.registerFrameCommitCallback { committed.countDown() }
                root.postInvalidateOnAnimation()
            } else committed.countDown()
        }
        check(committed.await(5, TimeUnit.SECONDS)) { "Frame did not reach the compositor: $name" }
    }
    instrumentation.waitForIdleSync()
    Thread.sleep(100)
    val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
    val directory = captureFolder(instrumentation.targetContext, directoryName)
    File(directory, "$name.png").outputStream().use {
        check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
    }
    image.recycle()
}

/** Use a fresh folder per review round so a failed test can't leave an old frame in the gallery. */
internal fun captureFolder(context: android.content.Context, directory: String): File {
    val run = InstrumentationRegistry.getArguments().getString("captureRun").orEmpty()
    require(run.matches(Regex("[A-Za-z0-9_-]{0,60}")))
    val root = if (run.isEmpty()) context.filesDir else File(context.cacheDir, "captures/$run")
    return File(root, directory).apply { mkdirs() }
}

/**
 * Exercises the real activity, with no account, playback request or audio stream required.
 * Screenshots are opt-in. The Compose clock is paused at the intermediate frames so a slow
 * emulator cannot skip the reveal or replace it with a screenshot of the final state.
 */
class WinUiMotionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val args get() = InstrumentationRegistry.getArguments()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]

    private fun frame(name: String) = ui.captureDeviceFrame(name, "winui")

    private fun advance(ms: Long) {
        ui.mainClock.advanceTimeBy(ms)
        ui.waitForIdle()
    }

    @Test
    fun settingsFollowTheEffectPolicyAndRestoreThePreviousPreference() {
        val model = ui.runOnIdle { vm }
        val previous = model.batterySaver
        try {
            ui.runOnIdle {
                model.updateBatterySaver(false)
                model.selectTab(AppTab.Library)
            }
            ui.waitForIdle()
            ui.mainClock.autoAdvance = false
            ui.runOnIdle { model.push(Route.Settings) }
            advance(128)
            frame("11-page-exit")
            advance(80)
            frame("12-page-enter")
            advance(460)
            ui.mainClock.autoAdvance = true

            val saver = ui.onNodeWithText("启用节电模式")
            val backdrop = ui.onNodeWithText("在播放控制页中启用动态背景效果")
            saver.performScrollTo().performClick()
            backdrop.assertIsNotEnabled()
            ui.runOnIdle { assertTrue(model.batterySaver) }
            frame("13-saver")
            saver.performClick()
            backdrop.assertIsEnabled()
            ui.runOnIdle { assertFalse(model.batterySaver) }
            frame("14-materials-restored")

            // Interrupt a pane collapse and a route transition before their exit animations finish.
            ui.mainClock.autoAdvance = false
            ui.onNodeWithText("性能与体验").performClick()
            advance(112)
            frame("15-expander-collapse")
            ui.onNodeWithText("性能与体验").performClick()
            advance(480)
            saver.assertExists()
            ui.runOnIdle { model.back() }
            advance(112)
            ui.runOnIdle { model.push(Route.Settings) }
            advance(640)
            ui.onNodeWithText("主题").assertIsDisplayed()
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread { model.updateBatterySaver(previous) }
        }
    }

    @Test
    fun paneAndAccountFlyoutReturnToTheSamePage() {
        ui.runOnIdle { vm.push(Route.Settings) }
        ui.onNodeWithText("主题").assertIsDisplayed()
        val wasInline = ui.runOnIdle { ui.activity.resources.configuration.screenWidthDp >= 1000 }
        // A tablet can start with quick access pinned or collapsed. Exercise the other
        // state, then restore the user's original choice before testing the account flyout.
        val wasOpen = ui.onAllNodesWithContentDescription("收起侧栏").fetchSemanticsNodes().isNotEmpty()
        ui.onNodeWithContentDescription(if (wasOpen) "收起侧栏" else "展开侧栏").performClick()
        ui.waitForIdle()
        if (wasOpen) {
            ui.onNodeWithText("我喜欢的音乐").assertDoesNotExist()
            ui.onNodeWithContentDescription("展开侧栏").performClick()
        } else {
            ui.onNodeWithText("我喜欢的音乐").assertIsDisplayed()
            if (wasInline) ui.onNodeWithContentDescription("收起侧栏").performClick()
            else ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        }
        ui.onNodeWithText("主题").assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithContentDescription("账号").performClick()
        advance(64)
        frame("01-account-enter")
        advance(320)
        frame("02-account-open")
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        advance(64)
        frame("03-account-exit")
        advance(240)
        ui.mainClock.autoAdvance = true
        ui.runOnIdle {
            assertFalse(vm.accountMenuOpen)
            assertEquals(Route.Settings, vm.backStack.last())
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun playerCanReverseAndChangeModesWithoutStartingPlayback() {
        val model = ui.runOnIdle { vm }
        val oldMode = model.playerViewMode
        // Optional catalog mode requests display metadata and artwork only, never a media URL.
        val tracks = if (args.getString("catalog") == "true") {
            runBlocking { model.api.getNewTracks().take(14) }
        } else {
            (1..10).map { i ->
                Track(i.toLong(), "测试曲目 $i", artists = listOf(ArtistRef(name = "Cirrus")), durationMs = 180_000)
            }
        }
        assertTrue(tracks.size > 1)
        try {
            ui.runOnIdle {
                model.push(Route.Settings)
                model.updatePlayerViewMode(PlayerViewMode.Queue)
                model.playback.queue.addAll(tracks)
            }
            val bar = ui.onNodeWithContentDescription("打开播放页")
            ui.mainClock.autoAdvance = false
            advance(1000)
            ui.onNodeWithText("主题").assertIsDisplayed()
            bar.assertIsDisplayed()
            frame("04-mini-player")
            bar.performMouseInput { enter(center) }
            advance(640)
            ui.onNodeWithContentDescription("播放进度").assertIsDisplayed()
            frame("16-mini-hover")
            bar.performMouseInput {
                moveTo(center.copy(y = -height.toFloat()))
                exit()
            }
            advance(1000)
            ui.onNodeWithContentDescription("播放进度").assertDoesNotExist()
            // The center of a narrow bar can be a transport button. Tap the artwork explicitly.
            bar.performTouchInput { click(Offset(24.dp.toPx(), center.y)) }
            advance(240)
            ui.runOnIdle { assertTrue(model.showPlayer) }
            ui.onNodeWithContentDescription("收起播放页").assertIsDisplayed()
            frame("05-drawer-enter")
            ui.runOnIdle { model.showPlayer = false }
            advance(144)
            ui.onNodeWithContentDescription("收起播放页").assertExists()
            frame("06-drawer-reverse")
            advance(540)
            ui.onNodeWithContentDescription("收起播放页").assertDoesNotExist()

            ui.runOnIdle { model.showPlayer = true }
            advance(650)
            ui.mainClock.autoAdvance = true
            ui.onNodeWithContentDescription("播放队列").assertIsDisplayed()
            if (args.getString("capture") == "true") {
                Thread.sleep(2500)
                advance(160)
            }
            frame("07-player-queue")
            ui.onAllNodesWithContentDescription("更多操作").onLast().performClick()
            ui.onNodeWithText("复制链接").assertIsDisplayed()
            frame("17-player-menu")
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.waitForIdle()
            ui.runOnIdle { assertTrue(model.trackMenu == null) }
            ui.mainClock.autoAdvance = false
            ui.onNodeWithContentDescription("封面").performClick()
            advance(128)
            frame("08-mode-transition")
            advance(480)
            assertEquals(PlayerViewMode.Cover, model.playerViewMode)
            frame("09-player-cover")
            ui.onNodeWithContentDescription("播放队列").performClick()
            advance(640)
            ui.onNodeWithContentDescription("收起播放页").performClick()
            advance(256)
            frame("10-drawer-exit")
            advance(580)
            ui.onNodeWithContentDescription("收起播放页").assertDoesNotExist()
            ui.runOnIdle {
                assertFalse(model.showPlayer)
                assertFalse(model.playback.isPlaying)
                assertEquals(Route.Settings, model.backStack.last())
            }
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnUiThread {
                model.showPlayer = false
                model.updatePlayerViewMode(oldMode)
                model.playback.queue.clear()
            }
        }
    }
}
