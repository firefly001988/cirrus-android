package dev.cirrus.port.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

private val karaokeColors = listOf(Color.White, Color.White.copy(alpha = 0f))

/** The classic karaoke foreground, shared by the original player and a raised
 * word. Only the text is clipped. Light is projected from a separate mask. */
internal fun DrawScope.drawKaraokeBand(
    layout: TextLayoutResult, bounds: Rect, distance: Float, alpha: Float,
    rtl: Boolean = false, featherRoom: Float = Float.POSITIVE_INFINITY,
) {
    if (distance <= 0f) return
    clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
        if (distance >= bounds.width) {
            drawText(layout, alpha = alpha)
        } else {
            // Match the Windows player's moving white-to-transparent gradient.
            // The solid stop is the playhead. Clamp the soft end at the run edge.
            val edge = if (rtl) bounds.right - distance else bounds.left + distance
            val feather = minOf(16.dp.toPx(), bounds.width - distance, featherRoom)
            if (feather <= 0f) {
                clipRect(if (rtl) edge else bounds.left, bounds.top, if (rtl) bounds.right else edge, bounds.bottom) {
                    drawText(layout, alpha = alpha)
                }
                return@clipRect
            }
            val brush = Brush.horizontalGradient(
                colors = karaokeColors,
                startX = edge, endX = if (rtl) edge - feather else edge + feather,
            )
            drawText(layout, brush = brush, alpha = alpha)
        }
    }
}

/** Keep the classic gradient at its original paragraph coordinates, even
 * when the part of the line underneath it is moving vertically. */
internal fun DrawScope.drawClassicText(
    layout: TextLayoutResult, opacity: Float, clarity: Float, progress: Float,
) {
    drawText(layout, alpha = opacity)
    var remaining = progress
    for (line in 0 until layout.lineCount) {
        if (remaining <= 0f) break
        val bounds = Rect(layout.getLineLeft(line), layout.getLineTop(line),
            layout.getLineRight(line), layout.getLineBottom(line))
        if (bounds.width <= 0f) continue
        drawKaraokeBand(layout, bounds, min(remaining, bounds.width), clarity)
        remaining -= bounds.width
    }
}

/** The advance is not an ink boundary. Some italic letters reach back into
 * the preceding syllable even without a space. Reserve the overhanging ink
 * on the original baseline, leaving the preceding glyph's shape intact. */
private fun TextLayoutResult.overhang(offset: Int): Path? {
    val text = layoutInput.text.text
    if (offset !in 1 until text.length || text[offset - 1].isWhitespace() ||
        getLineForOffset(offset - 1) != getLineForOffset(offset) ||
        getBidiRunDirection(offset) != ResolvedTextDirection.Ltr) return null
    val codepoint = text.codePointAt(offset)
    if (!Character.isLetter(codepoint) || Character.UnicodeScript.of(codepoint) != Character.UnicodeScript.LATIN) return null
    val style = layoutInput.style
    if (!style.fontSize.isSp) return null
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = layoutInput.fontFamilyResolver.resolve(
            style.fontFamily, style.fontWeight ?: FontWeight.Normal,
            style.fontStyle ?: FontStyle.Normal, style.fontSynthesis ?: FontSynthesis.All,
        ).value as? Typeface ?: return null
        textSize = with(layoutInput.density) { style.fontSize.toPx() }
    }
    val limit = offset + Character.charCount(codepoint)
    val box = android.graphics.Rect()
    paint.getTextBounds(text, offset, limit, box)
    if (box.left >= 0) return null
    val ink = android.graphics.Path()
    val x = getBoundingBox(offset).left
    paint.getTextPath(text, offset, limit, x, getLineBaseline(getLineForOffset(offset)), ink)
    if (ink.isEmpty) return null
    // Cover the antialias fringe as well. This mask is cached per syllable.
    paint.style = Paint.Style.FILL_AND_STROKE
    paint.strokeWidth = 2.5f
    return Path().also { paint.getFillPath(ink, it.asAndroidPath()) }
}

/** Measure one continuous sweep in logical reading order. One source
 * syllable can wrap across rows, and several syllables can share a row.
 * All shaping and direction lookups happen once, outside the frame loop. */
