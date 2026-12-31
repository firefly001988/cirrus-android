package dev.cirrus.port.ui

import androidx.compose.ui.geometry.Rect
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
    rtl: Boolean = false,
) {
    if (distance <= 0f) return
    clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
        if (distance >= bounds.width) {
            drawText(layout, alpha = alpha)
        } else {
            // Match the Windows player's moving white-to-transparent gradient.
            // The solid stop is the playhead. Clamp the soft end at the run edge.
            val edge = if (rtl) bounds.right - distance else bounds.left + distance
            val feather = min(16.dp.toPx(), bounds.width - distance)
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

/** Measure one continuous sweep in logical reading order. One source
 * syllable can wrap across rows, and several syllables can share a row.
 * All shaping and direction lookups happen once, outside the frame loop. */
internal class LyricSweep(layout: TextLayoutResult, private val spans: List<SungSpan>) {
    private class Run(var bounds: Rect, val rtl: Boolean)
    private val runs = mutableListOf<Run>()
    private val stops = FloatArray(spans.size + 1)
    private var lastTime = Long.MIN_VALUE
    private var distance = 0f
    val sung = Path()

    init {
        val text = layout.layoutInput.text
        for ((index, span) in spans.withIndex()) {
            var cursor = span.start
            var length = stops[index]
            while (cursor < span.end) {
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
                    runs += Run(rect, rtl)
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
        sung.reset()
        forEachLitRun { rect, rtl, width ->
            sung.addRect(if (rtl) rect.copy(left = rect.right - width) else rect.copy(right = rect.left + width))
        }
    }

    private inline fun forEachLitRun(draw: (Rect, Boolean, Float) -> Unit) {
        var remaining = distance
        for (run in runs) {
            if (remaining <= 0f) break
            draw(run.bounds, run.rtl, min(remaining, run.bounds.width))
            remaining -= run.bounds.width
        }
    }

    fun draw(scope: DrawScope, layout: TextLayoutResult, alpha: Float) {
        forEachLitRun { rect, rtl, width -> scope.drawKaraokeBand(layout, rect, width, alpha, rtl) }
    }
}
