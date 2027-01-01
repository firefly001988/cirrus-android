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

private data class PhraseMatch(val plain: Int, val words: IntRange)

// Plain lyrics can include a parenthesised reading or spell out a prolonged
// sound. Normalize only the comparison key, never text or glyph offsets.
private val readingNote = Regex("""\([^()]*\)|（[^（）]*）""")
private val prolongedSound = Regex("""(.)\1{2,}""")
private fun phraseKey(text: String): String {
    val body = text.replace(readingNote, "").ifBlank { text }
    return body.filter { it.isLetterOrDigit() }.lowercase().replace(prolongedSound, "$1$1")
}

private const val PHRASE_WINDOW_MS = 5_000L
private const val RETIMED_MS = 500L

/**
 * Some otherwise aligned YRCs squeeze a response into a few milliseconds and
 * give the following vocal its time. Match by order only when the LRC has a
 * distinct cue for each row and the two texts agree across the song.
 */
private fun recoverCollapsedRows(
    lines: List<MutableLyricLine>, words: List<ParsedB2BLine>, durationMs: Long,
): Boolean {
    if (lines.size < 3 || lines.size != words.size) return false
    val collapsed = BooleanArray(words.size) { i ->
        val row = words[i]
        val gap = (lines.getOrNull(i + 1)?.originalMs ?: durationMs) - lines[i].originalMs
        row.durationMs == 0L || (row.fragments.size >= 3 &&
            row.durationMs < row.fragments.size * 40L && row.durationMs * 4 < gap)
    }
    if (collapsed.none { it } || lines.zipWithNext().any { (a, b) -> a.originalMs >= b.originalMs }) return false
    val matches = lines.indices.count { i ->
        val key = phraseKey(lines[i].text)
        key.isNotEmpty() && key == phraseKey(words[i].text)
    }
    if (matches * 5 < lines.size * 4) return false

    // Expand from an actual collapse only. A well-aligned cue separates it
    // from other timing differences, including intentional vocal overlaps.
    val repair = collapsed.copyOf()
    fun displaced(i: Int) = abs(words[i].startMs - lines[i].originalMs) > RETIMED_MS
    for (i in 1..lines.lastIndex) if (repair[i - 1] && displaced(i)) repair[i] = true
    for (i in lines.lastIndex - 1 downTo 0) if (repair[i + 1] && displaced(i)) repair[i] = true

    // Work backwards so the next row already has its final start. wordMs
    // remains the untranslated source clock for captions sharing a timestamp.
    for (i in lines.indices.reversed()) {
        val line = lines[i]
        val row = words[i]
        if (!repair[i] && !b2bMatchByTime(line, row)) continue
        if (!b2bMatchByContent(line, row)) continue
        val next = lines.getOrNull(i + 1)?.startMs
        if (repair[i]) {
            val sourceEnd = row.startMs + row.durationMs
            val end = next ?: if (durationMs > 0) minOf(sourceEnd, durationMs) else sourceEnd
            line.fitToInterval(line.originalMs, end)
        } else if (next != null && repair[i + 1] && line.startMs + line.durationMs > next) {
            // An earlier response can extend past the corrected lead vocal.
            val start = line.startMs.takeIf { it < next } ?: line.originalMs
            line.fitToInterval(start, next)
        }
    }
    return true
}

/** Fit the original relative rhythm to two reliable cues. When most marks
 * have no duration, fall back to line highlighting without inventing words. */
private fun MutableLyricLine.fitToInterval(start: Long, end: Long) {
    val from = startMs
    val original = durationMs
    startMs = start
    durationMs = (end - start).coerceAtLeast(0)
    if (durationMs == 0L || original == 0L || fragments.count { it.durationMs == 0L } * 2 >= fragments.size) {
        fragments.clear()
        return
    }
    fun retime(time: Long) = start + ((time - from).toDouble() / original * durationMs).toLong()
    for (i in fragments.indices) {
        val part = fragments[i]
        val begin = retime(part.startMs)
        fragments[i] = part.copy(startMs = begin, durationMs = retime(part.startMs + part.durationMs) - begin)
    }
}

/**
 * Some NetEase YRCs are independently segmented and retimed. Matching those by
 * overlapping time ranges can associate a repeated phrase with its next occurrence.
 * Look for complete phrases in order, consuming each word row at most once.
 */
