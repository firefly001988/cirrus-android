package dev.cirrus.port.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Systematic translation of `Composition/AcrylicComposition.cs`,
 * `Extensions/CompositionResourceExtensions.cs` and `Composition/DualStateBorderComposition.cs`.
 *
 * API 31+ samples a recorded sibling layer through a Gaussian blur. With no sibling (for
 * example a separate Android Popup window), tint a fully opaque base using the ambient palette.
 * Text and input content always render after the material pass.
 */
internal const val ACRYLIC_BLUR_RADIUS_DP = 30f
internal const val ACRYLIC_NOISE_OPACITY = 0.02f
internal const val ACRYLIC_NOISE_SIZE = 256
internal const val ACRYLIC_NOISE_SEED = 0x5EED
internal const val ACRYLIC_TINT_TRANSITION_MS = 500
internal const val ACRYLIC_SWITCH_MS = 167
internal const val ACRYLIC_HEADER_COLLAPSE_MS = 200
internal const val ACRYLIC_DIMENSION_MS = 400

/** `AcrylicComposition.PlayCrossFadeAnimation`: bezier(0.5,0 → 0,0.9). */
internal val ACRYLIC_SWITCH_EASING = CubicBezierEasing(0.5f, 0f, 0f, 0.9f)

/** `ForYouView.xaml.cs` / `LibraryView.xaml.cs` UpdateHeaders: `collapseHeader = offset >= 76`. */
internal val ACRYLIC_HEADER_COLLAPSE_THRESHOLD: Dp = 76.dp

/** `BuildDefaultThemeAwareAcrylicBrush` light/dark parameters. */
internal data class AcrylicTint(
    val tint: Color,
    val tintOpacity: Float,
    val tintLuminosityOpacity: Float,
    val fallbackColor: Color,
    val backdropOpacity: Float = .22f,
)

internal val LightAcrylic = AcrylicTint(
    tint = Color(0xFFFCFCFC),
    tintOpacity = 0f,
    tintLuminosityOpacity = 0.85f,
    fallbackColor = Color(0xFFF9F9F9),
)

internal val DarkAcrylic = AcrylicTint(
    tint = Color(0xFF2C2C2C),
    tintOpacity = 0.15f,
    tintLuminosityOpacity = 0.96f,
    fallbackColor = Color(0xFF2C2C2C),
)

internal fun acrylicTintFor(isDark: Boolean): AcrylicTint = if (isDark) DarkAcrylic else LightAcrylic

/** Leave slightly more of the blurred page visible under the player only. */
internal fun playerBarTint(isDark: Boolean): AcrylicTint =
    if (isDark) DarkAcrylic.copy(tintOpacity = .10f, tintLuminosityOpacity = .77f, backdropOpacity = .34f)
    else LightAcrylic.copy(tintLuminosityOpacity = .68f, backdropOpacity = .34f)

/**
 * `AcrylicComposition.GetTintOpacityModifier`: HSV V-based suppression around midpoint 0.50
 * (white max 0.45, midpoint max 0.90, black max 0.85).
 */
internal fun acrylicTintOpacityModifier(tint: Color): Float {
    val midPoint = 0.50f
    val whiteMaxOpacity = 0.45f
    val midPointMaxOpacity = 0.90f
    val blackMaxOpacity = 0.85f
    val r = tint.red
    val g = tint.green
    val b = tint.blue
    val v = max(r, max(g, b))
    val s = if (v == 0f) 0f else (v - min(r, min(g, b))) / v
    if (v == midPoint) return midPointMaxOpacity
    val lowestMaxOpacity: Float
    val maxDeviation: Float
    if (v > midPoint) {
        lowestMaxOpacity = whiteMaxOpacity
        maxDeviation = 1f - midPoint
    } else {
        lowestMaxOpacity = blackMaxOpacity
        maxDeviation = midPoint
    }
    var maxSuppression = midPointMaxOpacity - lowestMaxOpacity
    val normalizedDeviation = abs(v - midPoint) / maxDeviation
    if (s > 0f) maxSuppression *= max(1f - s * 2f, 0f)
    return midPointMaxOpacity - maxSuppression * normalizedDeviation
}

/** `AcrylicComposition.GetEffectiveTintColor().A / 255`. */
internal fun acrylicEffectiveTintAlpha(params: AcrylicTint): Float {
    val base = params.tint.alpha * params.tintOpacity
    return if (params.tintLuminosityOpacity >= 0f) {
        base
    } else {
        base * acrylicTintOpacityModifier(params.tint)
    }
}

/** `AcrylicComposition.GetLuminosityColor`: explicit luminosity opacity or derived from tint alpha. */
internal fun acrylicLuminosityAlpha(params: AcrylicTint): Float {
    if (params.tintLuminosityOpacity >= 0f) return params.tintLuminosityOpacity
    val tintAlpha = params.tint.alpha * params.tintOpacity
    // Compose uses normalized alpha, unlike Windows.UI.Color.A (0–255).
    return min(tintAlpha * (1.03f - 0.15f) + 0.15f, 1f).coerceIn(0f, 1f)
}

private var cachedNoise: ImageBitmap? = null

