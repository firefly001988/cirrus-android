package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistDetail
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.LyricLine
import dev.cirrus.port.data.LyricMode
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Non-network fixtures exercise the same controls as the live screens. No login or playback. */
class ViewReviewTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val art = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art

    private fun render(dark: Boolean = false, content: @Composable BoxScope.() -> Unit) {
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = dark) {
                    MicaBackground {
                        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                            val layout = adaptiveLayoutFor(maxWidth, maxHeight)
                            CompositionLocalProvider(
                                LocalCompactLayout provides layout.isCompact, LocalAdaptiveLayout provides layout,
                            ) { Box(Modifier.fillMaxSize(), content = content) }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
    }

    private fun frame(name: String, ms: Long = 400L) {
        ui.mainClock.advanceTimeBy(ms)
        ui.captureDeviceFrame(name, "views")
    }

    @Test fun searchHeadingsAndDataHaveTwoSharedEdges() {
        val model = ui.runOnIdle { vm }
        val data = SearchData(
            songs = listOf(Track(1, "Sample track", coverUrl = art)),
            playlists = listOf(PlaylistRef(2, "Sample playlist", art)),
        )
        render {
            Box(Modifier.fillMaxSize().padding(start = RailWidthCompact)) {
                SearchResultsScreen(model, "sample") { data }
            }
        }
        ui.waitForIdle()
        fun textX(label: String) = ui.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        fun coverX(label: String) = ui.onNodeWithContentDescription(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        val title = textX("“sample”的搜索结果")
        val dataEdge = ui.onNodeWithText("综合").fetchSemanticsNode().boundsInRoot.left
        val heading = textX("热门歌曲")
        assertEquals(heading, textX("热门歌单"), 1.5f)
        assertEquals(with(ui.density) { 16.dp.toPx() }, title - heading, 1.5f)
        assertEquals(title, dataEdge, 1.5f)
        assertEquals(dataEdge, coverX("Sample track"), 1.5f)
        assertEquals(dataEdge, coverX("Sample playlist"), 1.5f)
        val last = ui.onNodeWithText("表演者").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val section = ui.onNodeWithText("热门歌曲").fetchSemanticsNode().boundsInRoot
        assertTrue("Last filter is cut off", last.right <= section.right && last.bottom < section.top)
    }

    @Test fun navigationControlsKeepTheirIdentityAndReverseWithoutJumping() {
        val model = ui.runOnIdle { vm.apply { push(Route.Settings) } }
        val short = mutableStateOf(false)
        val veryShort = mutableStateOf(false)
        render {
            NavigationShell(model, inline = false, titleControls = short.value,
                onCreatePlaylist = {}, endControls = veryShort.value)
        }
        fun center(label: String) = ui.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot.center
        ui.mainClock.autoAdvance = false
        try {
            frame("dock-00-rail")
            val avatar = center("账号")
            val toggle = center("展开侧栏")
            val back = center("返回上一页")
            val brand = center("Cirrus")
            ui.runOnIdle { short.value = true }
            frame("dock-01-moving", 96)
            val middle = center("账号")
            assertTrue(center("展开侧栏").y < toggle.y && center("返回上一页").y < back.y)
            frame("dock-02-title", 450)
            val end = center("账号")
            assertEquals(avatar.x, middle.x, 1f)
            assertEquals(avatar.x, end.x, 1f)
            assertTrue(end.y < middle.y && middle.y < avatar.y)
            assertTrue(end.x < center("展开侧栏").x && center("展开侧栏").x < center("返回上一页").x)
            assertTrue(center("Cirrus").x > brand.x)
            assertEquals(end.y, center("展开侧栏").y, 1.5f)
            assertEquals(end.y, center("返回上一页").y, 1.5f)
            ui.runOnIdle { veryShort.value = true }
            frame("dock-end", 500)
            assertTrue(center("账号").x > center("Cirrus").x)
            assertTrue(center("展开侧栏").x < center("账号").x)
            ui.runOnIdle { veryShort.value = false }
            ui.mainClock.advanceTimeBy(500)
            ui.runOnIdle { short.value = false }
            frame("dock-03-return", 144)
            ui.runOnIdle { short.value = true }
            ui.mainClock.advanceTimeBy(96)
            ui.runOnIdle { short.value = false }
            frame("dock-04-restored", 550)
            assertEquals(avatar, center("账号"))
            assertEquals(brand, center("Cirrus"))
            assertEquals(back, center("返回上一页"))
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun signedInAccountMenuHasInsetActionsAndPreservesLogoutConfirmation() {
        val model = ui.runOnIdle { vm.apply { push(Route.Settings); accountMenuOpen = true } }
        val profile = UserProfile(801, "Cirrus Studio", art)
        render {
            NavigationShell(model, inline = false, titleControls = false, onCreatePlaylist = {})
            if (model.accountMenuOpen) AccountMenu(model, profile = profile)
        }
        frame("account-profile")
        val user = ui.onNodeWithText(profile.nickname).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val logout = ui.onNodeWithText("退出当前账户").assertIsDisplayed()
        val leave = logout.fetchSemanticsNode().boundsInRoot
        val settings = ui.onNode(hasText("设置") and hasClickAction()).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(user.bottom <= leave.top && leave.bottom <= settings.top)
        assertEquals(user.width, leave.width, 1f)
        ui.onNodeWithText("查看个人主页").assertDoesNotExist()
        logout.performClick()
        ui.waitForIdle()
        ui.runOnIdle {
            assertTrue(model.showLogoutConfirm)
            assertFalse(model.accountMenuOpen)
            model.showLogoutConfirm = false
        }
    }

    @Test fun lyricControlsCycleOnlyAvailableModesAndStepFontSize() {
        val model = ui.runOnIdle { vm }
        val old = model.lyricMode
        val originalSize = model.lyricsFontSize
        val sample = listOf(
            LyricLine(0, "ようこそ", "欢迎", 1000, romanization = "youkoso"),
            LyricLine(1000, "表示設定", "显示设置", 1000, romanization = "hyouji settei"),
            LyricLine(2000, "文字サイズ", "文字大小", 1000, romanization = "moji saizu"),
            LyricLine(3000, "日本語", "日语", 1000, romanization = "nihongo"),
            LyricLine(4000, "中国語", "中文", 1000, romanization = "chuugokugo"),
        )
        val lines = mutableStateOf(sample)
        try {
            ui.runOnIdle { model.updateLyricMode(LyricMode.Original) }
            render(dark = true) {
                PlayerLyricsPane(
                    model, Modifier.fillMaxSize().background(Color(0xFF202024)).padding(20.dp),
                    lyrics = lines.value,
                )
            }
            val size = ui.onNodeWithContentDescription("歌词字号").assertIsDisplayed()
            val mode = ui.onNodeWithContentDescription("歌词显示模式").assertIsDisplayed()
            val top = size.fetchSemanticsNode().boundsInRoot
            val bottom = mode.fetchSemanticsNode().boundsInRoot
            assertEquals(top.left, bottom.left, 0.5f)
            assertEquals(top.width, top.height, 0.5f)
            assertTrue(top.bottom < bottom.top)
            frame("lyrics-original")
            mode.performClick()
            ui.runOnIdle { assertEquals(LyricMode.Translation, model.lyricMode) }
            frame("lyrics-translation")
            mode.performClick()
            ui.runOnIdle { assertEquals(LyricMode.Romanization, model.lyricMode) }
            frame("lyrics-romanization")
            size.performClick()
            frame("lyrics-size")
            ui.onNodeWithText("显示中文翻译").assertDoesNotExist()
            ui.onNodeWithText("调节字体大小").assertDoesNotExist()
            val up = ui.onNodeWithContentDescription("增大歌词字号").assertIsDisplayed()
            val down = ui.onNodeWithContentDescription("减小歌词字号").assertIsDisplayed()
            val upper = up.fetchSemanticsNode().boundsInRoot
            val lower = down.fetchSemanticsNode().boundsInRoot
            assertEquals(upper.center.x, lower.center.x, 1f)
            fun centre(node: SemanticsNodeInteraction): Float {
                val coordinates = node.fetchSemanticsNode().layoutInfo.coordinates
                return ui.runOnIdle {
                    coordinates.localToScreen(androidx.compose.ui.geometry.Offset.Zero).x + coordinates.size.width / 2f
                }
            }
            assertEquals(centre(size), centre(up), 1.5f)
            assertTrue(upper.bottom <= lower.top)
            if (originalSize < CirrusViewModel.MAX_LYRICS_FONT) {
                up.performClick()
                ui.runOnIdle { assertEquals(originalSize + CirrusViewModel.LYRICS_FONT_STEP, model.lyricsFontSize) }
                down.performClick()
            } else {
                up.assertIsNotEnabled()
                down.performClick()
                up.performClick()
            }
            ui.runOnIdle { assertEquals(originalSize, model.lyricsFontSize) }
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            ui.waitForIdle()
            mode.performClick()
            ui.runOnIdle {
                assertEquals(LyricMode.Original, model.lyricMode)
                lines.value = sample.map { it.copy(romanization = "") }
            }
            mode.performClick()
            mode.performClick()
            ui.runOnIdle {
                assertEquals(LyricMode.Original, model.lyricMode)
                lines.value = sample.map { it.copy(translation = "", romanization = "") }
            }
            mode.assertIsNotEnabled()
            frame("lyrics-unavailable")
            ui.runOnIdle { lines.value = emptyList() }
            size.assertIsDisplayed()
            mode.assertIsNotEnabled()
        } finally {
            ui.runOnUiThread {
                model.updateLyricMode(old)
                if (model.lyricsFontSize > originalSize) model.decreaseLyricsFontSize()
                if (model.lyricsFontSize < originalSize) model.increaseLyricsFontSize()
            }
        }
    }

    @Test fun artistShowsFiveRowColumnsAndOptionalSections() {
        val model = ui.runOnIdle { vm }
        val entry = ArtistDetail(
            artist = ArtistRef(21, "Cirrus Studio", art, "这里是用于检查简介与相似表演者布局的示例资料。"),
            tracks = List(11) { i -> Track(i + 1L, "Track ${i + 1}", coverUrl = art) },
            albums = listOf(AlbumRef(21, "Studio", art), AlbumRef(22, "EP", art, type = "EP"),
                AlbumRef(23, "Live", art, type = "现场版")),
            aliases = listOf("Cirrus"), trackCount = 11, albumCount = 3, following = true,
            similar = listOf(ArtistRef(31, "Cloud Forms", art), ArtistRef(32, "Night Window", art)),
        )
        render { ArtistDetailContent(model, entry) }
        ui.onNodeWithText("Cirrus  |  11 首歌曲 · 3 张专辑").assertIsDisplayed()
        ui.onNodeWithText("播放全部").assertIsDisplayed()
        ui.onNodeWithText("已关注").assertIsDisplayed()
        val one = ui.onNodeWithText("Track 1").fetchSemanticsNode().boundsInRoot
        val five = ui.onNodeWithText("Track 5").fetchSemanticsNode().boundsInRoot
        assertEquals(one.left, five.left, 1f)
        assertTrue(five.top > one.top)
        val list = ui.onNode(hasScrollToIndexAction() and !hasAnyAncestor(hasScrollToIndexAction()))
        list.performScrollToIndex(5)
        ui.waitForIdle()
        ui.onNodeWithText("简介").assertIsDisplayed()
        ui.onNodeWithText("相似表演者").assertIsDisplayed()
        frame("artist-related")
        ui.onNodeWithText("Cloud Forms").performClick()
        ui.runOnIdle { assertTrue(model.backStack.last() is Route.Artist) }
    }
}
