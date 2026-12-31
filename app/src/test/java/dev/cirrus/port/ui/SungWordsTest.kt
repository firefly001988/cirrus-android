package dev.cirrus.port.ui

import dev.cirrus.port.data.LyricFragment
import dev.cirrus.port.data.LyricStyle
import dev.cirrus.port.data.parseAmllTtml
import dev.cirrus.port.data.parseLyricsWithB2B
import org.junit.Assert.*
import org.junit.Test

class SungWordsTest {
    private fun words(vararg text: String, style: LyricStyle = LyricStyle.Word) = SungWords(text.mapIndexed { i, part ->
        LyricFragment(1000L + i * 500, 500, part)
    }, style)

    private fun groups(vararg tokens: String): List<String> {
        val plan = words(*tokens)
        val line = tokens.joinToString("")
        return plan.groups.map { line.substring(it.start, it.end) }
    }

    @Test fun keepSyllablesLettersAndContractionsOnOneBaseline() {
        assertEquals(listOf("Horizon can't re-enter"),
            groups("Ho", "ri", "zon ", "can", "'", "t ", "re", "-", "enter"))
        assertEquals(listOf("東京の風"), groups("東", "京", "の", "風"))
        assertEquals(listOf("一二\n三"), groups("一二", "\n", "三"))
        assertEquals(listOf("東Sky駅"), groups("東", "S", "ky", "駅"))
        assertEquals(listOf("青空、遠く ", "光る駅"), groups("青空", "、", "遠", "く ", "光る", "駅"))
        assertEquals(listOf("一二　", "三四  ", "五"), groups("一", "二　三", "四  ", "五"))
        assertEquals(listOf("Á星"), groups("A", "\u0301", "星"))
        assertEquals(listOf("👩‍🚀星"), groups("👩", "\u200D", "🚀", "星"))
    }

    @Test fun alphabeticUnitsNeverSplitIntoTimedLetters() {
        val chunks = arrayOf("Nor", "th ", "can", "’", "t ", "re", "-", "en", "ter. ", "Dr. ", "Hill!")
        val text = chunks.joinToString("")
        val singles = words(*chunks, style = LyricStyle.Character)
        val units = singles.groups.map { it.units.single() }
        assertEquals(listOf("North ", "can’t ", "re-enter. ", "Dr. ", "Hill!"),
            units.map { text.substring(it.start, it.end) })
        assertEquals(listOf(1000L, 2000L, 3500L, 5500L, 6000L), units.map { it.beginMs })
        assertEquals(listOf(2000L, 3500L, 5500L, 6000L, 6500L), units.map { it.endMs })
        assertSame(singles.groupAt(1250), singles.groupAt(1750))
        assertNotSame(singles.groupAt(1750), singles.groupAt(2000))
        val phrases = words(*chunks)
        assertEquals(listOf("North can’t re-enter. ", "Dr. Hill!"), groups(*chunks))
        assertEquals(listOf(3, 2), phrases.groups.map { it.units.size })
        assertEquals(units.map { it.beginMs }, phrases.groups.flatMap { it.units }.map { it.beginMs })
    }

    @Test fun joinedWordsKeepTheOriginalSweepTimingsAndRests() {
        val fragments = listOf(
            LyricFragment(200L, 800L, "Day"),
            LyricFragment(1300L, 200L, "light "),
            LyricFragment(1600L, 400L, "蓝"),
            LyricFragment(2000L, 800L, "Sky"),
        )
        for (mode in listOf(LyricStyle.Character, LyricStyle.Word)) {
            val units = SungWords(fragments, mode).groups.flatMap { it.units }
            val day = units.first().sweep
            assertEquals(listOf(0, 3), day.map { it.start })
            assertEquals(listOf(3, 9), day.map { it.end })
            assertEquals(listOf(200L, 1300L), day.map { it.beginMs })
            assertEquals(listOf(1000L, 1500L), day.map { it.endMs })
            assertTrue(units[1].sweep.isEmpty())
            assertEquals(10, units.last().sweep.single().start)
        }
        assertEquals(0f, karaokeFraction(170L, 200L, 800L), 0f)
        assertEquals(.5f, karaokeFraction(600L, 200L, 800L), 0f)
        assertEquals(1f, karaokeFraction(1100L, 200L, 800L), 0f)
        assertEquals(0f, karaokeFraction(1100L, 1300L, 200L), 0f)
        assertEquals(1f, karaokeFraction(1300L, 1300L, 0L), 0f)
    }