private fun retimedPhrases(
    plain: List<MutableLyricLine>, words: List<ParsedB2BLine>, durationMs: Long,
): List<PhraseMatch>? {
    if (plain.size < 3 || words.size * 3 < plain.size * 2) return null
    if (words.size == plain.size && plain.indices.all { abs(plain[it].startMs - words[it].startMs) <= RETIMED_MS }) return null
    if (words.first().startMs > plain.first().startMs + PHRASE_WINDOW_MS ||
        words.last().startMs + words.last().durationMs < plain.last().startMs - PHRASE_WINDOW_MS
    ) return null
    if (words.any { it.durationMs <= 0L || (durationMs > 0 && it.startMs >= durationMs) }) return null

    val keys = words.map { phraseKey(it.text) }
    val matches = mutableListOf<PhraseMatch>()
    var next = 0
    var divergent = 0
    for ((index, line) in plain.withIndex()) {
        val phrase = phraseKey(line.text)
        if (phrase.isEmpty()) continue
        while (next < words.size && words[next].startMs < line.startMs - PHRASE_WINDOW_MS) next++
        search@ for (first in next until words.size) {
            if (words[first].startMs > line.startMs + PHRASE_WINDOW_MS) break
            var candidate = ""
            for (last in first until words.size) {
                if (keys[last].isEmpty()) break
                // A held syllable may straddle the boundary between two rows.
                candidate = if (last == first) keys[last] else (candidate + keys[last]).replace(prolongedSound, "$1$1")
                if (!phrase.startsWith(candidate)) break
                if (phrase == candidate) {
                    matches += PhraseMatch(index, first..last)
                    if (first != last || abs(line.startMs - words[first].startMs) > RETIMED_MS) divergent++
                    next = last + 1
                    break@search
                }
            }
        }
    }
    // Keep the normal spelling-preserving merge for small corrections, unrelated
    // versions and partial word data. Require coverage on both sides.
    val covered = matches.sumOf { it.words.last - it.words.first + 1 }
    return matches.takeIf {
        it.size >= 3 && it.size * 3 >= plain.size * 2 && covered * 3 >= words.size * 2 &&
            divergent * 2 >= it.size
    }
}

/** Preserve LRC spelling for matching rows. An independently timed YRC must
 * use its own row boundaries and word clock throughout. */
fun parseLyricsWithB2B(
    original: String?,
    translation: String? = null,
    b2b: String? = null,
    trackDurationMs: Long = 0L,
    romanization: String? = null,
    timedRomanization: String? = null,
    timedTranslation: String? = null,
): List<LyricLine> = parseNeteaseLyrics(
    original, translation, b2b, trackDurationMs, romanization, timedRomanization, timedTranslation,
).lines

