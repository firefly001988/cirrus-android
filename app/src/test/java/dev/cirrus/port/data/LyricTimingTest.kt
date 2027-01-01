package dev.cirrus.port.data

import org.junit.Assert.*
import org.junit.Test

class LyricTimingTest {
    @Test fun wholeSongFallbackRestoresOriginalCuesAndSubtitlesEvenOutsideTheDamagedPart() {
        val plain = "[00:01]Intro\n[00:03]Echo\n[00:05]Wind\n[00:07]End"
        val translation = "[00:03]应答\n[00:05]风声"
        val reading = "[00:03]first\n[00:05]second"
        val result = parseNeteaseLyrics(
            plain, translation,
            "[1040,500](1040,500,0)Intro\n[3000,0](3000,0,0)Echo\n" +
                "[3000,4000](3000,4000,0)Wind\n[7080,1100](7080,1100,0)End",
            trackDurationMs = 10_000, romanization = reading,
            timedTranslation = "[00:03]逐字一\n[00:03]逐字二",
            timedRomanization = "[00:03]one\n[00:03]two",
        )
        val adapted = result.linesFor(true)
        assertEquals("逐字二", adapted[2].translation)
        assertEquals("two", adapted[2].romanization)
        assertTrue(adapted.first().fragments.isNotEmpty())
        val fallback = result.linesFor(false)
        assertEquals(parseLyricsWithB2B(plain, translation, trackDurationMs = 10_000, romanization = reading), fallback)
        assertTrue(fallback.all { it.fragments.isEmpty() })
        assertEquals(3000L, fallback.last().durationMs)
        assertSame(adapted, result.linesFor(true))
    }

    @Test fun healthyAndWordOnlySongsKeepTheirTimingsWithAutoAdaptOff() {
        val words = "[1000,1500](1000,500,0)A(1500,1000,0)B"
        for (original in listOf("[00:01]AB", null)) {
            val result = parseNeteaseLyrics(original, b2b = words)
            assertNull(result.lineFallback)
            assertSame(result.linesFor(true), result.linesFor(false))
            assertEquals(2, result.linesFor(false).single().fragments.size)
        }
    }

    @Test fun collapsedChantsCannotKeepTheLeadActiveThroughSeveralResponses() {
        val lrc = "[00:01]Intro\n[00:03]Echo\n[00:05]Blue air\n[00:07]Echo\n[00:09]Wind\n[00:11]Clear"
        val words = listOf(
            "[1030,1700](1030,900,0)In(1930,800,0)tro",
            "[3000,0](3000,0,0)E(3000,0,0)cho",
            "[3000,7200](3000,1800,0)Blue(4800,5400,0) air",
            "[10200,20](10200,0,0)E(10200,0,0)c(10200,20,0)ho",
            "[10220,800](10220,400,0)Wi(10620,400,0)nd",
            "[11020,1300](11020,800,0)Cl(11820,500,0)ear",
        ).joinToString("\n")
        val lines = parseLyricsWithB2B(
            lrc, b2b = words, trackDurationMs = 15_000,
            timedTranslation = "[00:03]应答\n[00:03]主唱\n[00:10.20]再次应答\n[00:10.22]清风",
            timedRomanization = "[00:03]one\n[00:03]two\n[00:10.20]three\n[00:10.22]four",
        )
        assertEquals(listOf(1030L, 3000L, 5000L, 7000L, 9000L, 11020L), lines.map { it.timeMs })
        assertEquals(listOf("", "应答", "主唱", "再次应答", "清风", ""), lines.map { it.translation })
        assertEquals(listOf("", "one", "two", "three", "four", ""), lines.map { it.romanization })
        assertTrue(lines[1].fragments.isEmpty())
        assertTrue(lines[3].fragments.isEmpty())
        assertEquals(2000L, lines[2].durationMs)
        assertEquals(listOf(5000L, 5500L), lines[2].fragments.map { it.startMs })
        assertEquals(11820L, lines.last().fragments.last().startMs)
        val clock = dev.cirrus.port.ui.LyricClock(lines)
        for (i in listOf(1, 2, 3, 4, 3, 2, 1)) {
            for (time in listOf(lines[i].timeMs, lines[i+1].timeMs - 1)) {
                val active = clock.match(time)
                assertEquals(i, active.first)
                assertTrue(active.additional.isEmpty())
            }
        }
    }

