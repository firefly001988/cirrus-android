package dev.cirrus.port.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.round
import kotlin.math.sqrt

internal fun smoothReveal(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Round the moving dock, then flatten its outline as it reaches the window. */
internal fun revealRadiusDp(expansion: Float): Float {
    val t = expansion.coerceIn(0f, 1f)
    return (1f - t) * (8f + 64f * t)
}

/** Counter the slow start of the shared curve to spread the dock reveal
 * across the last ~220 ms. The controls settle just ahead of the frame. */
internal fun miniHandoff(progress: Float): Float =
    smoothReveal((sqrt(progress.coerceIn(0f, 1f)) - .08f) / .68f)

// Insets can overstate the display radius or describe a different window.
// Ease out the extra rounding in the final fifth of the travel in either direction.
private fun cornerWeight(expansion: Float) = smoothReveal((1f - expansion) / .2f)

internal fun revealCorners(expansion: Float, density: Float, target: PlayerCorners): PlayerCorners {
    val base = revealRadiusDp(expansion) * density
    val screen = smoothReveal((expansion - .45f) / .55f) * cornerWeight(expansion)
    return target.map { base + it * screen }
}

private data class DockOutline(val rect: Rect, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

// Draw the elevation outside the feathered clip, including at rest. The
// mask would otherwise cut the shadow off on the first and last frames.
internal fun Modifier.dockShadow(motion: PlayerTransition) = graphicsLayer {
    val p = if (motion.connected) motion.progress.value else 0f
    val strength = 1f - miniHandoff(p)
    if (strength > 0f && !motion.bar.isEmpty) {
        val rect = playerWindowAt(motion.bar, size, p)
        shape = DockOutline(rect, revealRadiusDp(windowExpansion(p)).dp.toPx())
        shadowElevation = 16.dp.toPx() * strength
        ambientShadowColor = Color.Black.copy(alpha = .12f * strength)
        spotShadowColor = Color.Black.copy(alpha = .18f * strength)
    }
}

// The straight strips and corner arcs use exactly the same opacity profile.
// The inner 30% of each corner is opaque. Only the moving perimeter is masked.
private const val EDGE_FRACTION = .70f

internal fun playerEdgeWidth(expansion: Float, density: Float): Float =
    round(revealRadiusDp(expansion) * density * EDGE_FRACTION *
        smoothReveal(expansion / .14f)).coerceAtLeast(1f)

/**
 * Draw the reveal as four linear and four radial alpha ramps. The transparent
 * end of every ramp faces outwards. DstIn operates in an isolated layer so it
 * cannot erase the page below. The centre and the artwork are never blurred.
 *
 * Unit-sized gradients are cached and scaled by the canvas. There is no
 * bitmap allocation or readback as the aperture changes size.
 */
internal fun Modifier.playerReveal(
    motion: PlayerTransition,
    corners: PlayerCorners = PlayerCorners.Square,
    keepDock: Boolean = false,
): Modifier = graphicsLayer {
    val p = motion.progress.value
    if (!motion.connected) {
        // Match the connected reveal's pixel-aligned endpoint. A fractional
        // translation here can still expose part of the top row of pixels.
        val offset = size.height * (1f - p)
        translationY = if (offset < .5f) 0f else offset
    }
    if (p <= 0f && !keepDock) alpha = 0f
    if (motion.connected && p > 0f && p < 1f) compositingStrategy = CompositingStrategy.Offscreen
    // At rest Android owns the visible display boundary. Drawing the whole
    // rectangular surface also covers square, split and resized windows.
    clip = !motion.connected && translationY > 0f && corners != PlayerCorners.Square
    if (clip) {
        val weight = cornerWeight(p)
        shape = if (weight == 1f) corners else corners.map { it * weight }
    }
}.drawWithCache {
    fun opacity(fraction: Float) = Color.White.copy(alpha = smoothReveal(fraction))
    val stops = Array(9) { index ->
        val t = index / 8f
        t to opacity(t)
    }
    val horizontal = Brush.horizontalGradient(*stops, endX = 1f)
    val vertical = Brush.verticalGradient(*stops, endY = 1f)
    // The sides have equal feather width even on devices with unequal radii.
    // Reuse the normalised radial profiles as the ratio changes.
    val profiles = arrayOfNulls<Brush>(257)
    fun radial(fraction: Float): Brush {
        val index = round(fraction * 256f).toInt().coerceIn(1, 256)
        return profiles[index] ?: Brush.radialGradient(
            *Array(9) { n ->
                val t = 1f - n / 8f
                (1f - index * t / 256f) to opacity(t)
            },
            center = Offset.Zero, radius = 1f,
        ).also { profiles[index] = it }
    }
    onDrawWithContent {
        val p = motion.progress.value
        if (!motion.connected || p >= 1f) {
            drawContent()
            return@onDrawWithContent
        }
        if (p <= 0f) {
            if (keepDock) drawContent()
            return@onDrawWithContent
        }
        val window = playerWindowAt(motion.bar, size, p)
        // Share exact pixel boundaries between neighbouring mask pieces.
        // Two independently antialiased DstIn operations on a partial pixel
        // would leave a hairline of unmasked colour at the corner joins.
        val left = round(window.left)
        val top = round(window.top)
        val right = round(window.right)
        val bottom = round(window.bottom)
        // Pixel rounding can finish the expansion before the animation clock.
        // Do not leave a one-pixel feather around an already full window.
        if (left <= 0f && top <= 0f && right >= size.width && bottom >= size.height) {
            drawContent()
            return@onDrawWithContent
        }
        val w = right - left
        val h = bottom - top
        val expansion = windowExpansion(p)
        val (tl, tr, br, bl) = revealCorners(expansion, density, corners)
            .fit(Size(w, h)).map { round(it) }
        // Taper at the bar so its 1 dp border never pops into view.
        val fade = playerEdgeWidth(expansion, density)
        clipRect(left, top, right, bottom) {
            this@onDrawWithContent.drawContent()
            translate(left, top) {
                fun strip(x: Float, y: Float, sx: Float, sy: Float, length: Float, alongX: Boolean) {
                    if (length <= 0f) return
                    translate(x, y) {
                        scale(sx, sy, Offset.Zero) {
                            drawRect(
                                if (alongX) vertical else horizontal,
                                size = if (alongX) Size(length, 1f) else Size(1f, length),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                    }
                }
                fun corner(x: Float, y: Float, r: Float, sx: Float, sy: Float) {
                    if (r < 1f) return
                    translate(x, y) {
                        scale(r * sx, r * sy, Offset.Zero) {
                            drawRect(radial(fade / r), size = Size(1f, 1f), blendMode = BlendMode.DstIn)
                        }
                    }
                }
                strip(tl, 0f, 1f, fade, w - tl - tr, true)
                strip(bl, h, 1f, -fade, w - bl - br, true)
                strip(0f, tl, fade, 1f, h - tl - bl, false)
                strip(w, tr, -fade, 1f, h - tr - br, false)
                corner(tl, tl, tl, -1f, -1f)
                corner(w - tr, tr, tr, 1f, -1f)
                corner(bl, h - bl, bl, -1f, 1f)
                corner(w - br, h - br, br, 1f, 1f)
            }
        }
    }
}
