package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.BannerItem
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.Track
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Local artwork and inert list commands exercise the real input, clipping and draw stack. */
@OptIn(ExperimentalTestApi::class)
class ScrollIndicatorTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val viewport get() = ui.onNodeWithTag("viewport")
    private lateinit var list: LazyListState
    private var taps = 0
    private fun frame(name: String) = ui.captureDeviceFrame(name, "indicators")
    private fun advance(ms: Long) {
        ui.mainClock.advanceTimeBy(ms)
        ui.waitForIdle()
    }

    private fun render(dark: Boolean = false, content: @Composable BoxScope.() -> Unit) {
        ui.runOnIdle {
            val window = ui.activity.window
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            ui.activity.setContent {
                CompositionLocalProvider(LocalHighTextContrast provides dark, LocalAdvancedEffects provides !dark) {
                    CirrusTheme(darkTheme = dark) {
                        list = rememberLazyListState()
                        Box(
                            Modifier.fillMaxSize().background(LocalCirrusColors.current.mica)
                                .windowInsetsPadding(WindowInsets.safeDrawing),
                            contentAlignment = Alignment.Center,
                            content = content,
                        )
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        advance(1000L)
    }

    @Composable
    private fun Tracks(count: Int = 100) {
        val cover = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art
        MotionColumn(
            modifier = Modifier.size(264.dp, 276.dp).background(Color.White).testTag("viewport"),
            state = list, contentPadding = PaddingValues(top = 16.dp, bottom = 92.dp),
        ) {
            items(count) { i ->
                TrackRow(
                    Track(i + 1L, "曲目 ${i + 1}", coverUrl = cover, durationMs = 141_000L),
                    onNavigate = {}, onClick = { taps++ },
                    showAlbum = false, showMoreButton = false, contentInset = 16.dp,
                )
            }
        }
    }

    private fun ink(atDp: Int): Int {
        val pixels = viewport.captureToImage().toPixelMap()
        val x = pixels.width - with(ui.density) { atDp.dp.roundToPx() }
        return (0 until pixels.height).count { pixels[x, it].red < .77f }
    }

    @Composable
    private fun BannerList(count: Int = 80) {
        MotionColumn(
            modifier = Modifier.size(268.dp, 320.dp).background(Color.White).testTag("viewport"),
            state = list,
            scrollAnchor = pageScrollAnchor(180.dp, 76.dp, 216.dp),
        ) {
            item("banner") { Spacer(Modifier.fillMaxWidth().height(216.dp)) }
            items(count) { i ->
                Box(Modifier.fillMaxWidth().height(48.dp).clickable { taps++ }) {
                    Text("曲目 ${i + 1}", Modifier.align(Alignment.CenterStart).padding(start = 12.dp))
                }
            }
        }
    }

    @Test fun discoveryWaitsForTheActualCarouselToLeaveEvenAfterTheTitleFolds() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val art = "android.resource://dev.cirrus.port.debug/" + R.drawable.menu_browse
        val sample = BrowseData(
            banners = listOf(BannerItem(9, art, targetType = 10, targetId = 54, title = "测试横幅")),
            playlists = List(8) { PlaylistRef(it.toLong() + 1, "歌单 ${it + 1}", art) },
            newTracks = List(8) { Track(it.toLong() + 21, "测试歌曲 ${it + 1}", coverUrl = art) },
            newAlbums = listOf(AlbumRef(52, "测试专辑", art)), charts = emptyList(), artists = emptyList(),
        )
        render {
            Box(Modifier.widthIn(max = 720.dp).heightIn(max = 560.dp).fillMaxSize().background(Color.White).testTag("viewport")) {
                CollectionPage("发现", list = list) { state, top -> BrowseContent(model, sample, state, top) }
            }
        }
        try {
            val title = with(ui.density) { PAGE_HEADER_HEIGHT.roundToPx() }
            fun atEdge() = viewport.performMouseInput { moveTo(Offset(width - 6.dp.toPx(), 134.dp.toPx())) }
            ui.runOnIdle { list.requestScrollToItem(0, title + 1) }
            advance(600)
            viewport.performMouseInput { enter(center) }
            atEdge()
            advance(700)
            frame("discover-banner")
            assertEquals(0, ink(6))
            ui.runOnIdle { list.requestScrollToItem(1, 0) }
            advance(200)
            viewport.performMouseInput { moveTo(center) }
            atEdge()
            advance(700)
            frame("discover-list")
            val heading = ui.onNodeWithText("精选歌单").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val header = ui.onNodeWithText("发现").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("first shelf is behind the compact header", heading.top > header.bottom)
            assertTrue("missing rail on the first shelf", ink(6) > 0)
            viewport.performMouseInput {
                press()
                moveTo(Offset(width - 6.dp.toPx(), height - 1f), 210)
                release()
            }
            advance(400)
            assertFalse("bottom must land on the final shelf", list.canScrollForward)
            frame("discover-end")
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun railWaitsForCollapseAndDragStopsAtTheFirstContentRow() {
        render { BannerList() }
        val px = with(ui.density) { 180.dp.roundToPx() }
        try {
            ui.runOnIdle { list.requestScrollToItem(0, px - 1) }
            advance(200)
            viewport.performMouseInput { enter(Offset(width - 5.dp.toPx(), 120.dp.toPx())) }
            advance(700)
            assertEquals(0, ink(3))
            frame("before-collapse")
            viewport.performMouseInput { moveTo(center); exit() }
            ui.runOnIdle { list.requestScrollToItem(0, px) }
            advance(100)
            viewport.performMouseInput { enter(Offset(width - 6.dp.toPx(), 121.dp.toPx())) }
            advance(750)
            assertTrue(ink(6) > 0)
            val image = viewport.captureToImage().toPixelMap()
            val x = image.width - with(ui.density) { 6.dp.roundToPx() }
            val top = with(ui.density) { 92.dp.roundToPx() }
            assertTrue("drag rail overlaps the compact header", (0 until top).none { image[x, it].red < .77f })
            frame("collapsed")
            viewport.performMouseInput {
                press()
                moveTo(Offset(width - 6.dp.toPx(), height - 1f), 160)
            }
            advance(280)
            assertFalse(list.canScrollForward)
            frame("anchor-end")
            viewport.performMouseInput {
                moveTo(Offset(width - 6.dp.toPx(), 24.dp.toPx()), 160)
                release()
            }
            advance(260)
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals("dragging to the top must keep the header folded", px, list.firstVisibleItemScrollOffset)
            assertEquals(0, taps)
            frame("anchor-return")
            viewport.performMouseInput { moveTo(center); exit() }
            ui.runOnIdle { list.requestScrollToItem(0, px - 1) }
            advance(64)
            assertEquals("hide immediately on expansion", 0, ink(3))
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun shortBannerOnlyPageDoesNotExposeOrCaptureAnEdgeControl() {
        render { BannerList(count = 3) }
        try {
            ui.runOnIdle { list.requestScrollToItem(3) }
            advance(120)
            assertTrue(list.canScrollBackward)
            assertFalse(list.canScrollForward)
            viewport.performMouseInput { enter(Offset(width - 6.dp.toPx(), 226.dp.toPx())) }
            advance(800)
            assertEquals(0, ink(3))
            viewport.performMouseInput { press(); release() }
            advance(100)
            assertEquals(1, taps)
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun touchAtTheEdgeStillPlaysAndScrollsAndTheThinIndicatorFades() {
        render { Tracks() }
        try {
            val initial = viewport.fetchSemanticsNode().boundsInRoot
            assertEquals(0, ink(3))
            viewport.performTouchInput { click(Offset(width - 5.dp.toPx(), 42.dp.toPx())) }
            advance(256)
            assertEquals(1, taps)
            viewport.performTouchInput {
                val x = width - 3.dp.toPx()
                down(Offset(x, height - 12.dp.toPx()))
                moveTo(Offset(x, 20.dp.toPx()), 280)
                moveTo(Offset(x, 20.dp.toPx()), 220)
            }
            advance(224)
            frame("vertical-touch")
            assertTrue(list.firstVisibleItemIndex > 0)
            assertTrue(ink(3) >= with(ui.density) { 24.dp.toPx() })
            assertEquals(0, ink(7))
            viewport.performTouchInput { up() }
            advance(2240)
            assertEquals(1, taps)
            assertEquals(0, ink(3))
            assertEquals(initial, viewport.fetchSemanticsNode().boundsInRoot)
            frame("vertical-rest")
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun mouseHoverExpandsTheThumbAndADragSeeksWithoutPlaying() {
        render { Tracks() }
        try {
            val initial = viewport.fetchSemanticsNode().boundsInRoot
            viewport.performMouseInput { enter(Offset(width - 6.dp.toPx(), 30.dp.toPx())) }
            advance(192)
            assertTrue(ink(3) > 0)
            assertEquals(0, ink(7))
            advance(592)
            frame("vertical-pointer")
            assertTrue(ink(7) > 0)
            viewport.performMouseInput {
                press()
                moveTo(Offset(width - 6.dp.toPx(), height * .60f), 140)
            }
            advance(160)
            assertTrue("Dragged to row ${list.firstVisibleItemIndex}", list.firstVisibleItemIndex in 45..75)
            frame("vertical-drag")
            viewport.performMouseInput {
                moveTo(Offset(width - 6.dp.toPx(), height - 1f), 140)
                release()
            }
            advance(320)
            assertFalse(list.canScrollForward)
            assertEquals(0, taps)
            assertEquals(initial, viewport.fetchSemanticsNode().boundsInRoot)
            // Follow a real pointer path. A synthetic hover-exit at an
            // unchanged in-bounds coordinate can be deferred by Android.
            viewport.performMouseInput { moveTo(center); exit() }
            advance(2560)
            frame("vertical-pointer-rest")
            assertEquals(0, ink(3))
            assertEquals(0, ink(7))
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun mouseCanLeaveTheWindowDirectlyFromADraggedThumb() {
        render { Tracks() }
        try {
            val window = ui.onRoot().fetchSemanticsNode().boundsInRoot
            val bounds = viewport.fetchSemanticsNode().boundsInRoot
            viewport.performMouseInput { enter(Offset(width - 6.dp.toPx(), 28.dp.toPx())) }
            advance(720L)
            viewport.performMouseInput {
                press()
                moveTo(Offset(width - 6.dp.toPx(), height * .38f), 128)
                release()
            }
            advance(144L)
            assertTrue(list.firstVisibleItemIndex > 0)
            assertTrue(ink(7) > 0)
            val first = list.firstVisibleItemIndex
            // Move only towards the trailing edge, never through content.
            // Crossing the root boundary sends the actual mouse exit event.
            viewport.performMouseInput {
                moveTo(Offset(window.right - bounds.left + 8.dp.toPx(), currentPosition.y), 48)
            }
            advance(2560L)
            frame("vertical-leave-window")
            assertEquals(first, list.firstVisibleItemIndex)
            assertEquals(0, taps)
            assertEquals(0, ink(3))
            assertEquals(0, ink(7))
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun arrowAndTrackCommandsScrollWithoutInvokingRowCommands() {
        render { Tracks() }
        try {
            viewport.performMouseInput { enter(Offset(width - 6.dp.toPx(), height - 6.dp.toPx())) }
            advance(736L)
            viewport.performMouseInput { press(); release() }
            advance(96L)
            assertEquals(with(ui.density) { 16.dp.roundToPx() }, list.firstVisibleItemScrollOffset)
            viewport.performMouseInput {
                moveTo(Offset(width - 6.dp.toPx(), height * .72f))
                press()
                release()
            }
            advance(112L)
            val page = list.firstVisibleItemIndex
            assertTrue("The track should advance almost one page", page >= 4)
            viewport.performMouseInput { moveTo(Offset(width - 6.dp.toPx(), 6.dp.toPx())); press() }
            advance(620L)
            viewport.performMouseInput { release(); moveTo(center); exit() }
            advance(96L)
            assertTrue("Holding the arrow should repeat", list.firstVisibleItemIndex <= page - 2)
            assertEquals(0, taps)
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun anOversizedFinalItemDoesNotJumpToItsStartWhileHoldingTheGrip() {
        render {
            MotionColumn(
                modifier = Modifier.size(264.dp, 276.dp).background(Color.White).testTag("viewport"),
                state = list, contentPadding = PaddingValues(top = 24.dp, bottom = 56.dp),
            ) {
                item { Spacer(Modifier.fillMaxWidth().height(820.dp)) }
            }
        }
        try {
            viewport.performMouseInput { enter(Offset(width - 6.dp.toPx(), 44.dp.toPx())) }
            advance(720L)
            viewport.performMouseInput {
                press()
                moveTo(Offset(width - 6.dp.toPx(), height - 1f), 120)
            }
            advance(160L)
            assertFalse(list.canScrollForward)
            val position = list.firstVisibleItemScrollOffset
            assertTrue(position > with(ui.density) { 600.dp.toPx() })
            viewport.performMouseInput { release(); moveTo(center); exit() }
            advance(176L)
            assertEquals(position, list.firstVisibleItemScrollOffset)
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun aShortListHasNoRailAndNeverStealsAnEdgeClick() {
        render { Tracks(count = 1) }
        try {
            viewport.performMouseInput { enter(Offset(width - 5.dp.toPx(), 42.dp.toPx())) }
            advance(752)
            assertFalse(list.canScrollForward)
            assertEquals(0, ink(5))
            viewport.performMouseInput { press(); release(); exit() }
            advance(288)
            assertEquals(1, taps)
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun aHighContrastRtlShelfDragsFromTheRightAndKeepsItsHitTargets() {
        render(dark = true) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MotionRow(
                    modifier = Modifier.size(264.dp, 108.dp).background(Color.Black).testTag("viewport"),
                    state = list, contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(48) { i ->
                        Box(
                            Modifier.width(72.dp).fillMaxHeight().clickable { taps++ }.padding(bottom = 16.dp)
                                .background(Color(0xFF15283A), CardShape),
                            contentAlignment = Alignment.Center,
                        ) { Text("${i + 1}", color = Color.White) }
                    }
                }
            }
        }
        try {
            viewport.performMouseInput { enter(Offset(width - 28.dp.toPx(), height - 6.dp.toPx())) }
            advance(560L)
            frame("horizontal-rtl")
            val bitmap = viewport.captureToImage().toPixelMap()
            val pos = with(ui.density) { 28.dp.roundToPx() }
            val y = bitmap.height - with(ui.density) { 6.dp.roundToPx() }
            assertTrue(bitmap[bitmap.width - pos, y].red > .85f)
            assertTrue(bitmap[pos, y].red < .15f)
            viewport.performMouseInput {
                press()
                moveTo(Offset(2f, height - 6.dp.toPx()), 200)
                release()
                exit()
            }
            advance(288L)
            assertFalse(list.canScrollForward)
            assertEquals(0, taps)
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun aFloatingPlayerExcludesOnlyTheOverlappingEndOfTheTrack() {
        render {
            val player = remember { PlayerTransition() }
            Box(Modifier.size(264.dp, 276.dp)) {
                CompositionLocalProvider(LocalScrollBarPlayer provides player) { Tracks() }
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 8.dp)
                        .fillMaxWidth().height(56.dp).onGloballyPositioned { player.bar = it.coverBounds() }
                        .background(Color(0xFFDAEDFF), CardShape),
                    contentAlignment = Alignment.Center,
                ) { Text("正在播放", color = Color.Black) }
            }
        }
        try {
            ui.runOnIdle { list.requestScrollToItem(99) }
            advance(240L)
            frame("above-player")
            val pixels = viewport.captureToImage().toPixelMap()
            val x = pixels.width - with(ui.density) { 3.dp.roundToPx() }
            val edge = pixels.height - with(ui.density) { 64.dp.roundToPx() }
            val last = (0 until pixels.height).lastOrNull { pixels[x, it].red < .77f }
            assertNotNull(last)
            assertTrue(last!! < edge)
            assertTrue(edge - last < with(ui.density) { 36.dp.toPx() })
        } finally { ui.mainClock.autoAdvance = true }
    }
}
