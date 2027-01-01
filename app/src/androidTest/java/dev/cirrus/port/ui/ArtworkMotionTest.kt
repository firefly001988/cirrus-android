package dev.cirrus.port.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.memory.MemoryCache
import dev.cirrus.port.MainActivity
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ArtworkMotionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun prefetchedAlbumFadesOnFirstPaintOnly() = checkWarmPaint(true)
    @Test fun reducedMotionDisplaysTheSamePrefetchImmediately() = checkWarmPaint(false)

    private fun checkWarmPaint(animate: Boolean) {
        lateinit var list: LazyListState
        lateinit var owner: TrackScroll
        val url = "fixture-58-$animate"
        val cache = requireNotNull(ui.activity.imageLoader.memoryCache)
        val key = MemoryCache.Key(url)
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(0xffed1212.toInt()) }
        fun red(): Float {
            val pixels = ui.onNodeWithContentDescription("First album").captureToImage().toPixelMap()
            val c = pixels[pixels.width / 2, pixels.height / 2]
            return c.red - c.blue
        }
        fun jump(slot: Int) {
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(slot)
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
        }
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    CompositionLocalProvider(LocalAdvancedEffects provides animate) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            list = rememberLazyListState()
                            MotionRow(Modifier.size(200.dp, 120.dp), state = list) {
                                items(40, key = { it }) { i ->
                                    owner = requireNotNull(LocalTrackScroll.current)
                                    if (i == 16) ListArtwork(url, "First album", Modifier.size(120.dp))
                                    else Spacer(Modifier.size(120.dp))
                                }
                            }
                        }
                    }
                }
            }
            ui.waitForIdle()
            ui.runOnIdle {
                cache[key] = MemoryCache.Value(bitmap)
                owner.memory.loaded(ArtworkMemory.Target(url, null, false), key, BitmapDrawable(ui.activity.resources, bitmap))
            }
            ui.mainClock.autoAdvance = false
            ui.mainClock.advanceTimeBy(650)
            ui.runOnIdle { assertFalse(owner.memory.hasShown(url)) }
            jump(16)
            val start = red()
            ui.mainClock.advanceTimeBy(80)
            val mid = red()
            ui.mainClock.advanceTimeBy(144)
            val end = red()
            if (animate) {
                assertTrue("Expected a real transition: $start $mid $end", start + .1f < mid && mid + .1f < end)
            } else assertEquals(end, start, .025f)
            assertTrue(end > .8f)
            repeat(3) {
                jump(35)
                ui.onNodeWithContentDescription("First album").assertDoesNotExist()
                jump(16)
                assertEquals("A returning image must not restart", end, red(), .025f)
            }
        } finally {
            ui.mainClock.autoAdvance = true
            cache.remove(key)
        }
    }

    @Test fun timeSpentWaitingForDecodeDoesNotConsumeTheFade() {
        lateinit var painter: ArtworkPainter
        lateinit var owner: TrackScroll
        val url = "late-decode"
        val first = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(0xffff0000.toInt()) }
        val full = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(0xffff0000.toInt()) }
        val host = ui.activity
        fun red(): Float {
            val pixels = ui.onNodeWithContentDescription("Late cover").captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2].red
        }
        ui.runOnIdle {
            host.setContent {
                MotionRow(Modifier.size(120.dp)) {
                    item {
                        owner = requireNotNull(LocalTrackScroll.current)
                        painter = remember {
                            ArtworkPainter(
                                owner, url, ColorPainter(Color.Black), true, true, ContentScale.Crop, null,
                            ).apply { exposed = true }
                        }
                        Image(painter, "Late cover", Modifier.size(120.dp))
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        try {
            ui.mainClock.advanceTimeBy(1600)
            assertTrue(red() < .02f)
            ui.runOnIdle {
                assertFalse(owner.memory.hasShown(url))
                painter.accept(BitmapDrawable(host.resources, first))
            }
            ui.mainClock.advanceTimeByFrame()
            val start = red()
            ui.mainClock.advanceTimeBy(64)
            val mid = red()
            ui.runOnIdle { painter.accept(BitmapDrawable(host.resources, full)) }
            ui.mainClock.advanceTimeByFrame()
            val afterUpgrade = red()
            ui.mainClock.advanceTimeBy(150)
            val end = red()
            assertTrue("Decode consumed the transition: $start $mid $end", start < .30f && mid in 0.30f..0.80f && end > .98f)
            assertTrue("Upgrading resolution reset the fade", afterUpgrade >= mid && afterUpgrade < .95f)
            ui.runOnIdle { assertFalse(owner.clock.running) }
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun aPrefetchBehindTheViewportClipStillOwnsItsFirstFade() {
        val url = "offscreen-release"
        val cache = requireNotNull(ui.activity.imageLoader.memoryCache)
        val key = MemoryCache.Key(url)
        val bitmap = Bitmap.createBitmap(70, 70, Bitmap.Config.ARGB_8888).apply { eraseColor(0xffed1212.toInt()) }
        var put by mutableStateOf(false)
        lateinit var motion: TrackScroll
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        MotionRow(Modifier.size(192.dp, 100.dp)) {
                            item {
                                motion = requireNotNull(LocalTrackScroll.current)
                                Spacer(Modifier.size(184.dp, 80.dp))
                            }
                            item {
                                Box(Modifier.size(120.dp, 80.dp).padding(start = 24.dp)) {
                                    if (put) ListArtwork(url, "Preheated", Modifier.size(80.dp))
                                }
                            }
                            item { Spacer(Modifier.size(150.dp, 80.dp)) }
                        }
                    }
                }
            }
            ui.waitForIdle()
            ui.runOnIdle {
                cache[key] = MemoryCache.Value(bitmap)
                motion.memory.loaded(ArtworkMemory.Target(url, null, false), key, BitmapDrawable(ui.activity.resources, bitmap))
                put = true
            }
            ui.onNodeWithContentDescription("Preheated").assertExists().assertIsNotDisplayed()
            ui.mainClock.advanceTimeBy(420)
            ui.runOnIdle { assertFalse(motion.memory.hasShown(url)) }
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
            ui.onNodeWithContentDescription("Preheated").assertIsDisplayed()
            ui.waitUntil(3000) { ui.runOnUiThread { motion.memory.hasShown(url) } }
        } finally {
            cache.remove(key)
        }
    }

    @Test fun failedSpeculationStopsButTheVisibleRowCanRetry() {
        val files = List(2) { File.createTempFile("unreadable-cover", ".png", ui.activity.cacheDir) }
        val urls = files.map { Uri.fromFile(it).toString() }
        val side = with(ui.density) { 48.dp.roundToPx() }
        val feed = ArtworkFeed(2, side, firstSlot = 1) { urls[it] }
        val rendered = mutableSetOf<Int>()
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    MotionColumn(Modifier.size(128.dp, 96.dp), artwork = feed, animateItems = false) {
                        item { Spacer(Modifier.size(120.dp, 120.dp)) }
                        items(2) { i ->
                            ListArtwork(
                                urls[i], "Recovered $i", Modifier.size(48.dp), side = 48.dp,
                                listIndex = i + 1, onArtwork = { rendered += i },
                            )
                        }
                    }
                }
            }
            ui.waitUntil(5000) { ui.runOnUiThread { urls.none(feed::canPrefetch) } }
            ui.runOnIdle { assertTrue(rendered.isEmpty()) }
            val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff018fe3.toInt())
            for (f in files) f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            ui.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
            ui.waitUntil(5000) { ui.runOnUiThread { rendered.size == 2 } }
            ui.onNodeWithContentDescription("Recovered 1").assertIsDisplayed()
        } finally {
            files.forEach { it.delete() }
        }
    }

    @Test fun horizontalFeedFollowsTheLeadingEdgeAndReversesWithTheFinger() {
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        lateinit var motion: TrackScroll
        val picks = mutableListOf<Triple<Int, Int, Int>>()
        val feed = ArtworkFeed(200, 120, rows = 2, poster = true) { record ->
            val visible = list.layoutInfo.visibleItemsInfo
            val side = motion.direction
            val next = if (side > 0) visible.last().index + 1 else visible.first().index - 1
            picks.add(Triple(side, next, record / 2))
            "" // Inspect the actual lookups without making requests.
        }
        ui.runOnIdle {
            ui.activity.setContent {
                list = rememberLazyListState(20)
                scope = rememberCoroutineScope()
                MotionRow(Modifier.size(240.dp, 100.dp), state = list, posters = feed) {
                    items(100) {
                        motion = requireNotNull(LocalTrackScroll.current)
                        Spacer(Modifier.size(80.dp, 96.dp))
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        val unit = with(ui.density) { 3.dp.toPx() }
        try {
            ui.runOnIdle {
                assertTrue("Speculated while stationary", picks.isEmpty())
                scope.launch {
                    list.scroll {
                        repeat(67) { withFrameNanos { }; scrollBy(unit) }
                        repeat(61) { withFrameNanos { }; scrollBy(-unit) }
                    }
                }
            }
            ui.mainClock.advanceTimeBy(2350)
            ui.runOnIdle {
                assertEquals(setOf(-1, 1), picks.map { it.first }.toSet())
                assertTrue("Looked up an unrelated column: $picks", picks.all { it.second == it.third })
                val firstBack = picks.indexOfFirst { it.first == -1 }
                assertTrue("Kept warming the old direction", picks.drop(firstBack).all { it.first == -1 })
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun deceleratingGestureLoadsVisibleCoversBeforeRelease() {
        lateinit var list: LazyListState
        lateinit var scope: CoroutineScope
        val hold = CompletableDeferred<Unit>()
        val admitted = mutableListOf<Pair<Int, ArtworkPace>>()
        ui.runOnIdle {
            ui.activity.setContent {
                list = rememberLazyListState()
                scope = rememberCoroutineScope()
                MotionColumn(Modifier.size(210.dp, 240.dp), state = list) {
                    items(300) { i ->
                        val owner = requireNotNull(LocalTrackScroll.current)
                        val cover = remember(owner, i) { owner.Cover("art-$i", i) }
                        if (cover.ready) DisposableEffect(cover) {
                            if (list.isScrollInProgress) admitted += i to owner.pace
                            cover.finish()
                            onDispose {}
                        }
                        Spacer(Modifier.size(48.dp).onPlaced(cover::placed))
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        val unit = with(ui.density) { 1.dp.toPx() }
        try {
            ui.runOnIdle {
                scope.launch {
                    list.scroll {
                        repeat(12) { withFrameNanos { }; scrollBy(120 * unit) }
                        repeat(28) { withFrameNanos { }; scrollBy(3 * unit) }
                        hold.await()
                    }
                }
            }
            ui.mainClock.advanceTimeBy(144)
            ui.runOnIdle { assertTrue("Transient rows started: $admitted", admitted.isEmpty()) }
            ui.mainClock.advanceTimeBy(390)
            ui.runOnIdle {
                assertTrue(list.isScrollInProgress)
                assertTrue("Never resumed during inertia: $admitted",
                    admitted.any { it.second == ArtworkPace.Slow || it.second == ArtworkPace.Cruise })
                assertTrue(admitted.all { it.first >= 29 })
            }
        } finally {
            hold.complete(Unit)
            ui.mainClock.autoAdvance = true
        }
    }
}
