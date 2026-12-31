package dev.cirrus.port.data

import org.junit.Assert.*
import org.junit.Test

class LyricTimingTest {
    @Test fun normalizesCommonTimestampFormatsAndRepeatedTags() {
        val raw = "\uFEFF[00:01:07][00:03:125]A\r[00:04,8]B\r\n[01:02:03.456]C\n[10:05.0009]D"
        val expected = listOf(1070L, 3125L, 4800L, 605000L, 3723456L)
        assertEquals(expected, parseLyrics(raw).map { it.timeMs })
        assertEquals(expected, parseLyricsWithB2B(raw).map { it.timeMs })
    }

    @Test fun offsetCanBeSignedAndDoesNotDiscardRealBracketsInTheText() {
        val main = "[ar:Sample]\n[00:00.2]A [2]\n[00:01.3]B\n[offset:+300]"
        val lines = parseLyricsWithB2B(main, "[offset:-100]\n[00:00.90]乙")
        assertEquals(0L, lines[0].timeMs)
        assertEquals("A [2]", lines[0].text)
        assertEquals(1000L, lines[1].timeMs)
        assertEquals("乙", lines[1].translation)
    }

    @Test fun yrcPaddingDoesNotDisplaceOrDisableWordHighlighting() {
        val raw = "[200,1600](200,100,0) (300,400,0)   A(700,100,0)  (800,1000,0)B"
        val line = parseLyricsWithB2B(null, b2b = raw).single()
        assertEquals("A  B", line.text)
        assertEquals(line.text, line.fragments.joinToString("") { it.text })
        assertEquals(300L, line.fragments.first().startMs)
    }

    @Test fun wordOnlyResponsesWorkWithBothKindsOfSecondaryText() {
        val raw = "[10000,2000](10000,500,0)Alpha(10500,1500,0) beta\n[12000,1000](12000,1000,0)Gamma"
        val lines = parseLyricsWithB2B(
            null, b2b = raw, timedTranslation = "[00:10.00]甲\n[00:12.03]乙",
            timedRomanization = "[10000,2000](10000,2000,0)alpha",
        )
        assertEquals(listOf(10000L, 12000L), lines.map { it.timeMs })
        assertEquals(listOf("Alpha beta", "Gamma"), lines.map { it.text })
        assertEquals(listOf("甲", "乙"), lines.map { it.translation })
        assertEquals(2, lines.first().fragments.size)
        assertEquals("alpha", lines.first().romanization)
        assertEquals(1000L, lines.last().durationMs)
    }

    @Test fun correctedTimesKeepTheOriginalTranslationAndNeverStealAnExactMatch() {
        val lines = parseLyricsWithB2B(
            "[00:02.00]A\n[00:02.10]B\n[00:03.00]C",
            "[00:02.10]乙\n[00:03.00]丙",
            "[3040,400](3040,400,0)C", timedTranslation = "[00:03.04]新",
        )
        assertTrue(lines[0].translation.isEmpty())
        assertEquals("乙", lines[1].translation)
        assertEquals(3040L, lines.last().timeMs)
        assertEquals("新", lines.last().translation)
        assertEquals(400L, lines.last().durationMs)
        assertEquals(940L, lines[1].durationMs)
    }

    @Test fun lastLineWorksWithoutAReportedMediaLengthAndRetainsSpaces() {
        val lines = parseLyricsWithB2B(
            "[00:10]One two three", b2b = "[10000,900](0,300,0)one(300,300,0)two(600,300,0)three",
        )
        assertEquals(listOf("One", " two", " three"), lines.single().fragments.map { it.text })
        assertEquals(listOf(10000L, 10300L, 10600L), lines.single().fragments.map { it.startMs })
        assertEquals(900L, lines.single().durationMs)
    }

    @Test fun malformedMetadataAndDecreasingWordTimesAreIgnored() {
        val words = "[900,200](1000,100,0)B(900,100,0)A"
        assertTrue(parseLyricsWithB2B("{\"t\":0,\"c\":[]}\n[ar:Sample]\n[99:]", b2b = words).isEmpty())
        val lines = parseLyricsWithB2B("[00:03.44]A", b2b = words)
        assertEquals(3440L, lines.single().timeMs)
        assertTrue(lines.single().fragments.isEmpty())
    }
}
