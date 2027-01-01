package dev.cirrus.port.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint as NativePaint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import dev.cirrus.port.data.LyricFragment
import dev.cirrus.port.data.LyricStyle
import kotlin.math.ceil

/** Selection paths end at the advance, not the ink. A descender such as an
 * italic j can reach back into the previous word's trailing space. Divide that
 * space between neighbours on the same visual line before moving either one. */
internal fun TextLayoutResult.leadingGap(offset: Int): Rect? {
    val text = layoutInput.text
    if (offset !in 1 until text.length || !text[offset - 1].isWhitespace() || text[offset].isWhitespace()) return null
    if (getLineForOffset(offset - 1) != getLineForOffset(offset)) return null
    val gap = getBoundingBox(offset - 1)
    val next = getBoundingBox(offset)
    if (gap.width <= 0f) return null
    return when {
        kotlin.math.abs(next.left - gap.right) < 1f -> gap.copy(left = gap.center.x)
        kotlin.math.abs(next.right - gap.left) < 1f -> gap.copy(right = gap.center.x)
        else -> null
    }
}

internal fun TextLayoutResult.inkSelection(start: Int, end: Int): Path {
    var path = getPathForRange(start, end)
    leadingGap(start)?.let { path = Path.combine(PathOperation.Union, path, Path().apply { addRect(it) }) }
    leadingGap(end)?.let { path = Path.combine(PathOperation.Difference, path, Path().apply { addRect(it) }) }
    return path
}

/** Clip the original shaped paragraph, preserving its wrapping, bidi order,
 * kerning and ligatures. No text measurement in the frame loop. */
private class GroupShape(val group: SungGroup, private val layout: TextLayoutResult) {
    val before = if (group.start > 0) layout.inkSelection(0, group.start) else null
    val after = if (group.end < layout.layoutInput.text.length) {
        layout.inkSelection(group.end, layout.layoutInput.text.length)
    } else null
    val units = group.units.map { layout.inkSelection(it.start, it.end) }
    val centers = FloatArray(group.units.size) { i ->
        val line = layout.getLineForOffset(group.units[i].start)
        (layout.getLineTop(line) + layout.getLineBottom(line)) * .5f
    }
    var sweep: LyricSweep? = null
        private set
    var index = -1
        private set
    var shift = 0f
        private set
    // Inside a sentence the current word moves between the two baselines.
    // CJK chunks keep one shared position for all of their glyphs.
    var completedShift = 0f
        private set
    var pendingShift = 0f
        private set
    private var frameTime = Long.MIN_VALUE
    var completed: Path? = null
        private set
    var pending: Path? = null
        private set

    // Both passes use the same translation, including subpixel motion.
    inline fun drawRaised(scope: DrawScope, block: DrawScope.() -> Unit) {
        scope.translate(top = -shift, block = block)
    }

    fun update(time: Long, lift: Float, hasGlow: Boolean) {
        if (frameTime == time) return
        frameTime = time
        val next = group.currentIndex(time)
        shift = lift * group.liftAt(time, next)
        completedShift = if (group.liftByWord) lift else shift
        pendingShift = if (group.liftByWord) 0f else shift
        if (index != next) {
            index = next
            val unit = group.units[index]
            completed = if (index == 0) null else layout.inkSelection(group.start, unit.start)
            pending = if (index == units.lastIndex) null else layout.inkSelection(unit.end, group.end)
            sweep = when {
                unit.sweep.isNotEmpty() -> LyricSweep(layout, unit.sweep)
                // Classic keeps the sweep on a fixed baseline.
                !hasGlow -> LyricSweep(layout, listOf(SungSpan(unit.start, unit.end, unit.beginMs, unit.endMs)))
                else -> null
            }
        }
        // The halo and foreground passes share the exact same playhead.
        sweep?.update(time)
    }
}

/** Rasterize the same shaped paragraph at its original origin. Only the
 * blur buffers are downsampled, with an explicit inverse on the way out. */
