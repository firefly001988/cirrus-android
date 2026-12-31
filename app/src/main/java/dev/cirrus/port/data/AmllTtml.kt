package dev.cirrus.port.data

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong

// AMLL uses absolute song times, including inside timed divs and background vocals.
private val timestamp = Regex("""(?:(?:(\d+):)?(\d+):)?(\d+(?:\.\d+)?)(ms|s)?""")

internal fun ttmlMillis(raw: String): Long? {
    val (hours, minutes, seconds, unit) = timestamp.matchEntire(raw.trim())?.destructured ?: return null
    val value = seconds.toDoubleOrNull() ?: return null
    if (minutes.isNotEmpty() && (value >= 60 || unit.isNotEmpty())) return null
    val total = if (unit == "ms") value else {
        val h = hours.ifEmpty { "0" }.toIntOrNull() ?: return null
        val m = minutes.ifEmpty { "0" }.toIntOrNull() ?: return null
        if (hours.isNotEmpty() && m >= 60) return null
        (h * 3600.0 + m * 60.0 + value) * 1000
    }
    return total.takeIf { it in 0.0..86_400_000.0 }?.roundToLong()
}

private fun Element.attr(name: String): String {
    if (hasAttribute(name)) return getAttribute(name)
    for (i in 0 until attributes.length) {
        val item = attributes.item(i)
        if (item.nodeName.substringAfter(':') == name) return item.nodeValue.orEmpty()
    }
    return ""
}

private val Element.tag get() = tagName.substringAfter(':')
private fun Element.begin() = ttmlMillis(attr("begin"))
private fun Element.end(start: Long?) = ttmlMillis(attr("end"))
    ?: start?.let { from -> ttmlMillis(attr("dur"))?.let { from + it } }

private inline fun Element.children(block: (Node) -> Unit) {
    var node = firstChild
    while (node != null) {
        block(node)
        node = node.nextSibling
    }
}

private class SecondaryText {
    var translation = ""
    var romanization = ""
    private var rank = -1

    fun add(roman: Boolean, lang: String, text: String) {
        val value = text.trim()
        if (value.isEmpty()) return
        if (roman) {
            if (romanization.isEmpty()) romanization = value
        } else {
            val priority = when {
                lang.startsWith("zh-Hans", true) || lang.equals("zh-CN", true) -> 3
                lang.startsWith("zh", true) -> 2
                lang.isBlank() -> 1
                else -> 0
            }
            if (priority > rank) {
                translation = value
                rank = priority
            }
        }
    }
}

private data class WordMark(val offset: Int, val start: Long, val end: Long?)

/** Keep positions in the same UTF-16 string that the Compose lyric layout measures.
 * Punctuation and spaces between timed spans belong to the preceding fragment. */
private class TtmlRow(val element: Element, val secondary: SecondaryText, val parent: TtmlRow? = null) {
    val text = StringBuilder()
    val words = mutableListOf<WordMark>()
    // Rows are first queried after collecting all timed spans. Sorting must
    // not reparse every DOM timestamp on each comparison.
    val start: Long? by lazy(LazyThreadSafetyMode.NONE) { element.begin() ?: words.firstOrNull()?.start ?: parent?.start }
    val end: Long? by lazy(LazyThreadSafetyMode.NONE) { element.end(start) ?: words.lastOrNull()?.end ?: parent?.end }

    fun line(next: Long): LyricLine? {
        val from = start ?: return null
        val value = text.toString().trim()
        if (value.isEmpty()) return null
        val until = end?.takeIf { it > from } ?: next.coerceAtLeast(from)
        val indent = text.indexOfFirst { !it.isWhitespace() }
        val fragments = ArrayList<LyricFragment>(words.size)
        var left = 0
        for ((index, mark) in words.withIndex()) {
            val following = words.getOrNull(index + 1)
            val right = following?.let { (it.offset - indent).coerceIn(left, value.length) } ?: value.length
            if (right <= left) continue
            val stop = mark.end ?: following?.start ?: until
            if (stop < mark.start || mark.start < from || mark.start < (fragments.lastOrNull()?.startMs ?: 0L)) {
                // Broken word timing need not discard a usable line timestamp.
                fragments.clear()
                break
            }
            fragments += LyricFragment(mark.start, stop - mark.start, value.substring(left, right))
            left = right
        }
        return LyricLine(
            timeMs = from, text = value, durationMs = until - from, fragments = fragments,
            translation = secondary.translation.takeUnless { it == value }.orEmpty(),
            romanization = secondary.romanization.takeUnless { it == value }.orEmpty(),
        )
    }
}

private class TtmlDocument {
    private val ids = mutableSetOf<Long>()
    private val sidecars = mutableMapOf<String, SecondaryText>()
    private val rows = mutableListOf<TtmlRow>()
    private var duration = 0L

