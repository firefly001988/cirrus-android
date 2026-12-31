package dev.cirrus.port.data

import kotlin.math.abs

// Both the line-only and word-timed paths use this clock. Never read a centisecond
// suffix such as [02:14:35] as hours/minutes/seconds.
private val stamp = Regex("""\[(?:(\d{1,2}):(?=\d{1,2}:\d{1,2}[.,:]))?(\d{1,4}):(\d{1,2})(?:[.,:](\d{1,9}))?]""")
private val offsetTag = Regex("""(?i)\[offset\s*:\s*([+-]?\d{1,9})\s*]""")
private val wordLine = Regex("""^\[(\d{1,10}),(\d{1,10})]""")
private val wordStamp = Regex("""\((\d{1,10}),(\d{1,10})(?:,-?\d+)?\)""")
private const val ALIGNMENT_MS = 120L

private class MutableLyricLine(
    val originalMs: Long,
    val text: String,
    var durationMs: Long = 0L,
    val fragments: MutableList<LyricFragment> = mutableListOf(),
) {
    var startMs = originalMs
    var wordMs: Long? = null
}

private class ParsedB2BLine(val startMs: Long, val durationMs: Long, val fragments: List<LyricFragment>) {
    val text get() = fragments.joinToString("") { it.text }.trim()
}

/** Accept a YRC-only response. If both formats exist, preserve the LRC's spelling
 * and punctuation while using matched word timings for the same line. */
fun parseLyricsWithB2B(
    original: String?,
    translation: String? = null,
    b2b: String? = null,
    trackDurationMs: Long = 0L,
    romanization: String? = null,
    timedRomanization: String? = null,
    timedTranslation: String? = null,
): List<LyricLine> {
    val words = parseB2B(b2b).ifEmpty { parseB2B(original) }.sortedBy { it.startMs }
    val timed = parseTimedLines(original).sortedBy { it.startMs }
    if (timed.isEmpty() && words.isEmpty()) return plainLines(original, translation, romanization)

    val pieces = timed.ifEmpty {
        words.map { row ->
            // A YRC-only line is trimmed for display. Keep internal separators,
            // but give the glyph renderer the same UTF-16 offsets as the label.
            val from = row.fragments.indexOfFirst { it.text.isNotBlank() }
            val to = row.fragments.indexOfLast { it.text.isNotBlank() }
            val fragments = row.fragments.subList(from, to + 1).toMutableList()
            fragments[0] = fragments.first().let { it.copy(text = it.text.trimStart()) }
            fragments[fragments.lastIndex] = fragments.last().let { it.copy(text = it.text.trimEnd()) }
            MutableLyricLine(row.startMs, row.text, row.durationMs, fragments).apply {
                wordMs = row.startMs
            }
        }
    }
    setLineDurations(pieces, trackDurationMs)
    if (timed.isNotEmpty() && words.isNotEmpty()) {
        var next = 0
        for (word in words) {
            for (i in next until pieces.size) {
                val line = pieces[i]
                if (line.startMs > word.startMs + maxOf(word.durationMs, ALIGNMENT_MS)) break
                if (b2bMatchByTime(line, word) && b2bMatchByContent(line, word)) {
                    next = i + 1
                    break
                }
            }
        }
    }
    val ordered = pieces.sortedBy { it.startMs }
    setLineDurations(ordered, trackDurationMs)
    val translations = secondaryLines(ordered, translation, timedTranslation)
    val readings = secondaryLines(ordered, romanization, timedRomanization)
    return ordered.mapIndexed { i, line ->
        LyricLine(
            timeMs = line.startMs, text = line.text,
            translation = translations[i], romanization = readings[i],
            durationMs = line.durationMs, fragments = line.fragments.toList(),
        )
    }
}

private fun setLineDurations(lines: List<MutableLyricLine>, trackDurationMs: Long) {
    var next = trackDurationMs
    for (i in lines.indices.reversed()) {
        val line = lines[i]
        if (i < lines.lastIndex && lines[i + 1].startMs > line.startMs) next = lines[i + 1].startMs
        if (line.fragments.isEmpty() || line.durationMs <= 0L) line.durationMs = (next - line.startMs).coerceAtLeast(0L)
    }
}

