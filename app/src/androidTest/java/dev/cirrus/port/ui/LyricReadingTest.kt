package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import dev.cirrus.port.MainActivity
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.LyricFragment
import dev.cirrus.port.data.LyricLine
import dev.cirrus.port.data.LyricMode
import dev.cirrus.port.data.parseAmllTtml
import dev.cirrus.port.data.parseNeteaseLyrics
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class LyricReadingTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private var position by mutableLongStateOf(0L)
    private var playing by mutableStateOf(false)
    private var font by mutableIntStateOf(24)
    private var mode by mutableStateOf(LyricMode.Original)
    private val sought = mutableListOf<Long>()
    private val viewport get() = ui.onNodeWithTag("lyric-viewport")
    private fun line(index: Int) = ui.onNodeWithContentDescription("第 ${index} 行")
    private fun render(
        rows: List<LyricLine>, effects: Boolean = true, contrast: Boolean = false,
        frames: MonotonicFrameClock? = null,
    ) {
        ui.runOnUiThread {
            with(ui.activity.window) {
                val bars = WindowCompat.getInsetsController(this, decorView)
                bars.isAppearanceLightStatusBars = false
                bars.isAppearanceLightNavigationBars = false
            }
            ui.activity.setContent {
                CompositionLocalProvider(
                    LocalAdvancedEffects provides effects,
                    LocalHighTextContrast provides contrast,
                    LocalPlaybackFrames provides frames,
                ) {
                    CirrusTheme(darkTheme = true) {
                        Box(Modifier.fillMaxSize().background(Color(0xFF202532)).windowInsetsPadding(WindowInsets.safeDrawing)) {
                            GlidyLyrics(
                                rows, font, mode, position, playing, { sought += it },
                                Modifier.align(Alignment.Center).size(420.dp, 360.dp).testTag("lyric-viewport"),
                            )
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
    }
    private fun frame(name: String, ms: Long) {
        ui.mainClock.advanceTimeBy(ms)
        ui.captureDeviceFrame(name, "reading")
    }
    private fun rows(timed: Boolean, count: Int = 120) = List(count) {
        LyricLine(if (timed) it * 1000L else -1L, "第 ${it} 行", durationMs = if (it == 12) 2000L else 1000L)
    }

    @Test fun ttmlSecondaryTextPreservesActiveRowAndItsSeekTime() {
        val rows = parseAmllTtml("""
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:01" end="00:03">Introduction</p>
                <p begin="00:03.125" end="00:06"><span begin="3.125" end="4">風</span><span begin="4" end="6">鈴</span><span ttm:role="x-translation">风铃</span><span ttm:role="x-roman">fuurin</span></p>
                <p begin="00:07" end="00:10">Interlude</p>
              </div></body>
            </tt>
        """.trimIndent(), 44)
        position = 4_230
        mode = LyricMode.Translation
        render(rows)
        ui.onNodeWithContentDescription("風鈴\n风铃").assertIsDisplayed().assertIsSelected()
        frame("ttml-translation", 600)
        ui.runOnIdle { mode = LyricMode.Romanization }
        frame("ttml-romanization", 600)
        ui.onNodeWithContentDescription("風鈴\nfuurin").assertIsDisplayed().assertIsSelected().performClick()
        assertEquals(3125L, sought.last())
    }

    @Test fun sharedCaptionStaysSelectedAndSeeksToTheSameCueInBothTimingModes() {
        val song = parseNeteaseLyrics(
            "[00:04]Blue sky!\n[00:06]Wind\n[00:08]Cloud",
            "[00:04]蓝天\n[00:06]风\n[00:08]云",
            "[2000,800](2000,800,0)Blue\n[3000,850](3000,850,0)sky\n" +
                "[4000,1800](4000,1800,0)Wind\n[6000,1800](6000,1800,0)Cloud",
            trackDurationMs = 10_000,
        )
        mode = LyricMode.Translation
        position = 2_100
        render(song.linesFor(true, mode))
        val caption = ui.onNodeWithContentDescription("Blue sky\n蓝天")
        caption.assertIsDisplayed().assertIsSelected()
        ui.runOnIdle { position = 3_400 }
        caption.assertIsSelected().performClick()
        render(song.linesFor(false, mode))
        ui.onNodeWithContentDescription("Blue sky!\n蓝天").assertIsDisplayed().assertIsSelected().performClick()
        assertEquals(listOf(2_000L, 2_000L), sought)
        ui.runOnIdle { position = 4_200 }
        ui.onNodeWithContentDescription("Wind\n风").assertIsSelected()
    }

    @Test fun documentStartsAtTheTopWithoutSeekActionsAndKeepsTheReadingPosition() {
        position = 42_000L
        render(rows(timed = false))
        line(0).assertIsDisplayed().assertHasNoClickAction()
        line(119).assertDoesNotExist()
        val document = ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex) and
            hasAnyAncestor(hasTestTag("lyric-viewport")))
        document.performSemanticsAction(SemanticsActions.ScrollToIndex) { assertTrue(it(34)) }
        ui.waitForIdle()
        line(34).assertIsDisplayed().assertHasNoClickAction()
        viewport.performTouchInput { click(center) }
        frame("document", 2500L)
        line(34).assertIsDisplayed()
        line(0).assertDoesNotExist()
        ui.runOnIdle { font = 32 }
        ui.waitForIdle()
        line(34).assertIsDisplayed()
        document.performSemanticsAction(SemanticsActions.RequestFocus)
        document.assertIsFocused().performKeyInput { pressKey(Key.MoveHome) }
        ui.waitForIdle()
        line(0).assertIsDisplayed()
        assertTrue(sought.isEmpty())
    }

    @Test fun wordSweepRequestsFramesOnlyWhileSinging() {
        val frames = BroadcastFrameClock()
        val row = LyricLine(0, "A", durationMs = 9000, fragments = listOf(LyricFragment(0, 1000, "A")))
        position = 500
        playing = true
        render(listOf(row), frames = frames)
        ui.runOnIdle {
            assertTrue(frames.hasAwaiters)
            playing = false
        }
        ui.runOnIdle {
            assertFalse(frames.hasAwaiters)
            position = 3000
            playing = true
        }
        ui.runOnIdle { assertFalse("idle tail requested a frame", frames.hasAwaiters) }
    }

    @Test fun automaticGlideWaitsForTheSharedClockAndKeepsItsDuration() {
        val frames = BroadcastFrameClock()
        position = 5000
        render(rows(true), frames = frames)
        fun top(index: Int) = line(index).fetchSemanticsNode().boundsInRoot.top
        val start = top(6)
        val destination = top(5)
        ui.runOnIdle { position = 6000 }
        ui.mainClock.advanceTimeBy(1600)
        line(6).assertIsSelected()
        assertEquals(start, top(6), 1f)
        ui.runOnIdle { frames.sendFrame(1_000_000_000L) }
        ui.runOnIdle { frames.sendFrame(1_250_000_000L) }
        assertTrue(top(6) in destination + 1f..start - 1f)
        ui.runOnIdle { frames.sendFrame(2_600_000_000L) }
        assertEquals(destination, top(6), 1f)
    }

    @Test fun glideKeepsBothVoicesAndUsesThePresentedCoordinatesForSeek() {
        position = 12_200L
        render(rows(timed = true, count = 400))
        line(12).assertIsSelected()
        line(13).assertIsNotSelected()
        val before = line(12).fetchSemanticsNode().boundsInRoot.top
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle { position = 13_060L }
            frame("duet", 352)
            line(12).assertIsSelected()
            line(13).assertIsSelected()
            assertEquals(before, line(12).fetchSemanticsNode().boundsInRoot.top, 1f)
            ui.runOnIdle { position = 16_020L }
            frame("glide", 176)
            line(16).assertIsSelected()
            val displayed = line(13).fetchSemanticsNode().boundsInRoot.center
            val area = viewport.fetchSemanticsNode().boundsInRoot
            assertTrue(area.contains(displayed))
            viewport.performTouchInput { click(displayed - area.topLeft) }
            ui.mainClock.advanceTimeBy(32)
            assertEquals(listOf(13_000L), sought)
            frame("glide-settled", 1620)
            assertEquals(before, line(16).fetchSemanticsNode().boundsInRoot.top, 1.5f)
            line(300).assertDoesNotExist()
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun touchAndWheelPauseFollowingThenReturnToTheLatestTimestamp() {
        position = 3000L
        render(rows(timed = true))
        ui.mainClock.autoAdvance = false
        try {
            viewport.performTouchInput { swipeUp() }
            ui.mainClock.advanceTimeBy(96)
            ui.runOnIdle { position = 64_000L }
            frame("touch-preview", 1450)
            line(64).assertDoesNotExist()
            frame("follow-resumed", 2000)
            line(64).assertIsDisplayed().assertIsSelected()
            viewport.performMouseInput {
                enter(center)
                scroll(4f)
                exit()
            }
            ui.mainClock.advanceTimeBy(384)
            line(64).assertDoesNotExist()
            ui.mainClock.advanceTimeBy(3536)
            line(64).assertIsDisplayed().assertIsSelected()
            assertTrue(sought.isEmpty())
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun longBilingualSeeksAndReversalsReturnToTheSameVisualAnchor() {
        val rows = List(480) { index ->
            val short = index % 10 == 0
            val label = if (short) "标记 $index" else "区间 $index " + "长句排版测试 ".repeat(index % 6 + 3)
            val note = if (short) "注释" else "第二行也可以自然换行 ".repeat(index % 3 + 1)
            LyricLine(index * 1000L, label, note, durationMs = 1000L)
        }
        mode = LyricMode.Translation
        position = 80_000L
        render(rows)
        fun marker(i: Int) = ui.onNodeWithContentDescription("标记 $i\n注释")
            .assertIsDisplayed().assertIsSelected().fetchSemanticsNode().boundsInRoot
        val target = marker(80)
        for (i in listOf(390, 160, 430, 80)) {
            ui.runOnIdle { position = i * 1000L }
            ui.waitForIdle()
            val result = marker(i)
            assertEquals("The anchor moved on the way to $i", target.center.y, result.center.y, 2.5f)
            assertEquals(target.height, result.height, 1.5f)
        }
        frame("wrapped-return", 160)
        val area = viewport.fetchSemanticsNode().boundsInRoot
        viewport.performTouchInput { click(target.center - area.topLeft) }
        assertEquals(listOf(80_000L), sought)
    }

    @Test fun highContrastAndTranslationRetainLabelsWithoutMotion() {
        mode = LyricMode.Translation
        position = 4000L
        render(rows(true).mapIndexed { i, row -> row.copy(translation = "说明 ${i}") }, effects = false, contrast = true)
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle { position = 82_000L }
            frame("reading-contrast", 80)
            ui.onNodeWithContentDescription("第 82 行\n说明 82").assertIsDisplayed().assertIsSelected().performClick()
            assertEquals(listOf(82_000L), sought)
            line(4).assertDoesNotExist()
        } finally { ui.mainClock.autoAdvance = true }
    }
}
