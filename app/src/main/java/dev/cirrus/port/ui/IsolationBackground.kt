package dev.cirrus.port.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private data class PaletteLoad(val source: String, val colors: List<OklabColor>)

/** The wave is a smooth field in normalized coordinates. Bound the work per
 * frame on large screens and keep the same level of detail across rate changes. */
internal fun isolationFieldSize(width: Int, height: Int, software: Boolean): IntSize {
    val edge = if (software) 128 else 384
    val factor = edge.toFloat() / maxOf(width, height, edge)
    return IntSize((width * factor).roundToInt().coerceAtLeast(1), (height * factor).roundToInt().coerceAtLeast(1))
}

/** Rasterize into one small, reusable layer before scaling it. Scaling the
 * shader directly would still shade every screen pixel. */
private fun Modifier.waveLayer(field: IntSize) = layout { measurable, constraints ->
    val wave = measurable.measure(Constraints.fixed(field.width, field.height))
    layout(constraints.maxWidth, constraints.maxHeight) {
        wave.placeWithLayer(0, 0) {
            compositingStrategy = CompositingStrategy.Offscreen
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = constraints.maxWidth.toFloat() / field.width
            scaleY = constraints.maxHeight.toFloat() / field.height
        }
    }
}

/** The Android 13+ GPU path updates only the draw phase while the palette is stable.
 * A software renderer remains available for older devices and unsupported GPUs. */
@Composable
fun IsolationBackground(
    coverUrl: String,
    playing: Boolean,
    modifier: Modifier = Modifier,
    frameRate: Int = 0,
    onLightnessChanged: (Float) -> Unit = {},
    onColorsChanged: (List<Color>) -> Unit = {},
) {
    val context = LocalContext.current
    val flowing = playing && LocalAdvancedEffects.current && LocalWindowInfo.current.isWindowFocused
    val player = LocalPlayerTransition.current
    val renderState = remember { AmbientRenderState() }
    val hardware = LocalView.current.isHardwareAccelerated
    val shader = remember(hardware) { isolationShader(hardware) }
    val frames = LocalPlaybackFrames.current ?: rememberPlaybackFrames(frameRate)
    var renderColors by remember { mutableStateOf(renderState.snapshot()) }
    var renderTime by remember { mutableFloatStateOf(0f) }
    val shared = LocalPlayerCover.current?.takeIf { it.url == coverUrl }
    var paletteLoad by remember(coverUrl) {
        mutableStateOf(shared?.palette?.let { PaletteLoad(coverUrl, it) })
    }
    val lightnessCallback = rememberUpdatedState(onLightnessChanged)
    val colorsCallback = rememberUpdatedState(onColorsChanged)
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }
    var acrylicField by remember { mutableStateOf<List<Color>>(emptyList()) }

    LaunchedEffect(coverUrl, shared, shared?.palette) {
        if (shared != null && shared.palette == null) return@LaunchedEffect
        val palette = shared?.palette ?: extractArtworkPalette(context, coverUrl) ?: DefaultAmbientPalette
        paletteLoad = PaletteLoad(coverUrl, palette)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val field = isolationFieldSize(constraints.maxWidth, constraints.maxHeight, shader == null)
        val software = remember(shader, field) {
            if (shader == null) SoftwareWave(field.width, field.height) else null
        }
        LaunchedEffect(paletteLoad, software, flowing, frames) {
            var lastNs = -1L
            var first = true
            var lastLightness = -1f
            var seconds = renderState.flowTime
            // CPU work can finish between display frames. Publish the back
            // buffer and its time together on the next playback frame.
            var ready: ImageBitmap? = null
            fun publishSoftwareFrame() {
                frame = ready
                renderState.flowTime = seconds
            }
            fun advance(now: Long): Boolean {
                if (ready != null) publishSoftwareFrame()
                if (first) paletteLoad?.let {
                    val screen = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    val visible = player == null || if (player.connected) player.tint(screen) > 0f
                        else player.progress.value > 0f
                    renderState.applyTarget(it.colors, it.source, now, visible)
                }
                val changing = renderState.stepColors(now)
                seconds = if (flowing && lastNs >= 0L) {
                    renderState.flowTime + ((now - lastNs) / 1_000_000_000f).coerceIn(0f, .1f)
                } else renderState.flowTime
                lastNs = now
                // Publishing live wallpaper colours to Compose on every refresh would
                // recompose flyouts even when only the wave's phase has changed.
                if (first || changing) {
                    renderColors = renderState.snapshot()
                    val lightness = renderColors.sumOf { it[0].toDouble() }.toFloat() / renderColors.size
                    if (kotlin.math.abs(lightness - lastLightness) > .004f) {
                        lastLightness = lightness
                        lightnessCallback.value(lightness)
                    }
                    acrylicField = renderColors.map { Color(oklabToArgb(it[0], it[1], it[2])) }
                    colorsCallback.value(acrylicField)
                }
                first = false
                if (software == null) {
                    renderTime = seconds
                    renderState.flowTime = seconds
                }
                return changing
            }
            while (isActive) {
                val changing = withPlaybackFrame(frames, ::advance)
                if (software != null) {
                    val palette = renderColors
                    val front = frame
                    ready = withContext(Dispatchers.Default) { software.render(palette, seconds, front) }
                }
                if (!changing && !flowing) {
                    if (ready != null) withPlaybackFrame(frames) { publishSoftwareFrame() }
                    break
                }
            }
        }
        ProvideAcrylicBackdrop(acrylicField) {
            val initial = remember(paletteLoad) {
                Brush.linearGradient((paletteLoad?.colors ?: DefaultAmbientPalette).map { Color(oklabToArgb(it.l, it.a, it.b)) })
            }
            val surface = if (shader == null) Modifier.graphicsLayer() else Modifier.waveLayer(field)
            Canvas(Modifier.fillMaxSize().then(surface)) {
                val bitmap = frame
                when {
                    shader != null -> shader.draw(this, renderColors, renderTime)
                    bitmap != null -> drawImage(
                        bitmap, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                        filterQuality = FilterQuality.Low,
                    )
                    else -> drawRect(initial)
                }
            }
        }
    }
}

