package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.Track
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ListMotionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val art = listOf(R.drawable.menu_station, R.drawable.menu_browse, R.drawable.menu_for_you,
        R.drawable.menu_private_playlist, R.drawable.menu_library, R.drawable.menu_playlist)
    private fun artwork(i: Int) = "android.resource://dev.cirrus.port.debug/${art[i % art.size]}"

    @Test fun visibleRowsEnterOnLoadAndRefreshOnly() {
        lateinit var vertical: LazyListState
        lateinit var horizontal: LazyListState
        lateinit var scope: CoroutineScope
        var revision by mutableIntStateOf(0)
        ui.mainClock.autoAdvance = false
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    scope = rememberCoroutineScope()
                    vertical = rememberLazyListState()
                    horizontal = rememberLazyListState()
                    CompositionLocalProvider(
                        LocalCompactLayout provides false, LocalDirectionalListMotion provides true,
                    ) {
                        MicaBackground {
                            Column(
                                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                            ) {
                                MotionColumn(Modifier.width(288.dp).height(300.dp).testTag("list"), vertical, refreshKey = revision) {
                                    items(20) { i ->
                                        TrackRow(Track(i + 1L, "Studio $i", coverUrl = artwork(i)),
                                            {}, {}, showAlbum = false, showMoreButton = false)
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                                MotionRow(Modifier.width(288.dp).testTag("shelf"), horizontal, refreshKey = revision) {
                                    items(20) { i ->
                                        MediaCard("Album $i", "Cirrus", artwork(i), {},
                                            modifier = Modifier.width(144.dp).padding(4.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        fun point(name: String, right: Boolean = false): Offset {
            val node = ui.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode()
            return ui.runOnIdle {
                val c = node.layoutInfo.coordinates
                c.localToRoot(if (right) Offset(c.size.width.toFloat(), 0f) else Offset.Zero)
            }
        }
        fun width(name: String) = point(name, true).x - point(name).x
        val gates = mutableListOf<CompletableDeferred<Unit>>()
        fun hold(state: LazyListState, amount: Int) {
            val gate = CompletableDeferred<Unit>()
            gates += gate
            val delta = with(ui.density) { amount.dp.toPx() }
            ui.runOnIdle { scope.launch { state.scroll { scrollBy(delta); gate.await() } } }
        }
        fun frame(label: String, delta: Long = 352) {
            ui.mainClock.advanceTimeBy(delta)
            ui.waitForIdle()
            ui.captureDeviceFrame(label, "connection")
        }
        fun release() {
            gates.forEach { it.complete(Unit) }
            gates.clear()
            ui.mainClock.advanceTimeBy(368)
            ui.waitForIdle()
        }
        ui.waitForIdle()
        try {
            frame("lists-entrance", 96)
            val enteringWidth = width("Studio 0")
            val enteringX = point("Album 0").x
            frame("lists-ready", 480)
            val baseWidth = width("Studio 0")
            assertTrue("Entrance should scale a visible row", enteringWidth < baseWidth - .1f)
            assertTrue("A visible card slides from the right", enteringX > point("Album 0").x + 1f)
            hold(vertical, 30)
            hold(horizontal, 72)
            frame("lists-forward")
            val edgeTop = point("Studio 5").y
            val edgeLeft = point("Album 2").x
            assertEquals(baseWidth, width("Studio 0"), 1f)
            release()
            assertEquals(edgeTop, point("Studio 5").y, 1f)
            assertEquals(edgeLeft, point("Album 2").x, 1f)
            hold(vertical, 60)
            hold(horizontal, 144)
            frame("lists-next", 96)
            val nextWidth = width("Studio 1")
            val nextX = point("Album 2").x
            release()
            assertEquals(nextWidth, width("Studio 1"), 1f)
            assertEquals(nextX, point("Album 2").x, 1f)
            hold(vertical, -60)
            hold(horizontal, -144)
            frame("lists-back", 112)
            assertEquals(baseWidth, width("Studio 0"), 1f)
            assertEquals(edgeLeft, point("Album 2").x, 1f)
            release()
            ui.runOnIdle { revision++ }
            frame("lists-refresh", 96)
            assertTrue(width("Studio 0") < baseWidth - .1f)
            assertTrue(point("Album 2").x > edgeLeft + 1f)
            frame("lists-refreshed")
            assertEquals(baseWidth, width("Studio 0"), 1f)
            assertEquals(edgeLeft, point("Album 2").x, 1f)
        } finally {
            release()
            ui.mainClock.autoAdvance = true
        }
    }
}
