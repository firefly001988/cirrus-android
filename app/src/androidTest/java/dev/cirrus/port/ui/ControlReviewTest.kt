package dev.cirrus.port.ui

import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Local UI data. These screens never request a private account or start media playback. */
@OptIn(ExperimentalTestApi::class)
class ControlReviewTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private fun icon(res: Int) = "android.resource://dev.cirrus.port.debug/$res"
    private val user = UserProfile(81, "Cirrus Studio", icon(R.drawable.ic_launcher_art))
    private val icons = listOf(
        R.drawable.menu_for_you, R.drawable.menu_browse, R.drawable.menu_station,
        R.drawable.menu_playlist, R.drawable.menu_private_playlist, R.drawable.menu_history,
        R.drawable.menu_cloud_drive, R.drawable.menu_library, R.drawable.menu_shared_playlist,
    )
    private val playlists = listOf(
        "我喜欢的音乐", "你的兴趣歌单", "日推宝藏", "周末散步", "日落时分", "深夜电台", "风景收藏",
        "城市夜行", "旅行手记", "漫游指南", "工作与专注", "你的兴趣歌单", "好友分享",
    ).mapIndexed { index, name ->
        PlaylistRef(
            id = 100L + index, name = name, coverUrl = icon(icons[index % icons.size]),
            trackCount = 50 + index, creatorId = if (index in 7..10 || index == 12) 95 else user.userId,
            subscribed = index in 7..10 || index == 12,
            specialType = when (index) { 0 -> 5; 1, 11 -> 100; 12 -> 300; else -> 0 },
        )
    }
    private val track = Track(31, "Daylight", listOf(ArtistRef(7, "Cirrus Studio")), durationMs = 207_000L)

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

    private fun frame(label: String, delay: Long = 450) {
        ui.mainClock.advanceTimeBy(delay)
        ui.captureDeviceFrame(label, "controls")
    }

    @Test fun enterFinishesBeforeChangingRoutesAndImeSearchStillWorks() {
        val model = ui.runOnIdle { vm }
        val priorHistory = model.prefs.getString("search_history", null)
        val depth = model.backStack.size
        try {
            render { SearchScreen(model, suggest = { emptyList() }) { emptyList() } }
            val field = ui.onNode(hasSetTextAction())
            field.performClick().performTextReplacement("  mygo  ")
            field.performKeyInput { keyDown(Key.Enter) }
            ui.runOnIdle { assertEquals(depth, model.backStack.size) }
            field.performKeyInput { keyUp(Key.Enter) }
            ui.runOnIdle {
                assertEquals(depth + 1, model.backStack.size)
                assertEquals(Route.SearchResults("mygo"), model.backStack.last())
                assertFalse(model.accountMenuOpen)
                model.back()
            }
            field.performClick().performTextReplacement("sample")
            field.performImeAction()
            ui.runOnIdle {
                assertEquals(depth + 1, model.backStack.size)
                assertEquals(Route.SearchResults("sample"), model.backStack.last())
                assertFalse(model.accountMenuOpen)
            }
        } finally {
            ui.runOnUiThread {
                model.prefs.edit().putString("search_history", priorHistory).apply()
                while (model.backStack.size > depth) model.back()
            }
        }
    }

    @Test fun launcherMasks() {
        val themed = mutableStateOf(false)
        render(dark = true) { LauncherMasks(themed.value) }
        frame("launcher")
        if (Build.VERSION.SDK_INT >= 33) {
            ui.runOnIdle { themed.value = true }
            frame("launcher-mono")
        }
    }

    @Composable
    private fun LauncherMasks(themed: Boolean) {
        val context = LocalContext.current
        val compact = LocalCompactLayout.current
        val entries = listOf("圆形", "方形", "圆角矩形", if (themed) "主题色预览" else "系统图标")
        val packageIcon = remember { context.packageManager.getApplicationIcon(context.packageName) }
        val normal = remember { context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable }
        val round = remember { context.getDrawable(R.mipmap.ic_launcher_round) as AdaptiveIconDrawable }
        val side = if (compact) 96.dp else 120.dp
        Column(
            Modifier.fillMaxSize().background(Color(0xFF202632)),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            entries.indices.chunked(if (compact) 2 else 4).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 32.dp else 68.dp)) {
                    for (index in group) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 20.dp)) {
                            Canvas(Modifier.size(side)) {
                                drawIntoCanvas { target ->
                                    val androidCanvas = target.nativeCanvas
                                    val px = size.width.toInt()
                                    val clip = android.graphics.Path()
                                    val radius = when (index) { 0 -> px * .5f; 2 -> px * .23f; 3 -> if (themed) px * .5f else 0f; else -> 0f }
                                    clip.addRoundRect(0f, 0f, size.width, size.height, radius, radius, android.graphics.Path.Direction.CW)
                                    val checkpoint = androidCanvas.save()
                                    androidCanvas.clipPath(clip)
                                    if (themed && Build.VERSION.SDK_INT >= 33) {
                                        val mono = checkNotNull(normal.monochrome)
                                        val extra = px / 4
                                        androidCanvas.drawColor(if (index == 3) 0xFFE8DDFE.toInt() else 0xFFCCEAFF.toInt())
                                        mono.setTint(if (index == 3) 0xFF48337F.toInt() else 0xFF003458.toInt())
                                        mono.setBounds(-extra, -extra, px + extra, px + extra)
                                        mono.draw(androidCanvas)
                                    } else if (index == 3) {
                                        packageIcon.setBounds(0, 0, px, px)
                                        packageIcon.draw(androidCanvas)
                                    } else {
                                        val drawable = if (index == 0) round else normal
                                        val extra = px / 4
                                        for (layer in listOfNotNull(drawable.background, drawable.foreground)) {
                                            layer.setBounds(-extra, -extra, px + extra, px + extra)
                                            layer.draw(androidCanvas)
                                        }
                                    }
                                    androidCanvas.restoreToCount(checkpoint)
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(entries[index], color = Color.White, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
    @Test fun sidebarAndProfileCanCollapseIndependently() {
        val model = ui.runOnIdle { vm }
        val library = dev.cirrus.port.groupPlaylists(user.userId, playlists)
        var requestedCreate = false
        val keys = listOf("quick_created_open_81", "quick_collected_open_81")
        val previous = keys.associateWith { model.prefs.all[it] as? Boolean }
        try {
            ui.runOnIdle { keys.forEach { model.prefs.edit().remove(it).apply() } }
            render(true) {
                QuickAccessView(model, { requestedCreate = true }, Modifier.width(288.dp).fillMaxHeight(), user, library)
            }
            frame("library")
            val created = ui.onNodeWithText("创建的歌单")
            val collected = ui.onNodeWithText("收藏的歌单")
            created.assertIsDisplayed()
            ui.onNodeWithText("日推宝藏").assertIsDisplayed()
            ui.onNodeWithContentDescription("新建歌单").assertDoesNotExist()
            val placeholder = ui.onNodeWithText("创建歌单")
            val first = ui.onAllNodesWithText("你的兴趣歌单").onFirst()
            assertTrue(placeholder.fetchSemanticsNode().boundsInRoot.bottom < first.fetchSemanticsNode().boundsInRoot.top)
            placeholder.performClick()
            assertTrue(requestedCreate)
            created.performClick()
            placeholder.assertDoesNotExist()
            ui.onNodeWithText("日推宝藏").assertDoesNotExist()
            collected.assertIsDisplayed()
            ui.onNodeWithText("城市夜行").assertIsDisplayed()
            frame("library-collected")
            collected.performClick()
            ui.onNodeWithText("城市夜行").assertDoesNotExist()
            frame("library-folded")
            created.performClick()
            ui.onNodeWithText("日推宝藏").assertIsDisplayed()
            render(true) { ProfileContent(model, ProfileData(user, playlists)) }
            frame("profile")
            val more = ui.onNodeWithContentDescription("更多操作").fetchSemanticsNode().boundsInRoot
            val stat = ui.onAllNodesWithText("0").onFirst().fetchSemanticsNode().boundsInRoot
            assertEquals(stat.left, more.left, 1.5f)
            assertEquals(more.width, more.height, 1f)
            val list = ui.onNode(hasScrollToIndexAction() and !hasAnyAncestor(hasScrollToIndexAction()))
            list.performScrollToIndex(2)
            created.assertIsDisplayed()
            frame("profile-created")
            created.performClick()
            list.performScrollToNode(hasText("收藏的歌单"))
            frame("profile-collected")
            collected.performClick()
            frame("profile-folded")
            ui.onNodeWithText("日推宝藏").assertDoesNotExist()
            ui.onNodeWithText("城市夜行").assertDoesNotExist()
        } finally {
            previous.forEach { (key, value) ->
                if (value == null) model.prefs.edit().remove(key).apply()
                else model.prefs.edit().putBoolean(key, value).apply()
            }
        }
    }

    @Test fun playlistListsClipBelowTheHeadingAndCanReverseInFlight() {
        val model = ui.runOnIdle { vm }
        val keys = listOf("quick_created_open_81", "quick_collected_open_81")
        val previous = keys.associateWith { model.prefs.all[it] as? Boolean }
        val created = ui.onNodeWithText("创建的歌单")
        val collected = ui.onNodeWithText("收藏的歌单")
        fun top(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot.top
        fun checkTravel(prefix: String) {
            ui.mainClock.autoAdvance = false
            try {
                frame("$prefix-open", 480)
                val anchor = top(created)
                val start = top(collected)
                created.performClick()
                frame("$prefix-closing", 64)
                val closing = top(collected)
                assertEquals("heading must not move", anchor, top(created), 1f)
                frame("$prefix-closed", 240)
                val end = top(collected)
                assertTrue("closing $start > $closing > $end", start > closing && closing > end)
                created.performClick()
                frame("$prefix-opening", 64)
                val opening = top(collected)
                assertTrue("opening $end < $opening < $start", end < opening && opening < start)
                // Reverse without completing the expansion. Neither endpoint
                // may be substituted for the partially exposed list.
                created.performClick()
                frame("$prefix-reverse", 64)
                val reversed = top(collected)
                assertTrue("reverse $end < $reversed < $start", reversed > end && reversed < start)
                frame("$prefix-rest", 320)
                assertEquals(end, top(collected), 1f)
                created.performClick()
                ui.mainClock.advanceTimeBy(384)
                assertEquals(start, top(collected), 1f)
                assertEquals(anchor, top(created), 1f)
            } finally {
                ui.mainClock.autoAdvance = true
            }
        }
        try {
            keys.forEach { model.prefs.edit().putBoolean(it, true).apply() }
            val library = dev.cirrus.port.groupPlaylists(user.userId, playlists)
            render(true) {
                QuickAccessView(model, {}, Modifier.width(288.dp).fillMaxHeight(), user, library)
            }
            checkTravel("quick")
            val profile = playlists.take(2) + List(60) { i ->
                playlists[7].copy(id = 1000L + i, name = "收藏 ${i + 1}")
            }
            render { ProfileContent(model, ProfileData(user, profile)) }
            val list = ui.onNode(hasScrollToIndexAction() and !hasAnyAncestor(hasScrollToIndexAction()))
            list.performScrollToIndex(2)
            ui.waitForIdle()
            // The heading can sit above the expanded profile's old 256 dp
            // inset. Reopening must preserve this position too.
            val target = top(list) + with(ui.density) { 146.dp.toPx() }
            val distance = top(created) - target
            list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, distance) }
            ui.waitForIdle()
            assertEquals(target, top(created), 2f)
            checkTravel("profile-list")
        } finally {
            previous.forEach { (key, value) ->
                if (value == null) model.prefs.edit().remove(key).apply()
                else model.prefs.edit().putBoolean(key, value).apply()
            }
        }
    }

    @Test fun longPlaylistRevealsOnlyOneScreenAndRespectsReducedMotion() {
        var expanded by mutableStateOf(false)
        var effects by mutableStateOf(true)
        val seen = mutableSetOf<Int>()
        lateinit var list: LazyListState
        render {
            CompositionLocalProvider(LocalAdvancedEffects provides effects) {
                list = rememberLazyListState()
                val reveal = rememberPlaylistReveal(31, expanded, list, 37.dp)
                MotionColumn(Modifier.height(182.dp), state = list) {
                    item("heading") { PlaylistHeading("歌单", 2000, expanded, { expanded = !expanded }, true) }
                    playlistRows(reveal, 2000, 1.dp, key = { it }) { index ->
                        SideEffect { seen.add(index) }
                        Text("歌单 $index", Modifier.height(36.dp))
                    }
                }
            }
        }
        val heading = ui.onNodeWithText("歌单")
        ui.mainClock.autoAdvance = false
        try {
            heading.performClick()
            ui.mainClock.advanceTimeBy(64)
            ui.runOnIdle {
                assertTrue(list.layoutInfo.totalItemsCount in 2..7)
                assertTrue(seen.isNotEmpty() && seen.size <= 7)
            }
            ui.mainClock.advanceTimeBy(330)
            ui.runOnIdle {
                assertEquals(2001, list.layoutInfo.totalItemsCount)
                assertTrue(seen.size < 16)
                effects = false
            }
            ui.mainClock.advanceTimeBy(32)
            heading.performClick()
            ui.mainClock.advanceTimeBy(48)
            ui.runOnIdle { assertEquals(1, list.layoutInfo.totalItemsCount) }
            heading.performClick()
            ui.mainClock.advanceTimeBy(48)
            ui.runOnIdle { assertEquals(2001, list.layoutInfo.totalItemsCount) }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(1801)
        ui.onNodeWithText("歌单 1800").assertIsDisplayed()
    }

    @Test fun settingsHeadersOwnTheChevronAndFollowTheSwitch() {
        val model = ui.runOnIdle { vm }
        val key = "audio_crossfade_enabled"
        val before = model.prefs.all[key] as? Boolean
        try {
            model.prefs.edit().putBoolean(key, false).apply()
            render(true) { SettingsScreen(model) }
            frame("appearance")
            val perf = ui.onNodeWithText("性能与体验")
            perf.performClick()
            ui.onNodeWithText("启用节电模式").assertDoesNotExist()
            frame("appearance-closed")
            perf.performClick()
            val list = ui.onNode(hasScrollToIndexAction())
            list.performScrollToIndex(1)
            ui.onNodeWithText("在后台运行 Cirrus").assertDoesNotExist()
            ui.onNodeWithText("桌面歌词").assertDoesNotExist()
            frame("motion-settings")
            list.performScrollToIndex(2)
            // The playback section can extend past the first screen on phones.
            val crossfade = ui.onNodeWithText("音频交叉淡化")
            crossfade.performScrollTo().assertIsDisplayed()
            frame("crossfade")
            crossfade.assertIsOff().performClick()
            crossfade.assertIsOn()
            val length = ui.onNodeWithText("交叉淡化时长")
            length.performScrollTo().assertIsDisplayed()
            frame("crossfade-open")
            assertTrue(model.prefs.getBoolean(key, false))
            crossfade.performTouchInput { click(center.copy(x = width - 18.dp.toPx())) }
            crossfade.assertIsOff()
            length.assertDoesNotExist()
            assertFalse(model.prefs.getBoolean(key, true))
            list.performScrollToIndex(3)
            frame("network")
            ui.onNodeWithText("应用网络代理").assertDoesNotExist()
            ui.onNodeWithText("网络请求降级至 HTTP 协议").assertIsDisplayed()
        } finally {
            if (before == null) model.prefs.edit().remove(key).apply()
            else model.prefs.edit().putBoolean(key, before).apply()
        }
    }

    @Test fun accountStartsUnhighlightedAndReactsToPointer() {
        val model = ui.runOnIdle { vm }
        render(true) { AccountMenu(model, profile = user) }
        frame("account")
        val profile = ui.onNodeWithText(user.nickname).assertIsDisplayed()
        profile.performMouseInput { enter(center); moveTo(center) }
        frame("account-hover")
        profile.performMouseInput { exit() }
        frame("account-rest")
    }

    @Test fun playlistDialogValidatesAndRetainsDraftOnFailure() {
        var value: Pair<String, Boolean>? = null
        var dismissed = false
        val dark = mutableStateOf(false)
        render {
            CirrusTheme(dark.value) {
                NewPlaylistDialog(
                    onCreate = { name, privacy -> value = name to privacy; "示例错误" },
                    onDismiss = { dismissed = true },
                )
            }
        }
        val create = ui.onNodeWithText("创建").assertIsNotEnabled()
        val title = ui.onNode(hasSetTextAction())
        val cancel = ui.onNodeWithText("取消")
        frame("create")
        val primary = create.fetchSemanticsNode().boundsInRoot
        val secondary = cancel.fetchSemanticsNode().boundsInRoot
        assertTrue(primary.right < secondary.left)
        assertEquals(primary.width, secondary.width, 1.5f)
        title.performTextReplacement("   ")
        create.assertIsNotEnabled()
        title.performTextReplacement("  远行  ")
        ui.onNodeWithText("设为私密歌单").performClick().assertIsOn()
        create.assertIsEnabled()
        frame("create-ready")
        ui.runOnIdle { dark.value = true }
        frame("create-dark")
        create.performClick()
        ui.onNodeWithText("示例错误").assertExists()
        frame("create-error")
        assertEquals("远行" to true, value)
        assertFalse(dismissed)
        cancel.performClick()
        ui.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun formatIsCentredBetweenSeekBarAndTransport() {
        val model = ui.runOnIdle { vm }
        val label = StreamInfo("lossless", "flac", 1_698_000).display()
        val current = mutableStateOf(label)
        render(true) {
            PlayerCore(model, track, 0, Modifier.width(400.dp).align(Alignment.Center), current.value)
        }
        val format = ui.onNodeWithText("无损 · FLAC · 1698 kbps").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val seek = ui.onNodeWithContentDescription("播放进度").fetchSemanticsNode().boundsInRoot
        val play = ui.onNodeWithContentDescription("播放").fetchSemanticsNode().boundsInRoot
        assertTrue(seek.bottom <= format.top && format.bottom <= play.top)
        assertEquals(seek.center.x, format.center.x, 1.5f)
        assertTrue(format.left > ui.onNodeWithText("0:00").fetchSemanticsNode().boundsInRoot.right)
        assertTrue(format.right < ui.onNodeWithText("3:27").fetchSemanticsNode().boundsInRoot.left)
        frame("quality")
        ui.runOnIdle { current.value = "" }
        ui.onNodeWithText(label).assertDoesNotExist()
        frame("quality-unknown")
    }
}
