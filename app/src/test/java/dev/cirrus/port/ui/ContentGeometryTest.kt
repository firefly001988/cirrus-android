package dev.cirrus.port.ui

import androidx.compose.ui.unit.dp
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.BannerItem
import dev.cirrus.port.data.ChartRef
import dev.cirrus.port.data.HotSearch
import dev.cirrus.port.data.PlaylistRef
import org.junit.Assert.*
import org.junit.Test

class ContentGeometryTest {
    @Test fun actionRowsFollowTheSpaceInsideThePane() {
        assertTrue(headerActionsNeedRow(244.dp, 96.dp, 161.dp))
        assertTrue(headerActionsNeedRow(335.dp, 116.dp, 161.dp))
        assertFalse(headerActionsNeedRow(335.dp, 96.dp, 161.dp))
        assertFalse(headerActionsNeedRow(900.dp, 144.dp, 276.dp))
        assertFalse(headerActionsNeedRow(200.dp, 144.dp, 0.dp))
    }

    @Test fun galleryColumnsLeaveSpaceForNamesOnNarrowScreens() {
        assertEquals(2, galleryColumns(180.dp, circular = false))
        assertEquals(2, galleryColumns(180.dp, circular = true))
        assertEquals(3, galleryColumns(271.dp, circular = true))
        assertEquals(4, galleryColumns(860.dp, circular = false))
        assertEquals(6, galleryColumns(860.dp, circular = true))
        assertEquals(1, galleryColumns(0.dp, circular = false))
    }

    @Test fun bannersPreferNativeDestinationsAndIgnoreUnusableLinks() {
        val banner = BannerItem(targetId = 38, targetType = 10, url = "https://example.org")
        assertEquals(BannerTarget.Detail(Route.Album(38)), banner.target())
        assertEquals(BannerTarget.Detail(Route.Artist(38)), banner.copy(targetType = 100).target())
        assertEquals(BannerTarget.Detail(Route.Playlist(38)), banner.copy(targetType = 1000).target())
        assertEquals(BannerTarget.Song(38), banner.copy(targetType = 1).target())
        assertEquals(BannerTarget.Link(banner.url), banner.copy(targetId = 0).target())
        assertNull(BannerItem(targetType = 100, targetId = 0).target())
        assertNull(BannerItem(url = "https://").target())
        assertNull(BannerItem(url = "file:///tmp/").target())
    }

    @Test fun chartHeadingAndQueueReferToThePlaylistActuallyLoaded() {
        val charts = listOf(ChartRef(42, "Day", "cover"), ChartRef(23, "Week"), ChartRef(8, "Year"))
        val shortcut = Route.Chart(0, "音乐排行榜")
        assertTrue(publicChartChoices(shortcut, emptyList()).isEmpty())
        assertEquals(charts.take(2), publicChartChoices(shortcut, charts))
        assertEquals(listOf(charts[1]), publicChartChoices(Route.Chart(23, ""), charts))
        val direct = Route.Chart(8, "Old title")
        assertEquals(charts[2], publicChartChoices(direct, charts).first())
        assertEquals(8L, publicChartChoices(direct, emptyList()).single().id)
        val source = chartPlaybackSource(charts[0], PlaylistRef(42, "Published chart"))
        assertEquals(SourceKind.Chart, source.kind)
        assertEquals(42L, source.id)
        assertEquals("Published chart", source.displayTitle)
        assertEquals("cover", source.artworkUrl)
        assertTrue(source.canNavigate)
    }

    @Test fun suggestionsMatchOnlyTypedTextAndNeverPreviewAnEmptyQuery() {
        val history = listOf("Cloud", "White cloud", "Cloud Atlas", "Daylight")
        val hot = listOf(HotSearch("CLOUD ATLAS"), HotSearch("Clouds"), HotSearch("无关"))
        assertTrue(searchSuggestions("  ", history, hot).isEmpty())
        assertTrue(searchSuggestions("夜曲", history, hot).isEmpty())
        assertEquals(listOf("Cloud Atlas", "Clouds", "White cloud"), searchSuggestions(" cloud ", history, hot))
        assertEquals(5, searchSuggestions("art", List(30) { "artist $it" }, emptyList()).size)
    }

    @Test fun onlineCompletionsKeepServerOrderAndToleratePhoneticMatches() {
        val local = listOf("Cloud Atlas", "cloud music")
        val online = listOf("云音乐", " cloud ATLAS ", "Cloud Atlas", " ", "Clouds")
        assertEquals(listOf("云音乐", "cloud ATLAS", "Clouds", "cloud music"), mergeSearchSuggestions(local, online))
        assertEquals(local, mergeSearchSuggestions(local, emptyList()))
        assertEquals(8, mergeSearchSuggestions(local, List(16) { "Match $it" }).size)
    }
}
