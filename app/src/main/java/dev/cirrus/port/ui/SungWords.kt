package dev.cirrus.port.ui

import dev.cirrus.port.data.LyricFragment
import dev.cirrus.port.data.LyricStyle
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.exp

internal fun karaokeFraction(time: Long, start: Long, duration: Long): Float = when {
    time < start -> 0f
    duration <= 0L -> 1f
    else -> ((time - start).toFloat() / duration).coerceIn(0f, 1f)
}

/** UTF-16 range and original timing of one source syllable inside a word. */
internal class SungSpan(val start: Int, val end: Int, val beginMs: Long, val endMs: Long)

/** The unit of afterglow stays a complete word even while its ink sweeps. */
internal class SungUnit(
    val start: Int, val end: Int, val beginMs: Long, val endMs: Long,
    val sweep: List<SungSpan> = emptyList(),
) {
    fun revealAt(positionMs: Long): Float {
        val attack = ((endMs - beginMs) * .48f).coerceIn(1f, 135f)
        return smoothReveal((positionMs - beginMs) / attack)
    }

    /** Earlier units keep a faint afterglow until the group finishes. */
    fun lightAt(positionMs: Long): Float {
        if (positionMs <= beginMs) return 0f
        if (positionMs < endMs) return revealAt(positionMs)
        return .12f + .88f * exp(-(positionMs - endMs) / 525f)
    }
}

/** One afterglow envelope. In alphabetic sentences, each word owns its lift.
 * A space-delimited CJK group still rises as a whole. */
internal class SungGroup(val units: List<SungUnit>, val liftByWord: Boolean = false) {
    val start = units.first().start
    val end = units.last().end
    val beginMs = units.first().beginMs
    val endMs = units.last().endMs

    fun liftAt(positionMs: Long, index: Int = currentIndex(positionMs)): Float {
        val word = if (liftByWord) units[index] else null
        val start = word?.beginMs ?: beginMs
        val end = word?.endMs ?: endMs
        val rise = ((end - start) * .67f).coerceIn(1f, 240f)
        return smoothReveal((positionMs - start) / rise)
    }

    fun lightAt(positionMs: Long): Float {
        if (positionMs <= beginMs || positionMs >= endMs) return 0f
        // Individual units decay through pauses. Fade the whole group only at its end.
        val fade = ((endMs - beginMs) * .25f).coerceIn(1f, 135f)
        return smoothReveal((endMs - positionMs) / fade)
    }

    fun currentIndex(time: Long): Int {
        var lo = 0
        var hi = units.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (units[mid].beginMs <= time) lo = mid + 1 else hi = mid
        }
        return (lo - 1).coerceAtLeast(0)
    }
}

/** Split a multi-letter timestamp only inside its own time range. If a
 * grapheme spans several source fragments, keep the entire combined range. */
private fun graphemesOf(text: String, fragments: List<LyricFragment>, spanStarts: BooleanArray): List<SungUnit> {
    val clusters = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
    val starts = mutableListOf<Int>()
    var index = clusters.first()
    while (index < text.length) {
        val c = text.codePointAt(index)
        val previous = if (index == 0) 0 else text.codePointBefore(index)
        if (!text[index].isWhitespace() && previous != 0x200D && c != 0x200D && c !in 0x1F3FB..0x1F3FF) {
            starts.add(index)
        }
        index = clusters.next()
        if (index == BreakIterator.DONE) break
    }
    if (starts.isEmpty()) return emptyList()
    val times = LongArray(starts.size)
    val ends = LongArray(starts.size)
    var next = 0
    var offset = 0
    for ((indexInLine, fragment) in fragments.withIndex()) {
        val first = next
        offset += fragment.text.length
        while (next < starts.size && starts[next] < offset) next++
        val count = next - first
        if (count > 0) spanStarts[first] = true
        if (count == 0 && first > 0 && fragment.text.isNotBlank()) {
            ends[first - 1] = maxOf(ends[first - 1], fragment.startMs + fragment.durationMs)
        }
        // A source span may contain several words and overlap the next
        // timestamp. Never interpolate a word past the next explicit onset.
        val following = fragments.getOrNull(indexInLine + 1)
        val duration = if (following == null) fragment.durationMs else {
            minOf(fragment.durationMs, following.startMs - fragment.startMs).coerceAtLeast(0L)
        }
        for (j in first until next) {
            times[j] = fragment.startMs + duration * (j - first) / count
            ends[j] = fragment.startMs + duration * (j - first + 1) / count
        }
    }
    return starts.mapIndexed { i, start ->
        val stop = if (i == starts.lastIndex) ends[i] else minOf(ends[i], times[i + 1])
        SungUnit(if (i == 0) 0 else start, starts.getOrNull(i + 1) ?: text.length, times[i], stop)
    }
}

// A line can switch languages mid-phrase. Choose the smallest readable
// highlight from the original script, independently of the UI locale.
private enum class Reading { Alphabetic, Character, Neutral }

