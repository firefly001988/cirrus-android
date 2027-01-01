package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.KeyboardShortcuts
import dev.cirrus.port.MainActivity
import dev.cirrus.port.TextInputState
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.AmllMirror
import dev.cirrus.port.data.LyricStyle
import dev.cirrus.port.data.UserProfile
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Real controls, isolated values and a discarded shortcut draft. */
@OptIn(ExperimentalTestApi::class)
class SettingsInteractionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun render(
        dark: Boolean = false,
        contrast: Boolean = false,
        fontScale: Float? = null,
        body: @Composable () -> Unit,
    ) {
        ui.runOnIdle {
            // This fixture replaces CirrusApp and therefore its system-bar callback.
            val window = ui.activity.window
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            ui.activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalHighTextContrast provides contrast,
                    LocalAdvancedEffects provides !contrast,
                    LocalDensity provides (fontScale?.let { Density(density.density, it) } ?: density),
                ) {
                    CirrusTheme(darkTheme = dark) {
                        MicaBackground {
                            Box(
                                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                                contentAlignment = Alignment.Center,
                            ) { body() }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
    }

    private fun frame(name: String) {
        ui.mainClock.advanceTimeBy(380)
        ui.captureDeviceFrame(name, "settings21")
    }

    @Test fun projectLinksDistinguishAndroidReleasesFromTheOriginalProject() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val opened = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) { opened.add(uri) }
        }
        render {
            CompositionLocalProvider(LocalUriHandler provides handler) { SettingsScreen(model) }
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        frame("project-info")
        ui.onNodeWithText("项目信息").assertIsDisplayed()
        ui.onNodeWithText("规格").assertDoesNotExist()
        ui.onNodeWithText("项目主页").assertIsDisplayed()
        ui.onNodeWithText("原项目").assertIsDisplayed()
        val android = "firefly001988/cirrus-android"
        val original = "brandonw3612/Cirrus"
        fun checkLink(text: String, path: String) {
            ui.onNode(hasText(text) and hasClickAction()).performScrollTo().assertIsDisplayed().performClick()
            ui.runOnIdle {
                assertEquals(listOf("https://github.com/$path"), opened)
                opened.clear()
            }
        }
        checkLink(android, android)
        checkLink(original, original)
        checkLink("在 GitHub 上查看", android)
        checkLink("更新与预览体验", "$android/releases")
        ui.onNodeWithText("项目信息").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText(android).assertDoesNotExist()
        ui.onNodeWithText("开源项目引用").performScrollTo()
        frame("project-credits")
        ui.onNodeWithText("开发语言").assertDoesNotExist()
        ui.onNodeWithText("歌词参考").assertDoesNotExist()
        ui.onNodeWithText("Microsoft/XamlBehaviors").assertDoesNotExist()
        ui.onNodeWithText("dotnet/roslyn").assertDoesNotExist()
        for (path in listOf(
            "JetBrains/kotlin", "Kotlin/kotlinx.coroutines", "androidx/androidx", "androidx/media", "xiph/flac",
            "coil-kt/coil", "square/okhttp", "zxing/zxing", "microsoft/fluentui-system-icons",
            "amll-dev/amll-ttml-db", "HyPlayer/HyPlayer", "HyPlayer/HyPlayer.NeteaseProvider",
        )) checkLink(path, path)
        ui.onNodeWithText("开源项目引用").performScrollTo().performClick()
        ui.onNodeWithText("项目信息").performScrollTo().performClick()
        ui.waitForIdle()
        ui.onNodeWithText("JetBrains/kotlin").assertDoesNotExist()
        ui.onNodeWithText(original).assertIsDisplayed()
    }

    @Test fun narrowProjectLinksWrapWithoutClippingAtLargeTextSize() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        render(dark = true, fontScale = 1.3f) {
            Box(Modifier.width(320.dp).fillMaxHeight()) { SettingsScreen(model) }
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        frame("project-narrow")
        for (name in listOf(
            "firefly001988/cirrus-android", "brandonw3612/Cirrus", "在 GitHub 上查看",
            "microsoft/fluentui-system-icons", "HyPlayer/HyPlayer.NeteaseProvider",
        )) {
            val node = ui.onNodeWithText(name, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            // The paragraph may span the whole column even when the link
            // wraps its text. Check the glyph lines against the visible box.
            val bounds = node.fetchSemanticsNode().boundsInRoot
            val last = layout.lineCount - 1
            assertEquals(name, name.length, layout.getLineEnd(last, visibleEnd = true))
            assertTrue("$name clipped vertically", layout.getLineBottom(last) <= bounds.height + 1.5f)
            for (line in 0..last) {
                assertFalse("$name truncated", layout.isLineEllipsized(line))
                val width = layout.getLineRight(line) - layout.getLineLeft(line)
                assertTrue("$name line $line exceeds the link width", width <= bounds.width + 1.5f)
            }
        }
        frame("project-narrow-credits")
    }

    @Test fun amllPreferenceIsPersistentAndIndependentOfWordAnimation() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val original = model.preferAmll
        val wordHighlighting = model.wordHighlighting
        try {
            ui.runOnIdle { model.updatePreferAmll(true) }
            render { SettingsScreen(model) }
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            val toggle = ui.onNodeWithContentDescription("优先使用 AMLL 歌词")
            toggle.performScrollTo().assertIsOn()
            frame("amll-enabled")
            toggle.performClick().assertIsOff()
            ui.runOnIdle {
                assertFalse(model.prefs.getBoolean("prefer_amll", true))
                assertFalse(model.preferAmll)
                assertEquals(wordHighlighting, model.wordHighlighting)
            }
            toggle.performClick().assertIsOn()
            ui.runOnIdle { assertTrue(model.prefs.getBoolean("prefer_amll", false)) }
        } finally { ui.runOnUiThread { model.updatePreferAmll(original) } }
    }

    @Test fun rememberQueueSwitchPersistsIndependentlyOfDirectSwitch() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val original = model.playbackResume.enabled
        val direct = model.directSwitch
        try {
            render(dark = true) { SettingsScreen(model) }
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            val toggle = ui.onNodeWithContentDescription("保留上次启动的歌单")
            toggle.performScrollTo().assertIsDisplayed().performClick()
            ui.runOnIdle {
                assertEquals(!original, model.playbackResume.enabled)
                assertEquals(!original, model.prefs.getBoolean("remember_playback_queue", original))
                assertEquals(direct, model.directSwitch)
            }
            frame("remember-queue")
            toggle.performClick()
            ui.runOnIdle { assertEquals(original, model.playbackResume.enabled) }
        } finally {
            ui.runOnUiThread { model.playbackResume.setRememberQueue(original) }
        }
    }

    @Test fun lyricTimingTogglePersistsWithoutChangingWordStyleOrSource() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val original = model.autoAdaptLyricTiming
        val source = model.preferAmll
        val style = model.lyricStyle
        val highlighting = model.wordHighlighting
        try {
            ui.runOnIdle { model.updateAutoAdaptLyricTiming(true) }
            render { SettingsScreen(model) }
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            val toggle = ui.onNodeWithContentDescription("逐字歌词不同步时")
            toggle.performScrollTo().assertIsOn().assertTextContains("自动适配")
            frame("lyric-timing-auto")
            toggle.performClick().assertIsOff().assertTextContains("整首回退")
            frame("lyric-timing-fallback")
            ui.runOnIdle {
                assertFalse(model.autoAdaptLyricTiming)
                assertFalse(model.prefs.getBoolean("auto_adapt_lyric_timing", true))
                assertEquals(source, model.preferAmll)
                assertEquals(style, model.lyricStyle)
                assertEquals(highlighting, model.wordHighlighting)
            }
            render(dark = true, fontScale = 1.35f) { SettingsScreen(model) }
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            toggle.performScrollTo().assertIsOff().assertTextContains("整首回退")
            frame("lyric-timing-dark")
            toggle.performClick().assertIsOn()
            ui.runOnIdle { assertTrue(model.prefs.getBoolean("auto_adapt_lyric_timing", false)) }
        } finally {
            ui.runOnUiThread { model.updateAutoAdaptLyricTiming(original) }
        }
    }

    @Test fun lyricStyleHelpSitsBesideItsLabelAndSupportsHoverAndTap() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val previous = model.lyricStyle
        ui.runOnIdle { model.push(Route.Settings) }
        ui.waitForIdle()
        ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("外观"))).performScrollToIndex(2)
        val info = ui.onNodeWithContentDescription("逐字歌词样式说明").performScrollTo().assertIsDisplayed()
        val label = ui.onNodeWithText("逐字歌词样式").fetchSemanticsNode().boundsInRoot
        val icon = info.fetchSemanticsNode().boundsInRoot
        assertTrue(icon.left >= label.right - 1 && icon.left - label.right < with(ui.density) { 6.dp.toPx() })
        assertEquals(label.center.y, icon.center.y, 1f)
        val tip = ui.onNodeWithText("英语、法语", substring = true, useUnmergedTree = true)
        tip.assertDoesNotExist()
        try {
            ui.mainClock.autoAdvance = false
            info.performMouseInput { enter(center) }
            ui.mainClock.advanceTimeBy(300)
            tip.assertDoesNotExist()
            ui.mainClock.advanceTimeBy(520)
            val bounds = tip.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("hint covers the info icon", bounds.bottom <= icon.top || bounds.top >= icon.bottom)
            frame("lyric-style-hint")
            info.performMouseInput { moveTo(Offset(center.x, -height.toFloat())); exit() }
            ui.mainClock.advanceTimeBy(200)
            tip.assertDoesNotExist()
        } finally { ui.mainClock.autoAdvance = true }
        info.performTouchInput { click(center) }
        ui.onNodeWithText("逐字歌词样式说明").assertIsDisplayed()
        tip.assertIsDisplayed()
        frame("lyric-style-help")
        ui.onNodeWithText("确定").performClick()
        ui.waitForIdle()
        tip.assertDoesNotExist()
        assertEquals(previous, model.lyricStyle)
    }

    @Test fun lyricStyleSwitchKeepsItsValueWhenWordHighlightingIsDisabled() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val originalGlow = model.lyricStyle
        val originalHighlight = model.wordHighlighting
        val originalSaver = model.batterySaver
        val originalSource = model.preferAmll
        try {
            ui.runOnIdle {
                model.updateBatterySaver(false)
                model.updateWordHighlighting(true)
                model.updateLyricStyle(LyricStyle.Word)
            }
            render(dark = true) { SettingsScreen(model) }
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
            val style = ui.onNodeWithContentDescription("逐字歌词样式")
            style.performScrollTo().assertIsEnabled().performClick()
            ui.onNode(hasText("辉光 · 分词") and isSelected()).assertIsDisplayed()
            frame("lyric-style")
            ui.onNodeWithText("经典").performClick()
            ui.runOnIdle {
                assertEquals(LyricStyle.Classic, model.lyricStyle)
                assertEquals("Classic", model.prefs.getString("lyric_style", null))
                model.updateWordHighlighting(false)
            }
            style.assertIsNotEnabled()
            ui.runOnIdle { model.updateWordHighlighting(true) }
            style.assertIsEnabled().performClick()
            ui.onNode(hasText("经典") and isSelected()).assertIsDisplayed()
            ui.onNodeWithText("辉光 · 单字").performClick()
            ui.runOnIdle { assertEquals(LyricStyle.Character, model.lyricStyle) }
            style.performClick()
            ui.onNodeWithText("辉光 · 分词").performClick()
            ui.runOnIdle {
                assertEquals(LyricStyle.Word, model.lyricStyle)
                assertEquals("Word", model.prefs.getString("lyric_style", null))
                assertEquals(originalSource, model.preferAmll)
            }
        } finally {
            ui.runOnUiThread {
                model.updateLyricStyle(originalGlow)
                model.updateWordHighlighting(originalHighlight)
                model.updateBatterySaver(originalSaver)
            }
        }
    }

    @Test fun customMirrorSelectionIsValidatedTestableAndReversible() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val original = model.amllMirrors
        val fastest = model.fastestAmllMirror
        val selected = model.amllMirror?.key ?: AmllMirror.AUTO
        val address = "https://example.org/proxy"
        var open by mutableStateOf(true)
        try {
            render {
                if (open) AmllMirrorDialog(model, measure = {
                    when {
                        it.custom -> 36L
                        it == AmllMirror.github -> 145L
                        it.key == "gdba" -> 89L
                        else -> null
                    }
                }) { open = false }
            }
            val field = ui.onNodeWithContentDescription("镜像地址")
            field.performScrollTo().performTextInput("invalid")
            // The platform keyboard changes the dialog's window independently of Compose's test clock.
            ui.waitForIdle()
            ui.onNodeWithText("输入代理前缀", substring = true).performScrollTo().assertIsDisplayed()
            ui.onNodeWithText("添加").performScrollTo().assertIsDisplayed().performClick()
            frame("mirror-address-error")
            ui.onNodeWithText("请输入有效的 HTTPS 镜像地址。").assertIsDisplayed()
            field.performTextReplacement(address)
            ui.onNodeWithText("添加").performScrollTo().assertIsDisplayed().performClick()
            ui.onNodeWithText("example.org").performScrollTo().assertIsSelected()
            frame("mirror-settings")
            ui.onNodeWithText("测试延迟").performScrollTo().performClick()
            ui.onNodeWithText("36 ms").performScrollTo().assertIsDisplayed()
            frame("mirror-dialog")
            ui.onNodeWithText("保存").performClick()
            ui.waitForIdle()
            ui.runOnIdle {
                assertEquals(address, model.amllMirror?.key)
                assertEquals("gdba", model.fastestAmllMirror?.key)
                assertEquals(address, model.prefs.getString("amll_mirror", null))
                assertTrue(address in model.prefs.getStringSet("amll_custom_mirrors", emptySet()).orEmpty())
                open = true
            }
            ui.onNodeWithContentDescription("移除 example.org").performScrollTo().performClick()
            ui.onNodeWithText("example.org").assertDoesNotExist()
            ui.onNodeWithText("自动选择").assertIsSelected()
            ui.onNodeWithText("取消").performClick()
            ui.waitForIdle()
            assertEquals(address, model.amllMirror?.key)
        } finally { ui.runOnUiThread { model.updateAmllMirrors(original, selected, fastest) } }
    }

    @Test fun keyboardPreviewDoesNotCommitUntilEnter() {
        var value by mutableStateOf("A")
        val options = listOf("A" to "Alpha", "B" to "Bravo", "C" to "Charlie")
        render {
            SettingsDropdown(options.first { it.first == value }.second, value, options, { value = it }, label = "字幕")
        }
        ui.onNodeWithContentDescription("字幕").performSemanticsAction(SemanticsActions.Expand) { assertTrue(it()) }
        val chosen = ui.onNode(hasText("Alpha") and isSelected())
        chosen.assertIsDisplayed().performKeyInput { pressKey(Key.DirectionDown) }
        chosen.assertIsSelected()
        ui.onNodeWithText("Bravo").assertIsFocused()
        ui.runOnIdle { assertEquals("A", value) }
        frame("combo-preview")
        chosen.performKeyInput { pressKey(Key.Enter) }
        ui.waitForIdle()
        assertEquals("B", value)
        ui.onNodeWithText("Bravo").performClick()
        val second = ui.onNode(hasText("Bravo") and isSelected())
        second.performKeyInput { pressKey(Key.MoveEnd); pressKey(Key.Escape) }
        ui.waitForIdle()
        ui.onNodeWithText("Charlie").assertDoesNotExist()
        assertEquals("B", value)
    }

    @Test fun contrastSelectionPairsItsLabelWithTheAccentInBothModes() {
        val title = "播放页动画帧率上限"
        val options = listOf("30" to "30 帧/秒（默认）", "60" to "60 帧/秒", "auto" to "跟随屏幕")
        for (dark in listOf(false, true)) {
            val theme = if (dark) "dark" else "light"
            var rate by mutableStateOf("30")
            var info by mutableStateOf(false)
            val scale = if (dark) 1.5f else 1f
            render(dark, contrast = true, fontScale = scale) {
                Column(Modifier.width(244.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, color = LocalCirrusColors.current.textPrimary)
                    SettingsDropdown(
                        selected = options.first { it.first == rate }.second,
                        selectedKey = rate, options = options, onSelect = { rate = it },
                        label = title,
                    )
                    Text("交叉淡化时长", color = LocalCirrusColors.current.textPrimary)
                    CompactSlider(7f, {}, {}, 3f..12f, Modifier.fillMaxWidth())
                }
                if (info) SettingsInfoDialog(title, "60 帧/秒") { info = false }
            }
            ui.onNodeWithContentDescription(title).performClick()
            val label = ui.onNode(hasText(options.first().second) and hasAnyAncestor(isSelected()), useUnmergedTree = true)
            val results = mutableListOf<TextLayoutResult>()
            label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            val input = results.single().layoutInput
            assertEquals(cirrusColors(dark, highContrast = true).onAccent, input.style.color)
            assertEquals(scale, input.density.fontScale, .001f)
            frame("contrast-$theme-combo")
            ui.onNodeWithText("60 帧/秒").performClick()
            ui.runOnIdle { assertEquals("60", rate); info = true }
            val close = ui.onNodeWithText("确定").assertIsDisplayed()
            frame("contrast-$theme-dialog")
            close.performClick()
            close.assertDoesNotExist()
        }
    }

    @Test fun accountMenuStartsNeutralAndArrowKeysRespectItsBounds() {
        val vm = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val user = UserProfile(97, "Cirrus Studio")
        ui.runOnIdle { vm.accountMenuOpen = true }
        render { if (vm.accountMenuOpen) AccountMenu(vm, profile = user) }
        val profile = ui.onNodeWithText(user.nickname)
        val settings = ui.onNodeWithText("设置")
        profile.assertIsNotFocused()
        profile.performKeyInput { pressKey(Key.DirectionDown) }
        profile.assertIsFocused()
        profile.performKeyInput { pressKey(Key.DirectionUp) }
        settings.assertIsFocused()
        frame("account-keyboard")
        settings.performKeyInput { pressKey(Key.Escape) }
        ui.waitForIdle()
        assertFalse(vm.accountMenuOpen)
        assertFalse(vm.showLogoutConfirm)
    }

    @Test fun compactSettingsBalanceCjkCheckBoxLabelsAndNameComboBoxes() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        render(fontScale = 1f) {
            Box(Modifier.width(332.dp).fillMaxHeight()) { SettingsScreen(model) }
        }
        ui.onNodeWithContentDescription("主题").assertHasClickAction()
        val text = "在播放控制页中启用动态背景效果"
        val row = ui.onNodeWithText(text, useUnmergedTree = true).performScrollTo()
        val results = mutableListOf<TextLayoutResult>()
        row.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        assertFalse(layout.hasVisualOverflow)
        val last = layout.lineCount - 1
        assertTrue(layout.getLineEnd(last, visibleEnd = true) - layout.getLineStart(last) > 1)
        ui.onNodeWithContentDescription("播放页动画帧率上限").assertExists()
        frame("performance-balanced")
    }

    @Test fun crossfadeSwitchRevealsItsBodyFromUnderAStationaryHeader() {
        var enabled by mutableStateOf(false)
        render {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                SettingsExpanderCard(
                    title = "音频交叉淡化", glyph = Glyphs.Crossfade, expanded = enabled,
                    onToggle = { enabled = !enabled }, showSwitch = true,
                ) {
                    Spacer(Modifier.height(56.dp))
                    Text("交叉淡化时长", color = LocalCirrusColors.current.textPrimary)
                }
                Text("网络")
            }
        }
        val header = ui.onNodeWithText("音频交叉淡化")
        header.assertIsOff()
        val body = ui.onNodeWithText("交叉淡化时长")
        body.assertDoesNotExist()
        val next = ui.onNodeWithText("网络")
        val start = next.fetchSemanticsNode().positionInRoot.y
        val headerTop = header.fetchSemanticsNode().positionInRoot.y
        fun advance(ms: Long) {
            ui.mainClock.advanceTimeBy(ms)
            ui.waitForIdle()
        }
        try {
            ui.mainClock.autoAdvance = false
            header.performClick()
            advance(96)
            val partial = next.fetchSemanticsNode().positionInRoot.y
            val lower = body.fetchSemanticsNode()
            assertEquals(partial, lower.positionInRoot.y + lower.size.height, 1.5f)
            assertEquals(headerTop, header.fetchSemanticsNode().positionInRoot.y, 1.5f)
            ui.captureDeviceFrame("crossfade-opening", "settings21")
            advance(360)
            header.assertIsOn()
            val full = next.fetchSemanticsNode().positionInRoot.y
            assertTrue(partial > start && partial < full)
            header.performClick()
            advance(80)
            val shrinking = next.fetchSemanticsNode().positionInRoot.y
            assertTrue(shrinking > start && shrinking < full)
            header.performClick()
            advance(800)
            assertEquals(full, next.fetchSemanticsNode().positionInRoot.y, 1.5f)
            header.performClick()
            advance(256)
            header.assertIsOff()
            body.assertDoesNotExist()
            assertEquals(start, next.fetchSemanticsNode().positionInRoot.y, 1.5f)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun verticalSwipeDoesNotEditDurationAndAccessibilityCanSetIt() {
        var duration by mutableFloatStateOf(6f)
        var writes = 0
        render(true) {
            Column(
                Modifier.width(324.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Spacer(Modifier.height(100.dp))
                Text("交叉淡化时长", color = LocalCirrusColors.current.textPrimary)
                CompactSlider(duration, { duration = it }, { writes++ }, 3f..12f, Modifier.fillMaxWidth())
                Spacer(Modifier.height(1100.dp))
            }
        }
        val slider = ui.onNodeWithContentDescription("交叉淡化时长")
        val first = slider.fetchSemanticsNode().boundsInRoot.top
        slider.performTouchInput {
            swipe(center, center - Offset(0f, 110.dp.toPx()), 500)
        }
        ui.waitForIdle()
        assertEquals(0, writes)
        assertEquals(6f, duration, .01f)
        assertTrue(slider.fetchSemanticsNode().boundsInRoot.top < first)
        slider.performScrollTo()
        slider.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(8f)) }
        assertEquals(8f, duration, .01f)
        assertEquals(1, writes)
        slider.performTouchInput {
            down(center)
            moveBy(Offset(60.dp.toPx(), 0f), 120)
        }
        frame("slider-drag")
        slider.performTouchInput { up() }
        ui.waitForIdle()
        assertTrue(duration > 8f)
        assertEquals(2, writes)
    }

    @Test fun dialogButtonsShowBothLabelsAtDoubleTextSize() {
        var width by mutableStateOf(256.dp)
        render(fontScale = 2f) {
            Box(Modifier.width(width)) {
                DialogActions("刷新二维码", {}, {}, closeText = "关闭", accent = false, glyph = Glyphs.ArrowSync)
            }
        }
        val refresh = ui.onNodeWithText("刷新二维码", useUnmergedTree = true)
        val close = ui.onNodeWithText("关闭", useUnmergedTree = true)
        fun verifyLabels() {
            for (node in listOf(refresh, close)) {
                val results = mutableListOf<TextLayoutResult>()
                node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
                assertFalse(results.single().isLineEllipsized(0))
            }
        }
        verifyLabels()
        assertEquals(
            refresh.fetchSemanticsNode().boundsInRoot.center.y,
            close.fetchSemanticsNode().boundsInRoot.center.y, 1.5f,
        )
        frame("commands-200")
        ui.runOnIdle { width = 204.dp }
        verifyLabels()
        assertTrue(refresh.fetchSemanticsNode().boundsInRoot.bottom < close.fetchSemanticsNode().boundsInRoot.top)
        frame("commands-stacked")
    }

    private fun SemanticsNodeInteraction.clickAction() =
        requireNotNull(fetchSemanticsNode().config[SemanticsActions.OnClick].action)

    @Test fun creatingAPlaylistClearsObsoleteErrorsAndOnlySubmitsOnce() {
        val requests = mutableListOf<Pair<String, Boolean>>()
        val result = CompletableDeferred<String?>()
        var showing by mutableStateOf(true)
        var cancelled = 0
        var created = 0
        val failure = "请更换歌单名称后重试"
        render {
            if (showing) NewPlaylistDialog(
                onCreate = { name, isPrivate ->
                    requests += name to isPrivate
                    if (requests.size <= 2) failure else result.await()
                },
                onDismiss = { cancelled++; showing = false },
                onCreated = { created++; showing = false },
            )
        }
        val field = ui.onNode(hasSetTextAction()).assertIsFocused()
        ui.onAllNodesWithContentDescription("歌单标题").assertCountEquals(1)
        ui.onNodeWithText("歌单标题").assertDoesNotExist()
        val submit = ui.onNodeWithText("创建")
        val cancel = ui.onNodeWithText("取消")
        val hasError = SemanticsMatcher.expectValue(SemanticsProperties.Error, failure)
        field.performTextReplacement("夜航")
        submit.performClick()
        field.assertIsFocused().assert(hasError)
        ui.onNodeWithText("设为私密歌单").performScrollTo().performClick()
        field.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        ui.onNodeWithText(failure).assertDoesNotExist()
        submit.performClick()
        field.assertIsFocused().assert(hasError)
        field.performTextReplacement("  晨光  ")
        ui.onNodeWithText(failure).assertDoesNotExist()

        // Two activations and a stale cancel can arrive in one frame, before
        // Compose has updated the disabled command semantics.
        val send = submit.clickAction()
        val dismiss = cancel.clickAction()
        ui.runOnIdle { send(); send(); dismiss() }
        ui.onNodeWithText("创建中…").assertIsNotEnabled()
        cancel.assertIsNotEnabled()
        ui.runOnIdle {
            assertEquals(listOf("夜航" to false, "夜航" to true, "晨光" to true), requests)
            result.complete(null)
        }
        ui.waitForIdle()
        assertFalse(showing)
        assertEquals(0, cancelled)
        assertEquals(1, created)
        ui.runOnIdle {
            assertFalse(TextInputState.focused)
            showing = true
        }
        field.assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        ui.runOnIdle {
            assertFalse(showing)
            assertFalse(TextInputState.focused)
            assertEquals(1, cancelled)
            assertEquals(1, created)
        }
    }

    @Test fun generatingOrClosingLoginNeverAcceptsARefresh() {
        var issue by mutableStateOf<String?>(null)
        var dismissed = 0
        var refreshed = 0
        var visible by mutableStateOf(true)
        render(contrast = true) {
            if (visible) LoginContentDialog(
                bitmap = null, stateText = "正在生成二维码…", statusCode = 0, error = issue,
                onRefresh = { refreshed++ }, onDismiss = { dismissed++; visible = false },
            )
        }
        ui.onNodeWithText("刷新二维码").assertIsNotEnabled()
        ui.runOnIdle { issue = "请稍后重试" }
        val dismiss = ui.onNodeWithText("关闭").clickAction()
        val retry = ui.onNodeWithText("重新获取").assertIsEnabled().clickAction()
        ui.runOnIdle { dismiss(); retry(); dismiss() }
        ui.waitForIdle()
        assertEquals(1, dismissed)
        assertEquals(0, refreshed)
    }

    @Test fun escapeClosesAccountDialogsWithoutReplacingCodeOrSigningOut() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        var login by mutableStateOf(true)
        var refreshes = 0
        render {
            if (login) {
                LoginContentDialog(
                    bitmap = null, stateText = "二维码已过期，请刷新", statusCode = 800, error = null,
                    onRefresh = { refreshes++ }, onDismiss = { login = false },
                )
            } else if (model.showLogoutConfirm) LogoutConfirmDialog(model)
        }
        val close = ui.onNodeWithText("关闭").assertIsDisplayed().assertIsFocused()
        frame("login-expired")
        close.performKeyInput { pressKey(Key.Escape) }
        ui.waitForIdle()
        assertFalse(login)
        assertEquals(0, refreshes)
        ui.runOnIdle { model.showLogoutConfirm = true }
        val cancel = ui.onNodeWithText("取消").assertIsDisplayed().assertIsFocused()
        ui.onNodeWithText("确认退出").assertIsNotFocused()
        frame("logout-safe-focus")
        cancel.performKeyInput { pressKey(Key.Escape) }
        ui.waitForIdle()
        assertFalse(model.showLogoutConfirm)
    }

    @Test fun pageKeysReachTheLastLineOfLoginErrorsWhileCommandsKeepFocus() {
        val issue = "请检查网络连接。\n".repeat(24) + "请重新获取二维码。"
        var visible by mutableStateOf(true)
        render(fontScale = 2f) {
            if (visible) LoginContentDialog(
                bitmap = null, stateText = "", statusCode = 0, error = issue,
                onRefresh = { fail("Scrolling must not refresh the code") },
                onDismiss = { visible = false },
            )
        }
        val close = ui.onNodeWithText("关闭").assertIsDisplayed().assertIsFocused()
        val retry = ui.onNodeWithText("重新获取").assertIsDisplayed()
        val buttons = listOf(close, retry)
        val fixed = buttons.map { it.fetchSemanticsNode().boundsInRoot }
        val message = ui.onNodeWithText(issue)
        fun bottom(): Float = message.fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }
        val start = bottom()
        assertTrue(start > fixed.first().top)
        close.performKeyInput { pressKey(Key.PageDown) }
        assertTrue(bottom() < start)
        close.performKeyInput { pressKey(Key.PageUp) }
        assertEquals(start, bottom(), 1f)
        close.performKeyInput { pressKey(Key.Tab) }
        retry.assertIsFocused()
        for (page in 1..24) {
            if (bottom() <= message.fetchSemanticsNode().boundsInRoot.bottom + 1f) break
            retry.performKeyInput { pressKey(Key.PageDown) }
        }
        assertEquals(bottom(), message.fetchSemanticsNode().boundsInRoot.bottom, 1f)
        assertEquals(fixed, buttons.map { it.fetchSemanticsNode().boundsInRoot })
        retry.assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        ui.runOnIdle { assertFalse(visible) }
    }

    @Test fun loginErrorWrapsOutsideTheCodeAndKeyboardCyclesThroughTheCommands() {
        val issue = "暂时无法连接服务器，请检查网络连接后重新获取二维码。"
        var visible by mutableStateOf(true)
        var refreshes = 0
        render(fontScale = 2f) {
            if (visible) LoginContentDialog(
                bitmap = null, stateText = "正在生成二维码…", statusCode = 0, error = issue,
                onRefresh = { refreshes++ }, onDismiss = { visible = false },
            )
        }
        val close = ui.onNodeWithText("关闭").assertIsDisplayed().assertIsFocused()
        val retry = ui.onNodeWithText("重新获取").assertIsDisplayed()
        val actions = close.fetchSemanticsNode().boundsInRoot
        val layouts = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(issue).performScrollTo().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        val promptResults = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText("扫码登录", substring = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(promptResults) }
        val prompt = promptResults.single()
        val promptText = prompt.layoutInput.text.text
        assertEquals("使用网易云音乐 App 扫码登录", promptText.replace('\n', ' '))
        assertTrue(prompt.getLineEnd(0) >= "使用网易云音乐".length)
        val last = prompt.lineCount - 1
        assertTrue(prompt.getLineEnd(last, visibleEnd = true) - prompt.getLineStart(last) > 1)
        assertEquals(2f, layout.layoutInput.density.fontScale, .001f)
        assertFalse(layout.hasVisualOverflow)
        assertTrue(layout.lineCount > 1)
        assertEquals(actions, close.fetchSemanticsNode().boundsInRoot)
        ui.onNodeWithText("扫一扫", substring = true).assertDoesNotExist()
        close.performKeyInput { pressKey(Key.Tab) }
        retry.assertIsFocused()
        frame("login-error-200")
        retry.performKeyInput { pressKey(Key.Enter) }
        ui.runOnIdle { assertEquals(1, refreshes) }
        retry.performKeyInput { keyDown(Key.ShiftLeft); pressKey(Key.Tab); keyUp(Key.ShiftLeft) }
        close.assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        ui.runOnIdle { assertFalse(visible) }
    }

    @Test fun settingsInfoUsesTheContentDialogCommandArea() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        render { SettingsScreen(model) }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        val link = ui.onNode(hasText("关于此选项") and hasClickAction()).performScrollTo()
        link.performSemanticsAction(SemanticsActions.RequestFocus) { assertTrue(it()) }
        link.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        ui.onNodeWithText("切歌会保留原来的播放或暂停状态", substring = true).assertExists()
        ui.onNodeWithText("回到本曲开头", substring = true).assertDoesNotExist()
        val accept = ui.onNodeWithText("确定").assertIsDisplayed()
        frame("option-dialog")
        accept.assertIsFocused().performKeyInput { pressKey(Key.Escape) }
        ui.waitForIdle()
        ui.onNodeWithText("确定").assertDoesNotExist()
        link.assertIsFocused()
    }

    @Test fun duplicateShortcutNamesTheConflictingCommandAndEscapeRestoresTheDraft() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val saved = KeyboardShortcuts.current()
        var visible by mutableStateOf(true)
        render(true) {
            if (visible) KeyboardShortcutsDialog(model) { visible = false }
        }
        ui.onNodeWithText("恢复默认").performScrollTo().performClick()
        val record = ui.onNodeWithContentDescription("录制播放 / 暂停")
        record.performScrollTo().performClick()
        record.performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.DirectionLeft); keyUp(Key.CtrlLeft) }
        record.assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Ctrl + Left 与“上一曲”重复"))
        record.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        ui.onNodeWithText("与“上一曲”重复", substring = true, useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("保存").assertIsNotEnabled()
        frame("shortcut-conflict")
        record.performKeyInput { pressKey(Key.Escape) }
        ui.onNodeWithText("保存").assertIsEnabled()
        record.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        ui.onNodeWithText("重复", substring = true, useUnmergedTree = true).assertDoesNotExist()
        record.performClick().performKeyInput { pressKey(Key.Tab) }
        ui.onNodeWithContentDescription("清除播放 / 暂停").assertIsFocused()
            .performKeyInput { pressKey(Key.Escape) }
        ui.runOnIdle {
            assertFalse(visible)
            assertEquals(saved, KeyboardShortcuts.current())
        }
    }

    @Test fun shortcutEditorKeepsCommandsVisibleAndDiscardsCancelledDraft() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val saved = KeyboardShortcuts.current()
        var visible by mutableStateOf(true)
        render(true) {
            if (visible) KeyboardShortcutsDialog(model) { visible = false }
        }
        val cancel = ui.onNodeWithText("取消").assertIsDisplayed()
        val save = ui.onNodeWithText("保存").assertIsDisplayed()
        val actions = save.fetchSemanticsNode().boundsInRoot
        val other = cancel.fetchSemanticsNode().boundsInRoot
        assertEquals(actions.width, other.width, 1.5f)
        frame("shortcuts")
        val record = ui.onNodeWithContentDescription("录制播放 / 暂停")
        record.performScrollTo().performClick()
        record.performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.K); keyUp(Key.CtrlLeft) }
        record.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "正在录制，Ctrl + K"))
        ui.onNodeWithText("K", useUnmergedTree = true).assertIsDisplayed()
        frame("shortcut-edit")
        record.performKeyInput { pressKey(Key.Escape) }
        ui.onNodeWithText("K", useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithContentDescription("清除减小音量").performScrollTo().performClick()
        save.assertIsNotEnabled()
        assertEquals(actions, save.fetchSemanticsNode().boundsInRoot)
        frame("shortcut-warning")
        cancel.performClick()
        ui.waitForIdle()
        assertFalse(KeyboardShortcuts.capturing)
        assertEquals(saved, KeyboardShortcuts.current())
    }
}
