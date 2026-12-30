package dev.cirrus.port.ui

import android.app.WallpaperManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.exp

/** MainWindow.xaml uses one opaque Mica BaseAlt field underneath the transparent shell. */
@Composable
internal fun MicaBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val theme = LocalCirrusColors.current
    val enabled = LocalAdvancedEffects.current
    val wallpaper = if (Build.VERSION.SDK_INT >= 27) rememberWallpaperColors() else emptyList()
    val field = remember(theme.isDark, wallpaper) { micaPalette(theme.isDark, wallpaper) }
    val visible = if (enabled) field else emptyList()
    ProvideAcrylicBackdrop(visible) {
        Box(modifier.fillMaxSize().background(theme.mica)) {
            // Animate only the background. A theme or policy change must not remount the navigation tree.
            Crossfade(
                targetState = visible,
                animationSpec = tween(ACRYLIC_SWITCH_MS, easing = ACRYLIC_SWITCH_EASING),
                label = "micaPolicy",
            ) { palette ->
                if (palette.isNotEmpty()) MicaField(palette, Modifier.fillMaxSize())
            }
            content()
        }
    }
}

/** Shared opaque material. Only the background gets the colour field and grain. */
@Composable
internal fun MicaField(palette: List<Color>, modifier: Modifier) {
    val bitmap = remember(palette) {
        Bitmap.createBitmap(
            micaPixels(palette), MICA_GRID, MICA_GRID, Bitmap.Config.ARGB_8888,
        ).asImageBitmap()
    }
    Image(
        bitmap, contentDescription = null, contentScale = ContentScale.FillBounds,
        filterQuality = FilterQuality.Low,
        modifier = modifier.drawWithContent {
            drawContent()
            drawTiledNoise(ACRYLIC_NOISE_OPACITY * .5f)
        },
    )
}

/** Android exposes a palette without wallpaper-file or storage permission. No screenshots are read. */
@RequiresApi(27)
@Composable
private fun rememberWallpaperColors(): List<Color> {
    val context = LocalContext.current
    val manager = remember(context) { runCatching { WallpaperManager.getInstance(context) }.getOrNull() }
        ?: return emptyList()
    var colors by remember(manager) { mutableStateOf<List<Color>>(emptyList()) }
    fun palette(value: android.app.WallpaperColors?) =
        listOfNotNull(value?.primaryColor, value?.secondaryColor, value?.tertiaryColor).map { Color(it.toArgb()) }
    LaunchedEffect(manager) {
        val initial = withContext(Dispatchers.IO) {
            runCatching { manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
        }
        if (colors.isEmpty()) colors = palette(initial)
    }
    DisposableEffect(manager) {
        val listener = WallpaperManager.OnColorsChangedListener { value, which ->
            if (which and WallpaperManager.FLAG_SYSTEM != 0) colors = palette(value)
        }
        runCatching { manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { manager.removeOnColorsChangedListener(listener) } }
    }
    return colors
}

/** Keep the original Cirrus blue, lilac and warm/cyan anchors on monochrome or absent wallpapers.
 * Only chroma enters the field, so neither black nor white wallpaper can invert title-bar contrast.
 */
internal fun micaPalette(dark: Boolean, wallpaper: List<Color>): List<Color> {
    val anchors = if (dark) {
        listOf(Color(0xFF233A51), Color(0xFF342C44), Color(0xFF19353A), Color(0xFF202020))
    } else {
        listOf(Color(0xFFD0E9FF), Color(0xFFE6DBFC), Color(0xFFFCE6DD), Color(0xFFF3F3F3))
    }
    return anchors.mapIndexed { i, base ->
        val sample = wallpaper.getOrNull(i) ?: return@mapIndexed base
        val mean = (sample.red + sample.green + sample.blue) / 3f
        fun tone(value: Float, channel: Float) =
            (value + (channel - mean).coerceIn(-0.35f, 0.35f) * 0.15f).coerceIn(0f, 1f)
        Color(tone(base.red, sample.red), tone(base.green, sample.green), tone(base.blue, sample.blue))
    }
}

// Normalized Gaussian interpolation approximates a heavily defocused wallpaper. The opaque result
// is built once per palette, then bilinearly sampled at the window size, including on API 26–30.
internal const val MICA_GRID = 96
internal fun micaPixels(palette: List<Color>): IntArray {
    fun weight(x: Float, y: Float) = exp(-4f * (x * x + y * y))
    val (a, b, c, neutral) = palette
    return IntArray(MICA_GRID * MICA_GRID) { i ->
        val x = (i % MICA_GRID).toFloat() / (MICA_GRID - 1)
        val y = (i / MICA_GRID).toFloat() / (MICA_GRID - 1)
        val wa = weight(x - 0.06f, y - 0.02f)
        val wb = weight(x - 0.98f, y - 0.22f)
        val wc = weight(x - 0.42f, y - 1.02f)
        val wn = weight(x - 0.35f, y - 0.54f)
        val sum = wa + wb + wc + wn
        Color(
            (a.red * wa + b.red * wb + c.red * wc + neutral.red * wn) / sum,
            (a.green * wa + b.green * wb + c.green * wc + neutral.green * wn) / sum,
            (a.blue * wa + b.blue * wb + c.blue * wc + neutral.blue * wn) / sum,
        ).toArgb()
    }
}