private class SoftwareWave(private val width: Int, private val height: Int) {
    private val pixels = IntArray(width * height)
    private val buffers = Array(2) { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
    private val images = buffers.map { it.asImageBitmap() }
    // Restarting a LaunchedEffect can leave the previous CPU pass finishing
    // in the background. Protect the scratch pixels and always write opposite
    // the last published image, even if the previous result was discarded.
    @Synchronized
    fun render(colors: Array<FloatArray>, seconds: Float, front: ImageBitmap?): ImageBitmap {
        renderIsolationFrame(colors, seconds, width, height, pixels)
        val index = if (front === images[0]) 1 else 0
        buffers[index].setPixels(pixels, 0, width, 0, 0, width, height)
        return images[index]
    }
}

internal class AmbientRenderState {
    val colors = Array(4) { FloatArray(3) }
    private val from = Array(4) { FloatArray(3) }
    private val to = Array(4) { FloatArray(3) }
    private var appliedSource: String? = null
    private var transitionStartNs = 0L
    private var transitioning = false
    private var hasFrame = false
    private var latePalette = false
    var flowTime = 0f

    init {
        DefaultAmbientPalette.forEachIndexed { index, color ->
            colors[index][0] = color.l
            colors[index][1] = color.a
            colors[index][2] = color.b
            from[index][0] = color.l
            from[index][1] = color.a
            from[index][2] = color.b
            to[index][0] = color.l
            to[index][1] = color.a
            to[index][2] = color.b
        }
    }

    fun applyTarget(candidates: List<OklabColor>, source: String, nowNs: Long, visible: Boolean) {
        if (source == appliedSource || candidates.size != 4) return
        // Warm colours are ready before the material fades in. If decoding
        // finishes after the fallback is visible, blend from the pixels
        // already on screen instead of replacing the field in a single frame.
        val first = appliedSource == null
        latePalette = first && hasFrame && visible
        val ordered = if (first) candidates else bestAmbientOrder(candidates, colors)
        for (i in 0 until 4) {
            colors[i].copyInto(from[i])
            to[i][0] = ordered[i].l
            to[i][1] = ordered[i].a
            to[i][2] = ordered[i].b
            if (first && !latePalette) to[i].copyInto(colors[i])
        }
        transitionStartNs = nowNs
        transitioning = !first || latePalette
        appliedSource = source
    }

    /** Returns true while a palette transition was active during this step. */
    fun stepColors(nowNs: Long): Boolean {
        hasFrame = true
        if (!transitioning) return false
        val elapsed = ((nowNs - transitionStartNs).coerceAtLeast(0L) / 1_000_000_000.0).toFloat()
        val duration = if (latePalette) .30f else 2.1f
        val factor = if (latePalette) smoothReveal(elapsed / duration) else ambientTransitionFactor(elapsed)
        for (i in 0 until 4) stepAmbientColor(from[i], to[i], factor, colors[i])
        if (elapsed >= duration) {
            for (i in 0 until 4) to[i].copyInto(colors[i])
            transitioning = false
        }
        return true
    }

    fun snapshot(): Array<FloatArray> = Array(4) { colors[it].copyOf() }
}

private suspend fun extractArtworkPalette(context: Context, url: String): List<OklabColor>? {
    if (url.isBlank()) return null
    return withContext(Dispatchers.IO) {
        try {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(48, 48)
                .allowHardware(false)
                .build()
            val result = context.imageLoader.execute(request)
            val drawable = result.drawable ?: return@withContext null
            artworkPalette(drawable)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
}

internal suspend fun artworkPalette(drawable: Drawable): List<OklabColor>? = withContext(Dispatchers.Default) {
    try {
        // Never resize or draw the live animated drawable from a background thread.
        val bitmap = if (drawable is BitmapDrawable) {
            Bitmap.createScaledBitmap(drawable.bitmap, 32, 32, true)
        } else {
            val copy = drawable.constantState?.newDrawable()?.mutate() ?: return@withContext null
            copy.toBitmap(32, 32, Bitmap.Config.ARGB_8888)
        }
        val pixels = IntArray(32 * 32)
        bitmap.getPixels(pixels, 0, 32, 0, 0, 32, 32)
        val samples = ArrayList<OklabColor>(pixels.size)
        for (pixel in pixels) {
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha < 128) continue
            val r = ((pixel shr 16) and 0xFF) / 255f
            val g = ((pixel shr 8) and 0xFF) / 255f
            val b = (pixel and 0xFF) / 255f
            samples.add(srgbToOklab(r, g, b))
        }
        extractPalette(samples, 4)
    } catch (_: Exception) {
        null
    }
}