private fun plainLines(original: String?, translation: String?, romanization: String?): List<LyricLine> {
    fun clean(raw: String?) = raw.orEmpty().lineSequence().map { it.trim().removePrefix("\uFEFF") }
        .filter { it.isNotEmpty() && !it.startsWith('[') && !it.startsWith('{') && it != "null" }.toList()
    val lines = clean(original)
    fun aligned(raw: String?) = clean(raw).takeIf { it.size == lines.size }
    val translations = aligned(translation)
    val readings = aligned(romanization)
    return lines.mapIndexed { i, line ->
        LyricLine(
            -1L, line, translation = translations?.get(i)?.takeUnless { it == line }.orEmpty(),
            romanization = readings?.get(i)?.takeUnless { it == line }.orEmpty(),
        )
    }
}

private fun parseTimedLines(lrc: String?): List<MutableLyricLine> {
    if (lrc.isNullOrBlank()) return emptyList()
    val offset = offsetTag.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val result = mutableListOf<MutableLyricLine>()
    for (raw in lrc.lineSequence()) {
        val line = raw.trim().removePrefix("\uFEFF").trimStart()
        if (!line.startsWith('[')) continue
        val times = mutableListOf<Long>()
        var cursor = 0
        while (cursor < line.length) {
            val token = stamp.matchAt(line, cursor) ?: break
            val (hour, minute, second, fraction) = token.destructured
            val ms = (hour.toLongOrNull() ?: 0L) * 3_600_000L + minute.toLong() * 60_000L +
                second.toLong() * 1000L + fraction.take(3).padEnd(3, '0').toLong()
            times += (ms - offset).coerceAtLeast(0)
            cursor = token.range.last + 1
            while (cursor < line.length && line[cursor].isWhitespace()) cursor++
        }
        if (times.isEmpty()) continue
        val text = line.substring(cursor).trim()
        if (text.isNotEmpty()) times.distinct().forEach { result.add(MutableLyricLine(it, text)) }
    }
    return result
}

private fun parseB2B(text: String?): List<ParsedB2BLine> {
    if (text.isNullOrBlank()) return emptyList()
    val result = mutableListOf<ParsedB2BLine>()
    for (raw in text.lineSequence()) {
        val row = raw.trim().removePrefix("\uFEFF")
        val head = wordLine.find(row) ?: continue
        val start = head.groupValues[1].toLong()
        val duration = head.groupValues[2].toLong()
        val marks = wordStamp.findAll(row, head.range.last + 1).toList()
        if (marks.isEmpty()) continue
        // YRC uses absolute milliseconds. Some older word rows restart at zero.
        val relative = start > 0 && marks.first().groupValues[1].toLong() == 0L &&
            marks.last().groupValues[1].toLong() <= duration
        val fragments = marks.mapIndexed { index, marker ->
            val end = marks.getOrNull(index + 1)?.range?.first ?: row.length
            val time = marker.groupValues[1].toLong() + if (relative) start else 0L
            LyricFragment(time, marker.groupValues[2].toLong(), row.substring(marker.range.last + 1, end))
        }
        if (fragments.none { it.text.isNotBlank() } || fragments.zipWithNext().any { it.first.startMs > it.second.startMs }) continue
        val lastEnd = fragments.maxOf { it.startMs + it.durationMs }
        result.add(ParsedB2BLine(start, maxOf(duration, lastEnd - start), fragments))
    }
    return result
}

/** Exact times get first choice. Only then allow small rounding differences,
 * and never use a single secondary line twice on adjacent lyrics. */
