package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.TextInputState
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PlaylistSearchTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val model get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val art = "android.resource://dev.cirrus.port.debug/" + R.drawable.default_album_artwork
    private val playlist = PlaylistRef(404, "风的颜色", art, trackCount = 46, creatorName = "Cirrus Studio", specialType = 5)
    private val cloud = AlbumRef(8, "Cloud Atlas", art)
    private val sky = AlbumRef(9, "一场晴雨", art)
    private val nora = ArtistRef(11, "Nora")
    private val lin = ArtistRef(12, "林澈")
    private val tracks = listOf(
        Track(10, "薄雾", listOf(lin), sky, art, 142_000),
        Track(11, "Blue Hour", listOf(lin, nora), cloud, art, 160_000),
        Track(12, "夏夜", listOf(lin), sky, art, 174_000),
        Track(13, "Snowfall", listOf(nora), cloud, art, 180_000),
    ) + List(42) { Track(100L + it, "Studio $it", listOf(lin), sky, art, 192_000L) }
    private val detail = PlaylistDetail(playlist, tracks)
    private val open get() = ui.onNodeWithContentDescription("在歌单内搜索")
    private val close get() = ui.onNodeWithContentDescription("关闭歌单搜索")
    private val field get() = ui.onNode(hasSetTextAction())
    private val list get() = ui.onNode(hasScrollToIndexAction())
    private val play get() = ui.onNode(hasText("播放全部") or hasContentDescription("播放全部"))
    private var started: Triple<List<Track>, Int, PlaybackSource>? = null

    private fun render(
        width: Dp? = null,
        dark: Boolean = false,
        fontScale: Float = 1f,
        effects: Boolean = true,
        content: (@Composable () -> Unit)? = null,
    ) {
        val vm = ui.runOnIdle { model }
        ui.runOnUiThread {
            ui.activity.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                    LocalAdvancedEffects provides effects,
                ) {
                    CirrusTheme(darkTheme = dark) {
                        MicaBackground {
                            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                val pane = minOf(width ?: maxWidth, maxWidth)
                                val layout = adaptiveLayoutFor(pane, maxHeight)
                                CompositionLocalProvider(
                                    LocalCompactLayout provides layout.isCompact,
                                    LocalAdaptiveLayout provides layout,
                                ) {
                                    Box(Modifier.width(pane).fillMaxHeight().align(Alignment.Center)) {
                                        if (content != null) content() else {
                                            PlaylistDetailContent(vm, detail) { songs, i, source ->
                                                started = Triple(songs, i, source)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.mainClock.advanceTimeBy(700L)
    }

    // Moving the Compose clock finishes animations, not the search on
    // Dispatchers.Default. Wait for each result before inspecting its rows.
    private fun awaitResult(label: String) {
        val result = hasText(label, substring = true) and !hasSetTextAction()
        ui.waitUntil(5000) { ui.onAllNodes(result).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun shot(name: String) {
        ui.mainClock.advanceTimeBy(600)
        ui.waitForIdle()
        ui.captureDeviceFrame(name, "playlist-search")
    }

    @Test fun buttonSharesTheRowAndTheMagnifierMovesLeftAndBack() {
        render()
        val original = open.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val heart = ui.onNodeWithText("心动模式").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val more = ui.onNodeWithContentDescription("更多").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(heart.right < more.left && more.right < original.left)
        assertEquals(heart.center.y, original.center.y, 2f)
        assertEquals(more.size.width, original.size.width, 1f)
        shot("liked")
        ui.mainClock.autoAdvance = false
        try {
            open.performClick()
            ui.mainClock.advanceTimeBy(64)
            ui.waitForIdle()
            val middle = close.fetchSemanticsNode().boundsInRoot
            ui.mainClock.advanceTimeBy(700)
            ui.waitForIdle()
            val end = close.fetchSemanticsNode().boundsInRoot
            assertTrue("Expected leftward motion: $original -> $middle -> $end", middle.left < original.left && end.left < middle.left)
            field.assertIsFocused()
            ui.captureDeviceFrame("expanded", "playlist-search")
            field.performKeyInput { pressKey(Key.Escape) }
            ui.mainClock.advanceTimeBy(650)
            ui.waitForIdle()
            field.assertDoesNotExist()
            assertEquals(original.left, open.fetchSemanticsNode().boundsInRoot.left, 2f)
            assertFalse(TextInputState.focused)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun localSearchMatchesAllThreeFieldsAndUsesTheVisibleQueue() {
        val vm = ui.runOnIdle { model }
        val history = vm.prefs.getString("search_history", null)
        val route = vm.backStack.toList()
        render(dark = true)
        open.performClick()
        field.assertIsFocused().performTextReplacement("夏夜")
        awaitResult("匹配1首歌曲")
        shot("song")
        ui.onNodeWithText("薄雾", useUnmergedTree = true).assertDoesNotExist()
        ui.onNode(hasText("夏夜") and !hasSetTextAction(), useUnmergedTree = true).assertIsDisplayed()
        field.performTextReplacement("nOrA")
        awaitResult("匹配2首歌曲")
        shot("artist")
        ui.onNodeWithText("Blue Hour", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Snowfall", useUnmergedTree = true).assertIsDisplayed()
        field.performKeyInput { pressKey(Key.Enter) }
        field.assertIsFocused().assertTextEquals("nOrA")
        field.performTextReplacement("  cloud atlas  ")
        field.performImeAction()
        shot("album")
        field.assertIsFocused()
        ui.onNodeWithText("匹配2首歌曲", substring = true).assertIsDisplayed()
        assertNull(started)
        ui.onNodeWithText("Snowfall", useUnmergedTree = true).performTouchInput { click(center) }
        ui.runOnIdle {
            val (rows, start, source) = requireNotNull(started)
            assertEquals(listOf(11L, 13L), rows.map { it.id })
            assertEquals(1, start)
            assertEquals(SourceKind.Playlist, source.kind)
            assertEquals(playlist.id, source.id)
            assertEquals(history, vm.prefs.getString("search_history", null))
            assertEquals(route, vm.backStack.toList())
        }
        if (ui.onRoot().fetchSemanticsNode().size.width > with(ui.density) { 920.dp.toPx() }) {
            play.performClick()
            ui.runOnIdle { assertEquals(0, started?.second) }
            ui.onNodeWithText("心动模式").performClick()
            ui.runOnIdle {
                assertEquals(setOf(11L, 13L), started?.first?.map { it.id }?.toSet())
            }
        }
        field.performTextReplacement("no results here")
        awaitResult("没有匹配的歌曲")
        shot("empty")
        ui.onNodeWithText("没有匹配的歌曲").assertIsDisplayed()
        ui.onNodeWithText("清除筛选").performClick()
        ui.onNodeWithText("薄雾", useUnmergedTree = true).assertIsDisplayed()
        field.performTextReplacement("snow")
        ui.onNodeWithContentDescription("清除歌单搜索").performClick()
        field.assertIsFocused().assertTextEquals("")
        close.performClick()
        field.assertDoesNotExist()
        open.assertIsDisplayed()
    }

    @Test fun reusedFirstRowAlwaysPlaysTheLatestFilteredQueue() {
        render(effects = false)
        open.performClick()
        fun check(query: String, expected: List<Long>) {
            field.performTextReplacement(query)
            field.assertTextEquals(query)
            val summary = hasText("匹配${expected.size}首歌曲", substring = true)
            try {
                ui.waitUntil(5000) { ui.onAllNodes(summary).fetchSemanticsNodes().isNotEmpty() }
            } catch (error: ComposeTimeoutException) {
                ui.captureDeviceFrame("queue-timeout", "playlist-search")
                throw AssertionError("Results for $query did not settle. " + ui.onRoot().printToString(), error)
            }
            field.assertTextEquals(query)
            ui.onNodeWithText("Blue Hour", useUnmergedTree = true).performTouchInput { click(center) }
            ui.runOnIdle {
                val (rows, index, _) = requireNotNull(started)
                assertEquals(expected, rows.map { it.id })
                assertEquals(0, index)
                started = null
            }
        }
        check("Cloud", listOf(11L, 13L))
        check("Cloud Blue", listOf(11L))
        check("Cloud", listOf(11L, 13L))
        close.performClick()
    }

    @Test fun typingAfterScrollingResultsAlwaysReturnsToTheFirstMatch() {
        render(width = 284.dp)
        shot("phone-actions")
        open.performClick()
        field.performTextReplacement("Studio")
        list.performScrollToIndex(20)
        shot("filtered-deep")
        field.assertIsFocused().performTextReplacement("Studio 2")
        shot("filtered-refined")
        ui.onNode(hasText("Studio 2") and !hasSetTextAction(), useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("Studio 20", useUnmergedTree = true).assertIsDisplayed()
        close.performClick()
        shot("filtered-reset")
        ui.onNodeWithText("薄雾", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("心动模式").assertIsDisplayed()
        assertNull(started)
    }

    @Test fun quickEditsAndReopeningNeverLeaveAStaleResultFromALongPlaylist() {
        val vm = ui.runOnIdle { model }
        val long = detail.copy(tracks = List(10_000) { Track(1L + it, "Entry-$it", listOf(nora), cloud) })
        render {
            PlaylistDetailContent(vm, long) { songs, index, source -> started = Triple(songs, index, source) }
        }
        open.performClick()
        for (part in listOf("Entry", "Entry-1", "nora", " ", "Entry-2", "Atlas", "Entry-9999")) {
            field.performTextReplacement(part)
        }
        val last = hasText("Entry-9999") and !hasSetTextAction()
        ui.waitUntil(8000L) { ui.onAllNodes(last, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(last, useUnmergedTree = true).assertIsDisplayed()
        close.performClick()
        open.performClick()
        field.assertIsFocused().assertTextEquals("")
        ui.onNodeWithText("Entry-0", useUnmergedTree = true).assertIsDisplayed()
        assertNull(started)
    }

    @Test fun collapsingPlaylistScalesOneCoverAndKeepsTheControlsReachable() {
        render()
        val art = ui.onNodeWithContentDescription("我喜欢的音乐", useUnmergedTree = true)
        val initial = art.assertIsDisplayed().fetchSemanticsNode()
        // Read the image at its semantics modifier. On phones layoutInfo
        // includes the outer animated frame as well as the image.
        val side = initial.size.width
        val width = initial.boundsInRoot.width
        ui.mainClock.autoAdvance = false
        try {
            list.performScrollToIndex(15)
            ui.mainClock.advanceTimeBy(144)
            val moving = art.fetchSemanticsNode()
            val movingWidth = moving.boundsInRoot.width
            assertEquals(side, moving.size.width)
            ui.captureDeviceFrame("playlist-folding", "playlist-search")
            ui.mainClock.advanceTimeBy(480)
            val compact = art.assertIsDisplayed().fetchSemanticsNode()
            assertEquals(initial.id, compact.id)
            assertEquals(side, compact.size.width)
            assertTrue("The cover should shrink continuously", width > movingWidth && movingWidth > compact.boundsInRoot.width)
            val trigger = open.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(compact.boundsInRoot.center.y, trigger.center.y, 2f)
            assertTrue(compact.boundsInRoot.right < trigger.left)
            list.performScrollToIndex(0)
            ui.mainClock.advanceTimeBy(560)
            assertEquals(width, art.fetchSemanticsNode().boundsInRoot.width, 1f)
            assertNull(started)
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun foldedSearchRestoresTheScrolledPositionAndWorksWithoutAnimation() {
        render(width = 320.dp, effects = false)
        list.performScrollToIndex(24)
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 19f) }
        shot("folded")
        val previous = ui.onNodeWithText("Studio 23", useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        open.performTouchInput { click(center) }
        field.assertIsFocused().performTextReplacement("Blue")
        awaitResult("匹配1首歌曲")
        shot("folded-filter")
        ui.onNodeWithText("Blue Hour", useUnmergedTree = true).assertIsDisplayed()
            .performTouchInput { click(center) }
        ui.runOnIdle {
            val (rows, index, _) = requireNotNull(started)
            assertEquals(listOf(11L), rows.map { it.id })
            assertEquals(0, index)
            started = null
        }
        ui.onNodeWithContentDescription("清除歌单搜索").performClick()
        awaitResult("Studio 23")
        shot("folded-clear")
        val restored = ui.onNodeWithText("Studio 23", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(previous.top, restored.top, 2f)
        ui.onNodeWithText("Studio 23", useUnmergedTree = true).performTouchInput { click(center) }
        ui.runOnIdle {
            val (rows, index, _) = requireNotNull(started)
            assertSame(tracks, rows)
            assertEquals("Studio 23", rows[index].name)
        }
        field.performTextReplacement("Blue")
        field.performImeAction()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        shot("folded-closed")
        open.assertIsDisplayed()
        field.assertDoesNotExist()
        assertFalse(TextInputState.focused)
    }

    @Test fun singleCreditColumnsNavigateOnlyOnTheName() {
        val artist = ArtistRef(120, "Lin")
        val album = AlbumRef(121, "Day")
        val song = Track(122, "Song", listOf(artist), album)
        val destinations = mutableListOf<Route>()
        var plays = 0
        render {
            CompositionLocalProvider(LocalCompactLayout provides false) {
                TrackRow(song, destinations::add, { plays++ }, showCover = false, showArtists = true)
            }
        }
        val singer = ui.onNodeWithText("Lin", useUnmergedTree = true)
        val record = ui.onNodeWithText("Day", useUnmergedTree = true)
        singer.performTouchInput { click(center) }
        record.performTouchInput { click(center) }
        ui.runOnIdle {
            assertEquals(listOf(Route.Artist(120, artist), Route.Album(121, album)), destinations)
            assertEquals(0, plays)
        }
        val start = singer.fetchSemanticsNode().boundsInRoot
        val end = record.fetchSemanticsNode().boundsInRoot
        ui.onRoot().performTouchInput { click(Offset((start.right + end.left) / 2, start.center.y)) }
        ui.runOnIdle {
            assertEquals(1, plays)
            assertEquals(2, destinations.size)
        }
    }

    @Test fun longPressUsesTheRowPositionAfterScrolling() {
        val vm = ui.runOnIdle { model }
        render(width = 320.dp)
        list.performScrollToIndex(24)
        list.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 19f) }
        ui.mainClock.advanceTimeBy(650)
        val title = ui.onNodeWithText("Studio 23", useUnmergedTree = true).assertIsDisplayed()
        val center = title.fetchSemanticsNode().boundsInRoot.center
        title.performTouchInput { longClick() }
        ui.runOnIdle {
            val menu = requireNotNull(vm.trackMenu)
            assertEquals("Studio 23", menu.track.name)
            assertTrue("The menu anchor should contain the visible title", menu.anchor.contains(center))
            assertNull(started)
            vm.closeTrackMenu()
        }
    }

    @Test fun ordinaryPlaylistKeepsItsMoreMenuAndAlbumHeadersStayUnchanged() {
        val vm = ui.runOnIdle { model }
        render(width = 244.dp, fontScale = 1.4f) {
            PlaylistDetailContent(vm, detail.copy(playlist = playlist.copy(specialType = 0)))
        }
        val more = ui.onNodeWithContentDescription("更多").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(more.right < open.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left)
        open.performClick()
        field.performTextReplacement("Nora")
        shot("narrow-regular")
        field.assertIsFocused()
        close.performClick()
        render { AlbumDetailContent(vm, AlbumDetail(cloud, tracks)) }
        open.assertDoesNotExist()
        play.assertIsDisplayed()
    }
}
