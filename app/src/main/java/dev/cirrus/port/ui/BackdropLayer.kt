package dev.cirrus.port.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * The source is always a sibling drawn *before* the acrylic, never an ancestor of its own consumer.
 * Each outgoing/incoming page has its own list layer. The mini player and window flyouts sample
 * progressively higher siblings. This keeps sharp controls out of their own blur and avoids cycles.
 */
internal class BackdropLayer(val graphics: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Unspecified)
}

internal val LocalPageBackdrop = staticCompositionLocalOf<BackdropLayer?> { null }
internal val LocalOverlayBackdrop = staticCompositionLocalOf<BackdropLayer?> { null }

@Composable
internal fun rememberBackdropLayer(needed: Boolean = true, needsBlur: Boolean = true): BackdropLayer? {
    if (!needed || !LocalAdvancedEffects.current || !LocalView.current.isHardwareAccelerated) return null
    if (needsBlur && Build.VERSION.SDK_INT < 31) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { BackdropLayer(layer) }
}

internal fun Modifier.recordBackdrop(source: BackdropLayer?): Modifier {
    if (source == null) return this
    return onGloballyPositioned { source.origin = it.positionInRoot() }
        .drawWithContent {
            source.graphics.record { this@drawWithContent.drawContent() }
            drawLayer(source.graphics)
        }
}

/** Use only the covered rectangle to make the notice's colour field. The
 * offscreen layer is clipped *before* filtering, without the acrylic guard
 * band. Keep this on the GPU so changes behind the notice stay in sync. */
@Composable
internal fun Modifier.noticeMaterial(source: BackdropLayer, tint: Color, serial: Int): Modifier {
    // Pre-RenderEffect Android can cache the downsampled child display list
    // across identical notices. Keep the position but refresh that tiny layer.
    val field = key(if (Build.VERSION.SDK_INT < 31) serial else 0) { rememberGraphicsLayer() }
    val blur = remember { if (Build.VERSION.SDK_INT >= 31) BlurEffect(4f, 3f, TileMode.Clamp) else null }
    // A coarse sample grid also softens the field on devices without RenderEffect.
    val grid = if (blur != null) IntSize(24, 8) else IntSize(4, 2)
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    return onGloballyPositioned { origin = it.positionInRoot() }
        .drawBehind {
            if (origin == Offset.Unspecified || source.origin == Offset.Unspecified ||
                source.graphics.isReleased || size.isEmpty()) return@drawBehind
            val offset = source.origin - origin
            val sx = grid.width / size.width
            val sy = grid.height / size.height
            field.compositingStrategy = CompositingStrategy.Offscreen
            field.clip = true
            field.renderEffect = blur
            field.record(size = grid) {
                clipRect {
                    scale(sx, sy, Offset.Zero) {
                        translate(offset.x, offset.y) { drawLayer(source.graphics) }
                    }
                }
            }
            scale(1f / sx, 1f / sy, Offset.Zero) { drawLayer(field) }
            drawRect(tint)
            drawTiledNoise(ACRYLIC_NOISE_OPACITY * .5f)
        }
}

// Filtering only a padded quarter-resolution crop substantially limits GPU work on large tablets.
// The guard band prevents replicated edges when a bright cover moves under a header or playback bar.
private const val SAMPLE_SCALE = 0.25f

@Composable
internal fun Modifier.blurredBackdrop(source: BackdropLayer, fill: Color): Modifier {
    val crop = rememberGraphicsLayer()
    val radius = with(LocalDensity.current) { ACRYLIC_BLUR_RADIUS_DP.dp.toPx() }
    val effect = remember(radius) {
        BlurEffect(radius * SAMPLE_SCALE, radius * SAMPLE_SCALE, TileMode.Clamp)
    }
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    // Artwork and its badge scroll together. Their absolute positions change every frame,
    // whereas the sampling transform is constant. Only re-record the crop when the latter moves.
    val relative by remember(source) {
        derivedStateOf {
            val start = source.origin
            if (start == Offset.Unspecified || origin == Offset.Unspecified) Offset.Unspecified
            else start - origin
        }
    }
    return onGloballyPositioned { origin = it.positionInRoot() }
        .drawBehind {
            drawRect(fill)
            val offset = relative
            if (offset == Offset.Unspecified || source.graphics.isReleased) {
                return@drawBehind
            }
            val margin = radius * 2
            val extent = IntSize(
                ceil((size.width + 2 * margin) * SAMPLE_SCALE).toInt(),
                ceil((size.height + 2 * margin) * SAMPLE_SCALE).toInt(),
            )
            crop.renderEffect = effect
            crop.record(size = extent) {
                drawRect(fill)
                scale(SAMPLE_SCALE, pivot = Offset.Zero) {
                    translate(offset.x + margin, offset.y + margin) {
                        drawLayer(source.graphics)
                    }
                }
            }
            translate(-margin, -margin) {
                scale(1f / SAMPLE_SCALE, pivot = Offset.Zero) { drawLayer(crop) }
            }
        }
}