private fun secondaryLines(
    lines: List<MutableLyricLine>, regular: String?, wordTimed: String?,
): List<String> {
    val result = MutableList(lines.size) { "" }
    for (source in listOfNotNull(wordTimed, regular).distinct()) {
        val available = java.util.TreeMap<Long, String>()
        parseB2B(source).forEach { available[it.startMs] = it.text }
        parseTimedLines(source).forEach { available[it.startMs] = wordStamp.replace(it.text, "").trim() }
        if (available.isEmpty()) continue
        for (tolerance in listOf(0L, ALIGNMENT_MS)) {
            for ((i, line) in lines.withIndex()) {
                if (result[i].isNotEmpty()) continue
                val keys = listOfNotNull(line.wordMs, line.originalMs, line.startMs, line.fragments.firstOrNull()?.startMs)
                val key = keys.firstOrNull { available.containsKey(it) } ?: if (tolerance > 0) {
                    keys.flatMap { listOfNotNull(available.floorKey(it), available.ceilingKey(it)) }
                        .minByOrNull { candidate -> keys.minOf { abs(it - candidate) } }
                        ?.takeIf { candidate -> keys.any { abs(it - candidate) <= tolerance } }
                } else null
                if (key != null) {
                    val value = available.remove(key).orEmpty()
                    if (value != line.text && value != "null") result[i] = value
                }
            }
        }
    }
    return result
}

private fun b2bMatchByTime(line: MutableLyricLine, b2bLine: ParsedB2BLine): Boolean {
    if (abs(line.startMs - b2bLine.startMs) <= ALIGNMENT_MS) return true
    val start = maxOf(line.startMs.toDouble(), b2bLine.startMs.toDouble())
    val end = minOf(
        (line.startMs + line.durationMs).toDouble(),
        (b2bLine.startMs + b2bLine.durationMs).toDouble(),
    )
    val range = end - start
    if (range <= 0) return false
    val lineDuration = line.durationMs.toDouble()
    val b2bDuration = b2bLine.durationMs.toDouble()
    return (lineDuration > 0 && range / lineDuration >= 0.5) ||
        (b2bDuration > 0 && range / b2bDuration >= 0.5)
}

private fun b2bMatchByContent(line: MutableLyricLine, b2bLine: ParsedB2BLine): Boolean {
    var lineText = line.text
    val corrected = mutableListOf<LyricFragment>()
    var empty = 0
    for (fragment in b2bLine.fragments) {
        if (fragment.text.trim().isEmpty()) {
            empty++
            continue
        }
        val remaining = lineText.trimStart()
        val match = approximatelyEquals(remaining, fragment.text.trim(), 3) ?: continue
        var matchPosition = match.first + (lineText.length - remaining.length)
        var matchLength = match.second
        if (matchPosition > 0 && lineText.take(matchPosition).isBlank()) {
            matchLength += matchPosition
            matchPosition = 0
        }
        if (matchPosition > 0) {
            val last = corrected.lastOrNull()
            if (last != null) {
                corrected[corrected.lastIndex] = last.copy(text = last.text + lineText.substring(0, matchPosition))
            } else {
                matchLength += matchPosition
                matchPosition = 0
            }
        }
        if (matchPosition >= lineText.length) continue
        val end = (matchPosition + matchLength).coerceAtMost(lineText.length)
        corrected.add(LyricFragment(fragment.startMs, fragment.durationMs, lineText.substring(matchPosition, end)))
        lineText = lineText.substring(end)
    }
    if (corrected.isEmpty() || corrected.size + empty < b2bLine.fragments.size * 0.75) return false
    if (lineText.isNotEmpty()) {
        corrected[corrected.lastIndex] = corrected.last().copy(text = corrected.last().text + lineText)
    }
    line.wordMs = b2bLine.startMs
    line.startMs = minOf(b2bLine.startMs, corrected.first().startMs)
    line.durationMs = (corrected.maxOf { it.startMs + it.durationMs } - line.startMs).coerceAtLeast(0)
    line.fragments.clear()
    line.fragments.addAll(corrected)
    return true
}

private fun approximatelyEquals(main: String, pattern: String, tolerance: Int): Pair<Int, Int>? {
    if (pattern.isEmpty() || main.isEmpty()) return null
    var error = 0
    var mainPos = -1
    var tempMainPos = main.indexOf(pattern[0], ignoreCase = true)
    if (tempMainPos == -1) return null
    for (t in pattern) {
        while (tempMainPos < main.length && !main[tempMainPos].equals(t, ignoreCase = true)) {
            tempMainPos++
            error++
            if (error > tolerance) return null
        }
        if (tempMainPos == main.length) return null
        if (mainPos == -1) mainPos = tempMainPos
        tempMainPos++
    }
    return mainPos to (tempMainPos - mainPos)
}
