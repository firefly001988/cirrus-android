package dev.cirrus.port.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

// WinUI Fast and Faster. Opacity is linear, the short directional offset
// uses Direct Entrance. A reversal cannot change a running fade's direction.
internal const val COVER_FADE_MS = 167
internal const val COVER_FAST_MS = 83
private val DirectEntrance = CubicBezierEasing(0f, 0f, 0f, 1f)

/** All active covers on a page use the same frame time. Only their draw
 * phases read the values. No list recomposition or extra offscreen layers. */
internal class ArtworkClock(private val wake: () -> Unit) {
    class Fade(val direction: Int, val duration: Int) {
        var start = 0L
        var progress by mutableFloatStateOf(0f)
    }

    private val playing = mutableListOf<Fade>()
    val running get() = playing.isNotEmpty()
    private var lastFrame = 0L
    private var framePeriod = 16_666_667L
    val frameMs get() = framePeriod / 1_000_000f
    private var debt = 0
    val hasSlack get() = debt == 0

    fun forget(fade: Fade) { playing.remove(fade) }

    fun start(direction: Int, fast: Boolean): Fade {
        val fade = if (fast) Fade(0, COVER_FAST_MS) else Fade(direction, COVER_FADE_MS)
        // Sample the first frame at its midpoint. A one-frame exposure
        // must contain some real pixels, including at a direction change.
        fade.progress = framePeriod * .5f / (fade.duration * 1_000_000f)
        playing.add(fade)
        wake()
        return fade
    }

    fun advance(time: Long) {
        val interval = time - lastFrame
        // One missed vsync takes two steady frames to recover. Do not
        // mistake a quiet viewport for a delayed frame.
        debt = when {
            interval > 150_000_000L -> 0
            interval > framePeriod * 3 / 2 -> 2
            else -> (debt - 1).coerceAtLeast(0)
        }
        if (interval in 4_000_000L..22_000_000L) framePeriod = interval
        for (i in playing.lastIndex downTo 0) {
            val fade = playing[i]
            // Include the interval since the first draw. A long idle
            // period before a disk/network result must not consume a fade.
            if (fade.start == 0L) fade.start = time - framePeriod - framePeriod / 2
            fade.progress = ((time - fade.start) / (fade.duration * 1_000_000f)).coerceIn(0f, 1f)
            if (fade.progress >= 1f) playing.removeAt(i)
        }
        lastFrame = time
    }
}

/** The slot is always measured at the size of its host. A decoded bitmap
 * changes only the draw pass, never the lazy item's measured size. */
internal class ArtworkPainter(
    private val motion: TrackScroll,
    private val url: String,
    private val fallback: Painter?,
    private val animate: Boolean,
    private val directional: Boolean,
    private val scale: ContentScale,
    cached: Bitmap?,
) : Painter(), RememberObserver {
    override val intrinsicSize get() = Size.Unspecified
    private var image by mutableStateOf<Painter?>(cached?.asImageBitmap()?.let(::BitmapPainter))
    var animated by mutableStateOf<Drawable?>(null)
        private set
    var exposed by mutableStateOf(false)
    val hasPreview = cached != null
    var presented = motion.memory.hasShown(url)
        private set
    private var fade: ArtworkClock.Fade? = null
    var onArtwork: ((Bitmap) -> Unit)? = null

    override fun onRemembered() = Unit
    override fun onAbandoned() = Unit
    override fun onForgotten() {
        fade?.let(motion.clock::forget)
        fade = null
    }

    fun accept(drawable: Drawable) {
        if (drawable is BitmapDrawable) {
            val bitmap = drawable.bitmap
            image = BitmapPainter(bitmap.asImageBitmap())
            onArtwork?.invoke(bitmap)
        } else animated = drawable
    }

    fun bind(painter: Painter) { image = painter }

    private fun DrawScope.paint(painter: Painter?, opacity: Float) {
        if (painter == null || opacity <= 0f) return
        val source = painter.intrinsicSize
        if (!source.isSpecified || source.isEmpty() || source.width == source.height && size.width == size.height) {
            with(painter) { draw(size, opacity) }
        } else {
            val factor = scale.computeScaleFactor(source, size)
            val x = (size.width - source.width * factor.scaleX) / 2
            val y = (size.height - source.height * factor.scaleY) / 2
            inset(x, y) { with(painter) { draw(size, opacity) } }
        }
    }

    override fun DrawScope.onDraw() {
        val pixels = image
        if (pixels == null || !presented && !exposed) {
            paint(fallback, 1f)
            return
        }
        if (!presented) {
            presented = true
            if (motion.memory.present(url) && animate) {
                fade = motion.clock.start(if (directional) motion.slideSign else 0, motion.pace >= ArtworkPace.Fast)
            }
        }
        val current = fade
        if (current == null || current.progress >= 1f) {
            fade = null
            paint(pixels, 1f)
            return
        }
        val p = current.progress
        paint(fallback, 1f - p)
        val x = if (current.direction == 0) 0f else {
            current.direction * minOf(10.dp.toPx(), size.width * .08f) * (1f - DirectEntrance.transform(p))
        }
        translate(left = x) { paint(pixels, p) }
    }
}
