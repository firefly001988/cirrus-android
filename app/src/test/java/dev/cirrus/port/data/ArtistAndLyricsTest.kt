package dev.cirrus.port.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistAndLyricsTest {
    @Test fun artistHeadingUsesDistinctAliasesAndFullCatalogueCounts() {
        val artist = ArtistDetail(
            ArtistRef(4, "Cirrus"), tracks = emptyList(),
            aliases = listOf("", " cirrus ", " カタカナ ", "カタカナ", "Cloud", "cloud"),
            trackCount = 108, albumCount = 42,
        )
        assertEquals("カタカナ · Cloud  |  108 首歌曲 · 42 张专辑", artist.headerSubtitle())
        assertEquals("", artist.copy(aliases = emptyList(), trackCount = 0, albumCount = 0).headerSubtitle())
    }

    @Test fun worksAreGroupedByTypeAndUnknownYearsAreOmitted() {
        for (type in listOf("EP", "Single", "EP/Single", "EP / Single", "单曲")) {
            assertEquals(ArtistAlbumGroup.Singles, AlbumRef(type = type).artistGroup)
        }
        assertEquals(ArtistAlbumGroup.Live, AlbumRef(type = "现场版").artistGroup)
        assertEquals(ArtistAlbumGroup.Albums, AlbumRef(type = "专辑").artistGroup)
        assertEquals("", AlbumRef().releaseYear())
        assertEquals("2024", AlbumRef(publishTime = 1_719_792_000_000L).releaseYear())
    }

    @Test fun pagesKeepOrderDeduplicateAndTerminateIfServerRepeats() = runBlocking {
        val offsets = mutableListOf<Int>()
        val pages = mutableListOf<List<Long>>()
        loadAlbumPages(
            fetch = { offset ->
                offsets.add(offset)
                check(offsets.size <= 3)
                val ids = if (offset == 0) listOf(5L, 4L) else listOf(4L, 3L)
                ids.map { AlbumRef(id = it) } to true
            },
            publish = { page -> pages.add(page.map { it.id }) },
        )
        assertEquals(listOf(0, 2, 4), offsets)
        assertEquals(listOf(listOf(5L, 4L), listOf(5L, 4L, 3L)), pages)
    }

    @Test fun availableModesFollowTheSuppliedTextAndKeepOriginalTiming() {
        val lines = parseLyricsWithB2B(
            original = "[00:01.00]設定\n[00:02.00]表示",
            translation = "[00:01.00]设置\n[00:02.00]显示",
            romanization = "[00:01.00]settei\n[00:02.00]hyouji",
        )
        assertEquals(LyricMode.entries, lyricModes(lines))
        assertEquals("設定", lines[0].text)
        assertEquals(2000L, lines[1].timeMs)
        assertEquals("", lines[0].secondaryText(LyricMode.Original))
        assertEquals("设置", lines[0].secondaryText(LyricMode.Translation))
        assertEquals("settei", lines[0].secondaryText(LyricMode.Romanization))
    }

    @Test fun missingAndDuplicateReadingsDoNotLeaveBlankModes() {
        val original = parseLyricsWithB2B("[00:01]設定", "[00:01]設定", romanization = "[00:02]settei")
        assertEquals(listOf(LyricMode.Original), lyricModes(original))
        assertEquals(LyricMode.Original, LyricMode.Romanization.availableIn(lyricModes(original)))
        val translated = parseLyricsWithB2B("[00:01]設定", "[00:01]设置")
        assertEquals(LyricMode.Translation, LyricMode.Romanization.availableIn(lyricModes(translated)))
        assertTrue(translated.first().romanization.isEmpty())
    }

    @Test fun wordTimedReadingIsMatchedWithoutItsTimingTokens() {
        val lines = parseLyricsWithB2B(
            original = "[00:01.00]設定",
            timedRomanization = "[1000,900](1000,500,0)set(1500,400,0)tei",
        )
        assertEquals(listOf(LyricMode.Original, LyricMode.Romanization), lyricModes(lines))
        assertEquals("settei", lines.first().romanization)
        assertEquals(LyricMode.Original, LyricMode.Translation.availableIn(lyricModes(lines)))
    }

    @Test fun untimedLinesArePairedOnlyWithEqualLengthLists() {
        val lines = parseLyricsWithB2B("設定\n表示", "设置", romanization = "settei\nhyouji")
        assertTrue(lines.all { it.timeMs < 0 && it.translation.isEmpty() })
        assertEquals(listOf("settei", "hyouji"), lines.map { it.romanization })
    }
}
