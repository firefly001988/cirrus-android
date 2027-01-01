package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.cirrus.port.MainActivity
import dev.cirrus.port.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DetailInsetsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun scrollingTrackRowsReachTheSafeEdgeWithoutAnExtraBlankBand() {
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        Box(Modifier.fillMaxSize().background(Color.Red).testTag("viewport")) {
                            DetailScrollLayout(header = { _, _, _, _ -> }) {
                                items(120) {
                                    Box(Modifier.fillMaxWidth().height(60.dp).background(Color.Blue))
                                }
                            }
                        }
                    }
                }
            }
        }
        val viewport = ui.onNodeWithTag("viewport")
        viewport.performTouchInput { swipeUp() }
        ui.waitForIdle()
        val pixels = viewport.captureToImage().toPixelMap()
        val lastBand = with(ui.density) { 16.dp.roundToPx() }
        for (y in (pixels.height - lastBand) until pixels.height - 1) {
            assertTrue("Unexpected bottom gap at y=$y", pixels[pixels.width / 2, y].blue > 0.95f)
        }
    }

    @Test
    fun quickSwipesOverTracksScrollWithoutSelectingAndKeepLastIndexOnOneLine() {
        // Exercise real clickable rows with a harmless callback, including a fling near the end.
        var clicked = 0
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        DetailScrollLayout(header = { _, _, _, _ -> }) {
                            items(300) { i ->
                                TrackRow(
                                    onNavigate = {},
                                    track = Track(id = i + 1L, name = "Item ${i + 1}"),
                                    index = i + 1, showCover = false, showAlbum = false,
                                    onClick = { clicked = i + 1 },
                                )
                            }
                        }
                    }
                }
            }
        }
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(20)
        for (duration in listOf(125L, 150L, 200L)) {
            list.performTouchInput { swipeUp(durationMillis = duration) }
            ui.waitForIdle()
            ui.runOnIdle { assertEquals(0, clicked) }
        }
        list.performScrollToIndex(300)
        val last = ui.onNodeWithText("300", useUnmergedTree = true).assertIsDisplayed()
        val previous = ui.onNodeWithText("299", useUnmergedTree = true).assertIsDisplayed()
        val rowHeight = last.fetchSemanticsNode().boundsInRoot.top - previous.fetchSemanticsNode().boundsInRoot.top
        assertTrue("Track index has wrapped", last.fetchSemanticsNode().boundsInRoot.height < rowHeight * 0.7f)
        ui.onNodeWithText("Item 300").performTouchInput { click() }
        ui.runOnIdle { assertEquals(300, clicked) }
    }
}