internal fun parseNeteaseLyrics(
    original: String?,
    translation: String? = null,
    b2b: String? = null,
    trackDurationMs: Long = 0L,
    romanization: String? = null,
    timedRomanization: String? = null,
    timedTranslation: String? = null,
): LoadedLyrics {
    val words = parseB2B(b2b).ifEmpty { parseB2B(original) }.sortedBy { it.startMs }
    val timed = parseTimedLines(original).sortedBy { it.startMs }
    if (timed.isEmpty() && words.isEmpty()) {
        return LoadedLyrics(plainLines(original, translation, romanization), LyricSource.NETEASE)
    }

    setLineDurations(timed, trackDurationMs)
    val recovered = recoverCollapsedRows(timed, words, trackDurationMs)
    val phrases = if (recovered) null else retimedPhrases(timed, words, trackDurationMs)
    val useWords = timed.isEmpty() || phrases != null
    val pieces = if (useWords) {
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
    } else timed
    if (!useWords && !recovered && words.isNotEmpty()) {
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

    // Pair LRC text and secondary lines on their original clock before changing
    // any cues. Collapsed word rows must keep the ordinary line clock.
    val ordinary = if (recovered || phrases != null) {
        val plain = if (recovered) timed.map { MutableLyricLine(it.originalMs, it.text) } else timed
        if (recovered) setLineDurations(plain, trackDurationMs)
        plain.toLyricLines(secondaryLines(plain, translation, null), secondaryLines(plain, romanization, null))
    } else null

    fun secondary(regular: String?, wordTimed: String?, field: (LyricLine) -> String): List<String> {
        if (phrases == null || ordinary == null) return secondaryLines(ordered, regular, wordTimed)
        // The two clocks are independent. A translation belonging to a whole
        // phrase fills only its first row, and never overwrites timed subtitles.
        val result = secondaryLines(ordered, null, wordTimed).toMutableList()
        for ((index, rows) in phrases) {
            if (rows.all { result[it].isEmpty() }) result[rows.first] = field(ordinary[index])
        }
        return result
    }
    val translations = secondary(translation, timedTranslation, LyricLine::translation)
    val readings = secondary(romanization, timedRomanization, LyricLine::romanization)
    val lines = ordered.toLyricLines(translations, readings)
    if (phrases == null || ordinary == null) return LoadedLyrics(lines, LyricSource.NETEASE, ordinary)
    return LoadedLyrics(
        lines, LyricSource.NETEASE,
        lineFallback = alignOrdinaryCues(ordinary, lines, phrases, trackDurationMs),
        translatedLines = groupSharedTranslations(ordinary, lines, phrases),
    )
}

/** When the YRC is coherent but the LRC runs late, keep the LRC's wording
 * and line breaks. Each verified phrase supplies its own start and stop.
 * Multiple ordinary lines over one held sound share the interval between
 * neighbouring matches in proportion to their original timing. */
private fun alignOrdinaryCues(
    plain: List<LyricLine>, words: List<LyricLine>, phrases: List<PhraseMatch>, durationMs: Long,
): List<LyricLine> {
    val starts = LongArray(plain.size)
    val ends = LongArray(plain.size)
    var previous = -1
    for ((index, rows) in phrases) {
        val target = words[rows.first].timeMs
        val left = plain.getOrNull(previous)?.timeMs ?: 0L
        val base = starts.getOrNull(previous) ?: 0L
        val span = (plain[index].timeMs - left).coerceAtLeast(1)
        for (i in previous + 1 until index) {
            val fraction = (plain[i].timeMs - left).toDouble() / span
            starts[i] = base + ((target - base) * fraction).toLong()
        }
        starts[index] = target
        ends[index] = rows.maxOf { words[it].timeMs + words[it].durationMs }
        previous = index
    }
    // Keep the last measured offset for an unmatched tail.
    for (i in previous + 1 until plain.size) {
        starts[i] = starts[previous] + (plain[i].timeMs - plain[previous].timeMs)
    }
    return plain.mapIndexed { i, line ->
        val next = starts.getOrNull(i + 1) ?: durationMs
        val end = when {
            ends[i] == 0L -> next
            next <= 0L -> ends[i]
            else -> minOf(ends[i], next)
        }
        line.copy(timeMs = starts[i], durationMs = (end - starts[i]).coerceAtLeast(0))
    }
}

/** Display one caption under its entire phrase, without duplicating it under
 * every short row. Original and romanized views retain the native word rows. */
private fun groupSharedTranslations(
    plain: List<LyricLine>, words: List<LyricLine>, phrases: List<PhraseMatch>,
): List<LyricLine>? {
    val result = mutableListOf<LyricLine>()
    var next = 0
    for ((index, rows) in phrases) {
        val caption = plain[index].translation
        if (rows.first == rows.last || caption.isBlank()) continue
        if (rows.any { words[it].translation.isNotBlank() && words[it].translation != caption }) continue
        result.addAll(words.subList(next, rows.first))
        val parts = words.subList(rows.first, rows.last + 1)
        val start = parts.first().timeMs
        val end = parts.maxOf { it.timeMs + it.durationMs }
        val fragments = buildList<LyricFragment> {
            for (part in parts) {
                // Retain each syllable's exact time and preserve the word
                // boundary at a soft wrap without inserting a timed token.
                if (isNotEmpty()) this[lastIndex] = last().copy(text = last().text + " ")
                addAll(part.fragments)
            }
        }
        result += LyricLine(
            timeMs = start, text = fragments.joinToString("") { it.text },
            translation = caption, durationMs = end - start, fragments = fragments,
            romanization = parts.map { it.romanization }.filter { it.isNotBlank() }.joinToString(" "),
        )
        next = rows.last + 1
    }
    if (next == 0) return null
    result.addAll(words.subList(next, words.size))
    return result
}

private fun List<MutableLyricLine>.toLyricLines(
    translations: List<String>, readings: List<String>,
): List<LyricLine> =
    mapIndexed { i, line ->
        LyricLine(
            timeMs = line.startMs, text = line.text,
            translation = translations[i], romanization = readings[i],
            durationMs = line.durationMs, fragments = line.fragments.toList(),
        )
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
        // A collapsed call and its answer can share a timestamp. Keep both
        // subtitles and consume them in source order.
        val fromWords = source == wordTimed
        val available = java.util.TreeMap<Long, ArrayDeque<String>>()
        fun add(ms: Long, value: String) = available.getOrPut(ms) { ArrayDeque() }.addLast(value)
        parseB2B(source).forEach { add(it.startMs, it.text) }
        parseTimedLines(source).forEach { add(it.startMs, wordStamp.replace(it.text, "").trim()) }
        if (available.isEmpty()) continue
        for (tolerance in listOf(0L, ALIGNMENT_MS)) {
            for ((i, line) in lines.withIndex()) {
                if (result[i].isNotEmpty()) continue
                val keys = listOfNotNull(
                    if (fromWords) line.wordMs else line.originalMs,
                    if (fromWords) line.originalMs else line.wordMs,
                    line.startMs, line.fragments.firstOrNull()?.startMs,
                )
                val key = keys.firstOrNull { available.containsKey(it) } ?: if (tolerance > 0) {
                    keys.flatMap { listOfNotNull(available.floorKey(it), available.ceilingKey(it)) }
                        .minByOrNull { candidate -> keys.minOf { abs(it - candidate) } }
                        ?.takeIf { candidate -> keys.any { abs(it - candidate) <= tolerance } }
                } else null
                if (key != null) {
                    val values = available.getValue(key)
                    val value = values.removeFirst()
                    if (values.isEmpty()) available.remove(key)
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
