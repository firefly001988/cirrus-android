package dev.cirrus.port.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import coil.imageLoader
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistDetail
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Inspect the first frame on return, including while cold requests are
 * still gated. A later success or a disabled crossfade cannot pass this check. */
class ArtworkReturnTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun swatch(color: Int): File {
        val file = File.createTempFile("artwork-return-", ".png", ui.activity.cacheDir)
        val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }

    private fun isRed(label: String): Boolean {
        val pixels = ui.onNodeWithContentDescription(label, useUnmergedTree = true).captureToImage().toPixelMap()
        val c = pixels[pixels.width / 2, pixels.height / 2]
        return c.red > .8f && c.green < .25f && c.blue < .25f
    }

    private fun checkReturn(vertical: Boolean, short: Boolean, evict: Boolean) {
        val file = swatch(0xffed1212.toInt())
        val url = Uri.fromFile(file).toString()
        val label = if (short) "Track" else "Release"
        val tracks = if (short) listOf(Track(1, label, coverUrl = url)) else emptyList()
        lateinit var outer: LazyListState
        lateinit var inner: LazyListState
        var forgotten = false
        var available by mutableStateOf(true)
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    CirrusTheme {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            outer = rememberLazyListState()
                            MotionColumn(Modifier.size(180.dp, 140.dp), state = outer) {
                                item("shelf") {
                                    inner = rememberLazyListState()
                                    MotionRow(
                                        state = inner, trackCovers = if (available) tracks else emptyList(),
                                        modifier = Modifier.size(180.dp, 140.dp),
                                    ) {
                                        item("first") {
                                            DisposableEffect(Unit) { onDispose { forgotten = true } }
                                            val src = if (available) url else ""
                                            ListArtwork(
                                                src, label, Modifier.size(120.dp),
                                                side = if (short) 48.dp else null,
                                                listIndex = if (short) 0 else null,
                                            )
                                        }
                                        items(40) { Spacer(Modifier.size(120.dp)) }
                                    }
                                }
                                items(40) { Spacer(Modifier.size(124.dp)) }
                            }
                        }
                    }
                }
            }
            ui.waitForIdle()
            ui.waitUntil(7000) { isRed(label) }
            val state = if (vertical) outer else inner
            ui.runOnIdle { state.requestScrollToItem(24) }
            ui.waitForIdle()
            ui.onNodeWithContentDescription(label, useUnmergedTree = true).assertDoesNotExist()
            assertTrue("The original item must be discarded", forgotten)
            if (evict) {
                val cache = requireNotNull(ui.activity.imageLoader.memoryCache)
                cache.keys.filter { it.key.contains(file.name) }.forEach(cache::remove)
                assertTrue(file.delete())
            }
            ui.mainClock.autoAdvance = false
            ui.runOnIdle { state.requestScrollToItem(0) }
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            assertTrue("First frame contained the placeholder: vertical=$vertical short=$short evict=$evict", isRed(label))
            ui.mainClock.autoAdvance = true
            ui.mainClock.advanceTimeBy(600)
            ui.waitForIdle()
            assertTrue("A failed refresh must not replace a working cover", isRed(label))
            ui.runOnIdle { available = false }
            ui.waitForIdle()
            assertFalse("A recycled item showed a different track's cover", isRed(label))
        } finally {
            ui.mainClock.autoAdvance = true
            file.delete()
        }
    }

    @Test fun artistTracksAndSinglesKeepTheirImagesAcrossBothScrollAxes() {
        val vm = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val redTrack = swatch(0xffed1212.toInt())
        val redAlbum = swatch(0xffe41010.toInt())
        val blue = swatch(0xff2148ed.toInt())
        val other = Uri.fromFile(blue).toString()
        val detail = ArtistDetail(
            ArtistRef(30, "Studio"),
            tracks = List(98) { i ->
                Track(500L + i, "Song $i", coverUrl = if (i == 3) Uri.fromFile(redTrack).toString() else other)
            },
            albums = List(23) { i ->
                AlbumRef(150L + i, "Record $i", if (i == 4) Uri.fromFile(redAlbum).toString() else other,
                    type = if (i < 4) "Album" else "EP")
            },
            trackCount = 98, albumCount = 23,
        )
        try {
            ui.runOnIdle {
                ui.activity.setContent {
                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val scale = minOf(constraints.maxWidth / 820f, constraints.maxHeight / 335f)
                        CompositionLocalProvider(
                            LocalDensity provides Density(scale), LocalCompactLayout provides false,
                        ) {
                            CirrusTheme {
                                Box(Modifier.size(820.dp, 335.dp)) { ArtistDetailContent(vm, detail) }
                            }
                        }
                    }
                }
            }
            val vertical = ui.onNode(
                hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
            )
            fun shelf(label: String) = ui.onNode(
                hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
                    and hasAnyDescendant(hasContentDescription(label)),
                useUnmergedTree = true,
            )
            fun jump(node: SemanticsNodeInteraction, index: Int) {
                node.performScrollToIndex(index)
                ui.mainClock.advanceTimeByFrame()
                ui.waitForIdle()
            }
            fun hasGone(label: String) = ui.onNodeWithContentDescription(label, useUnmergedTree = true).assertDoesNotExist()
            ui.waitForIdle()
            vertical.performScrollToIndex(1)
            ui.waitUntil(7000) { isRed("Song 3") }
            vertical.performScrollToIndex(3)
            ui.waitUntil(7000) { isRed("Record 4") }
            hasGone("Song 3")
            ui.mainClock.autoAdvance = false
            repeat(3) {
                jump(shelf("Record 4"), 11)
                hasGone("Record 4")
                jump(shelf("Record 15"), 0)
                assertTrue("EP vanished during a horizontal return", isRed("Record 4"))
                jump(vertical, 1)
                hasGone("Record 4")
                assertTrue("Song art vanished after returning to the first grid", isRed("Song 3"))
                jump(vertical, 3)
                assertTrue("EP vanished after returning to the shelf", isRed("Record 4"))
            }
        } finally {
            ui.mainClock.autoAdvance = true
            listOf(redTrack, redAlbum, blue).forEach { it.delete() }
        }
    }

    @Test fun aLargePosterCannotDisplaceTheEntirePreviewBudget() {
        val budget = 128 * 1024
        val memory = ArtworkMemory(budget)
        val assets = List(12) { index ->
            Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).apply {
                eraseColor(if (index == 0) 0xffed1212.toInt() else 0xff2148ed.toInt())
            }
        }
        ui.runOnIdle {
            ui.activity.setContent { LaunchedEffect(memory) { memory.compact() } }
            assets.forEachIndexed { index, bitmap ->
                memory.loaded(
                    ArtworkMemory.Target("album-$index", null, false), null,
                    BitmapDrawable(ui.activity.resources, bitmap),
                )
            }
        }
        // Only two 96px images fit in the recent pool. The older albums
        // must still be available after their original bitmaps are reclaimed.
        ui.waitUntil(6000) { memory.retainedBytes >= (2 * 96 * 96 + 10 * 16 * 16) * 4 }
        ui.runOnIdle {
            assertTrue(memory.retainedBytes in 1..budget)
            assets.forEach { it.recycle() }
            val oldest = requireNotNull(memory.preview("album-0"))
            val latest = requireNotNull(memory.preview("album-11"))
            assertEquals(16, oldest.width)
            assertEquals(96, latest.width)
            assertTrue(android.graphics.Color.red(oldest.getPixel(0, 0)) > 200)
            assertTrue(android.graphics.Color.blue(latest.getPixel(0, 0)) > 200)
            assertNull(memory.preview("unseen"))
        }
    }

    @Test fun verticalRoundTripRemembersAnUnmountedShelf() = checkReturn(true, false, false)
    @Test fun horizontalRoundTripKeepsArtEvenIfTheOriginalIsGone() = checkReturn(false, false, true)
    @Test fun remountedShortGridKeepsArtEvenIfTheOriginalIsGone() = checkReturn(true, true, true)
}
