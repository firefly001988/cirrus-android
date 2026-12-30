package dev.cirrus.port.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {
    @Test
    fun plainLrcLinesGetDurationsFromNextLine() {
        val lines = parseLyricsWithB2B(
            original = "[00:01.00]First line\n[00:04.50]Second line\n[00:10.00]Third line\n",
            translation = "[00:01.00]第一行\n[00:04.50]第二行\n",
            b2b = null,
            trackDurationMs = 20_000,
        )
        assertEquals(3, lines.size)
        assertEquals(1000, lines[0].timeMs)
        assertEquals(3500, lines[0].durationMs)
        assertEquals("第一行", lines[0].translation)
        assertEquals(4500, lines[1].timeMs)
        assertEquals(5500, lines[1].durationMs)
        assertEquals(10_000, lines[2].timeMs)
        assertEquals(10_000, lines[2].durationMs)
        assertTrue(lines[2].translation.isEmpty())
        assertTrue(lines.all { it.fragments.isEmpty() })
    }

    @Test
    fun b2bFragmentsAreMergedIntoMatchingLines() {
        val lrc = "[00:10.00]Hello world\n[00:14.00]Second line\n"
        val yrc = buildString {
            append("{\"t\":0,\"c\":[{\"tx\":\"credit\"}]}\n")
            append("[10000,4000](10000,500,0)Hello(10500,500,0) (11000,3000,0)world\n")
            append("[14000,3000](14000,1000,0)Second(15000,500,0) (15500,1500,0)line\n")
        }
        val lines = parseLyricsWithB2B(lrc, null, yrc, trackDurationMs = 30_000)
        assertEquals(2, lines.size)

        val first = lines[0]
        assertEquals(10_000, first.timeMs)
        assertEquals("Hello world", first.text)
        // Whitespace-only fragments are skipped by upstream and folded into the previous fragment.
        assertEquals(listOf("Hello", " world"), first.fragments.map { it.text })
        assertEquals(listOf(10_000L, 11_000L), first.fragments.map { it.startMs })
        assertEquals(listOf(500L, 3000L), first.fragments.map { it.durationMs })

        val second = lines[1]
        assertEquals("Second line", second.text)
        assertEquals(listOf("Second", " line"), second.fragments.map { it.text })
        assertEquals(14_000, second.timeMs)
        assertEquals(3_000, second.durationMs)
    }

    @Test
    fun b2bToleratesSmallTextDifferencesAndKeepsLineText() {
        val lrc = "[00:02.00]我们 一起 走\n"
        val yrc = "[2000,3000](2000,1000,0)我们(3000,500,0)一起(3500,1500,0)走\n"
        val lines = parseLyricsWithB2B(lrc, "[00:02.00]我们一起走", yrc, 10_000)
        assertEquals(1, lines.size)
        assertEquals("我们 一起 走", lines[0].text)
        assertEquals("我们一起走", lines[0].translation)
        assertEquals(3, lines[0].fragments.size)
        assertEquals("我们", lines[0].fragments[0].text)
        assertEquals(2_000, lines[0].timeMs)
        assertEquals(3_000, lines[0].durationMs)
    }

    @Test
    fun yrcWithoutMatchingLrcLineIsIgnored() {
        val lrc = "[00:01.00]Only line\n"
        val yrc = "[20000,2000](20000,1000,0)Unrelated\n"
        val lines = parseLyricsWithB2B(lrc, null, yrc, 30_000)
        assertEquals(1, lines.size)
        assertTrue(lines[0].fragments.isEmpty())
    }

    @Test
    fun plainTextFallbackWhenNoTimestamps() {
        val lines = parseLyricsWithB2B("just plain text\nsecond row\n", null, null, 0)
        assertEquals(2, lines.size)
        assertEquals(-1, lines[0].timeMs)
        assertEquals("just plain text", lines[0].text)
    }
}
