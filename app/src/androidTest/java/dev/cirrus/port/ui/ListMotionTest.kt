package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import coil.transition.Transition
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ListMotionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val art = listOf(R.drawable.menu_station, R.drawable.menu_browse, R.drawable.menu_for_you,
        R.drawable.menu_private_playlist, R.drawable.menu_library, R.drawable.menu_playlist)
    private fun artwork(i: Int) = "android.resource://dev.cirrus.port.debug/${art[i % art.size]}"

    @Test fun coilRequestsDoNotDoubleAnimateTheFirstVisibleDraw() {
        val context = ui.activity
        for (pixels in listOf(48, null)) {
            val row = listArtworkRequest(context, artwork(0), pixels, crop = false)
            val card = listArtworkRequest(context, artwork(0), pixels, crop = true)
            assertEquals(Transition.Factory.NONE, row.transitionFactory)
            assertEquals(Transition.Factory.NONE, card.transitionFactory)
            assertFalse(card.allowHardware)
        }
    }

    @Test fun coldScrollLoadsOnlyPlacedRowsAndDropsThoseThatPassBeforeIdle() {
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        val starts = mutableListOf<Int>()
        val outside = mutableListOf<Int>()
        var revision by mutableIntStateOf(0)
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    list = rememberLazyListState()
                    scope = rememberCoroutineScope()
                    MotionColumn(Modifier.width(200.dp).height(240.dp), state = list, refreshKey = revision) {
                        items(400) { i ->
                            val owner = requireNotNull(LocalTrackScroll.current)
                            val cover = remember(owner, i) { owner.Cover("image-$i", i) }
                            if (cover.ready) {
                                LaunchedEffect(cover) {
                                    if (list.layoutInfo.visibleItemsInfo.none { it.index == i }) outside += i
                                    starts += i
                                    cover.finish()
                                }
                            }
                            Spacer(Modifier.size(48.dp).listElementMotion().onPlaced(cover::placed))
                        }
                    }
                }
            }
            ui.mainClock.advanceTimeBy(64)
            ui.runOnIdle {
                assertTrue("Cold covers competed with the first entrance frame", starts.isEmpty())
                revision++ // Replacing the clock mid-entrance must not strand queued covers.
            }
            ui.mainClock.advanceTimeBy(352)
            fun visible() = ui.runOnIdle { list.layoutInfo.visibleItemsInfo.map { it.index } }
            val initial = visible()
            assertTrue(initial.isNotEmpty())
            assertEquals(initial, starts)
            val step = with(ui.density) { 144.dp.toPx() }
            fun fling(delta: Float) {
                val prior = starts.toList()
                ui.runOnIdle {
                    scope.launch {
                        list.scroll {
                            repeat(12) {
                                withFrameNanos { }
                                scrollBy(delta)
                            }
                        }
                    }
                }
                ui.mainClock.advanceTimeBy(144)
                ui.runOnIdle { assertEquals("No cover starts during the fling", prior, starts) }
                ui.mainClock.advanceTimeBy(352)
                val arrived = visible()
                assertEquals(arrived.sorted(), starts.drop(prior.size).sorted())
                assertTrue("Off-screen requests: $outside", outside.isEmpty())
            }
            fling(step)
            fling(-step)
            assertEquals(initial, visible())
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun coversWaitForTheFirstMoveButNotForALongStationaryTouch() {
        lateinit var first: TrackScroll.Cover
        lateinit var coordinates: LayoutCoordinates
        ui.runOnIdle {
            ui.activity.setContent {
                MotionColumn(Modifier.width(200.dp).height(200.dp).testTag("gesture")) {
                    item {
                        val owner = requireNotNull(LocalTrackScroll.current)
                        first = remember(owner) { owner.Cover("first", 0) }
                        Spacer(Modifier.size(48.dp).onPlaced { coordinates = it })
                    }
                    items(20) { Spacer(Modifier.size(48.dp)) }
                }
            }
        }
        ui.waitForIdle()
        val gesture = ui.onNodeWithTag("gesture").assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        gesture.performTouchInput { down(center) }
        try {
            // A thumbnail enters the admission queue before touch slop is crossed.
            ui.runOnIdle { first.placed(coordinates) }
            ui.mainClock.advanceTimeBy(48)
            ui.runOnIdle { assertFalse("Competed with the first move", first.ready) }
            ui.mainClock.advanceTimeBy(144)
            ui.runOnIdle { assertTrue("Parked touch blocked the cover", first.ready) }
        } finally {
            gesture.performTouchInput { up() }
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun coverQueueBoundsConcurrencyAndReleasesFailedAndRemovedItems() {
        lateinit var list: LazyListState
        val active = mutableMapOf<Int, TrackScroll.Cover>()
        val starts = mutableListOf<Int>()
        val batches = mutableMapOf<Long, Int>()
        var peak = 0
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    list = rememberLazyListState()
                    MotionColumn(Modifier.width(192.dp).height(288.dp), state = list) {
                        items(120) { i ->
                            val owner = requireNotNull(LocalTrackScroll.current)
                            val url = if (i < 2) "same" else "image-$i"
                            val cover = remember(owner, i) { owner.Cover(url, i) }
                            if (cover.ready) {
                                DisposableEffect(cover) {
                                    starts += i
                                    active[i] = cover
                                    peak = maxOf(peak, active.size)
                                    val frame = ui.mainClock.currentTime
                                    batches[frame] = (batches[frame] ?: 0) + 1
                                    onDispose { active.remove(i) }
                                }
                            }
                            Spacer(Modifier.size(48.dp).onPlaced(cover::placed))
                        }
                    }
                }
            }
            ui.mainClock.advanceTimeBy(240)
            ui.runOnIdle {
                assertEquals(4, active.size)
                assertTrue("First covers must start on separate frames", batches.values.all { it == 1 })
                assertEquals(1, active.keys.count { it < 2 })
                // Failing the first copy must free the URL for the next visible copy.
                val first = active.keys.single { it < 2 }
                active.remove(first)!!.finish()
            }
            ui.mainClock.advanceTimeBy(144)
            ui.runOnIdle {
                assertTrue(starts.containsAll(listOf(0, 1)))
                list.requestScrollToItem(80)
            }
            ui.mainClock.advanceTimeBy(320)
            ui.runOnIdle {
                assertEquals(4, active.size)
                assertTrue(active.keys.all { it in 80..85 })
                assertTrue(peak <= 4)
                assertTrue(batches.values.all { it <= 3 })
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun listArtworkLoadsVisibleCoversAfterAnErrorAndOnReturn() {
        val rendered = mutableSetOf<Int>()
        val artUrl = "android.resource://dev.cirrus.port.debug/" + R.drawable.default_album_artwork
        ui.runOnIdle {
            ui.activity.setContent {
                MotionColumn(Modifier.width(184.dp).height(240.dp).testTag("covers")) {
                    items(100) { index ->
                        ListArtwork(
                            if (index == 0) "file:///does-not-exist/cirrus-cover" else artUrl,
                            "Cover $index", Modifier.size(48.dp), side = 48.dp, listIndex = index,
                            onArtwork = { rendered.add(index) },
                        )
                    }
                }
            }
        }
        fun loaded(expected: Set<Int>) {
            ui.waitUntil(6000) { ui.runOnUiThread { rendered.containsAll(expected) } }
            ui.runOnIdle { assertEquals(expected, rendered) }
        }
        val first = (1..4).toSet()
        loaded(first)
        ui.onNodeWithTag("covers").performScrollToIndex(60)
        loaded(first + (60..64))
        ui.runOnIdle { rendered.clear() }
        ui.onNodeWithTag("covers").performScrollToIndex(0)
        loaded(first)
    }

    @Test fun horizontalShelfRechecksClippingWhenItsParentScrolls() {
        lateinit var outer: LazyListState
        val rendered = mutableSetOf<Int>()
        val url = "android.resource://dev.cirrus.port.debug/" + R.drawable.default_album_artwork
        ui.runOnIdle {
            ui.activity.setContent {
                outer = rememberLazyListState()
                CompositionLocalProvider(LocalAdvancedEffects provides false) {
                    MotionColumn(Modifier.size(144.dp), state = outer) {
                        item {
                            MotionRow(Modifier.width(144.dp)) {
                                item {
                                    Column {
                                        repeat(6) { i ->
                                            ListArtwork(
                                                url, "Cover $i", Modifier.size(48.dp), listIndex = 0,
                                                onArtwork = { rendered.add(i) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        ui.waitUntil(6000) { ui.runOnUiThread { rendered.size >= 3 } }
        ui.runOnIdle {
            assertEquals(setOf(0, 1, 2), rendered)
            outer.requestScrollToItem(0, with(ui.density) { 144.dp.roundToPx() })
        }
        ui.waitUntil(6000) { ui.runOnUiThread { rendered.size == 6 } }
    }

    @Test fun aSliverOfRowPaddingDoesNotLoadArtworkUntilItActuallyEnters() {
        lateinit var list: LazyListState
        val rendered = mutableSetOf<Int>()
        val url = "android.resource://dev.cirrus.port.debug/" + R.drawable.default_album_artwork
        ui.runOnIdle {
            ui.activity.setContent {
                list = rememberLazyListState()
                CompositionLocalProvider(LocalAdvancedEffects provides false) {
                    MotionColumn(Modifier.width(144.dp).height(122.dp), state = list) {
                        items(10) { i ->
                            Box(Modifier.width(144.dp).height(60.dp), contentAlignment = Alignment.Center) {
                                ListArtwork(
                                    url, "Cover $i", Modifier.size(48.dp), listIndex = i,
                                    onArtwork = { rendered.add(i) },
                                )
                            }
                        }
                    }
                }
            }
        }
        ui.waitUntil(6000) { ui.runOnUiThread { rendered.size >= 2 } }
        ui.mainClock.advanceTimeBy(200)
        ui.runOnIdle {
            assertEquals(listOf(0, 1, 2), list.layoutInfo.visibleItemsInfo.map { it.index })
            assertEquals(setOf(0, 1), rendered)
            // The same three rows remain placed. Only the cover crosses the clip.
            list.requestScrollToItem(0, with(ui.density) { 12.dp.roundToPx() })
        }
        ui.waitUntil(5000) { ui.runOnUiThread { 2 in rendered } }
        ui.runOnIdle { assertEquals(setOf(0, 1, 2), rendered) }
    }

    @Test fun firstDragDoesNotSnapRowsMidEntrance() {
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        val hold = CompletableDeferred<Unit>()
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    list = rememberLazyListState()
                    scope = rememberCoroutineScope()
                    CompositionLocalProvider(
                        LocalAdvancedEffects provides true, LocalDirectionalListMotion provides true,
                    ) {
                        MotionColumn(Modifier.width(256.dp).height(240.dp), state = list) {
                            items(30) { i ->
                                Box(Modifier.fillMaxWidth().height(60.dp).listElementMotion()) {
                                    Spacer(Modifier.fillMaxSize().testTag("row-$i"))
                                }
                            }
                        }
                    }
                }
            }
            fun width() = ui.onNodeWithTag("row-1").fetchSemanticsNode().boundsInRoot.width
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(64)
            val before = width()
            ui.runOnIdle { scope.launch { list.scroll { scrollBy(12f); hold.await() } } }
            ui.mainClock.advanceTimeBy(48)
            val during = width()
            ui.mainClock.advanceTimeBy(320)
            val after = width()
            assertTrue("Expected continuous scale, got $before -> $during -> $after",
                before < during && during < after - .1f)
            ui.runOnIdle { assertEquals(12, list.firstVisibleItemScrollOffset) }
        } finally {
            hold.complete(Unit)
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun visibleRowsEnterOnLoadAndRefreshOnly() {
        lateinit var vertical: LazyListState
        lateinit var horizontal: LazyListState
        lateinit var scope: CoroutineScope
        var revision by mutableIntStateOf(0)
        ui.mainClock.autoAdvance = false
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    scope = rememberCoroutineScope()
                    vertical = rememberLazyListState()
                    horizontal = rememberLazyListState()
                    CompositionLocalProvider(
                        LocalCompactLayout provides false, LocalDirectionalListMotion provides true,
                    ) {
                        MicaBackground {
                            Column(
                                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                            ) {
                                MotionColumn(Modifier.width(288.dp).height(300.dp).testTag("list"), vertical, refreshKey = revision) {
                                    items(20) { i ->
                                        TrackRow(Track(i + 1L, "Studio $i", coverUrl = artwork(i)),
                                            {}, {}, showAlbum = false, showMoreButton = false)
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                                MotionRow(Modifier.width(288.dp).testTag("shelf"), horizontal, refreshKey = revision) {
                                    items(20) { i ->
                                        MediaCard("Album $i", "Cirrus", artwork(i), {},
                                            modifier = Modifier.width(144.dp).padding(4.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        fun point(name: String, right: Boolean = false): Offset {
            val node = ui.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode()
            return ui.runOnIdle {
                val c = node.layoutInfo.coordinates
                c.localToRoot(if (right) Offset(c.size.width.toFloat(), 0f) else Offset.Zero)
            }
        }
        fun width(name: String) = point(name, true).x - point(name).x
        val gates = mutableListOf<CompletableDeferred<Unit>>()
        fun hold(state: LazyListState, amount: Int) {
            val gate = CompletableDeferred<Unit>()
            gates += gate
            val delta = with(ui.density) { amount.dp.toPx() }
            ui.runOnIdle { scope.launch { state.scroll { scrollBy(delta); gate.await() } } }
        }
        fun frame(label: String, delta: Long = 352) {
            ui.mainClock.advanceTimeBy(delta)
            ui.waitForIdle()
            ui.captureDeviceFrame(label, "connection")
        }
        fun release() {
            gates.forEach { it.complete(Unit) }
            gates.clear()
            ui.mainClock.advanceTimeBy(368)
            ui.waitForIdle()
        }
        ui.waitForIdle()
        try {
            frame("lists-entrance", 96)
            val enteringWidth = width("Studio 0")
            val enteringX = point("Album 0").x
            frame("lists-ready", 480)
            val baseWidth = width("Studio 0")
            assertTrue("Entrance should scale a visible row", enteringWidth < baseWidth - .1f)
            assertTrue("A visible card slides from the right", enteringX > point("Album 0").x + 1f)
            hold(vertical, 30)
            hold(horizontal, 72)
            frame("lists-forward")
            val edgeTop = point("Studio 5").y
            val edgeLeft = point("Album 2").x
            assertEquals(baseWidth, width("Studio 0"), 1f)
            release()
            assertEquals(edgeTop, point("Studio 5").y, 1f)
            assertEquals(edgeLeft, point("Album 2").x, 1f)
            hold(vertical, 60)
            hold(horizontal, 144)
            frame("lists-next", 96)
            val nextWidth = width("Studio 1")
            val nextX = point("Album 2").x
            release()
            assertEquals(nextWidth, width("Studio 1"), 1f)
            assertEquals(nextX, point("Album 2").x, 1f)
            hold(vertical, -60)
            hold(horizontal, -144)
            frame("lists-back", 112)
            assertEquals(baseWidth, width("Studio 0"), 1f)
            assertEquals(edgeLeft, point("Album 2").x, 1f)
            release()
            ui.runOnIdle { revision++ }
            frame("lists-refresh", 96)
            assertTrue(width("Studio 0") < baseWidth - .1f)
            assertTrue(point("Album 2").x > edgeLeft + 1f)
            frame("lists-refreshed")
            assertEquals(baseWidth, width("Studio 0"), 1f)
            assertEquals(edgeLeft, point("Album 2").x, 1f)
        } finally {
            release()
            ui.mainClock.autoAdvance = true
        }
    }
}
