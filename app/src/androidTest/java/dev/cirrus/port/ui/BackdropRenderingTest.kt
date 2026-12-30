package dev.cirrus.port.ui

import android.graphics.Bitmap
import android.graphics.Color as Pixel
import android.os.Build
import android.util.Log
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import dev.cirrus.port.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/** Synthetic stripes distinguish real low-pass filtering from a transparent or flat overlay. */
class BackdropRenderingTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun blurRemovesStripesButPreservesColorAndSharpForeground() {
        val hardware = ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = false) {
                    CompositionLocalProvider(LocalAdvancedEffects provides true) {
                        val layer = rememberBackdropLayer()
                        Box(Modifier.fillMaxSize()) {
                            Canvas(Modifier.fillMaxSize().recordBackdrop(layer)) {
                                drawRect(Color.Black)
                                val stripe = 6.dp.toPx()
                                var x = 0f
                                while (x < size.width) {
                                    val tone = if (x < size.width / 2) Color.Red else Color.Blue
                                    drawRect(tone, Offset(x, 0f), Size(stripe, size.height))
                                    x += stripe * 2
                                }
                            }
                            // Remove tint from the test to measure the underlying filter directly.
                            AcrylicSurface(
                                modifier = Modifier.align(Alignment.Center).fillMaxWidth().height(112.dp),
                                source = layer,
                                tintOverride = AcrylicTint(Color.Gray, 0f, 0f, Color.Gray),
                            ) {
                                Box(Modifier.align(Alignment.Center).size(20.dp).background(Color.White))
                            }
                        }
                    }
                }
            }
            ui.activity.window.decorView.isHardwareAccelerated
        }
        ui.waitForIdle()
        val image = ui.onRoot().captureToImage().asAndroidBitmap()
        val pixels = if (image.config == Bitmap.Config.HARDWARE) image.copy(Bitmap.Config.ARGB_8888, false) else image
        val width = pixels.width
        val middle = pixels.height / 2
        val left = width / 6 until width / 3
        val right = width * 2 / 3 until width * 5 / 6
        fun span(xs: IntRange, y: Int, channel: (Int) -> Int): IntRange {
            val values = xs.map { channel(pixels.getPixel(it, y)) }
            return values.min()..values.max()
        }
        val raw = span(left, middle / 2, Pixel::red)
        val filtered = span(left, middle, Pixel::red)
        val blue = span(right, middle, Pixel::blue)
        val foreground = pixels.getPixel(width / 2, middle)
        Log.i("CirrusBackdrop", "raw=$raw filtered=$filtered blue=$blue hardware=$hardware")
        assertTrue("Uncovered stripes must be visible: $raw", raw.last - raw.first > 220)
        assertTrue("Fine edges must not leak: $filtered", filtered.last - filtered.first < 32)
        assertTrue("Foreground must remain white", Pixel.green(foreground) > 245)
        if (Build.VERSION.SDK_INT >= 31 && hardware) {
            assertTrue("Left red must survive filtering: $filtered", filtered.first > 75)
            assertTrue("Right blue must survive filtering: $blue", blue.first > 75)
            assertTrue("Left field must stay red", span(left, middle, Pixel::blue).last < 40)
            assertTrue("Right field must stay blue", span(right, middle, Pixel::red).last < 40)
        } else {
            assertTrue("Legacy devices must use a neutral opaque fallback", abs(filtered.first - 128) < 12)
            assertTrue("Fallback must not include striped content", abs(blue.first - 128) < 12)
        }
    }
}
