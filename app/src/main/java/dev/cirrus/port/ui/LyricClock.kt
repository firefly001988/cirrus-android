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

    /** The next instant that can change the picture. Only an active word
     * sweep needs a frame immediately. Lines and instrumental gaps can sleep. */
    fun nextUpdate(position: Long, words: Boolean): Long {
        if (!timed) return Long.MAX_VALUE
        val match = match(position)
        var next = lines.getOrNull(match.next)?.timeMs ?: Long.MAX_VALUE
        if (match.first < 0) return next
        fun include(index: Int) {
            next = minOf(next, end(index))
            val fragments = lines[index].fragments
            if (!words || fragments.isEmpty()) return
            val first = fragments.first().startMs
            val last = fragments.last()
            if (position < first) next = minOf(next, first)
            else if (position < last.startMs + last.durationMs) next = position
        }
        include(match.first)
        match.additional.forEach { include(it) }
        return next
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