    @Test fun aCompressedResponseDoesNotMoveTheNextLeadIntoThePreviousLine() {
        val plain = "[00:01]Calm\n[00:03]ABCD\n[00:06]Lead\n[00:08]End"
        val words = "[1000,2040](1000,2040,0)Calm\n" +
            "[3040,40](3040,10,0)A(3050,10,0)B(3060,10,0)C(3070,10,0)D\n" +
            "[3080,4920](3080,2460,0)Le(5540,2460,0)ad\n[8000,500](8000,500,0)End"
        val lines = parseLyricsWithB2B(plain, b2b = words, trackDurationMs = 9_000)
        assertEquals(listOf(1000L, 3000L, 6000L, 8000L), lines.map { it.timeMs })
        assertEquals(listOf(6000L, 7000L), lines[2].fragments.map { it.startMs })
        assertTrue(lines.zipWithNext().all { (a, b) -> a.timeMs + a.durationMs <= b.timeMs })
    }

    @Test fun localRepairKeepsIndependentVocalOverlapsAndOtherTimingDifferences() {
        val plain = "[00:01]A\n[00:03]B\n[00:05]C\n[00:07]D\n[00:10]E\n[00:13]F"
        val words = listOf(
            "[1000,0](1000,0,0)A", "[1000,4000](1000,4000,0)B",
            "[5000,1800](5000,1800,0)C", "[6200,4600](6200,4600,0)D",
            "[9200,2300](9200,2300,0)E", "[13000,1000](13000,1000,0)F",
        ).joinToString("\n")
        val lines = parseLyricsWithB2B(plain, b2b = words)
        assertEquals(listOf(1000L, 3000L, 5000L, 6200L, 9200L, 13000L), lines.map { it.timeMs })
        val active = dev.cirrus.port.ui.LyricClock(lines).match(9500L)
        assertEquals(3, active.first)
        assertEquals(listOf(4), active.additional)
    }

    @Test fun splitAndShiftedWordRowsKeepOneClockIncludingTheIntroAndOutro() {
        // Same shape as NetEase 752043: one line covers several word rows,
        // repeated phrases overlap the timestamps of the previous occurrence.
        val plain = "[00:04.00]Blue sky!\n[00:06.00]Echo\n[00:08.00]Echo\n[00:10.00]Cloud"
        val words = listOf(
            "[0,1200](0,1200,0)Intro",
            "[2000,800](2000,800,0)Blue",
            "[3000,900](3000,900,0)sky",
            "[4000,1800](4000,1800,0)Echo",
            "[6000,1800](6000,1800,0)Echo",
            "[8000,2000](8000,1300,0)Clo(9300,700,0)ud",
            "[10000,900](10000,900,0)Outro",
        ).joinToString("\n")
        val versions = parseNeteaseLyrics(
            plain, "[00:04]蓝天\n[00:06]回声一\n[00:08]回声二\n[00:10]云",
            words, 12_000, timedTranslation = "[00:06]第二次",
            timedRomanization = "[00:02]a\n[00:03]b\n[00:04]c",
        )
        val fallback = versions.linesFor(false)
        assertEquals(listOf(2000L, 4000L, 6000L, 8000L), fallback.map { it.timeMs })
        assertEquals(listOf("Blue sky!", "Echo", "Echo", "Cloud"), fallback.map { it.text })
        assertEquals(listOf("蓝天", "回声一", "回声二", "云"), fallback.map { it.translation })
        assertTrue(fallback.all { it.fragments.isEmpty() })
        val lines = versions.linesFor(true)
        assertEquals(listOf(0L, 2000L, 3000L, 4000L, 6000L, 8000L, 10000L), lines.map { it.timeMs })
        assertEquals(listOf("", "蓝天", "", "回声一", "第二次", "云", ""), lines.map { it.translation })
        assertEquals(listOf("", "a", "b", "c", "", "", ""), lines.map { it.romanization })
        assertEquals(8, lines.sumOf { it.fragments.size })
        assertEquals(9300L, lines[5].fragments.last().startMs)
        assertEquals(900L, lines.last().durationMs)
        lines.forEach { line -> assertEquals(line.text, line.fragments.joinToString("") { it.text }) }
        val translated = versions.linesFor(true, LyricMode.Translation)
        assertEquals(listOf("", "蓝天", "回声一", "第二次", "云", ""), translated.map { it.translation })
        assertEquals("Blue sky", translated[1].text)
        assertEquals(1900L, translated[1].durationMs)
        assertEquals(1, dev.cirrus.port.ui.LyricClock(translated).match(3100L).first)
        assertEquals(lines.flatMap { it.fragments }.map { it.startMs }, translated.flatMap { it.fragments }.map { it.startMs })
        translated.forEach { line -> assertEquals(line.text, line.fragments.joinToString("") { it.text }) }
        assertSame(lines, versions.linesFor(true, LyricMode.Romanization))
        assertSame(fallback, versions.linesFor(false, LyricMode.Translation))
    }

