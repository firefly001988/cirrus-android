package dev.cirrus.port.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `PlaylistDetailView.xaml.cs` collapse thresholds + background-derived player flyout tint. */
class MenuAmbientTest {
    @Test
    fun detailHeaderCollapseMatchesUpstream() {
        assertEquals(272.dp, DETAIL_HEADER_EXPANDED_HEIGHT)
        assertEquals(76.dp, DETAIL_HEADER_COMPACT_HEIGHT)
    }

    @Test
    fun averageAmbientColorAveragesIsolationField() {
        assertNull(averageAmbientColor(emptyList()))
        val avg = averageAmbientColor(
            listOf(
                Color(0.2f, 0.4f, 0.6f, 1f),
                Color(0.6f, 0.8f, 1.0f, 1f),
            )
        )!!
        assertEquals(0.4f, avg.red, 0.01f)
        assertEquals(0.6f, avg.green, 0.01f)
        assertEquals(0.8f, avg.blue, 0.01f)
    }
}
