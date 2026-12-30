package dev.cirrus.port

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercise the same full-bleed adaptive layers at each legacy launcher density.
 * With "-e exportIcons true", also emit the ten Android-rendered fallback resources. */
class LauncherAssetsTest {
    @Test fun launcherMasksStayDistinctAtEveryDensity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val write = InstrumentationRegistry.getArguments().getString("exportIcons") == "true"
        val sizes = mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)
        for ((bucket, side) in sizes) {
            val plate = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val base = Canvas(plate)
            val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
            val extra = side / 4
            for (layer in listOfNotNull(icon.background, icon.foreground)) {
                layer.setBounds(-extra, -extra, side + extra, side + extra)
                layer.draw(base)
            }
            // Check all three contours, including a square before masking. A circle
            // inset to the Android adaptive icon safe zone must enclose the mark.
            val center = side / 2f
            var colored = 0
            for (y in 0 until side) for (x in 0 until side) {
                val pixel = plate.getPixel(x, y)
                assertEquals(255, Color.alpha(pixel))
                val radius = kotlin.math.hypot(x + .5f - center, y + .5f - center)
                if (Color.red(pixel) < 205) {
                    colored++
                    assertTrue("$bucket clipped mark at ($x,$y)", radius <= side * 33f / 72f + 1)
                }
                if (radius > center) assertTrue(Color.red(pixel) > 245)
            }
            assertTrue("missing artwork", colored > side * side / 5)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(plate, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            for (round in listOf(false, true)) {
                val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                val corner = side * if (round) .5f else .23f
                Canvas(bitmap).drawRoundRect(0f, 0f, side.toFloat(), side.toFloat(), corner, corner, paint)
                assertEquals(0, bitmap.getPixel(0,0) ushr 24)
                assertEquals(255, bitmap.getPixel(side / 2, side / 2) ushr 24)
                val shoulder = bitmap.getPixel(side / 11, side / 11) ushr 24
                if (round) assertEquals(0, shoulder) else assertTrue(shoulder > 200)
                if (write) {
                    val dir = File(context.filesDir, "launcher/mipmap-$bucket").apply { mkdirs() }
                    val name = if (round) "ic_launcher_round.png" else "ic_launcher.png"
                    File(dir, name).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }
                bitmap.recycle()
            }
            plate.recycle()
        }
    }
}