private class SungHalo(layout: TextLayoutResult, private val em: Float) {
    private val padding = ceil(em * .92f)
    private val w = layout.size.width + 2 * padding
    private val h = layout.size.height + 2 * padding
    // A slightly wider horizontal blur comes from the mask aspect ratio.
    // No translated duplicates of the letters are needed.
    // Bound the soft mask on dense screens. At 36 samples per em even the
    // narrow blur has a radius of 3.4 samples. Ink stays at native resolution.
    private val scaleY = minOf(.625f, 36f / em, 1024f / w, 320f / h)
    private val scaleX = scaleY * .8f
    private val width = ceil(w * scaleX).toInt()
    private val height = ceil(h * scaleY).toInt()
    private val inkScale = minOf(1f, 2048f / w, 1024f / h)
    private val glyphs = Bitmap.createBitmap(
        ceil(w * inkScale).toInt(), ceil(h * inkScale).toInt(), Bitmap.Config.ALPHA_8,
    ).also {
        val canvas = Canvas(NativeCanvas(it))
        canvas.scale(inkScale, inkScale)
        canvas.translate(padding, padding)
        layout.multiParagraph.paint(canvas, Color.White)
    }
    private val bounds = RectF(
        -padding, -padding, glyphs.width / inkScale - padding, glyphs.height / inkScale - padding,
    )
    private val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
    private val weights = NativeCanvas(mask)
    private val light = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val image = light.asImageBitmap()
    private val canvas = NativeCanvas(light)
    private val size = (em * scaleY).coerceAtLeast(1f)
    private val ink = NativePaint(NativePaint.FILTER_BITMAP_FLAG).apply { color = android.graphics.Color.WHITE }
    private val erase = NativePaint(NativePaint.FILTER_BITMAP_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
    private fun blur(radius: Float, opacity: Int) = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        alpha = opacity
        maskFilter = BlurMaskFilter(size * radius, BlurMaskFilter.Blur.NORMAL)
    }
    private val diffuse = blur(.42f, 215)
    private val edge = blur(.095f, 175)

    private fun NativeCanvas.copyGlyphs(path: Path, paint: NativePaint, y: Float = 0f, except: Path? = null) {
        save()
        scale(scaleX, scaleY)
        translate(padding, padding + y)
        clipPath(path.asAndroidPath())
        if (except != null) clipOutPath(except.asAndroidPath())
        drawBitmap(glyphs, null, bounds, paint)
        restore()
    }

    fun draw(
        scope: DrawScope, geometry: GroupShape, time: Long, lift: Float,
        alpha: Float, viewportTop: Float, viewportBottom: Float,
    ) {
        val index = geometry.index
        val shift = geometry.shift
        mask.eraseColor(android.graphics.Color.TRANSPARENT)
        var visible = false
        for (i in 0..index) {
            // Fade the emitter itself as it scrolls away. Its blurred projection
            // can extend above or below the viewport with no rectangular seam.
            // The mask is drawn relative to the moving word. Counter its
            // translation for older words so their halos never bob back down.
            val raised = if (i < index) geometry.completedShift else shift
            val center = geometry.centers[i] - raised
            val distance = minOf(center - viewportTop, viewportBottom - center)
            val visibility = smoothReveal(distance / (em * .48f))
            ink.alpha = (geometry.group.units[i].lightAt(time) * visibility * 255f).toInt().coerceIn(0, 255)
            val lit = if (i == index) geometry.sweep?.sung ?: geometry.units[i] else geometry.units[i]
            if (ink.alpha > 0 && !lit.isEmpty) {
                visible = true
                weights.copyGlyphs(lit, ink, shift - raised)
            }
        }
        if (!visible) return
        light.eraseColor(android.graphics.Color.TRANSPARENT)
        // The inner and outer glow have exactly the same center as the ink.
        canvas.drawBitmap(mask, 0f, 0f, diffuse)
        canvas.drawBitmap(mask, 0f, 0f, edge)
        // Let softness extend into the gaps, but protect the actual ink of
        // adjacent glyphs, including those still waiting on the lower baseline.
        geometry.before?.let { canvas.copyGlyphs(it, erase, shift - lift) }
        geometry.sweep?.let { canvas.copyGlyphs(geometry.units[index], erase, except = it.sung) }
        geometry.pending?.let { canvas.copyGlyphs(it, erase, shift - geometry.pendingShift) }
        geometry.after?.let { canvas.copyGlyphs(it, erase, shift) }
        with(scope) {
            translate(left = -padding, top = -padding) {
                scale(1f / scaleX, 1f / scaleY, Offset.Zero) { drawImage(image, alpha = alpha) }
            }
        }
    }
}