private fun readingOf(codePoint: Int): Reading {
    if (!Character.isLetter(codePoint)) {
        return if (Character.getType(codePoint) == Character.OTHER_SYMBOL.toInt()) Reading.Character else Reading.Neutral
    }
    return when (Character.UnicodeScript.of(codePoint)) {
        Character.UnicodeScript.LATIN, Character.UnicodeScript.GREEK, Character.UnicodeScript.CYRILLIC,
        Character.UnicodeScript.HEBREW, Character.UnicodeScript.ARABIC, Character.UnicodeScript.ARMENIAN,
        Character.UnicodeScript.GEORGIAN, Character.UnicodeScript.DEVANAGARI, Character.UnicodeScript.BENGALI,
        Character.UnicodeScript.GUJARATI, Character.UnicodeScript.GURMUKHI, Character.UnicodeScript.TAMIL,
        Character.UnicodeScript.TELUGU, Character.UnicodeScript.KANNADA, Character.UnicodeScript.MALAYALAM ->
            Reading.Alphabetic
        else -> Reading.Character
    }
}

private val abbreviation = Regex("""(?:Mr|Mrs|Ms|Dr|Prof|Sr|Jr|St|[A-Z]|(?:[A-Z]\.)+[A-Z])\.""", RegexOption.IGNORE_CASE)

private fun endsSentence(text: String, start: Int, end: Int): Boolean {
    var last = end - 1
    while (last >= start && (text[last].isWhitespace() || text[last] in "\"'’”»)]}」』")) last--
    if (last < start) return false
    return when (text[last]) {
        '!', '?', '…', '。', '！', '？', '؟', '।' -> true
        '.' -> !abbreviation.matches(text.substring(start, last + 1))
        else -> false
    }
}

private fun List<SungUnit>.joined(first: Int, end: Int, spanStarts: BooleanArray): SungUnit {
    // A source syllable may be part of a word, or cover several words.
    // Keep its original time splits without splitting graphemes or the lift.
    val parts = ArrayList<SungSpan>()
    var from = this[first]
    for (i in first until end) {
        if (i + 1 < end && !spanStarts[i + 1]) continue
        val to = this[i]
        parts.add(SungSpan(from.start, to.end, from.beginMs, to.endMs))
        if (i + 1 < end) from = this[i + 1]
    }
    val a = this[first]
    val b = this[end - 1]
    return SungUnit(a.start, b.end, a.beginMs, b.endMs, parts)
}

/** Word boundaries control alphabetic motion and the sweep within each word.
 * Sentence boundaries control how long earlier words keep their glow. */
internal class SungWords(fragments: List<LyricFragment>, style: LyricStyle = LyricStyle.Word) {
    val groups: List<SungGroup>

    init {
        val text = fragments.joinToString("") { it.text }
        val spanStarts = BooleanArray(text.length)
        val glyphs = graphemesOf(text, fragments, spanStarts)
        val scripts = Array(glyphs.size) { i ->
            val start = if (i == 0) text.indexOfFirst { !it.isWhitespace() } else glyphs[i].start
            readingOf(text.codePointAt(start))
        }
        val alphabeticLine = Reading.Alphabetic in scripts && Reading.Character !in scripts
        groups = buildList {
            var sentence = mutableListOf<SungUnit>()
            fun finishSentence() {
                if (sentence.isEmpty()) return
                add(SungGroup(sentence, liftByWord = sentence.size > 1))
                sentence = mutableListOf()
            }
            var first = 0
            for (i in glyphs.indices) {
                // graphemesOf leaves spaces on the preceding visible glyph.
                val gap = text[glyphs[i].end - 1]
                val space = Character.getType(gap) == Character.SPACE_SEPARATOR.toInt()
                val hardBreak = gap == '\n' || gap == '\r'
                val wordGap = gap.isWhitespace() &&
                    (scripts[i] == Reading.Alphabetic || scripts.getOrNull(i + 1) == Reading.Alphabetic)
                if (i < glyphs.lastIndex && !space && !wordGap) continue

                val until = i + 1
                val alphabetic = alphabeticLine || ((first..i).any { scripts[it] == Reading.Alphabetic } &&
                    (first..i).none { scripts[it] == Reading.Character })
                if (alphabetic) {
                    val word = glyphs.joined(first, until, spanStarts)
                    sentence += word
                    if (style != LyricStyle.Word || hardBreak || endsSentence(text, word.start, word.end)) {
                        finishSentence()
                    }
                } else {
                    finishSentence()
                    val units = mixedUnits(glyphs, scripts, first, until, spanStarts)
                    if (style == LyricStyle.Word) add(SungGroup(units))
                    else for (unit in units) add(SungGroup(listOf(unit)))
                }
                first = until
            }
            finishSentence()
        }
    }

    /** Reconstruct the pose from the playback clock even on seek and recycling. */
    fun groupAt(positionMs: Long): SungGroup? {
        var lo = 0
        var hi = groups.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (groups[mid].beginMs <= positionMs) lo = mid + 1 else hi = mid
        }
        return groups.getOrNull(lo - 1)
    }
}

/** Keep an embedded word intact even without surrounding spaces, as in
 * "東京Sky駅". The surrounding characters retain their original grouping. */
private fun mixedUnits(
    glyphs: List<SungUnit>, scripts: Array<Reading>, first: Int, until: Int, spanStarts: BooleanArray,
): List<SungUnit> = buildList {
    var pos = first
    while (pos < until) {
        if (scripts[pos] == Reading.Character) {
            add(glyphs[pos++])
            continue
        }
        val start = pos
        while (pos < until && scripts[pos] != Reading.Character) pos++
        if ((start until pos).any { scripts[it] == Reading.Alphabetic }) add(glyphs.joined(start, pos, spanStarts))
        else addAll(glyphs.subList(start, pos))
    }
}
