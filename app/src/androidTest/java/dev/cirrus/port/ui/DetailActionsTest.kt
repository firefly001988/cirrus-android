package dev.cirrus.port.ui

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.SourceKind
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Offline fixtures. No account, service URL, audio or recipient is used. */
class DetailActionsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private val art = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art
    private val performers = listOf(ArtistRef(81, "Aster", art), ArtistRef(82, "Lin", art))
    private val album = AlbumRef(94, "Skylight", art, artists = performers)
    private val sample = Track(301, "Night Window", performers, album, art, 180000)
    private val description = "从清晨的街道到夜幕下的河岸，记录城市里每一次微小的光线变化。" +
        "途经天桥、站台和雨后的公园，最后抵达海边。沿着起伏的街巷慢慢走，抬头就能看到晚霞。" +
        "这是一段独立的简介，完整文字可在浮卡内阅读。"
    private val playlist = PlaylistRef(
        1001, "光影漫游", art, trackCount = 24, creatorName = "Cirrus Studio", creatorId = 8,
        description = description, updateTime = 1775563200000L,
    )
    private val detail = PlaylistDetail(playlist, List(24) { i ->
        sample.copy(id = sample.id + i, name = if (i == 0) sample.name else "Studio ${i + 1}")
    })
    private val list get() = ui.onNode(hasScrollToIndexAction() and !hasAnyAncestor(hasScrollToIndexAction()))

    private fun render(dark: Boolean = false, content: @Composable BoxScope.() -> Unit) {
        ui.runOnIdle {
            with(ui.activity.window) {
                val bars = androidx.core.view.WindowCompat.getInsetsController(this, decorView)
                bars.isAppearanceLightStatusBars = !dark
                bars.isAppearanceLightNavigationBars = !dark
            }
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

    private fun frame(label: String, delta: Long = 480) {
        ui.mainClock.advanceTimeBy(delta)
        ui.waitForIdle()
        ui.captureDeviceFrame(label, "details")
    }

    /** Send a real touch so the non-focusable popup receives ACTION_OUTSIDE. */
    private fun tap(node: SemanticsNodeInteraction) {
        val coordinates = node.fetchSemanticsNode().layoutInfo.coordinates
        val point = ui.runOnIdle {
            coordinates.localToScreen(Offset(coordinates.size.width * .5f, coordinates.size.height * .5f))
        }
        val inst = InstrumentationRegistry.getInstrumentation()
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, point.x, point.y, 0)
            e.source = InputDevice.SOURCE_TOUCHSCREEN
            try { inst.sendPointerSync(e) } finally { e.recycle() }
        }
        ui.waitForIdle()
    }

    @Test fun authenticationFitsContentAndHasPinnedActions() {
        val model = ui.runOnIdle { vm }
        val qr = makeQrBitmap("Cirrus Android · Offline UI fixture", 560)
        var refresh = 0
        var login by mutableStateOf(true)
        render(true) {
            if (login) LoginContentDialog(qr, "等待扫码…", 801, null, { refresh++ }, { login = false })
            else if (model.showLogoutConfirm) LogoutConfirmDialog(model)
        }
        fun assertSize(title: String) {
            val surface = ui.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)).assertIsDisplayed()
            val width = surface.fetchSemanticsNode().boundsInRoot.width
            val max = if (title == "登录" && ui.activity.window.decorView.height < with(ui.density) { 560.dp.toPx() }) {
                480.dp
            } else 368.dp
            assertTrue(width in 1f..with(ui.density) { max.toPx() + 1f })
        }
        assertSize("登录")
        ui.onNodeWithText("等待扫码…").assertIsDisplayed()
        ui.onNodeWithText("扫一扫", substring = true).assertIsDisplayed()
        frame("login")
        ui.onNodeWithText("刷新二维码").assertIsDisplayed().performClick()
        assertEquals(1, refresh)
        ui.onNodeWithText("关闭").performClick()
        ui.runOnIdle { model.showLogoutConfirm = true }
        assertSize("退出当前账户")
        frame("logout")
        ui.onNodeWithText("确认退出").assertIsDisplayed()
        ui.onNodeWithText("取消").performClick()
        ui.runOnIdle { assertFalse(model.showLogoutConfirm) }
    }

    @Test fun descriptionIsAnchoredAndOutsideTapStillNavigates() {
        val model = ui.runOnIdle { vm }
        render(true) { PlaylistDetailContent(model, detail) }
        val preview = ui.onNodeWithText(description)
        val creator = ui.onNodeWithText(playlist.creatorName)
        val before = ui.onNodeWithText("播放全部").fetchSemanticsNode().boundsInRoot
        frame("playlist")
        preview.performClick()
        frame("description")
        val copies = ui.onAllNodesWithText(description)
        copies.assertCountEquals(2)
        assertEquals(before, ui.onNodeWithText("播放全部").fetchSemanticsNode().boundsInRoot)
        val anchor = ui.onNode(hasText(description) and !hasAnyAncestor(isPopup())).fetchSemanticsNode().layoutInfo.coordinates
        val popup = ui.onNode(hasText(description) and hasAnyAncestor(isPopup())).fetchSemanticsNode().layoutInfo.coordinates
        ui.runOnIdle {
            val bottom = anchor.localToScreen(Offset(0f, anchor.size.height.toFloat())).y
            val top = popup.localToScreen(Offset.Zero).y
            if (ui.activity.window.decorView.height - bottom > with(ui.density) { 160.dp.toPx() }) {
                assertTrue("Popup $top below $bottom", top >= bottom)
            }
        }
        tap(creator)
        ui.waitUntil(4_000) { copies.fetchSemanticsNodes().size == 1 }
        ui.runOnIdle { assertEquals(Route.User(8), model.backStack.last()); model.back() }
        preview.performClick()
        frame("description-reopen")
        ui.onNode(hasText(description) and hasAnyAncestor(isPopup())).performClick()
        copies.assertCountEquals(1)
        preview.performClick()
        ui.waitForIdle()
        tap(ui.onNode(hasText(description) and !hasAnyAncestor(isPopup())))
        copies.assertCountEquals(1)
        list.performScrollToIndex(detail.tracks.size + 1)
        frame("playlist-footer")
        val summary = ui.onNodeWithText("共24首歌曲", substring = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val date = ui.onNodeWithText("更新于", substring = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(summary.right <= date.left || summary.bottom <= date.top)
        assertTrue(date.right > summary.right)
    }

    @Suppress("DEPRECATION")
    @Test fun shareOpensSystemChooserWithOnlyThePublicLink() {
        val model = ui.runOnIdle { vm }
        val inst = InstrumentationRegistry.getInstrumentation()
        var chooser: Intent? = null
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CHOOSER) return null
                chooser = intent
                return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
            }
        }
        inst.addMonitor(monitor)
        try {
            render { PlaylistDetailContent(model, detail) }
            ui.onNodeWithContentDescription("更多").performClick()
            frame("playlist-share")
            ui.onNodeWithText("共享").performClick()
            ui.waitForIdle()
            val send = requireNotNull(chooser?.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
            assertEquals(Intent.ACTION_SEND, send.action)
            assertEquals("text/plain", send.type)
            assertEquals("https://music.163.com/#/playlist?id=1001", send.getStringExtra(Intent.EXTRA_TEXT))
        } finally { inst.removeMonitor(monitor) }
    }

    @Test fun playerMenuGroupsPlaylistNavigationAndSharing() {
        val model = ui.runOnIdle { vm }
        val source = PlaybackSource(SourceKind.Playlist, playlist.id, playlist.name)
        ui.runOnIdle {
            val width = ui.activity.window.decorView.width
            model.openTrackMenu(sample, androidx.compose.ui.geometry.Rect(width * .5f, 80f, width * .5f + 48f, 128f), true)
        }
        render(true) {
            model.trackMenu?.let { TrackContextMenu(model, it, listOf(playlist), source) }
        }
        frame("song-menu")
        val labels = listOf(sample.name, "添加到歌单", "表演者", album.name, source.menuText, "共享", "复制链接")
        val rows = labels.map { ui.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        assertTrue(rows.zipWithNext().all { (a, b) -> a.center.y < b.center.y })
        ui.onNodeWithText("表演者").performClick()
        frame("song-artists")
        ui.onNodeWithText("Lin").performClick()
        ui.waitForIdle()
        ui.runOnIdle {
            assertEquals(Route.Artist(82, performers.last()), model.backStack.last())
            assertNull(model.trackMenu)
            model.back()
        }
    }

    private fun clickName(text: String, name: String) {
        val node = ui.onNodeWithText(text, useUnmergedTree = true)
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val box = results.first().getBoundingBox(text.indexOf(name) + name.length / 2)
        node.performTouchInput { click(box.center) }
        ui.waitForIdle()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun tappingArtistOrAlbumDoesNotPlayTheRow() {
        val model = ui.runOnIdle { vm }
        val destinations = mutableListOf<Route>()
        var plays = 0
        render(true) {
            Column(Modifier.fillMaxWidth().padding(16.dp).align(Alignment.Center)) {
                CompositionLocalProvider(LocalCompactLayout provides false) {
                    TrackRow(
                        sample, destinations::add, { plays++ }, showArtists = true, showCover = false,
                        showMoreButton = false,
                    )
                }
                Spacer(Modifier.height(24.dp))
                PlayerCore(model, sample, 0, Modifier.width(400.dp), "高质量 · MP3 · 320 kbps")
            }
        }
        frame("links")
        val artists = ui.onNodeWithText("Aster / Lin", useUnmergedTree = true)
        artists.performMouseInput { enter(Offset(5.dp.toPx(), center.y)) }
        frame("credits-hover")
        artists.performMouseInput { exit() }
        clickName("Aster / Lin", "Lin")
        clickName("Skylight", "Skylight")
        assertEquals(listOf(Route.Artist(82, performers[1]), Route.Album(94, album)), destinations)
        assertEquals(0, plays)
        val credit = "Aster / Lin · Skylight"
        clickName(credit, "Aster")
        ui.runOnIdle { assertEquals(Route.Artist(81, performers[0]), model.backStack.last()); model.back() }
        clickName(credit, "Skylight")
        ui.runOnIdle { assertEquals(Route.Album(94, album), model.backStack.last()); model.back() }
    }

    /** The centred portrait and trailing actions must use the same progress as
     * the avatar size, even when the whole card changes width mid-flight. */
    @Test fun artistHeaderKeepsPaceWithTheDetailClockWithoutOvershooting() {
        val model = ui.runOnIdle { vm }
        val artist = performers.first().copy(name = "Cirrus Studio", description = description)
        val entry = ArtistDetail(
            artist = artist, tracks = detail.tracks,
            // Leave enough rows to cross the collapse threshold on tall phones.
            albums = List(10) { album.copy(id = it + 51L, type = if (it % 2 == 0) "专辑" else "EP") },
            aliases = listOf("云间工作室"), trackCount = 24, albumCount = 10, following = true,
        )
        render { ArtistDetailContent(model, entry) }
        val avatar = ui.onNodeWithContentDescription("表演者头像")
        val name = ui.onNodeWithText(artist.name)
        val follow = ui.onNodeWithText("已关注")
        val menu = ui.onNodeWithContentDescription("表演者菜单")
        val avatarId = avatar.fetchSemanticsNode().id
        data class Position(val side: Float, val left: Float, val menuLeft: Float)
        fun sample(): Position {
            ui.waitForIdle()
            // Read unclipped coordinates as the large header scrolls above the viewport.
            fun bounds(node: SemanticsNodeInteraction): Rect {
                val coordinates = node.fetchSemanticsNode().layoutInfo.coordinates
                return ui.runOnIdle { coordinates.coverBounds() }
            }
            val image = bounds(avatar)
            val title = bounds(name)
            val button = bounds(follow)
            assertEquals(avatarId, avatar.fetchSemanticsNode().id)
            assertTrue("visible name $title", !title.isEmpty)
            assertFalse("avatar $image and name $title", image.overlaps(title))
            assertFalse("button $button and name $title", button.overlaps(title))
            return Position(image.width, image.left, bounds(menu).left)
        }
        val expanded = sample()
        ui.mainClock.autoAdvance = false
        try {
            val frames = mutableListOf<Position>()
            fun step(ms: Long) {
                ui.mainClock.advanceTimeBy(ms)
                frames += sample()
            }
            list.performScrollToIndex(1)
            repeat(7) { step(32) }
            step(256)
            val compact = frames.last()
            assertTrue("expected collapse: $expanded to $compact", expanded.side > compact.side)
            assertTrue(frames[3].side in (compact.side + 1f)..(expanded.side - 1f))
            list.performScrollToIndex(0)
            repeat(5) { step(32) }
            list.performScrollToIndex(1)
            repeat(4) { step(32) }
            list.performScrollToIndex(0)
            repeat(7) { step(32) }
            step(256)
            assertEquals(expanded, frames.last())
            for (frame in frames) {
                val p = (expanded.side - frame.side) / (expanded.side - compact.side)
                fun matches(from: Float, to: Float, x: Float) {
                    // Include rounding of the image size and the card's centred origin.
                    val tolerance = 2f + kotlin.math.abs(to - from) * .015f
                    assertEquals("at progress $p, frame $frame", from + (to - from) * p, x, tolerance)
                }
                matches(expanded.left, compact.left, frame.left)
                matches(expanded.menuLeft, compact.menuLeft, frame.menuLeft)
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun artistHeaderUsesOneAvatarThroughBothDirections() {
        val model = ui.runOnIdle { vm }
        val entry = ArtistDetail(
            artist = performers.first().copy(description = description), tracks = detail.tracks,
            albums = List(10) { album.copy(id = it + 51L, name = "Skylight ${it + 1}") },
            aliases = listOf("星云"), trackCount = 24, albumCount = 10, following = true,
            similar = listOf(performers.last()),
        )
        render { ArtistDetailContent(model, entry) }
        val avatar = ui.onNodeWithContentDescription("表演者头像")
        fun side() = avatar.fetchSemanticsNode().layoutInfo.width
        val wide = side()
        frame("artist-expanded")
        ui.mainClock.autoAdvance = false
        try {
            list.performScrollToIndex(1)
            frame("artist-merging", 128)
            val mid = side()
            frame("artist-landing", 96)
            frame("artist-compact", 384)
            val compact = side()
            assertTrue("artist width $wide > $mid > $compact", wide > mid && mid > compact)
            val area = list.fetchSemanticsNode().boundsInRoot
            val expected = with(ui.density) {
                val narrow = area.width < 592.dp.toPx()
                val width = if (narrow) area.width - 16.dp.toPx() else minOf(area.width, 1000.dp.toPx()) - 64.dp.toPx()
                area.center.x - width / 2 + if (narrow) 10.dp.toPx() else 16.dp.toPx()
            }
            assertEquals(expected, avatar.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left, 2f)
            list.performScrollToIndex(0)
            frame("artist-returning", 96)
            val more = ui.onNodeWithContentDescription("表演者菜单").fetchSemanticsNode().boundsInRoot
            val play = ui.onNodeWithText("播放全部").fetchSemanticsNode().boundsInRoot
            assertFalse("menu $more obscured Play All $play", more.overlaps(play))
            frame("artist-restored", 480)
            assertEquals(wide, side())
        } finally { ui.mainClock.autoAdvance = true }
    }
}