    @Test fun wordsShareTheSentenceGlowButLiftIndependentlyOnCue() {
        val plan = words("One ", "two ", "three! ", "Four")
        val first = plan.groupAt(1200)!!
        assertSame(first, plan.groupAt(2050))
        fun heights(at: Long) = first.units.indices.map { first.liftAt(at, it) }
        assertEquals(listOf(1f, 0f, 0f), heights(1499))
        assertEquals(listOf(1f, 0f, 0f), heights(1500))
        assertEquals(listOf(1f, .5f, 0f), heights(1620))
        assertEquals(listOf(1f, 1f, 0f), heights(1999))
        assertEquals(listOf(1f, 1f, .5f), heights(2120))
        assertEquals(listOf(1f, 1f, 1f), heights(2499))
        assertEquals(listOf(1f, 0f, 0f), heights(1499))
        assertEquals(1f, first.lightAt(1500), 0f)
        assertEquals(1f, first.lightAt(2000), 0f)
        assertEquals(0, first.currentIndex(1499))
        assertEquals(1, first.currentIndex(1500))
        val lights = first.units.map { it.lightAt(1800) }
        assertTrue(lights[0] > 0 && lights[0] < lights[1])
        assertEquals(0f, lights[2], 0f)
        assertEquals(0f, first.lightAt(2500), 0f)
        assertNotSame(first, plan.groupAt(2500))
        assertSame(first, plan.groupAt(1150))
    }

    @Test fun aLongPauseAndSyllableCutsDoNotLiftTheNextWord() {
        val plan = SungWords(listOf(
            LyricFragment(0L, 250L, "Sky"), LyricFragment(250L, 350L, "line "),
            LyricFragment(2050L, 120L, "at "), LyricFragment(2200L, 600L, "dawn."),
        ))
        val sentence = plan.groups.single()
        assertEquals(3, sentence.units.size)
        assertEquals(1f, sentence.liftAt(250L), 0f)
        assertEquals(1f, sentence.liftAt(2049L), 0f)
        assertEquals(0f, sentence.liftAt(2049L, 1), 0f)
        assertEquals(0f, sentence.liftAt(2050L), 0f)
        assertEquals(1f, sentence.liftAt(2150L), 0f)
        assertTrue(sentence.units.first().lightAt(2150L) > 0f)
        assertEquals(0f, sentence.liftAt(2150L, 2), 0f)
    }

    @Test fun cjkChunksKeepSharedLiftWhileAlphabeticWordsWaitForTheirOwnOnset() {
        val plan = words("微", "光 ", "Blue ", "Sky ", "晨", "星")
        val (first, sentence, last) = plan.groups
        assertEquals(1f, first.liftAt(1400L, 1), 0f)
        assertEquals(1f, sentence.liftAt(2400L, 0), 0f)
        assertEquals(0f, sentence.liftAt(2400L, 1), 0f)
        assertEquals(0f, last.liftAt(2400L), 0f)
        assertEquals(1f, last.liftAt(3400L, 1), 0f)
    }

    @Test fun adaptMixedScriptsLocallyAndKeepTheOriginalOffsets() {
        val chunks = arrayOf("星", "空 ", "Blue ", "ho", "rizon ", "夜", "Sky", "空 ", "青", "い")
        val text = chunks.joinToString("")
        assertEquals(listOf("星空 ", "Blue horizon ", "夜Sky空 ", "青い"), groups(*chunks))
        val units = words(*chunks, style = LyricStyle.Character).groups.map { it.units.single() }
        assertEquals(listOf("星", "空 ", "Blue ", "horizon ", "夜", "Sky", "空 ", "青", "い"),
            units.map { text.substring(it.start, it.end) })
        assertEquals(3500L, units.first { text.substring(it.start, it.end) == "夜" }.beginMs)
        assertEquals(units.map { it.start }, words(*chunks).groups.flatMap { it.units }.map { it.start })
    }

    @Test fun accentedWordsOtherAlphabetsAndPunctuationUseTheSameRules() {
        assertEquals(listOf("L’été à Paris. ", "Très bien…"), groups("L’été ", "à Paris. ", "Très bien…"))
        assertEquals(listOf("Добрый день! ", "Νέα μέρα;"), groups("Добрый день! Νέα μέρα;"))
        assertEquals(listOf("“Night sky?” ", "Blue sky."), groups("“Night sky?” ", "Blue sky."))
        assertEquals(listOf("U.S. Route 66. ", "Page 3.5"), groups("U.S. Route 66. Page 3.5"))
        assertEquals(listOf("First  line\n", "Second line"), groups("First  line\nSecond line"))
        val short = words("سلا", "م ", "عالم", style = LyricStyle.Character)
        assertEquals(2, short.groups.size)
        val rtl = words("سلا", "م ", "عالم").groups.single()
        assertEquals(1f, rtl.liftAt(1900L, 0), 0f)
        assertEquals(0f, rtl.liftAt(1900L, 1), 0f)
        assertEquals(2000L, short.groups.first().endMs)
    }

    @Test fun wordSpanningSeveralFragmentsKeepsItsOwnStartAndEndTime() {
        val plan = SungWords(listOf(
            LyricFragment(500L, 300L, "cl"),
            LyricFragment(800L, 600L, "oud sky"),
            LyricFragment(1900L, 500L, "  high"),
        ))
        val words = plan.groups.single().units
        assertEquals(listOf(500L, 1100L, 1900L), words.map { it.beginMs })
        assertEquals(listOf(1100L, 1400L, 2400L), words.map { it.endMs })
        assertEquals(listOf(500L, 800L), words.first().sweep.map { it.beginMs })
        assertEquals(listOf(800L, 1100L), words.first().sweep.map { it.endMs })
        assertEquals(1100L, words[1].sweep.single().beginMs)
        assertEquals(1, plan.groupAt(1800)!!.currentIndex(1800))
    }

