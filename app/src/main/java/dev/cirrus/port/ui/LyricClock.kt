package dev.cirrus.port.ui

import dev.cirrus.port.data.LyricLine

/**
 * NetEase's built-in LRC/YRC stream can contain duets. A line may still be
 * active several entries after it started. Start times are sorted by the
 * parser. The latest end up to each row makes a seek logarithmic in the
 * common case, without throwing away simultaneous or overlapping lines.
 */
internal class LyricClock(private val lines: List<LyricLine>) {
    val timed = lines.any { it.timeMs >= 0L }

    private fun end(index: Int): Long {
        val line = lines[index]
        return when {
            line.timeMs < 0L -> -1L
            line.durationMs == 0L && index == lines.lastIndex -> Long.MAX_VALUE
            else -> line.timeMs + line.durationMs
        }
    }

    private val latestEnd = LongArray(lines.size).apply {
        for (i in indices) this[i] = maxOf(if (i == 0) -1L else this[i - 1], end(i))
    }

    data class Match(val next: Int, val first: Int, val additional: List<Int>)

    fun match(position: Long): Match {
        if (!timed) return Match(0, -1, emptyList())
        val next = firstAfter(position) { lines[it].timeMs }
        val first = firstAfter(position) { latestEnd[it] }
        if (first >= next || lines[first].timeMs < 0L) return Match(next, -1, emptyList())
        val others = if (first + 1 == next) emptyList() else buildList {
            for (i in first + 1 until next) if (position < end(i)) add(i)
        }
        return Match(next, first, others)
    }

    private inline fun firstAfter(position: Long, value: (Int) -> Long): Int {
        var lo = 0
        var hi = lines.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (value(mid) <= position) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
