package dev.cirrus.port.ui

import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.isTestArtwork
import dev.cirrus.port.withTestArtwork
import dev.cirrus.port.data.AlbumDetail
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistDetail
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.BannerItem
import dev.cirrus.port.data.HotSearch
import dev.cirrus.port.data.PlaylistDetail
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.UserProfile
import dev.cirrus.port.data.parseSearchSuggestions
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** These tests use local query results and do not need an account or media service. */
@OptIn(ExperimentalTestApi::class)
class ContentPagesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val art = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art

    private fun render(content: @Composable BoxScope.() -> Unit) {
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    MicaBackground {
                        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                            val adaptive = adaptiveLayoutFor(maxWidth, maxHeight)
                            CompositionLocalProvider(
                                LocalAdaptiveLayout provides adaptive,
                                LocalCompactLayout provides adaptive.isCompact,
                            ) { Box(Modifier.fillMaxSize(), content = content) }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
    }

    /** The first physical Tab must pass through ViewRootImpl so Android
     * leaves touch mode. Compose's node injector starts below that boundary,
     * which otherwise depends on whether the previous test used a mouse. */
    private fun startKeyboardNavigation() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
        ui.waitForIdle()
    }

    private fun frame(label: String) {
        ui.mainClock.advanceTimeBy(520)
        ui.captureDeviceFrame(label, "content-pages")
    }

    private fun SemanticsNodeInteraction.assertLastLineFits() {
        val layouts = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val text = layouts.single()
        val visibleHeight = fetchSemanticsNode().boundsInRoot.height
        val bottom = text.getLineBottom(text.lineCount - 1)
        assertTrue("Last line extends to $bottom px in a $visibleHeight px frame", bottom <= visibleHeight + 1.5f)
    }

    @Test fun suggestionEscapePreservesCaretAndEnterDefaultsToTypedText() {
        val model = ui.runOnIdle { vm }
        val previous = model.prefs.getString("search_history", null)
        val depth = model.backStack.size
        try {
            model.prefs.edit().remove("search_history").apply()
            render { SearchScreen(model, suggest = { emptyList() }) { listOf(HotSearch("Cloud Atlas"), HotSearch("Clouds"), HotSearch("Morning")) } }
            val field = ui.onNode(hasSetTextAction())
            field.performClick()
            ui.onNode(isPopup()).assertDoesNotExist()
            field.performTextReplacement("Clou")
            val suggestion = ui.onNode(hasText("Cloud Atlas") and hasAnyAncestor(isPopup()))
            suggestion.assertIsDisplayed()
            frame("search-suggestions")
            field.performKeyInput { pressKey(Key.Escape) }
            ui.waitForIdle()
            suggestion.assertDoesNotExist()
            field.assertIsFocused()
            assertEquals(depth, model.backStack.size)
            frame("search-focused")
            ui.onNodeWithContentDescription("清除搜索内容").performClick()
            field.assertIsFocused().performTextReplacement("Cl")
            field.performKeyInput { pressKey(Key.DirectionDown) }
            suggestion.assertIsSelected()
            frame("search-selected")
            field.performTextReplacement("Clo")
            suggestion.assertIsDisplayed().assertIsNotSelected()
            field.performKeyInput { pressKey(Key.Enter) }
            ui.runOnIdle {
                assertEquals(Route.SearchResults("Clo"), model.backStack.last())
                model.back()
            }
            field.performClick().performTextReplacement("Cloud A")
            suggestion.assertIsDisplayed()
            field.performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.Enter) }
            ui.runOnIdle {
                assertEquals(Route.SearchResults("Cloud Atlas"), model.backStack.last())
                assertFalse(model.accountMenuOpen)
            }
        } finally {
            ui.runOnUiThread {
                model.prefs.edit().putString("search_history", previous).apply()
                while (model.backStack.size > depth) model.back()
            }
        }
    }

    @Test fun remoteKeywordsIgnoreMissingOrNonTextFields() {
        val response = JSONObject("""{"result":{"allMatch":[{"keyword":" Blue "},{"keyword":"blue"},
            {"keyword":null},{"other":"ignored"},{"keyword":42},{"keyword":"  "},{"keyword":"晴空"}]}}""")
        assertEquals(listOf("Blue", "晴空"), parseSearchSuggestions(response))
        assertTrue(parseSearchSuggestions(JSONObject()).isEmpty())
    }

    @Test fun remoteSuggestionsDebounceRejectStalePrefixesAndSubmitOnlyTheChosenKeyword() {
        val model = ui.runOnIdle { vm }
        val history = model.prefs.getString("search_history", null)
        val depth = model.backStack.size
        val requested = mutableListOf<String>()
        val pending = CompletableDeferred<List<String>>()
        val field = ui.onNode(hasSetTextAction())
        fun row(label: String) = ui.onNode(hasText(label) and hasAnyAncestor(isPopup()))
        try {
            model.prefs.edit().remove("search_history").apply()
            render {
                SearchScreen(model, suggest = { keyword ->
                    requested += keyword
                    if (keyword == "ci") pending.await() else listOf("Cirrus Studio", "Cirrus Radio", "cirrus studio")
                }) { emptyList() }
            }
            field.performClick()
            ui.mainClock.autoAdvance = false
            field.performTextReplacement("c")
            ui.mainClock.advanceTimeBy(250)
            field.performTextReplacement("ci")
            ui.mainClock.advanceTimeBy(320)
            assertTrue(requested.isEmpty())
            ui.mainClock.advanceTimeBy(300)
            assertEquals(listOf("ci"), requested)
            field.performTextReplacement("cir")
            ui.mainClock.advanceTimeBy(900)
            pending.complete(listOf("Stale prefix"))
            ui.mainClock.advanceTimeBy(250)
            ui.mainClock.autoAdvance = true
            row("Stale prefix").assertDoesNotExist()
            row("Cirrus Radio").assertIsDisplayed()
            row("cirrus studio").assertDoesNotExist()
            field.performKeyInput { pressKey(Key.DirectionDown) }
            row("Cirrus Studio").assertIsSelected()
            field.assertTextEquals("Cirrus Studio")
            frame("search-online-keyboard")
            field.performKeyInput { pressKey(Key.Escape) }
            field.assertIsFocused().assertTextEquals("cir")
            assertEquals(listOf("ci", "cir"), requested)
            assertNull(model.prefs.getString("search_history", null))
            field.performKeyInput { pressKey(Key.DirectionDown) }
            frame("search-online-reopened")
            row("Cirrus Radio").performTouchInput { click() }
            ui.runOnIdle {
                assertEquals(Route.SearchResults("Cirrus Radio"), model.backStack.last())
                assertEquals("Cirrus Radio", model.prefs.getString("search_history", null))
            }
        } finally {
            ui.mainClock.autoAdvance = true
            pending.cancel()
            ui.runOnUiThread {
                model.prefs.edit().putString("search_history", history).apply()
                while (model.backStack.size > depth) model.back()
            }
        }
    }

    @Test fun emptyAndFailedSuggestionsKeepTheEditorUsable() {
        val model = ui.runOnIdle { vm }
        render {
            SearchScreen(model, suggest = { if (it == "Cloud") throw java.io.IOException() else emptyList() }) {
                listOf(HotSearch("Cloud Atlas"))
            }
        }
        val field = ui.onNode(hasSetTextAction())
        field.performClick().performTextReplacement("Cloud")
        frame("search-no-network")
        ui.onNode(hasText("Cloud Atlas") and hasAnyAncestor(isPopup())).assertIsDisplayed()
        field.performTextReplacement("zz-empty-probe")
        ui.mainClock.advanceTimeBy(950)
        ui.onNodeWithText("暂无搜索建议").assertIsDisplayed()
        ui.onNodeWithContentDescription("清除搜索内容").performClick()
        ui.onNodeWithText("暂无搜索建议").assertDoesNotExist()
        field.assertIsFocused()
    }

    @Test fun libraryLoadingShowsOneProgressBarAndLeavesBothTabsUsable() {
        val model = ui.runOnIdle { vm }
        var state by mutableStateOf<LoadState<LibraryData>>(LoadState.Loading)
        render {
            CompositionLocalProvider(LocalAdvancedEffects provides false) {
                LibraryContent(model, state) {}
            }
        }
        ui.mainClock.advanceTimeBy(400)
        val indicator = SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo.Indeterminate,
        )
        ui.onAllNodes(indicator).assertCountEquals(1)
        ui.onNode(indicator).assertHeightIsEqualTo(3.dp)
        ui.onNodeWithText("表演者").performClick().assertIsSelected()
        frame("library-loading")
        ui.runOnIdle { state = LoadState.Success(LibraryData(emptyList(), emptyList())) }
        ui.onNode(indicator).assertDoesNotExist()
        ui.onNodeWithText("还没有关注歌手").assertIsDisplayed()
    }

    @Test fun firstBannerFillsTheWideFrameOnAColdLoad() {
        val model = ui.runOnIdle { vm }
        ui.activity.withTestArtwork(1080, 400) { url ->
            val item = BannerItem(93, url, targetType = 10, targetId = 38, title = "Wide banner", typeTitle = "新专辑")
            render { BannerCarousel(model, listOf(item), Modifier.width(450.dp).align(Alignment.Center)) }
            val card = ui.onNodeWithContentDescription(item.title, useUnmergedTree = true).assertIsDisplayed()
            ui.waitUntil(6_000) {
                val pixels = card.captureToImage().toPixelMap()
                pixels[pixels.width / 2, pixels.height / 2].isTestArtwork()
            }
            frame("browse-cold")
            // A square album placeholder used to leave all four of these points unpainted
            // even after the real banner had completely faded in.
            val pixels = card.captureToImage().toPixelMap()
            for ((x, y) in listOf(5 to 50, 95 to 50, 50 to 6, 50 to 94)) {
                val color = pixels[pixels.width * x / 100, pixels.height * y / 100]
                assertTrue("unfilled banner at ($x%, $y%): $color", color.isTestArtwork())
            }
        }
    }

    @Test fun discoveryBannerKeepsFocusAndNavigatesToTheVisibleTarget() {
        val model = ui.runOnIdle { vm }
        val banners = listOf(
            BannerItem(1, art, targetType = 10, targetId = 38, title = "Album", typeTitle = "新专辑"),
            BannerItem(2, art, targetType = 100, targetId = 52, title = "Artist", typeTitle = "表演者"),
            BannerItem(3, art, targetType = 1000, targetId = 89, title = "Playlist", typeTitle = "歌单"),
        )
        render {
            CompositionLocalProvider(LocalAdvancedEffects provides false) {
                BannerCarousel(model, banners, Modifier.width(340.dp).align(Alignment.Center))
            }
        }
        fun banner(index: Int) =
            ui.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "第${index}张，共3张"))
        startKeyboardNavigation()
        banner(1).performSemanticsAction(SemanticsActions.RequestFocus)
        banner(1).assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        frame("browse-artist")
        banner(2).assertIsFocused().performKeyInput { pressKey(Key.Spacebar) }
        ui.runOnIdle {
            assertEquals(Route.Artist(52), model.backStack.last())
            model.back()
        }
        ui.onNodeWithContentDescription("下一张").performClick()
        ui.waitForIdle()
        banner(3).performClick()
        ui.runOnIdle {
            assertEquals(Route.Playlist(89), model.backStack.last())
            model.back()
        }
        banner(3).performKeyInput { pressKey(Key.DirectionRight) }
        ui.waitForIdle()
        banner(1).performClick()
        ui.runOnIdle {
            assertEquals(Route.Album(38), model.backStack.last())
            model.back()
        }
        banner(1).performKeyInput { pressKey(Key.MoveEnd) }
        ui.waitForIdle()
        banner(3).assertIsDisplayed().assertIsFocused().performKeyInput { pressKey(Key.MoveHome) }
        ui.waitForIdle()
        banner(1).assertIsDisplayed().assertIsFocused()
        // Dragging past each end must advance a single slot without activating
        // either the central image or the peeking neighbours.
        val depth = model.backStack.size
        banner(1).performTouchInput { swipeRight() }
        ui.waitForIdle()
        frame("browse-loop-back")
        banner(3).assertIsDisplayed().performTouchInput { swipeLeft() }
        ui.waitForIdle()
        frame("browse-loop-forward")
        banner(1).assertIsDisplayed()
        ui.runOnIdle { assertEquals(depth, model.backStack.size) }
    }

    @Test fun keyboardCanOpenTheAlbumMenuWithoutOpeningThePage() {
        val model = ui.runOnIdle { vm }
        val depth = model.backStack.size
        val artist = ArtistRef(22, "Studio", art)
        val album = AlbumRef(15, "Night Study", art, artists = listOf(artist))
        val albums = listOf(album) + List(14) { album.copy(id = 30L + it, name = "Release $it") }
        render { ArtistDetailContent(model, ArtistDetail(artist, emptyList(), albums = albums)) }
        val card = ui.onNodeWithText(album.name)
        val menu = ui.onNodeWithContentDescription("专辑菜单")
        menu.assertDoesNotExist()
        startKeyboardNavigation()
        card.performSemanticsAction(SemanticsActions.RequestFocus)
        card.assertIsFocused()
        ui.waitForIdle()
        frame("artist-album-focus")
        ui.onNodeWithContentDescription("播放${album.name}").assertIsDisplayed()
        card.performKeyInput { pressKey(Key.MoveEnd) }
        frame("artist-album-last")
        val last = ui.onNodeWithText(albums.last().name)
        last.assertIsDisplayed().assertIsFocused()
        ui.onNodeWithContentDescription("播放${albums.last().name}").assertIsDisplayed()
        last.performKeyInput { pressKey(Key.MoveHome) }
        frame("artist-album-first")
        card.assertIsDisplayed().assertIsFocused()
        ui.onNodeWithContentDescription("播放${album.name}").assertIsDisplayed()
        menu.assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus)
        menu.assertIsFocused().performKeyInput { pressKey(Key.Spacebar) }
        ui.onNodeWithText("复制链接").assertIsDisplayed()
        frame("artist-album-menu")
        ui.runOnIdle { assertEquals(depth, model.backStack.size) }
    }

    @Test fun narrowLibraryKeepsTitleAndTwoSegmentsThroughCollapse() {
        val model = ui.runOnIdle { vm }
        val data = LibraryData(
            albums = List(50) { AlbumRef(100L + it, "Album $it", art, "Cirrus") },
            artists = List(18) { ArtistRef(500L + it, "Artist $it", art) },
        )
        render {
            Box(Modifier.width(244.dp).fillMaxHeight().align(Alignment.Center)) {
                LibraryContent(model, LoadState.Success(data)) {}
            }
        }
        val title = ui.onNodeWithText("我的收藏")
        val albums = ui.onNodeWithText("专辑")
        val artists = ui.onNodeWithText("表演者")
        val list = ui.onNode(hasScrollToIndexAction())
        val heading = title.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(heading.bottom <= albums.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top)
        albums.assertIsSelected()
        artists.assertIsDisplayed()
        ui.onNodeWithText("Album 49").assertDoesNotExist()
        frame("library-narrow")
        list.performScrollToIndex(9)
        ui.waitForIdle()
        title.assertIsDisplayed()
        frame("library-collapsed")
        artists.performClick()
        ui.waitForIdle()
        artists.assertIsSelected()
        ui.onNodeWithText("Artist 0").assertIsDisplayed()
        frame("library-artists")
    }

    @Test fun scaledAlbumKeepsTitleCreatorAndAllActionsInTheNarrowPane() {
        val model = ui.runOnIdle { vm }
        val artists = listOf(ArtistRef(42, "Cirrus Studio"))
        val album = AlbumRef(
            23, "窗外天空下雨时在办公室阅读的一张专辑", art,
            artist = artists[0].name, artists = artists, publishTime = 1672531200000L,
            description = "这段示例用来验证简介与下方按钮之间的间距。",
        )
        val details = AlbumDetail(album, listOf(Track(7, "First row")))
        render {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, 1.2f),
                LocalCompactLayout provides true,
            ) {
                Box(Modifier.width(244.dp).fillMaxHeight().align(Alignment.Center)) {
                    AlbumDetailContent(model, details)
                }
            }
        }
        ui.onNodeWithText(album.name, useUnmergedTree = true).assertLastLineFits()
        ui.onNodeWithText(artists[0].name, useUnmergedTree = true).assertLastLineFits()
        val name = ui.onNodeWithText(album.name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val artist = ui.onNodeWithText(artists[0].name, useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val play = ui.onNodeWithText("播放全部").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val save = ui.onNodeWithText("收藏").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val more = ui.onNodeWithContentDescription("更多").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("The subtitle must be below the full title", artist.top >= name.bottom - 2f)
        assertTrue(artist.bottom <= play.top)
        assertTrue(play.right < save.left && save.right < more.left)
        assertEquals(with(ui.density) { 32.dp.toPx() }, more.width, 1.5f)
        frame("album-long-title")
    }

    @Test fun trackListThumbCanReturnToTheFoldedPlaylistWithoutReopeningTheBanner() {
        val model = ui.runOnIdle { vm }
        val source = PlaylistRef(452, "云图", art, creatorName = "Cirrus Studio", creatorId = 93)
        val tracks = List(76) { i ->
            Track(820L + i, "Track ${i + 1}", listOf(ArtistRef(93, "Cirrus Studio")),
                AlbumRef(391, "Cloud Forms", art), art, 160_000L + i * 1000)
        }
        render { PlaylistDetailContent(model, PlaylistDetail(source, tracks)) }
        val rail = ui.onNode(hasScrollToIndexAction())
        val title = ui.onNodeWithText(source.name, useUnmergedTree = true)
        val expanded = title.fetchSemanticsNode().boundsInRoot
        ui.mainClock.autoAdvance = false
        try {
            rail.performMouseInput { enter(Offset(width - 6.dp.toPx(), 130.dp.toPx())) }
            frame("playlist-expanded")
            rail.performMouseInput { moveTo(center); exit() }
            rail.performScrollToIndex(1)
            ui.mainClock.advanceTimeBy(620)
            val compact = title.fetchSemanticsNode().boundsInRoot
            assertTrue("playlist title should collapse", compact.height < expanded.height)
            rail.performMouseInput { enter(Offset(width - 6.dp.toPx(), 120.dp.toPx())) }
            ui.mainClock.advanceTimeBy(300)
            frame("playlist-folded")
            // The thumb moves with the available viewport. Locate its ink below
            // the arrow cap rather than assuming the same grip point on a phone.
            val surface = rail.captureToImage().toPixelMap()
            val x = surface.width - with(ui.density) { 6.dp.roundToPx() }
            val afterCap = with(ui.density) { 106.dp.roundToPx() }
            val thumb = (afterCap until surface.height - afterCap).first { surface[x, it].red < .75f }
            rail.performMouseInput {
                moveTo(Offset(x.toFloat(), thumb + 8.dp.toPx()))
                press()
                moveTo(Offset(x.toFloat(), height - 1f), 190)
            }
            frame("playlist-at-end")
            ui.onNodeWithText("Track 76", useUnmergedTree = true).assertIsDisplayed()
            rail.performMouseInput {
                moveTo(Offset(x.toFloat(), 50.dp.toPx()), 140)
                release()
            }
            frame("playlist-at-start")
            val returned = title.fetchSemanticsNode().boundsInRoot
            assertEquals("the compact title should stay pinned", compact.top, returned.top, 1.5f)
            val firstRow = ui.onNodeWithText("Track 1", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val playAll = ui.onNode(hasText("播放全部") or hasContentDescription("播放全部"))
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("first track obscured by compact bar", firstRow.top > playAll.bottom)
            rail.performMouseInput { moveTo(center); exit() }
            rail.performScrollToIndex(0)
            frame("playlist-expanded-again")
            assertEquals(expanded.top, title.fetchSemanticsNode().boundsInRoot.top, 1.5f)
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun compactDetailKeepsBothLinesReadableAtLargeTextSize() {
        val model = ui.runOnIdle { vm }
        val playlist = PlaylistRef(452, "图书馆", art, creatorName = "Studio", creatorId = 93)
        val content = PlaylistDetail(playlist, List(42) { Track(it + 20L, "Track $it") })
        render {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val pane = if (maxWidth < 640.dp) 244.dp else 640.dp
                    Box(Modifier.width(pane).fillMaxHeight().align(Alignment.Center)) {
                        PlaylistDetailContent(model, content)
                    }
                }
            }
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(9)
        frame("detail-compact-large-text")
        val name = ui.onNodeWithText(playlist.name, useUnmergedTree = true)
        val owner = ui.onNodeWithText(playlist.creatorName, useUnmergedTree = true)
        name.assertIsDisplayed().assertLastLineFits()
        owner.assertIsDisplayed().assertLastLineFits()
        val first = name.fetchSemanticsNode().boundsInRoot
        val second = owner.fetchSemanticsNode().boundsInRoot
        val action = ui.onNode(hasText("播放全部") or hasContentDescription("播放全部"))
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(first.bottom <= second.top + 1f)
        assertTrue(first.right < action.left && second.right < action.left)
    }

    @Test fun publicPlaylistRetryKeepsEarlierPagesAndTheVisitedUser() {
        val model = ui.runOnIdle { vm }
        val user = UserProfile(51, "Guest Studio", art)
        val first = PlaylistRef(83, "Studio One", art, creatorId = user.userId)
        val second = first.copy(id = 84, name = "Studio Two")
        val requests = mutableListOf<Long>()
        render {
            PublicProfileContent(model, user) { uid, publish ->
                requests += uid
                publish(listOf(first))
                if (requests.size == 1) error("offline fixture")
                listOf(first, second)
            }
        }
        ui.onNodeWithText(first.name).assertExists()
        ui.onNodeWithText("还没有歌单").assertDoesNotExist()
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("重新加载歌单"))
        ui.onNodeWithText("部分歌单加载失败。").assertIsDisplayed()
        ui.onNodeWithText("重新加载歌单").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("重新加载歌单").assertDoesNotExist()
        list.performScrollToNode(hasText(second.name))
        ui.onNodeWithText(second.name).assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(user.userId, user.userId), requests) }
    }

    @Test fun profileBioExpandsAndCompactHeaderExposesJustOneMenu() {
        val model = ui.runOnIdle { vm }
        val user = UserProfile(
            51, "雨后的小小音乐工作室", art, signature = "这个窗口里亮着灯。\n我们在这里分享喜欢的声音。",
            level = 8, following = 15, followers = 32, listenSongs = 120,
        )
        val liked = PlaylistRef(50L, "我喜欢的音乐", art, trackCount = 26, creatorId = user.userId, specialType = 5)
        val lists = listOf(liked) + List(32) { PlaylistRef(80L + it, "List $it", art, creatorId = user.userId) }
        render {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.4f)) {
                Box(Modifier.width(256.dp).fillMaxHeight().align(Alignment.Center)) {
                    ProfileContent(model, ProfileData(user, lists))
                }
            }
        }
        ui.onAllNodesWithText("我喜欢的音乐").assertCountEquals(1)
        ui.onNodeWithText("26首歌曲").assertIsDisplayed()
        val more = ui.onNodeWithContentDescription("更多操作")
        val stat = ui.onNodeWithText("15").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val menu = more.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(stat.left, menu.left, 1.5f)
        assertTrue(menu.top >= stat.bottom)
        val bio = ui.onNodeWithText(user.signature.replace('\n', ' '))
        bio.assertIsDisplayed().performClick()
        val card = ui.onNode(hasText(user.signature) and hasAnyAncestor(isPopup()))
        card.assertIsDisplayed()
        frame("profile-bio")
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(5)
        frame("profile-compact")
        card.assertDoesNotExist()
        bio.assertDoesNotExist()
        ui.onAllNodesWithContentDescription("更多操作").assertCountEquals(1)
        val folded = ui.onNodeWithText(user.nickname).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(folded.right < more.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left)
        more.performClick()
        ui.onNodeWithText("复制链接").assertIsDisplayed()
    }

    @Test fun playlistCompactHeaderStillAcceptsMouseOrTouch() {
        val model = ui.runOnIdle { vm }
        val description = "窗边有一盏灯。"
        val details = PlaylistDetail(
            PlaylistRef(81, "Night Window", art, creatorName = "Cirrus Studio", creatorId = 42, description = description),
            // Ordered playlists can contain repeated IDs. Each occurrence keeps its own row.
            List(50) { Track(it / 2 + 1L, "Studio $it", coverUrl = art) },
        )
        render { PlaylistDetailContent(model, details) }
        val preview = ui.onNode(hasText(description) and !hasAnyAncestor(isPopup()))
        val card = ui.onNode(hasText(description) and hasAnyAncestor(isPopup()))
        preview.performClick()
        card.assertIsDisplayed()
        preview.performTouchInput { click(center) }
        ui.waitForIdle()
        card.assertDoesNotExist()
        preview.performClick()
        card.assertIsDisplayed()
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(8)
        ui.waitForIdle()
        frame("playlist-compact")
        card.assertDoesNotExist()
        ui.onNodeWithText("Cirrus Studio").assertIsDisplayed().performTouchInput { click(center) }
        ui.runOnIdle {
            assertEquals(Route.User(42), model.backStack.last())
            model.back()
        }
    }

    @Test fun groupedSearchDefersOffscreenTracksAndReturnsToFirstRow() {
        val model = ui.runOnIdle { vm }
        val songs = List(90) { Track(10L + it, "Demo $it", coverUrl = art) }
        render {
            SearchResultsScreen(model, "Cloud Atlas") { category ->
                when (category) {
                    SearchCategory.Songs, SearchCategory.General -> SearchData(songs = songs)
                    else -> SearchData()
                }
            }
        }
        ui.onNodeWithText("查看更多").performClick()
        ui.onNodeWithText("Demo 0").assertIsDisplayed()
        ui.onNodeWithText("Demo 89").assertDoesNotExist()
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(70)
        ui.waitForIdle()
        frame("search-deep")
        ui.onNodeWithText("专辑").performClick()
        ui.onNodeWithText("没有找到结果").assertIsDisplayed()
        frame("search-empty")
        ui.onNodeWithText("歌曲").performClick()
        ui.onNodeWithText("Demo 0").assertIsDisplayed()
    }
}
