package dev.cirrus.port

import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.StreamInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryAndAudioTest {
    @Test fun quickAccessShowsSpecialAndSharedPlaylistsButOnlyOwnedNormalListsAreEditable() {
        val own = 42L
        val other = 97L
        val entries = listOf(
            PlaylistRef(1, "我喜欢的音乐", creatorId = other, subscribed = true),
            PlaylistRef(2, "我的喜爱", creatorId = own, specialType = 5),
            PlaylistRef(3, "你的兴趣歌单", creatorId = own, specialType = 100),
            PlaylistRef(4, "你的兴趣歌单", creatorId = own, specialType = 100),
            PlaylistRef(5, "年度散步", creatorId = own),
            PlaylistRef(6, "年度记录", creatorId = own, specialType = 20),
            PlaylistRef(7, "一起创建", creatorId = other, specialType = 300, sharedCreatorIds = listOf(own)),
            PlaylistRef(8, "别人的分享", creatorId = other, specialType = 300),
            PlaylistRef(9, "新建的空歌单", creatorId = own),
        )
        val groups = groupPlaylists(own, entries + entries.takeLast(2))
        assertEquals(9, groups.all.size)
        assertEquals(2L, groups.liked?.id)
        assertEquals(listOf(3L,4L,5L,6L,7L,9L), groups.created.map { it.id })
        assertEquals(listOf(1L,8L), groups.collected.map { it.id })
        assertEquals(listOf(5L,9L), groups.editable.map { it.id })
        assertEquals(listOf(2L,6L), groups.preferences.map { it.id })
        assertEquals(listOf(3L,4L,5L,7L,9L), groups.profileCreated.map { it.id })
    }

    @Test fun ownerChangeNeverReusesAnotherAccountsLikedList() {
        val all = listOf(
            PlaylistRef(1, "我喜欢的音乐", creatorId = 10, specialType = 5),
            PlaylistRef(2, "收藏", creatorId = 10),
        )
        assertNull(groupPlaylists(20, all).liked)
        assertTrue(groupPlaylists(20, all).created.isEmpty())
        assertTrue(groupPlaylists(20, all).editable.isEmpty())
    }

    @Test fun paginationIncludesRowsBeyondTwoHundredAndIgnoresOverlap() = runBlocking {
        val seen = mutableListOf<Int>()
        val snapshots = mutableListOf<Int>()
        val library = collectPlaylistPages(
            fetch = { offset ->
                seen += offset
                val next = when (offset) {
                    0 -> 1L..100L
                    100 -> 100L..199L
                    200 -> 200L..245L
                    else -> error("Unexpected page $offset")
                }
                next.map { PlaylistRef(it, "Title") } to (offset < 200)
            },
            publish = { snapshots += it.size },
        )
        assertEquals(listOf(0,100,200), seen)
        assertEquals(listOf(100,199,245), snapshots)
        assertEquals((1L..245L).toList(), library.map { it.id })
    }

    @Test fun paginationStopsWhenServerRepeatsItself() = runBlocking {
        var calls = 0
        val library = collectPlaylistPages(fetch = {
            check(++calls <= 2)
            listOf(PlaylistRef(100L,"A"), PlaylistRef(101L,"B")) to true
        })
        assertEquals(2, calls)
        assertEquals(2, library.size)
    }

    @Test fun displayOnlyUsesKnownFieldsAndDoesNotPromiseTheRequestedQuality() {
        assertEquals("无损 · FLAC · 1698 kbps", StreamInfo("lossless","flac",1_698_000).display())
        assertEquals("高质量 · MP3 · 320 kbps", StreamInfo("exhigh","MP3",320_000).display())
        assertEquals("标准 · AAC · 128 kbps", StreamInfo("standard", "mp4", 128_000).display("audio/mp4a-latm"))
        assertEquals("FLAC · 846 kbps", StreamInfo("", "flac", 845_750).display())
        assertEquals("", StreamInfo("unknown", "", -1).display())
        assertEquals("FLAC", StreamInfo().display("audio/flac"))
    }

    @Test fun selectedTrackWinsAndCannotBeMislabeledLossless() {
        val fallback = StreamInfo("lossless", "flac", 1_698_000)
        assertEquals("MP3 · 192 kbps", fallback.display("audio/mpeg", 192_000))
        assertEquals("无损 · FLAC · 756 kbps", fallback.display("audio/flac", 756_000))
        assertEquals("无损 · FLAC · 1698 kbps", fallback.display("audio/raw", 2_116_800))
        assertEquals("PCM", StreamInfo().display("audio/raw"))
        assertEquals("无损 · FLAC · 1698 kbps", fallback.display(null, -1))
    }
}
