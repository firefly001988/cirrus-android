package dev.cirrus.port

import dev.cirrus.port.data.ListeningPeriod
import org.junit.Assert.*
import org.junit.Test

class UserChartNavigationTest {
    @Test fun aUserRouteCannotCollideWithAPublicChartOrAnotherProfile() {
        val page = Route.UserChart(48L, "云间")
        assertTrue(page.sameDestination(Route.UserChart(48L, "New name")))
        assertFalse(page.sameDestination(Route.Chart(48L, "飙升榜")))
        assertFalse(Route.Chart(48L, "飙升榜").sameDestination(page))
        assertFalse(page.sameDestination(Route.UserChart(49L, "云间")))
        assertFalse(page.sameDestination(Route.User(48L)))
        assertEquals(ListeningPeriod.Week, page.initialPeriod)
    }

    @Test fun playbackOriginUsesTheNicknameAndRequiresAnActualUserId() {
        val source = PlaybackSource(SourceKind.UserChart, 87L, " 云间 ", period = ListeningPeriod.AllTime)
        assertTrue(source.canNavigate)
        assertEquals("云间的听歌排行", source.displayTitle)
        assertEquals("前往来源（云间的听歌排行）", source.menuText)
        assertEquals("听歌排行", source.copy(title = " ").displayTitle)
        assertFalse(source.copy(id = 0L).canNavigate)
        assertEquals("飙升榜", PlaybackSource(SourceKind.Chart, 87L, "飙升榜").displayTitle)
    }
}
