package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Local art and inert callbacks. No media, login or external intents. */
@OptIn(ExperimentalTestApi::class)
class FluentControlReviewTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val art = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art
    private val artists = listOf(ArtistRef(11, "Sky"), ArtistRef(12, "Cloud"))
    private val track = Track(8818, "Daylight", artists, AlbumRef(45, "Morning"), art, 196000)

    private fun frame(name: String) {
        ui.mainClock.advanceTimeBy(384L)
        ui.captureDeviceFrame(name, "fluent")
    }

    private fun smallMenu(sample: Track = track) {
        val model = ui.runOnIdle { vm }
        ui.runOnIdle {
            model.openTrackMenu(sample, Rect(40f, 110f, 80f, 146f), true)
            ui.activity.setContent {
                CirrusTheme(darkTheme = true) {
                    MicaBackground {
                        Box(Modifier.width(304.dp).fillMaxHeight()) {
                            model.trackMenu?.let { TrackContextMenu(model, it) }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
    }

    @Test fun narrowSubmenuCanBackOutAndReopenWithoutDismissingTheParent() {
        smallMenu()
        ui.onNodeWithText("表演者").performClick()
        ui.onNodeWithText("返回").assertIsDisplayed()
        ui.onNodeWithText("Cloud").assertIsDisplayed()
        frame("submenu-inline")
        ui.onNodeWithText("返回").performClick()
        ui.onNodeWithText("Cloud").assertDoesNotExist()
        ui.onNodeWithText("表演者").assertIsDisplayed().performClick()
        ui.onNodeWithText("Cloud").performClick()
        ui.runOnIdle {
            assertEquals(Route.Artist(12, artists.last()), vm.backStack.last())
            assertNull(vm.trackMenu)
            vm.back()
        }
    }

    @Test fun keyboardTraversesOnlyTheActiveFlyout() {
        smallMenu()
        fun press(key: Key) {
            ui.onRoot().performKeyInput { pressKey(key) }
            ui.waitForIdle()
        }
        press(Key.MoveHome)
        press(Key.DirectionRight)
        ui.onNodeWithText("返回").assertIsDisplayed()
        press(Key.MoveEnd)
        frame("submenu-keyboard")
        press(Key.Escape)
        ui.onNodeWithText("Cloud").assertDoesNotExist()
        ui.onNodeWithText("表演者").assertIsDisplayed()
        press(Key.Escape)
        ui.runOnIdle { assertNull(vm.trackMenu) }
    }

    @Test fun closingSubmenuIgnoresTouchesAndASecondBackDuringItsExit() {
        smallMenu()
        val model = ui.runOnIdle { vm }
        val initial = model.backStack.toList()
        ui.onNodeWithText("表演者").performClick()
        ui.onNodeWithText("Cloud").assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.mainClock.advanceTimeBy(32L)
            ui.onNodeWithText("Cloud").performClick()
            ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
            ui.mainClock.advanceTimeBy(304L)
            ui.runOnIdle {
                assertEquals(initial, model.backStack.toList())
                assertNotNull(model.trackMenu)
            }
            ui.onNodeWithText("Cloud").assertDoesNotExist()
            ui.onNodeWithText("表演者").assertIsDisplayed()
        } finally {
            ui.mainClock.autoAdvance = true
            ui.runOnIdle { model.closeTrackMenu() }
        }
    }

    @Test fun firstArrowAfterTouchOpensTheFirstEnabledChoice() {
        smallMenu()
        ui.onNodeWithText("表演者").performTouchInput { click(center) }
        ui.onNodeWithText("Sky").assertIsDisplayed()
        ui.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        ui.onNodeWithText("Sky").assertIsFocused()
        ui.onRoot().performKeyInput { pressKey(Key.Enter) }
        ui.runOnIdle {
            assertEquals(Route.Artist(11, artists.first()), vm.backStack.last())
            assertNull(vm.trackMenu)
            vm.back()
        }
    }

    @Test fun keyboardEntersFirstEnabledArtistAndRestoresParentAfterLeft() {
        smallMenu(track.copy(artists = listOf(ArtistRef(0, "Unknown"), artists.last())))
        fun press(key: Key) {
            ui.onRoot().performKeyInput { pressKey(key) }
            ui.waitForIdle()
        }
        press(Key.MoveHome)
        press(Key.DirectionRight)
        ui.onNodeWithText("Unknown").assertIsNotEnabled()
        press(Key.DirectionLeft)
        ui.onNodeWithText("Cloud").assertDoesNotExist()
        press(Key.DirectionRight)
        ui.onNodeWithText("Cloud").assertIsDisplayed()
        press(Key.Enter)
        ui.runOnIdle {
            assertEquals(Route.Artist(12, artists.last()), vm.backStack.last())
            assertNull(vm.trackMenu)
            vm.back()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun spaceCommitsOnceAndCancelsWhenFocusMoves() {
        val first = FocusRequester()
        val second = FocusRequester()
        var primaryClicks = 0
        var secondaryClicks = 0
        var enabled by mutableStateOf(true)
        lateinit var mode: InputModeManager
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    mode = LocalInputModeManager.current
                    MicaBackground {
                        Row(
                            Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        ) {
                            FluentButton("第一个", { primaryClicks++ }, Modifier.focusRequester(first),
                                primary = true, enabled = enabled)
                            FluentButton("第二个", { secondaryClicks++ }, Modifier.focusRequester(second))
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.runOnIdle { mode.requestInputMode(InputMode.Keyboard) }
        ui.runOnIdle { first.requestFocus() }
        ui.onNodeWithText("第一个").assertIsFocused()
        ui.onRoot().performKeyInput { pressKey(Key.Spacebar, pressDurationMillis = 920) }
        ui.runOnIdle { assertEquals(1, primaryClicks) }
        frame("button-keyboard")
        ui.onRoot().performKeyInput { keyDown(Key.Spacebar) }
        ui.runOnIdle { second.requestFocus() }
        ui.onRoot().performKeyInput { keyUp(Key.Spacebar) }
        ui.runOnIdle {
            assertEquals(1, primaryClicks)
            assertEquals(0, secondaryClicks)
        }
        ui.onRoot().performKeyInput { pressKey(Key.Spacebar) }
        ui.runOnIdle {
            assertEquals(1, secondaryClicks)
            enabled = false
        }
        ui.onNodeWithText("第一个").assertIsNotEnabled()
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun initialFocusAndPointerInputHideTheCueUntilTheNextNavigationKey() {
        val request = FocusRequester()
        lateinit var mode: InputModeManager
        lateinit var shell: FluentInputState
        lateinit var child: FluentInputState
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = false) {
                    mode = LocalInputModeManager.current
                    shell = LocalFluentInput.current
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        val source = remember { MutableInteractionSource() }
                        Box(
                            Modifier.testTag("range").size(120.dp, 48.dp).background(Color.White)
                                .focusRequester(request).fluentFocusRing(source, RectangleShape)
                                .onPreviewKeyEvent { it.key == Key.DirectionRight }
                                .focusable(interactionSource = source),
                        )
                        CirrusTheme(darkTheme = true) {
                            child = LocalFluentInput.current
                            FluentButton("另一个", {}, Modifier.testTag("other"))
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.runOnIdle {
            assertSame(shell, child)
            mode.requestInputMode(InputMode.Keyboard)
        }
        ui.runOnIdle { request.requestFocus() }
        val target = ui.onNodeWithTag("range").assertIsFocused()
        fun cue(visible: Boolean) {
            ui.runOnIdle { assertEquals(visible, shell.keyboardActive) }
            val image = target.captureToImage().toPixelMap()
            val edge = image[(image.width / 2), with(ui.density) { 1.dp.roundToPx() }]
            assertEquals("Dark focus band on white at the top edge", visible, edge.red < .5f)
        }
        fun navigate() {
            target.performKeyInput { pressKey(Key.DirectionRight) }
            cue(true)
        }
        cue(false)
        ui.onRoot().performKeyInput { keyDown(Key.Tab) }
        ui.runOnIdle { assertTrue(shell.keyboardActive) }
        ui.onNodeWithTag("other").performMouseInput { enter(center) }
        ui.onRoot().performKeyInput { keyUp(Key.Tab) }
        ui.runOnIdle {
            assertFalse("A late Tab release cannot restore a pointer-cleared cue", shell.keyboardActive)
            request.requestFocus()
        }
        ui.onNodeWithTag("other").performMouseInput { exit() }
        navigate()
        ui.onNodeWithTag("other").performMouseInput { enter(center) }
        cue(false)
        ui.onNodeWithTag("other").performMouseInput { exit() }
        navigate()
        target.performTouchInput { down(center); moveTo(Offset(width * .75f, center.y)) }
        cue(false)
        target.performTouchInput { up() }
        ui.runOnIdle { request.requestFocus() }
        navigate()
    }

    @Test fun shareFlyoutCanGrowWithTheFontAndDismissWithoutAnAction() {
        val model = ui.runOnIdle { vm }
        var open by mutableStateOf(true)
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = false) {
                    val base = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(base.density, 2f)) {
                        MicaBackground {
                            Box(Modifier.size(32.dp).align(Alignment.Center)) {
                                ShareLinkMenu(model, "about:blank", open, { open = false }, 200.dp)
                            }
                        }
                    }
                }
            }
        }
        val command = ui.onNodeWithText("在浏览器中打开", useUnmergedTree = true).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        command.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val result = layouts.single()
        assertEquals(2f, result.layoutInput.density.fontScale, .01f)
        assertTrue(result.size.height > with(ui.density) { 30.dp.toPx() })
        assertFalse(result.hasVisualOverflow)
        frame("share-font-200")
        command.performKeyInput { pressKey(Key.Escape) }
        command.assertDoesNotExist()
        ui.runOnIdle { assertFalse(open) }
    }

    @Test fun largeFontRowsExpandAndRemainIndependentlyClickable() {
        var tapped = 0
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    val current = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides Density(current.density, 2f),
                        LocalCompactLayout provides true,
                    ) {
                        MicaBackground {
                            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
                                SectionHeader("热门歌曲")
                                repeat(2) { i ->
                                    TrackRow(track.copy(name = "歌曲 ${i + 1}"), {},
                                        { tapped = i + 1 }, modifier = Modifier.testTag("large$i"),
                                        index = 300 + i, showMoreButton = false)
                                }
                            }
                        }
                    }
                }
            }
        }
        frame("text-scale-200")
        val top = ui.onNodeWithTag("large0").fetchSemanticsNode().boundsInRoot
        val bottom = ui.onNodeWithTag("large1").fetchSemanticsNode().boundsInRoot
        assertTrue(top.height > with(ui.density) { 52.dp.toPx() })
        assertTrue(top.bottom <= bottom.top)
        // At 200% scale on a phone the geometric centre can be a clickable artist.
        // Tap the index cell to exercise the row command independently of its links.
        ui.onNodeWithTag("large1").performTouchInput { click(Offset(16.dp.toPx(), center.y)) }
        ui.runOnIdle { assertEquals(2, tapped) }
    }

    @Test fun hoverAndSecondaryClickDoNotPlayTracks() {
        var played = 0
        var anchor: Rect? = null
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    MicaBackground {
                        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                            TrackRow(
                                track, {}, { played++ },
                                modifier = Modifier.widthIn(max = 680.dp).testTag("track"),
                                onMore = { anchor = it }, showArtists = true, showMoreButton = false,
                            )
                        }
                    }
                }
            }
        }
        val row = ui.onNodeWithTag("track").assertIsDisplayed()
        val initial = row.fetchSemanticsNode().boundsInRoot
        row.performMouseInput { enter(Offset(24.dp.toPx(), center.y)) }
        frame("track-hover")
        assertEquals(initial, row.fetchSemanticsNode().boundsInRoot)
        row.performMouseInput { rightClick(Offset(24.dp.toPx(), center.y)) }
        ui.runOnIdle {
            assertNotNull(anchor)
            assertTrue(initial.contains(requireNotNull(anchor).center))
            assertEquals(0, played)
        }
    }

    @Test fun progressRingOnlyAnimatesWhenAllowedAndShortLoadsDoNotFlash() {
        var effects by mutableStateOf(false)
        var loading by mutableStateOf(false)
        ui.runOnIdle {
            ui.activity.setContent {
                CompositionLocalProvider(LocalAdvancedEffects provides effects) {
                    CirrusTheme(darkTheme = false) {
                        Column(
                            Modifier.fillMaxSize().background(Color.White),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            FluentProgressRing(Modifier.testTag("ring"))
                            Box(Modifier.height(84.dp).fillMaxWidth()) {
                                if (loading) LoadingView()
                            }
                        }
                    }
                }
            }
        }
        val indicator = SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
        )
        val ring = ui.onNodeWithTag("ring").assert(indicator).assertWidthIsEqualTo(32.dp)
        fun pixels(): BooleanArray {
            val image = ring.captureToImage().toPixelMap()
            return BooleanArray(image.width * image.height) {
                image[it % image.width, it / image.width].red < .5f
            }
        }
        ui.mainClock.autoAdvance = false
        try {
            val still = pixels()
            assertTrue(still.any { it })
            ui.runOnIdle { loading = true }
            ui.mainClock.advanceTimeBy(80L)
            ui.onNodeWithText("正在加载…").assertDoesNotExist()
            ui.runOnIdle { loading = false }
            ui.mainClock.advanceTimeBy(240L)
            ui.onAllNodes(indicator).assertCountEquals(1)
            assertArrayEquals(still, pixels())
            ui.runOnIdle { loading = true; effects = true }
            ui.mainClock.advanceTimeBy(288L)
            ui.onNodeWithText("正在加载…").assertIsDisplayed().assert(indicator)
            ui.onAllNodes(indicator).assertCountEquals(2)
            val first = pixels()
            frame("loading-rings")
            assertFalse(first.contentEquals(pixels()))
            ui.runOnIdle { effects = false }
            ui.mainClock.advanceTimeBy(320L)
            assertArrayEquals(still, pixels())
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun contrastThemesKeepMenuAndButtonForegroundsPaired() {
        var dark by mutableStateOf(false)
        ui.runOnIdle {
            ui.activity.setContent {
                CompositionLocalProvider(LocalHighTextContrast provides true, LocalAdvancedEffects provides false) {
                    CirrusTheme(darkTheme = dark) {
                        MicaBackground {
                            val c = LocalCirrusColors.current
                            val p = menuPalette()
                            assertEquals(c.flyout, menuAcrylicTint(p).fallbackColor)
                            assertEquals(c.textPrimary, p.text)
                            assertEquals(c.textDisabled, p.disabledText)
                            Column(
                                Modifier.width(272.dp).align(Alignment.Center),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SectionHeader("热门歌曲")
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FluentButton("播放全部", {}, primary = true)
                                    FluentButton("已关注", {}, leadingGlyph = Glyphs.Checkmark)
                                    FluentIconButton(Glyphs.MoreHorizontal, {}, description = "更多", chrome = true)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FluentButton("创建", {}, primary = true, enabled = false)
                                    FluentButton("取消", {}, enabled = false)
                                    FluentSwitch(true, {})
                                    FluentSwitch(false, {}, enabled = false)
                                }
                                MenuSurface(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        androidx.compose.material3.Text("共享", color = p.text)
                                        androidx.compose.material3.Text("复制链接", color = p.headerText)
                                        androidx.compose.material3.Text("在浏览器中打开", color = p.disabledText)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        frame("contrast-light")
        ui.runOnIdle { dark = true }
        frame("contrast-dark")
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun artworkFocusDoesNotCoverTheFirstLetterOrDescendersOfTheCaption() {
        val requester = FocusRequester()
        lateinit var mode: InputModeManager
        lateinit var input: FluentInputState
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = false) {
                    mode = LocalInputModeManager.current
                    input = LocalFluentInput.current
                    Box(Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
                        MediaCard("Night Study", "", art, {}, Modifier.width(144.dp).focusRequester(requester))
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.runOnIdle { mode.requestInputMode(InputMode.Keyboard) }
        ui.runOnIdle { requester.requestFocus() }
        fun caption(): BooleanArray {
            val text = ui.onNodeWithText("Night Study", useUnmergedTree = true)
            val image = text.captureToImage().toPixelMap()
            return BooleanArray(image.width * image.height) {
                image[it % image.width, it / image.width].red < .5f
            }
        }
        val before = caption()
        assertTrue(before.any { it })
        ui.onNodeWithText("Night Study").assertIsFocused().performKeyInput { pressKey(Key.MoveHome) }
        frame("album-keyboard")
        ui.runOnIdle { assertTrue("Keyboard navigation should be active", input.keyboardActive) }
        ui.onNodeWithText("Night Study").assertIsFocused()
        assertArrayEquals(before, caption())
        val cover = ui.onNodeWithContentDescription("Night Study", useUnmergedTree = true)
            .captureToImage().toPixelMap()
        val y = with(ui.density) { 1.dp.roundToPx() }
        assertTrue(cover[cover.width / 2, y].red < .2f)
    }

    @Test fun flatAndAccentButtonsUseDistinctDisabledHoverAndPressedStates() {
        var taps = 0
        var dark by mutableStateOf(false)
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = dark) {
                    MicaBackground {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(Modifier.width(272.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FluentButton("播放全部", { taps++ }, primary = true, leadingGlyph = Glyphs.Play)
                                    FluentButton("已关注", {}, leadingGlyph = Glyphs.Checkmark)
                                    FluentIconButton(Glyphs.MoreHorizontal, {}, buttonSize = 32.dp,
                                        description = "更多", chrome = true)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    FluentButton("创建", { taps++ }, primary = true, enabled = false)
                                    FluentButton("取消", {})
                                    FluentSwitch(checked = true, onCheckedChange = {})
                                    FluentSwitch(checked = false, onCheckedChange = {}, enabled = false)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MediaCard("Cloud Atlas", "Cirrus Studio", art, {}, Modifier.width(152.dp))
                                    MediaCard(
                                        "Sky Rider", "", art, {}, Modifier.width(112.dp),
                                        circular = true, circularInset = 4.dp,
                                        titleAlignment = androidx.compose.ui.text.style.TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        ui.onNodeWithText("创建").assertIsNotEnabled()
        val button = ui.onNodeWithText("播放全部")
        frame("buttons-light")
        button.performMouseInput { enter(center) }
        frame("buttons-hover")
        button.performMouseInput { press() }
        frame("buttons-pressed")
        button.performMouseInput { release(); exit() }
        ui.runOnIdle { assertEquals(1, taps); dark = true }
        ui.onNodeWithText("Cloud Atlas").performMouseInput { enter(center) }
        frame("buttons-dark")
        ui.onNodeWithText("Cloud Atlas").performMouseInput { exit() }
        val face = ui.onNodeWithContentDescription("Sky Rider", useUnmergedTree = true)
        val bounds = face.assertWidthIsEqualTo(104.dp).fetchSemanticsNode().boundsInRoot
        ui.onNodeWithText("Sky Rider").performMouseInput { enter(center) }
        frame("artist-card-hover")
        assertEquals(bounds, face.fetchSemanticsNode().boundsInRoot)
        ui.onNodeWithText("Sky Rider").performMouseInput { exit() }
    }
}
