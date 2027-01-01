package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.Route
import dev.cirrus.port.data.AlbumDetail
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistDetail
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.PlaylistDetail
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.UserProfile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalFoundationApi::class, ExperimentalTestApi::class)
class HeaderInteractionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val pane get() = ui.onNodeWithTag("pane")
    private val list get() = ui.onNode(hasScrollToIndexAction())
    private val plays = mutableListOf<Int>()
    private var menus = 0
    private var actions = 0
    private lateinit var state: LazyListState

    private fun render(width: Dp? = null, content: @Composable () -> Unit) {
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    BoxWithConstraints(
                        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                        contentAlignment = Alignment.Center,
                    ) {
                        val w = minOf(width ?: maxWidth, maxWidth)
                        val layout = adaptiveLayoutFor(w, maxHeight)
                        CompositionLocalProvider(
                            LocalAdaptiveLayout provides layout, LocalCompactLayout provides layout.isCompact,
                        ) {
                            Box(Modifier.width(w).fillMaxHeight().testTag("pane")) { content() }
                        }
                    }
                }
            }
        }
        ui.mainClock.advanceTimeBy(550)
        ui.waitForIdle()
    }

    private fun collection() = render {
        state = rememberLazyListState()
        CollectionPage("曲库", list = state, actions = {
            FluentButton("操作", { actions++ })
        }) { scroll, top ->
            MotionColumn(Modifier.fillMaxSize(), state = scroll, contentPadding = PaddingValues(top = top)) {
                items(100) { index ->
                    Box(Modifier.fillMaxWidth().height(56.dp)
                        .contextMenuInput({ menus++ })
                        .combinedClickable(onClick = { plays += index }, onLongClick = { menus++ }))
                }
            }
        }
    }

    private fun fold() {
        list.performScrollToIndex(15)
        ui.mainClock.advanceTimeBy(550)
        ui.waitForIdle()
    }

    @Test fun collectionProtectsTheVisibleBarButLeavesTheGutterAndRowsLive() {
        collection()
        fold()
        pane.performTouchInput {
            val point = Offset(center.x, 54.dp.toPx())
            click(point)
            longClick(point)
        }
        pane.performMouseInput {
            val point = Offset(center.x, 54.dp.toPx())
            click(point)
            rightClick(point)
        }
        ui.runOnIdle {
            assertTrue("Unexpected row taps $plays", plays.isEmpty())
            assertEquals("Unexpected row context menu", 0, menus)
        }
        ui.onNodeWithText("操作").performTouchInput { click(center) }
        ui.runOnIdle { assertEquals(1, actions) }
        pane.performTouchInput {
            click(Offset(3.dp.toPx(), 54.dp.toPx()))
            click(Offset(center.x, 148.dp.toPx()))
        }
        ui.runOnIdle { assertEquals(2, plays.size) }
    }

    @Test fun aVerticalDragBeginningOnTheTitleStillMovesTheList() {
        collection()
        fold()
        val from = ui.runOnIdle { state.firstVisibleItemIndex }
        pane.performTouchInput {
            swipe(Offset(center.x, 54.dp.toPx()), Offset(center.x, 225.dp.toPx()), 420L)
        }
        ui.runOnIdle {
            assertTrue(state.firstVisibleItemIndex < from)
            assertTrue(plays.isEmpty())
        }
    }

    @Test fun movingHeaderTracksItsVisiblePositionInBothDirections() {
        collection()
        ui.mainClock.autoAdvance = false
        try {
            fun tapTitle(index: Int, delta: Long): Float {
                ui.runOnIdle { state.requestScrollToItem(index) }
                ui.mainClock.advanceTimeBy(delta)
                ui.waitForIdle()
                val title = ui.onNodeWithText("曲库")
                val y = title.fetchSemanticsNode().boundsInRoot.center.y -
                    pane.fetchSemanticsNode().boundsInRoot.top
                pane.performTouchInput { click(Offset(center.x, y)) }
                ui.runOnIdle { assertTrue("Leaked tap at y=$y to $plays", plays.isEmpty()) }
                return y
            }
            val resting = with(ui.density) { 54.dp.toPx() }
            val entering = tapTitle(14, 165)
            assertTrue("Folding title y=$entering", entering > 0f && entering < resting)
            ui.mainClock.advanceTimeBy(500)
            val leaving = tapTitle(0, 65)
            assertTrue("Returning title y=$leaving", leaving > resting)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun theMouseWheelOverTheHeaderStillScrolls() {
        collection()
        fold()
        val from = ui.runOnIdle { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
        pane.performMouseInput {
            enter(Offset(center.x, 54.dp.toPx()))
            scroll(3f)
            exit()
        }
        ui.waitForIdle()
        ui.runOnIdle {
            assertNotEquals(from, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
            assertTrue(plays.isEmpty())
        }
    }

    @Test fun artistSharedActionStaysClickableAndTheFoldedAvatarShieldsTheTracks() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        // An invalid media ID makes a Play All tap observable without starting playback.
        val entry = ArtistDetail(
            artist = ArtistRef(111, "Studio", description = "简介"),
            tracks = List(20) { Track(0L, "Track $it") },
            albums = List(12) { AlbumRef(10L + it, "Record $it", type = if (it % 2 == 0) "专辑" else "EP") },
        )
        render { ArtistDetailContent(model, entry) }
        val before = ui.runOnIdle { model.toastSerial }
        ui.onNodeWithText("播放全部").performTouchInput { click(center) }
        ui.runOnIdle { assertEquals(before + 1, model.toastSerial) }
        ui.onNode(hasScrollToIndexAction() and !hasAnyAncestor(hasScrollToIndexAction()))
            .performScrollToIndex(1)
        ui.mainClock.advanceTimeBy(550)
        val avatar = ui.onNodeWithContentDescription("表演者头像").assertIsDisplayed()
        avatar.performTouchInput { click(center) }
        avatar.performMouseInput { rightClick(center) }
        ui.runOnIdle {
            assertEquals(before + 1, model.toastSerial)
            assertNull(model.trackMenu)
        }
        ui.onNodeWithContentDescription("表演者菜单").performTouchInput { click(center) }
        ui.onNodeWithText("复制链接").assertIsDisplayed()
    }

    @Test fun profileTitleDoesNotOpenTheCardUnderneath() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val user = UserProfile(480, "Studio", "")
        val entries = List(60) { PlaylistRef(90L + it, "List $it", creatorId = user.userId) }
        render { ProfileContent(model, ProfileData(user, entries)) }
        list.performScrollToIndex(6)
        ui.mainClock.advanceTimeBy(550)
        val path = ui.runOnIdle { model.backStack.toList() }
        ui.onNodeWithText(user.nickname).performTouchInput { click(center) }
        ui.runOnIdle { assertEquals(path, model.backStack.toList()) }
        ui.onNodeWithContentDescription("更多操作").performTouchInput { click(center) }
        ui.onNodeWithText("复制链接").assertIsDisplayed()
    }

    @Test fun albumTitleDoesNotPlayOrOpenSongActions() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val album = AlbumDetail(AlbumRef(21, "Record"), List(50) { Track(0, "Song $it") })
        render { AlbumDetailContent(model, album) }
        fold()
        val before = ui.runOnIdle { model.toastSerial }
        ui.onNodeWithText("Record").performTouchInput { click(center); longClick(center) }
        ui.runOnIdle {
            assertEquals(before, model.toastSerial)
            assertNull(model.trackMenu)
        }
    }

    private fun checkPlaylist(width: Dp?) {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val data = PlaylistDetail(
            PlaylistRef(91, "春日", creatorName = "Creator", creatorId = 77),
            List(80) { Track(100L + it, "Track $it", durationMs = 1000L) },
        )
        render(width) {
            PlaylistDetailContent(model, data) { _, i, _ -> plays += i }
        }
        fold()
        val search = ui.onNodeWithContentDescription("在歌单内搜索")
        fun onCover(): Offset {
            val bar = search.fetchSemanticsNode().boundsInRoot
            val title = ui.onNodeWithText("春日").fetchSemanticsNode().boundsInRoot
            return Offset(title.left - with(ui.density) { 26.dp.toPx() }, bar.center.y) -
                pane.fetchSemanticsNode().boundsInRoot.topLeft
        }
        val cover = onCover()
        pane.performTouchInput { click(cover) }
        pane.performMouseInput { click(cover) }
        pane.performTouchInput { longClick(cover) }
        ui.runOnIdle {
            assertTrue("Tapping the compact artwork played $plays", plays.isEmpty())
            assertNull(model.trackMenu)
        }
        search.performTouchInput { click(center) }
        ui.onNode(hasSetTextAction()).assertIsFocused()
        ui.onNodeWithContentDescription("关闭歌单搜索").performClick()
        ui.onNodeWithText("Creator").performTouchInput { click(center) }
        ui.runOnIdle {
            assertEquals(Route.User(77), model.backStack.last())
            model.back()
        }
    }

    @Test fun playlistArtworkDoesNotPlayTheTrackBehindIt() = checkPlaylist(null)
    @Test fun narrowPlaylistArtworkDoesNotOpenTheRowMenu() = checkPlaylist(320.dp)
}
