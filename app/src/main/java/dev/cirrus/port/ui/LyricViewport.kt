package dev.cirrus.port.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/** WinUI GlidyScroller's composition offsets, sampled from a single timeline.
 * Rows share one value while idle or dragging. Interrupted motions keep the
 * individual row positions, including those still waiting for their delay. */
internal class LyricViewport(
    tops: FloatArray,
    val height: Int,
    limit: Float,
    initialOffset: Float,
) {
    private var tops by mutableStateOf(tops)
    var limit by mutableFloatStateOf(limit)
        private set
    var target by mutableFloatStateOf(initialOffset.coerceIn(0f, limit))
        private set
    var glide by mutableStateOf<Glide?>(null)
        private set
    private var elapsed by mutableFloatStateOf(0f)

    class Glide(
        private val from: FloatArray,
        private val to: Float,
        private val anchor: Int,
        private val direction: Int,
        private val steps: Int,
        private val duration: Int,
    ) {
        val length = duration + steps * STAGGER_MS

        fun at(index: Int, time: Float): Float {
            val delay = ((index - anchor) * direction).coerceIn(0, steps) * STAGGER_MS
            val t = ((time - delay) / duration).coerceIn(0f, 1f)
            return from[index] + (to - from[index]) * COMPOSITION_EASING.transform(t)
        }
    }

    /** A newly measured row above the screen must not move what is already
     * under the pointer. For a long seek, preserve the displayed coordinates
     * and the original arrival time while refining its destination. */
    fun reflow(next: FloatArray, nextLimit: Float) {
        require(next.size == tops.size)
        val leading = rowAt(0f)
        val destination = lastBefore(target) { tops[it] }.coerceAtLeast(0)
        val shift = next[leading] - tops[leading]
        val final = when {
            target == 0f -> 0f
            target == limit -> nextLimit
            else -> (target + next[destination] - tops[destination]).coerceIn(0f, nextLimit)
        }
        val current = glide
        if (current != null && (shift != 0f || abs(final - target) > .01f)) {
            val starts = FloatArray(tops.size) { offsetAt(it) + shift }
            val remaining = (current.length - elapsed.toInt()).coerceAtLeast(1)
            glide = Glide(starts, final, 0, 0, 0, remaining)
            elapsed = 0f
        }
        tops = next
        limit = nextLimit
        target = final
    }

    fun offsetAt(index: Int): Float = glide?.at(index, elapsed) ?: target
    fun y(index: Int) = tops[index] - offsetAt(index)

    // The stagger only extends the gaps on the trailing side of the anchor.
    // Thus projected tops stay in reading order even if a seek reverses mid-glide.
    private inline fun lastBefore(ordinate: Float, top: (Int) -> Float): Int {
        var lo = 0
        var hi = tops.size
        while (lo < hi) {
            val middle = (lo + hi) ushr 1
            if (top(middle) <= ordinate) lo = middle + 1 else hi = middle
        }
        return lo - 1
    }

    /** Small overscan keeps adjacent lines ready while scrolling with keys or a finger. */
    fun visibleRows(): IntRange {
        if (tops.isEmpty() || height <= 0) return IntRange.EMPTY
        val start = (lastBefore(0f, ::y) - 1).coerceAtLeast(0)
        val end = (lastBefore(height.toFloat(), ::y) + 2).coerceAtMost(tops.lastIndex)
        return start..end
    }

    fun rowAt(ordinate: Float) = lastBefore(ordinate, ::y).coerceAtLeast(0)

    fun stopAt(ordinate: Float) {
        if (glide != null) jumpTo(offsetAt(rowAt(ordinate)))
    }

    fun jumpTo(value: Float) {
        target = value.coerceIn(0f, limit)
        glide = null
    }

    /** An absent anchor denotes manual wheel/key movement (200 ms without staggering). */
    fun moveTo(value: Float, anchor: Int? = null, animate: Boolean = true) {
        val next = value.coerceIn(0f, limit)
        if (!animate || tops.isEmpty()) return jumpTo(next)
        if (abs(target - next) < .01f) return
        val starts = FloatArray(tops.size, ::offsetAt)
        val i = anchor?.coerceIn(tops.indices) ?: 0
        val direction = when {
            anchor == null || abs(next - target) >= height -> 0
            next > starts.first() -> 1
            next < starts.last() -> -1
            else -> 0
        }
        // A row well beyond the destination cannot be seen. Cap its delay
        // at the edge so a long track never keeps ticking for minutes.
        val steps = when (direction) {
            1 -> (lastBefore(next + height) { tops[it] } + 1).coerceAtMost(tops.lastIndex) - i
            -1 -> i - (lastBefore(next) { tops[it] } - 1).coerceAtLeast(0)
            else -> 0
        }.coerceAtLeast(0)
        elapsed = 0f
        glide = Glide(starts, next, i, direction, steps, if (anchor == null) WHEEL_MS else GLIDE_MS)
        target = next
    }

    suspend fun play(plan: Glide) {
        animate(0f, plan.length.toFloat(), animationSpec = tween(plan.length, easing = LinearEasing)) { ms, _ ->
            advance(plan, ms)
        }
    }

    internal fun advance(plan: Glide, ms: Float) {
        if (glide !== plan) return
        if (ms >= plan.length) glide = null else elapsed = ms
    }

    private companion object {
        const val GLIDE_MS = 1000
        const val STAGGER_MS = 60
        const val WHEEL_MS = 200
    }
}