    fun parse(root: Element, trackId: Long, trackDurationMs: Long): List<LyricLine> {
        if (root.tag != "tt") return emptyList()
        visit(root, false)
        if (ids.isNotEmpty() && trackId !in ids) return emptyList()
        val ordered = rows.filter { it.start != null && it.text.isNotBlank() }.sortedBy { it.start }
        var next = trackDurationMs.takeIf { it > 0 } ?: duration
        val lines = ArrayList<LyricLine>(ordered.size)
        for (i in ordered.indices.reversed()) {
            val row = ordered[i]
            val after = ordered.getOrNull(i + 1)?.start
            if (after != null && after > row.start!!) next = after
            row.line(next)?.let(lines::add)
        }
        lines.reverse()
        return lines
    }

    private fun visit(node: Element, insideBody: Boolean) {
        when (node.tag) {
            "body" -> duration = ttmlMillis(node.attr("dur")) ?: 0L
            "meta" -> if (node.attr("key") == "ncmMusicId") {
                node.attr("value").split(',', ' ').mapNotNullTo(ids) { it.trim().toLongOrNull() }
            }
            "text" -> if (!insideBody) {
                val group = node.parentNode as? Element ?: return
                val key = node.attr("for")
                if (key.isNotBlank() && group.tag in listOf("translation", "transliteration")) {
                    sidecars.getOrPut(key, ::SecondaryText)
                        .add(group.tag == "transliteration", group.attr("lang"), node.textContent)
                }
                return
            }
            "p" -> if (insideBody) {
                val row = TtmlRow(node, sidecars[node.attr("key")] ?: SecondaryText())
                rows += row
                readLine(node, row)
                return
            }
        }
        val body = insideBody || node.tag == "body"
        node.children { if (it is Element) visit(it, body) }
    }

    private fun readLine(el: Element, row: TtmlRow) {
        val start = el.begin()
        val offset = row.text.length
        val previous = row.words.size
        el.children { node ->
            when {
                node is Element -> when (val role = node.attr("role")) {
                    "x-bg" -> {
                        val bg = TtmlRow(node, SecondaryText(), row)
                        rows += bg
                        readLine(node, bg)
                    }
                    "x-translation", "x-roman" ->
                        row.secondary.add(role == "x-roman", node.attr("lang"), node.textContent)
                    else -> when {
                        node.tag == "br" -> row.text.append('\n')
                        node.attr("ruby") !in listOf("text", "textContainer", "delimiter") -> readLine(node, row)
                    }
                }
                node.nodeType == Node.TEXT_NODE || node.nodeType == Node.CDATA_SECTION_NODE -> {
                    val value = node.nodeValue.orEmpty()
                    if (value.isNotBlank() || ('\n' !in value && '\r' !in value)) row.text.append(value)
                }
            }
        }
        if (el.tag != "span" || row.words.size != previous || row.text.length <= offset) return
        if (start != null && el !== row.element) {
            row.words += WordMark(offset, start, el.end(start))
        } else if (el.attr("ruby") == "container") {
            // Timings can sit on the pronunciation spans. Only show their base characters.
            val notes = el.getElementsByTagName("*")
            val readings = (0 until notes.length).map { notes.item(it) as Element }.filter { it.attr("ruby") == "text" }
            val begin = readings.firstOrNull()?.begin() ?: return
            row.words += WordMark(offset, begin, readings.last().let { it.end(it.begin()) })
        }
    }
}

/** TTML arrives as untrusted text. Reject DTDs, external resources and excessive nesting. */
internal fun parseAmllTtml(xml: String, trackId: Long, trackDurationMs: Long = 0L): List<LyricLine> {
    if (xml.isBlank() || xml.length > 1_048_576 || "<!DOCTYPE" in xml || "<!ENTITY" in xml) return emptyList()
    return try {
        val reader = DocumentBuilderFactory.newInstance().apply {
            isExpandEntityReferences = false
            isNamespaceAware = true
        }.newDocumentBuilder()
        reader.setEntityResolver { _, _ -> throw SAXException("External entities are not allowed") }
        reader.setErrorHandler(DefaultHandler())
        val root = reader.parse(InputSource(StringReader(xml.removePrefix("\uFEFF")))).documentElement
        val pending = ArrayDeque<Pair<Element, Int>>()
        pending.add(root to 0)
        var elements = 0
        while (pending.isNotEmpty()) {
            val (node, depth) = pending.removeLast()
            if (depth > 32 || ++elements > 20_000) return emptyList()
            node.children { if (it is Element) pending.add(it to depth + 1) }
        }
        TtmlDocument().parse(root, trackId, trackDurationMs)
    } catch (_: SAXException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
}
