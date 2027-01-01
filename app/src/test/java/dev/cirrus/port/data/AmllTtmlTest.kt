package dev.cirrus.port.data

import dev.cirrus.port.ui.LyricClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class AmllTtmlTest {
    private fun document(lines: String, head: String = "") = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
            xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:amll="http://www.example.com/ns/amll"
            xmlns:tts="http://www.w3.org/ns/ttml#styling">
          <head><metadata xmlns=""><amll:meta key="ncmMusicId" value="123"/>$head</metadata></head>
          <body dur="00:20.000"><div xmlns="" begin="00:01.000">$lines</div></body>
        </tt>
    """.trimIndent()

    @Test fun absoluteClockTimesAndOffsets() {
        assertEquals(60_250L, ttmlMillis("01:00.25"))
        assertEquals(3_723_004L, ttmlMillis("1:02:03.004"))
        assertEquals(12_300L, ttmlMillis("12.3s"))
        assertEquals(21_007L, ttmlMillis("21.007"))
        assertEquals(254L, ttmlMillis("254ms"))
        for (bad in listOf("", "00:65.1", "1:60:00", "-1s", "NaN", "10:abc", "25:00:00")) {
            assertNull(bad, ttmlMillis(bad))
        }
    }

    @Test fun wordSpansKeepSpacesPunctuationAndBothSecondaryLanguages() {
        val rows = parseAmllTtml(document("""
            <p begin="00:01.000" end="00:02.500" itunes:key="L1">
              <span begin="1" end="1.5">One</span> <span begin="1.60" dur="400ms">two</span>!
              <span ttm:role="x-translation" xml:lang="en">Example</span>
              <span ttm:role="x-translation" xml:lang="zh-Hans">示例</span>
              <span ttm:role="x-roman">shi li</span>
            </p>
        """.trimIndent()), 123)
        val row = rows.single()
        assertEquals(1_000L, row.timeMs)
        assertEquals(1_500L, row.durationMs)
        assertEquals("One two!", row.text)
        assertEquals("示例", row.translation)
        assertEquals("shi li", row.romanization)
        assertEquals(listOf(LyricFragment(1_000, 500, "One "), LyricFragment(1_600, 400, "two!")), row.fragments)
        assertEquals(LyricMode.entries, lyricModes(rows))
    }

    @Test fun sidecarsJoinByKeyAndMissingEndsUseTheNextDistinctTimestamp() {
        val head = """
            <iTunesMetadata><translations><translation xml:lang="zh-CN">
              <text for="L2">第二行</text><text for="L1">第一行</text>
            </translation></translations><transliterations><transliteration xml:lang="ja-Latn">
              <text for="L2"><span>Test</span> B</text>
            </transliteration></transliterations></iTunesMetadata>
        """.trimIndent()
        val rows = parseAmllTtml(document("""
            <p itunes:key="L2" begin="00:06">B &amp; C</p>
            <p itunes:key="L1" begin="00:01">A</p>
            <p begin="00:01" ttm:agent="v2">D</p>
        """.trimIndent(), head), 123)
        assertEquals(listOf("A", "D", "B & C"), rows.map { it.text })
        assertEquals(listOf(5000L, 5000L, 14000L), rows.map { it.durationMs })
        assertEquals(listOf("第一行", "", "第二行"), rows.map { it.translation })
        assertEquals("Test B", rows.last().romanization)
    }

    @Test fun backgroundVocalHasIndependentTimingAndDoesNotPolluteMainLine() {
        val lines = parseAmllTtml(document("""
           <p begin="1.0" end="5.0"><span begin="1.0" end="5.0">Main</span>
             <span ttm:role="x-bg" begin="2.0" end="3.0"><span begin="2.1" end="2.8">Echo</span>
               <span ttm:role="x-translation">和声</span>
             </span>
           </p>""".trimIndent()), 123)
        assertEquals(listOf("Main", "Echo"), lines.map { it.text })
        assertEquals("", lines[0].translation)
        assertEquals("和声", lines[1].translation)
        assertEquals(listOf(1), LyricClock(lines).match(2450L).additional)
        assertTrue(LyricClock(lines).match(3400L).additional.isEmpty())
        assertEquals(2100L, lines[1].fragments.single().startMs)
    }

    @Test fun rubyBaseCanUsePronunciationTimingWithoutRepeatingTheReading() {
        val rows = parseAmllTtml(document("""<p><span tts:ruby="container"><span tts:ruby="base">夏</span>
            <span tts:ruby="textContainer"><span tts:ruby="text" begin="1.2" end="1.4">な</span>
            <span tts:ruby="text" begin="1.4" end="1.6">つ</span></span></span></p>"""), 123)
        assertEquals("夏", rows.single().text)
        assertEquals(LyricFragment(1200L, 400L, "夏"), rows.single().fragments.single())
    }

    @Test fun incorrectTrackMalformedAndUnsafeXmlNeverReachThePlayer() {
        val track = document("""<p begin="2" end="3">Sample</p>""")
        assertTrue(parseAmllTtml(track, 555).isEmpty())
        assertTrue(parseAmllTtml(track.replace("123", "555,123"), 123).isNotEmpty())
        for (bad in listOf("garbage", "<tt>", "<html><p>error</p></html>", document("<p>Missing</p>"),
            "<!DOCTYPE tt [<!ENTITY example SYSTEM 'file:///nonexistent'>]>" + track,
            document("<div>".repeat(40) + "<p begin=\"1\">A</p>" + "</div>".repeat(40)))) {
            assertTrue(parseAmllTtml(bad, 123).isEmpty())
        }
    }

    @Test fun amllQueryContainsOnlyTheSongIdAndNeverNetEaseCredentials() {
        val request = AmllLyrics.request(123)
        assertEquals("https://api.amll.dev/v1/lyrics/get?ncmMusicId=123", request.url.toString())
        assertNull(request.header("Cookie"))
        assertNull(request.header("Authorization"))
    }

    @Test fun resolutionCachesByPreferenceAndFallsBackAfterMissOrFailure() = runBlocking {
        var queries = 0
        var now = 0L
        val native = listOf(LyricLine(0, "NetEase"))
        val enhanced = listOf(LyricLine(1, "AMLL", fragments = listOf(LyricFragment(1, 100, "AMLL"))))
        val loader = LyricLoader(
            netease = { _, _ -> LoadedLyrics(native, LyricSource.NETEASE) },
            amll = { id, _ ->
                queries++
                when (id) {
                    2L -> throw IOException("temporary")
                    3L -> emptyList()
                    else -> enhanced
                }
            }, now = { now },
        )
        assertNull(loader.load(-1, 0, true))
        assertEquals(LoadedLyrics(native, LyricSource.NETEASE), loader.load(1, 0, false))
        assertEquals(0, queries)
        repeat(2) { assertEquals(LoadedLyrics(enhanced, LyricSource.AMLL), loader.load(1, 0, true)) }
        assertEquals(1, queries)
        repeat(2) { assertEquals(LoadedLyrics(native, LyricSource.NETEASE), loader.load(2, 0, true)) }
        assertEquals(LoadedLyrics(native, LyricSource.NETEASE), loader.load(3, 0, true))
        assertEquals(3, queries)
        now += 300_001
        loader.load(2, 0, true)
        assertEquals(4, queries)
        loader.clear()
        loader.load(1, 0, true)
        assertEquals(5, queries)
    }

    @Test fun lineOnlyAmllDoesNotReplaceNativeWordTimingsOrMislabelTheSource() = runBlocking {
        val line = LyricLine(0, "Example", durationMs = 800)
        val timed = line.copy(fragments = listOf(LyricFragment(0L, 800L, line.text)))
        val lyrics = LyricLoader(
            netease = { id, _ -> if (id == 1L) LoadedLyrics(listOf(timed), LyricSource.NETEASE) else throw IOException() },
            amll = { _, _ -> listOf(line) },
        )
        assertEquals(LoadedLyrics(listOf(timed), LyricSource.NETEASE), lyrics.load(1, 800, true))
        assertEquals(LoadedLyrics(listOf(line), LyricSource.AMLL), lyrics.load(2, 800, true))
        assertNull(LyricLoader({ _, _ -> LoadedLyrics(emptyList(), LyricSource.NETEASE) }, { _, _ -> emptyList() }).load(3, 800, true))
    }

    @Test fun switchingTimingPolicyKeepsTheCachedResponseAndSourcePriority() = runBlocking {
        val plain = listOf(LyricLine(1000, "A"))
        val words = listOf(LyricLine(1030, "A", fragments = listOf(LyricFragment(1030, 800, "A"))))
        var calls = 0
        val loader = LyricLoader(
            netease = { _, _ -> calls++; LoadedLyrics(words, LyricSource.NETEASE, plain) },
            amll = { id, _ -> if (id == 1L) plain else words },
        )
        val native = checkNotNull(loader.load(1, 3000L, true))
        assertEquals(LyricSource.NETEASE, native.source)
        assertSame(words, native.linesFor(true))
        assertSame(plain, loader.load(1, 3000L, true)?.linesFor(false))
        assertSame(words, loader.load(1, 3000L, true)?.linesFor(true))
        val amll = checkNotNull(loader.load(2, 3000L, true))
        assertEquals(LyricSource.AMLL, amll.source)
        assertSame(words, amll.linesFor(false))
        assertEquals(1, calls)
    }

    @Test fun cancellationCannotTriggerFallbackForThePreviousSong() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                LyricLoader(
                    netease = { _, _ -> error("cancelled song restarted") },
                    amll = { _, _ -> throw CancellationException() },
                ).load(123, 0, true)
            }
        }
    }
}