    @Test fun bothSourcesProduceIdenticalWordTimingDespiteDifferentFragmentCuts() {
        val xml = """<tt><body><p begin="1" end="3"><span begin="1" end="1.4">Day</span><span begin="1.4" end="2">light</span> <span begin="2" end="3">blue</span></p></body></tt>"""
        val amll = parseAmllTtml(xml, 1).single()
        val netease = parseLyricsWithB2B(null, b2b = "[1000,2000](1000,1000,0)Daylight (2000,1000,0)blue").single()
        for (line in listOf(amll, netease)) {
            assertEquals("Daylight blue", line.text)
            val units = SungWords(line.fragments).groups.single().units
            assertEquals(listOf("Daylight ", "blue"), units.map { line.text.substring(it.start, it.end) })
            assertEquals(listOf(1000L, 2000L), units.map { it.beginMs })
            assertEquals(listOf(2000L, 3000L), units.map { it.endMs })
        }
    }

    @Test fun overlappingSourceTimeNeverInvertsTheWordOrder() {
        val fragments = listOf(LyricFragment(100, 1600, "rise high "), LyricFragment(500, 300, "up"))
        val plan = SungWords(fragments, LyricStyle.Character)
        assertEquals(listOf(100L, 300L, 500L), plan.groups.map { it.beginMs })
        assertEquals(listOf(300L, 500L, 800L), plan.groups.map { it.endMs })
        assertSame(plan.groups[1], plan.groupAt(499L))
        assertSame(plan.groups[2], plan.groupAt(500L))
    }

    @Test fun seekAndPauseReconstructTheSamePoseAndNoOldWordDrops() {
        val plan = words("Wor", "d ", "B", style = LyricStyle.Character)
        assertNull(plan.groupAt(999))
        val initial = plan.groupAt(1000)!!
        assertEquals(0f, initial.liftAt(1000), 0f)
        assertEquals(0f, initial.lightAt(1000), 0f)
        assertTrue(initial.liftAt(1100) in .05f..0.95f)
        assertSame(initial, plan.groupAt(1550))
        assertEquals(1f, initial.liftAt(1900), 0f)
        assertEquals(1f, initial.liftAt(2000), 0f)
        assertEquals(1f, initial.liftAt(3000), 0f)
        assertEquals(0f, initial.lightAt(2000), 0f)
        assertNotSame(initial, plan.groupAt(2000))
        assertEquals(0f, plan.groupAt(2000)!!.liftAt(2000), 0f)
        assertSame(initial, plan.groupAt(1200))
        assertTrue(initial.lightAt(1200) > 0f)
        assertEquals(0f, initial.liftAt(0), 0f)
    }

    @Test fun characterModeSplitsOnlyInsideSourceIntervals() {
        val fragments = listOf(LyricFragment(1000, 900, "Á山川 "), LyricFragment(2500, 1000, "👩‍🚀好"))
        val single = SungWords(fragments, LyricStyle.Character)
        assertEquals(listOf(1000L, 1300L, 1600L, 2500L, 3000L), single.groups.map { it.beginMs })
        assertEquals(listOf(1300L, 1600L, 1900L, 3000L, 3500L), single.groups.map { it.endMs })
        assertEquals(2, single.groups.first().end)
        assertEquals(0f, single.groups.first().units.single().revealAt(1000), 0f)
        assertTrue(single.groups.first().units.single().revealAt(1070) in 0.2f..0.8f)
        assertEquals(1f, single.groups.first().units.single().revealAt(1299), 0f)
        assertEquals(1f, single.groups.first().liftAt(2000), 0f)
        assertEquals(0f, single.groups.first().lightAt(2000), 0f)
    }

    @Test fun wordRetainsAFadingTrailAndNeverLightsALetterAhead() {
        val word = words("星", "空", "蓝", "色").groups.single()
        val lights = word.units.map { it.lightAt(2250) }
        assertTrue(lights[0] > 0f && lights[0] < lights[1] && lights[1] < lights[2])
        assertEquals(0f, lights[3], 0f)
        assertEquals(0f, word.lightAt(3000), 0f)
        assertEquals(0, word.currentIndex(1321))
    }

    @Test fun pausesBetweenWordsDoNotIlluminateFollowingWords() {
        val plan = SungWords(listOf(LyricFragment(40L, 30L, "听"), LyricFragment(1200L, 300L, "见")))
        val first = plan.groupAt(900)!!
        assertTrue(first.units.first().lightAt(900) < first.units.first().lightAt(70))
        assertEquals(0f, first.units.last().lightAt(900), 0f)
        val separated = SungWords(listOf(LyricFragment(40L, 30L, "听 "), LyricFragment(1200L, 300L, "见")))
        assertEquals(0f, separated.groupAt(900)!!.lightAt(900), 0f)
        assertEquals(1f, first.liftAt(900), 0f)
        assertSame(first, plan.groupAt(1350))
        assertTrue(plan.groupAt(1350)!!.lightAt(1350) > .5f)
    }
}