    @Test fun multiplePlainRowsDuringOneHeldNoteStayBetweenTheTwoVerifiedCues() {
        val plain = "[00:04]Start\n[00:06]Aaa\n[00:08]Aaa\n[00:10]Aaa\n[00:12]Next\n[00:15]End"
        val words = "[2000,1800](2000,1800,0)Start\n[4000,5700](4000,5700,0)Aaa\n" +
            "[9700,2000](9700,2000,0)Next\n[13000,1200](13000,1200,0)End"
        val lines = parseNeteaseLyrics(plain, b2b = words, trackDurationMs = 30_000).linesFor(false)
        assertEquals(listOf(2000L, 4000L, 5900L, 7800L, 9700L, 13000L), lines.map { it.timeMs })
        assertEquals(1200L, lines.last().durationMs)
        assertTrue(lines.all { it.fragments.isEmpty() })
        assertEquals(-1, dev.cirrus.port.ui.LyricClock(lines).match(15_000L).first)
    }

    @Test fun separateWordTranslationsKeepTheirOwnRows() {
        val plain = "[00:04]A B\n[00:06]C D\n[00:08]E"
        val words = listOf("A", "B", "C", "D", "E").mapIndexed { i, text ->
            val t = 2000 + i * 1000
            "[$t,1000]($t,1000,0)$text"
        }.joinToString("\n")
        val parsed = parseNeteaseLyrics(
            plain, "[00:04]甲乙\n[00:06]丙丁\n[00:08]戊", words,
            timedTranslation = "[00:02]甲\n[00:03]乙\n[00:04]丙丁\n[00:05]丙丁",
        )
        val translated = parsed.linesFor(true, LyricMode.Translation)
        assertEquals(listOf("甲", "乙", "丙丁", "戊"), translated.map { it.translation })
        assertEquals(listOf(2000L, 3000L, 4000L, 6000L), translated.map { it.timeMs })
        assertEquals(5, parsed.lines.size)
    }

    @Test fun isolatedOrIncompleteWordRowsCannotReplaceACompleteLyric() {
        val plain = (1..8).joinToString("\n") { "[00:${it + 12}]Line $it" }
        val words = (1..4).joinToString("\n") { "[${it * 1000 + 10000},800](${it * 1000 + 10000},800,0)Line $it" }
        val lines = parseLyricsWithB2B(plain, b2b = words, trackDurationMs = 22_000)
        assertEquals((1..8).map { "Line $it" }, lines.map { it.text })
        assertEquals(20_000L, lines.last().timeMs)
    }

    @Test fun extraReadingsAndLongSoundsDoNotMoveFollowingSubtitles() {
        val plain = "[00:04]風（かぜ）の音\n[00:06]ああああああ空\n[00:08]夜"
        val rows = listOf(
            "[2000,1000](2000,1000,0)風",
            "[3000,1000](3000,400,0)の(3400,600,0)音",
            "[4000,1000](4000,1000,0)ああ",
            "[5000,1000](5000,500,0)あ(5500,500,0)空",
            "[6000,1000](6000,1000,0)夜",
        ).joinToString("\n")
        val lines = parseLyricsWithB2B(plain, "[00:04]风声\n[00:06]天空\n[00:08]夜晚", rows)
        assertEquals(listOf("風", "の音", "ああ", "あ空", "夜"), lines.map { it.text })
        assertEquals(listOf("风声", "", "天空", "", "夜晚"), lines.map { it.translation })
        assertEquals(listOf(2000L, 3000L, 4000L, 5000L, 6000L), lines.map { it.timeMs })
    }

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
