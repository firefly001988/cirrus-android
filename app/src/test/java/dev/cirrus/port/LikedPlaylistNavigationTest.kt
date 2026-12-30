package dev.cirrus.port

import dev.cirrus.port.data.PlaylistRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `QuickAccessViewModel.FavList` → `Route.Playlist`, never `AppTab.Library`. */
class LikedPlaylistNavigationTest {
    private fun ref(id: Long, name: String, specialType: Int = 0) =
        PlaylistRef(id = id, name = name, specialType = specialType)

    @Test
    fun resolvesLikedPlaylistBySpecialType() {
        val playlists = listOf(
            ref(11, "我喜欢的音乐", 5),
            ref(22, "深夜歌单"),
            ref(33, "收藏的歌单"),
        )
        val fav = findLikedPlaylist(playlists)
        assertEquals(11L, fav?.id)
        assertEquals(Route.Playlist(11L, fav), Route.Playlist(fav!!.id, fav))
    }

    @Test
    fun fallsBackToNameWhenSpecialTypeMissing() {
        val fav = findLikedPlaylist(listOf(ref(44, "普通歌单"), ref(55, "我喜欢的音乐")))
        assertEquals(55L, fav?.id)
    }

    @Test
    fun returnsNullWhenNoLikedPlaylist() {
        assertNull(findLikedPlaylist(listOf(ref(66, "普通歌单"))))
        assertNull(findLikedPlaylist(emptyList()))
    }
}