internal class LyricSweep(layout: TextLayoutResult, private val spans: List<SungSpan>) {
    private class Run(var bounds: Rect, val rtl: Boolean, val bearing: Float)
    private val runs = mutableListOf<Run>()
    private val stops = FloatArray(spans.size + 1)
    private val overhangs = spans.drop(1).map { layout.overhang(it.start) }
    private var reserved: Path? = null
    private var lastTime = Long.MIN_VALUE
    private var distance = 0f
    private var featherRoom = 0f
    val sung = Path()

    init {
        val text = layout.layoutInput.text
        for ((index, span) in spans.withIndex()) {
            var cursor = span.start
            var length = stops[index]
            while (cursor < span.end) {
                val start = cursor
                val line = layout.getLineForOffset(cursor)
                val limit = min(span.end, layout.getLineEnd(line)).coerceAtLeast(cursor + 1)
                val direction = layout.getBidiRunDirection(cursor)
                val rtl = direction == ResolvedTextDirection.Rtl
                var left = Float.POSITIVE_INFINITY
                var right = Float.NEGATIVE_INFINITY
                do {
                    // The space after a word owns no visible playback time.
                    if (!text[cursor].isWhitespace()) {
                        val box = layout.getBoundingBox(cursor)
                        left = min(left, box.left)
                        right = max(right, box.right)
                    }
                    cursor++
                } while (cursor < limit && layout.getBidiRunDirection(cursor) == direction)
                if (right <= left) continue
                val rect = Rect(left, layout.getLineTop(line), right, layout.getLineBottom(line))
                val last = runs.lastOrNull()
                if (last != null && last.rtl == rtl && last.bounds.top == rect.top) {
                    // Do not reset the classic soft edge at syllable boundaries.
                    val previous = last.bounds
                    last.bounds = rect.copy(left = min(previous.left, left), right = max(previous.right, right))
                    length += last.bounds.width - previous.width
                } else {
                    // Include any ink reaching back into a space without
                    // charging that blank advance to the word's timing.
                    val gap = layout.leadingGap(start)
                    val bearing = gap?.width ?: 0f
                    val ink = if (rtl) rect.copy(right = right + bearing) else rect.copy(left = left - bearing)
                    runs += Run(ink, rtl, bearing)
                    length += rect.width
                }
            }
            stops[index + 1] = length
        }
    }

    fun update(time: Long) {
        if (lastTime == time) return
        lastTime = time
        val index = spans.indexOfLast { it.beginMs <= time }
        distance = if (index < 0) 0f else {
            val span = spans[index]
            val fraction = karaokeFraction(time, span.beginMs, span.endMs - span.beginMs)
            stops[index] + (stops[index + 1] - stops[index]) * fraction
        }
        // An unsung syllable must not be lit by the leading fade, especially
        // during a pause when the playhead rests exactly at the boundary.
        featherRoom = if (index < 0) 0f else min(stops[index + 1] - distance, distance - stops[index]).coerceAtLeast(0f)
        reserved = overhangs.getOrNull(index)
        sung.reset()
        forEachLitRun { rect, rtl, width ->
            sung.addRect(if (rtl) rect.copy(left = rect.right - width) else rect.copy(right = rect.left + width))
        }
        reserved?.let { sung.asAndroidPath().op(it.asAndroidPath(), android.graphics.Path.Op.DIFFERENCE) }
    }

    private inline fun forEachLitRun(draw: (Rect, Boolean, Float) -> Unit) {
        var remaining = distance
        for (run in runs) {
            if (remaining <= 0f) break
            draw(run.bounds, run.rtl, min(remaining + run.bearing, run.bounds.width))
            remaining -= run.bounds.width - run.bearing
        }
    }

    fun draw(scope: DrawScope, layout: TextLayoutResult, alpha: Float) {
        val mask = reserved
        if (mask == null) paintSweep(scope, layout, alpha)
        else scope.clipPath(mask, ClipOp.Difference) { paintSweep(this, layout, alpha) }
    }

    private fun paintSweep(scope: DrawScope, layout: TextLayoutResult, alpha: Float) {
        forEachLitRun { rect, rtl, width -> scope.drawKaraokeBand(layout, rect, width, alpha, rtl, featherRoom) }
    }
}
