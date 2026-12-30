package dev.cirrus.port.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** `UserDetailViewModel.OnSizeChanged`: Ceiling((width - 16) / 240) cards per row. */
class UpstreamCardColumnsTest {
    @Test
    fun cardColumnsFollowUpstreamFormula() {
        assertEquals(2, upstreamCardColumns(480.dp))
        assertEquals(3, upstreamCardColumns(716.dp))
        assertEquals(4, upstreamCardColumns(960.dp))
        assertEquals(5, upstreamCardColumns(1200.dp))
    }

    @Test
    fun libraryCardColumnsFollowFitCardWidth() {
        // LibraryViewModel.FitCardWidth: albums max 240, artists max 160.
        assertEquals(3, fitCardColumns(716.dp, 240.dp))
        assertEquals(2, fitCardColumns(480.dp, 240.dp))
        assertEquals(5, fitCardColumns(716.dp, 160.dp))
        assertEquals(3, fitCardColumns(480.dp, 160.dp))
    }
}
