package dev.cirrus.port

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.Color
import java.io.File

/** A unique URI forces the real cold Coil path. No network, account or audio needed. */
internal inline fun Context.withTestArtwork(width: Int, height: Int, test: (String) -> Unit) {
    val file = File.createTempFile("cirrus-art-", ".png", cacheDir)
    try {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xffe23883.toInt())
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        test(Uri.fromFile(file).toString())
    } finally {
        file.delete()
    }
}

internal fun Color.isTestArtwork() = red > .80f && green < .30f && blue in 0.42f..0.60f