/** `AcrylicComposition.GetOrCreateNoiseSurface`: 256×256 deterministic RGB noise, seed 0x5EED. */
internal fun acrylicNoisePixels(): IntArray {
    val size = ACRYLIC_NOISE_SIZE
    val pixels = IntArray(size * size)
    var state = ACRYLIC_NOISE_SEED.toLong()
    for (i in pixels.indices) {
        state = (state * 1103515245L + 12345L) and 0x7FFFFFFFL
        val v = ((state ushr 16) and 0xFF).toInt()
        pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    return pixels
}

internal fun acrylicNoiseBitmap(): ImageBitmap {
    cachedNoise?.let { return it }
    val bitmap = Bitmap.createBitmap(
        acrylicNoisePixels(),
        ACRYLIC_NOISE_SIZE,
        ACRYLIC_NOISE_SIZE,
        Bitmap.Config.ARGB_8888,
    ).asImageBitmap()
    cachedNoise = bitmap
    return bitmap
}

/** Ambient field shared from `MicaBackground` / `IsolationBackground` into acrylic surfaces. */
internal data class AcrylicBackdrop(val colors: List<Color>)

// The system wallpaper palette arrives asynchronously. Invalidate only the
// surfaces using this fallback, not the entire page and its lazy rows.
internal val LocalAcrylicBackdrop = compositionLocalOf { AcrylicBackdrop(emptyList()) }

@Composable
internal fun ProvideAcrylicBackdrop(colors: List<Color>, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAcrylicBackdrop provides AcrylicBackdrop(colors)) {
        content()
    }
}

/** The upstream derived luminosity color clamps HSV value, retaining hue and saturation. */
internal fun acrylicLuminosityColor(params: AcrylicTint): Color {
    val c = params.tint
    val v = maxOf(c.red, c.green, c.blue)
    val target = if (params.tintLuminosityOpacity >= 0f) v else v.coerceIn(0.125f, 0.965f)
    val factor = if (v == 0f) 0f else target / v
    fun channel(value: Float) = if (v == 0f) target else value * factor
    return Color(channel(c.red), channel(c.green), channel(c.blue), acrylicLuminosityAlpha(params))
}

/**
 * Badges are shorter than the blur radius and never move relative to the image. Filter a small
 * neighborhood once when Coil delivers that artwork. No second request, GPU readback, or per-card
 * render pass while scrolling. Only moving backgrounds need a live BackdropLayer.
 */
internal fun badgeTone(bitmap: Bitmap, left: Boolean = false, bottom: Boolean = false): Color? {
    if (bitmap.isRecycled || bitmap.config == Bitmap.Config.HARDWARE) return null
    val dx = bitmap.width - 1
    val dy = bitmap.height - 1
    val radius = min(bitmap.width, bitmap.height) * if (bottom) 0.32f else 0.16f
    val weights = intArrayOf(1, 4, 6, 4, 1)
    var total = 0f
    var r = 0f
    var g = 0f
    var b = 0f
    for (i in weights.indices) for (j in weights.indices) {
        val x = (radius * i / 2f).toInt().coerceAtMost(dx)
        val y = (radius * j / 2f).toInt().coerceAtMost(dy)
        val pixel = bitmap.getPixel(if (left) x else dx - x, if (bottom) dy - y else y)
        val weight = (weights[i] * weights[j] * (pixel ushr 24)).toFloat()
        total += weight
        r += weight * (pixel ushr 16 and 255)
        g += weight * (pixel ushr 8 and 255)
        b += weight * (pixel and 255)
    }
    if (total == 0f) return null
    return Color(r / (255 * total), g / (255 * total), b / (255 * total))
}

@Composable
internal fun AcrylicSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
    tintOverride: AcrylicTint? = null,
    source: BackdropLayer? = null,
    staticBackdrop: Color? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val colors = LocalCirrusColors.current
    val field = if (source == null && staticBackdrop == null) LocalAcrylicBackdrop.current.colors else emptyList()
    val params = tintOverride ?: acrylicTintFor(colors.isDark)
    val enabled by animateFloatAsState(
        if (LocalAdvancedEffects.current) 1f else 0f,
        tween(ACRYLIC_SWITCH_MS, easing = ACRYLIC_SWITCH_EASING),
        label = "acrylicPolicy",
    )
    val tint by animateColorAsState(
        params.tint.copy(alpha = acrylicEffectiveTintAlpha(params)),
        tween(ACRYLIC_TINT_TRANSITION_MS, easing = FLYOUT_EASING),
        label = "acrylicTint",
    )
    val luminosity by animateColorAsState(
        acrylicLuminosityColor(params),
        tween(ACRYLIC_TINT_TRANSITION_MS, easing = FLYOUT_EASING),
        label = "acrylicLuminosity",
    )
    val fallback = params.fallbackColor.copy(alpha = 1f)
    Box(modifier.clip(shape).border(1.dp, colors.cardStroke, shape)) {
        val background = when {
            enabled <= 0f -> Modifier.drawBehind { drawRect(fallback) }
            source != null -> Modifier.blurredBackdrop(source, fallback)
            staticBackdrop != null -> Modifier.drawBehind { drawRect(staticBackdrop) }
            else -> Modifier.drawBehind {
                // Never leak a crisp label through an unblurred surface.
                drawRect(fallback)
                if (field.size >= 2) drawRect(Brush.verticalGradient(field), alpha = params.backdropOpacity)
            }
        }
        Box(Modifier.matchParentSize().then(background).drawBehind {
            if (enabled > 0f) {
                if (source != null || staticBackdrop != null) {
                    // Win2D's Color / Luminosity names are swapped in Composition (see upstream).
                    drawRect(luminosity, blendMode = BlendMode.Luminosity)
                    drawRect(tint, blendMode = BlendMode.Color)
                } else {
                    drawRect(tint)
                }
                drawTiledNoise(ACRYLIC_NOISE_OPACITY)
                if (enabled < 1f) drawRect(fallback, alpha = 1f - enabled)
            }
        })
        content()
    }
}

private val noiseBrush by lazy {
    ShaderBrush(ImageShader(acrylicNoiseBitmap(), TileMode.Repeated, TileMode.Repeated))
}

internal fun DrawScope.drawTiledNoise(alpha: Float) {
    if (alpha > 0f) drawRect(noiseBrush, alpha = alpha)
}
