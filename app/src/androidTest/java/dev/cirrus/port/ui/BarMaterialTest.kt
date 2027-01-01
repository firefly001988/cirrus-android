package dev.cirrus.port.ui

import android.os.Build
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.MainActivity
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A fixed two-tone field makes changes to the player material measurable. */
class BarMaterialTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    // A separate restart scope mirrors AcrylicSurface reading its palette.
    @Composable
    private fun MaterialReader(onRead: (List<Color>) -> Unit) {
        val current = LocalAcrylicBackdrop.current.colors
        SideEffect { onRead(current) }
    }

    @Test fun wallpaperChangeUpdatesTheMaterialWithoutRebuildingTrackRows() {
        var palette by mutableStateOf(listOf(Color.Blue, Color.White))
        var seen: List<Color>? = null
        var rows = 0

        // The same page stays mounted as the asynchronous palette arrives.
        val page: @Composable () -> Unit = {
            Column {
                MaterialReader { seen = it }
                MotionColumn {
                    item {
                        SideEffect { rows++ }
                        TrackRow(Track(42, "曲目"), onNavigate = {}, onClick = {}, showCover = false)
                    }
                }
            }
        }
        ui.runOnIdle {
            ui.activity.setContent { ProvideAcrylicBackdrop(palette, page) }
        }
        val before = ui.runOnIdle {
            assertEquals(palette, seen)
            assertTrue(rows > 0)
            palette = listOf(Color.Red, Color.Black)
            rows
        }
        ui.runOnIdle {
            assertEquals(palette, seen)
            assertEquals("Palette recomposed page content", before, rows)
        }
    }

    @Test fun playerAllowsMoreColourThroughWithoutDimmingItsForeground() {
        var player by mutableStateOf(false)
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    val colors = listOf(Color(0xff115fa2), Color(0xff7555b6), Color(0xffda8c95))
                    val layer = rememberBackdropLayer()
                    ProvideAcrylicBackdrop(colors) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Box(Modifier.fillMaxSize().recordBackdrop(layer).background(Brush.horizontalGradient(colors)))
                            Column(
                                Modifier.widthIn(max = 800.dp).fillMaxWidth().padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                for (dark in listOf(false, true)) {
                                    CirrusTheme(darkTheme = dark) {
                                        AcrylicSurface(
                                            Modifier.fillMaxWidth().height(60.dp), source = layer,
                                            tintOverride = if (player) playerBarTint(dark) else acrylicTintFor(dark),
                                        ) {
                                            Row(
                                                Modifier.align(Alignment.CenterStart).padding(start = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                CirrusIcon(Glyphs.Disc, size = 24.dp)
                                                Text(if (dark) "深色" else "浅色", fontSize = 14.sp, color = LocalCirrusColors.current.textPrimary)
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
        fun samples(label: String): Pair<Float, Float> {
            ui.mainClock.advanceTimeBy(640)
            ui.captureDeviceFrame(label, "appearance")
            val pixels = ui.onRoot().captureToImage().toPixelMap()
            val dy = with(ui.density) { 42.dp.roundToPx() }
            fun luma(y: Int) = (-4..4).map { pixels[pixels.width / 2 + it, y].luminance() }.average().toFloat()
            return luma(pixels.height / 2 - dy) to luma(pixels.height / 2 + dy)
        }
        val original = samples("material-original")
        ui.runOnIdle { player = true }
        val current = samples("material-player")
        if (Build.VERSION.SDK_INT >= 31 && ui.activity.window.decorView.isHardwareAccelerated) {
            assertTrue("Light should show more of the backdrop $original -> $current", current.first < original.first)
            assertTrue("Dark should show more of the backdrop $original -> $current", current.second > original.second)
        }
    }
}