/** The playhead owns all poses. A completed group stays raised when focus
 * advances. Seeking back reconstructs the earlier pose without a bounce. */
internal class LyricLineMotion(
    private val layout: TextLayoutResult,
    fragments: List<LyricFragment>,
    private val em: Float,
    style: LyricStyle = LyricStyle.Word,
) {
    val hasGlow = style != LyricStyle.Classic
    private val plan = SungWords(fragments, style)
    private val lift = if (hasGlow) em * .115f else 0f
    private var shape: GroupShape? = null
    private var halo: SungHalo? = null

    private fun shapeAt(time: Long): GroupShape? {
        val group = plan.groupAt(time) ?: return null
        val geometry = shape?.takeIf { it.group === group } ?: GroupShape(group, layout).also { shape = it }
        geometry.update(time, lift, hasGlow)
        return geometry
    }

    fun drawLight(
        scope: DrawScope, time: Long, clarity: Float,
        viewportTop: Float = Float.NEGATIVE_INFINITY, viewportBottom: Float = Float.POSITIVE_INFINITY,
    ) {
        if (!hasGlow) return
        val geometry = shapeAt(time) ?: return
        // Dim only the final projected light, keeping the glyph fill and blur radii independent.
        val glow = geometry.group.lightAt(time) * clarity * .9f
        if (glow <= 0f) return
        val background = halo ?: SungHalo(layout, em).also { halo = it }
        geometry.drawRaised(scope) {
            background.draw(this, geometry, time, lift, glow, viewportTop, viewportBottom)
        }
    }

    fun drawLetters(scope: DrawScope, time: Long, active: Boolean, opacity: Float, clarity: Float) {
        val geometry = if (active) shapeAt(time) else null
        if (geometry == null) {
            shape = null
            halo = null
            val y = if (plan.groupAt(time) == null) 0f else -lift
            scope.drawText(layout, topLeft = Offset(0f, y), alpha = opacity)
            return
        }
        with(scope) {
            val index = geometry.index
            geometry.before?.let { past ->
                translate(top = -lift) { clipPath(past) { drawText(layout, alpha = clarity) } }
            }
            geometry.completed?.let { completed ->
                translate(top = -geometry.completedShift) {
                    clipPath(completed) {
                        // Preserve the same base and highlight layers across a word boundary.
                        drawText(layout, alpha = opacity)
                        drawText(layout, alpha = clarity)
                    }
                }
            }
            geometry.pending?.let { pending ->
                translate(top = -geometry.pendingShift) {
                    clipPath(pending) { drawText(layout, alpha = opacity) }
                }
            }
            geometry.drawRaised(this) {
                clipPath(geometry.units[index]) {
                    drawText(layout, alpha = opacity)
                    val sweep = geometry.sweep
                    if (sweep != null) {
                        sweep.draw(this, layout, clarity)
                    } else {
                        val fade = geometry.group.units[index].revealAt(time)
                        if (fade > 0f) drawText(layout, alpha = fade * clarity)
                    }
                }
            }
            geometry.after?.let { future -> clipPath(future) { drawText(layout, alpha = opacity) } }
        }
    }
}
