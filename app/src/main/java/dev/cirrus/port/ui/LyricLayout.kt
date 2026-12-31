package dev.cirrus.port.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.ceil

/**
 * A track can contain hundreds of wrapped, bilingual rows. Reserve one line
 * per language up front. Only measure a screen around the playhead and the
 * moving viewport, with a few spare rows in both directions. An unseen row
 * can only grow, so this initial window is always large enough.
 */
internal class LyricLayout(
    private val height: Int,
    private val spacing: Float,
    estimated: IntArray,
    firstAnchor: Int,
    private val trailingHeight: Float = 0f,
    private val measureHeight: (Int) -> Int,
) {
    private val done = BooleanArray(estimated.size)
    private val radius = ceil(height / (spacing + (estimated.minOrNull() ?: 1).coerceAtLeast(1))).toInt() + 3

    class Page(
        val heights: IntArray,
        val tops: FloatArray,
        val length: Float,
        val limit: Float,
    )

    var page by mutableStateOf(measureInitially(estimated, firstAnchor))
        private set

    private fun measureInitially(heights: IntArray, anchor: Int): Page {
        for (i in around(anchor)) {
            heights[i] = measureHeight(i)
            done[i] = true
        }
        return positions(heights)
    }

    fun around(index: Int): IntRange =
        (index - radius).coerceAtLeast(0)..(index + radius).coerceAtMost(done.lastIndex)

    fun ensure(rows: IntRange, viewport: LyricViewport) {
        var resized: IntArray? = null
        for (i in rows) {
            if (i !in done.indices || done[i]) continue
            val actual = measureHeight(i)
            done[i] = true
            if (page.heights[i] == actual) continue
            val next = resized ?: page.heights.copyOf().also { resized = it }
            next[i] = actual
        }
        resized?.let {
            val next = positions(it)
            viewport.reflow(next.tops, next.limit)
            page = next
        }
    }

    private fun positions(heights: IntArray): Page {
        var length = 0f
        val tops = FloatArray(heights.size) { i ->
            if (i != 0) length += spacing
            val offset = length
            length += heights[i] * GLIDY_SCALE
            offset
        }
        // The source can be reached by scrolling but never becomes a timed row.
        return Page(heights, tops, length, (length + trailingHeight - height).coerceAtLeast(0f))
    }
}
