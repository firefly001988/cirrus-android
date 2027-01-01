package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import coil.memory.MemoryCache
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.R
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.*
import kotlinx.coroutines.CoroutineScope
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MusicRowStateTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun privilegesFollowIdsAndDoNotConfuseVipPurchaseOrStandardQuality() {
        val songs = JSONArray("""[{"id":1},{"id":2},{"id":3,"fee":8},{"id":4,"fee":4},{"id":5}]""")
        val rights = JSONArray("""[{"id":2,"fee":1,"pl":0},{"id":1,"st":-200},{"id":5,"st":0}]""")
        val rows = songs.tracksWithPrivileges(rights)
        assertEquals(listOf(1L), rows.filter { it.copyrightUnavailable }.map { it.id })
        assertEquals(listOf(2L), rows.filter { it.vip }.map { it.id })
        assertTrue(rows.drop(1).all { it.playable })
        assertTrue(parseTrack(JSONObject("""{"id":6,"privilege":{"st":-200}}"""))!!.copyrightUnavailable)
        assertTrue(parseTrack(JSONObject("""{"id":7,"noCopyrightRcmd":{"type":1}}"""))!!.copyrightUnavailable)
        assertTrue(parseTrack(JSONObject("""{"id":8,"noCopyrightRcmd":null}"""))!!.playable)
        assertTrue(parseTrack(JSONObject("""{"id":9,"noCopyrightRcmd":{},"privilege":{"cs":true}}"""))!!.playable)
        assertTrue(songs.tracksWithPrivileges(JSONArray("""[{"st":-200}]""")).all { it.playable })
    }

    @Test fun unavailableTapOnlyExplainsTheRestrictionAndVipStillPlays() {
        val vm = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        var played = 0L
        val tracks = listOf(
            Track(15, "版权受限", copyrightUnavailable = true),
            Track(16, "会员", fee = 1),
            Track(17, "普通", fee = 8),
        )
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme {
                    CompositionLocalProvider(LocalTrackNotice provides vm::showToast) {
                        NoticeWindow(vm) {
                            Column(Modifier.fillMaxWidth().widthIn(max = 540.dp).align(Alignment.Center)) {
                                tracks.forEach { track ->
                                    TrackRow(track, {}, { played = track.id }, showMoreButton = false)
                                }
                            }
                        }
                    }
                }
            }
        }
        val vip = ui.onNodeWithText("VIP", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val title = ui.onNodeWithText("会员", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(vip.left >= title.right)
        assertEquals(title.center.y, vip.center.y, 2f)
        ui.onNodeWithText("版权受限", useUnmergedTree = true).performTouchInput { click() }
        ui.onNodeWithText(COPYRIGHT_NOTICE).assertIsDisplayed()
        assertEquals(0L, played)
        ui.captureDeviceFrame("track-permissions", "updates")
        ui.onNodeWithText("会员", useUnmergedTree = true).performTouchInput { click() }
        assertEquals(16L, played)
    }

    @Test fun shortListWarmsDistinctCoversWithoutSpendingTheirFirstDraw() {
        val resources = listOf(R.drawable.menu_for_you, R.drawable.menu_cloud_drive, R.drawable.menu_browse,
            R.drawable.menu_library, R.drawable.menu_station, R.drawable.menu_private_playlist)
        val tracks = List(12) { i ->
            Track(i + 1L, "Row $i", coverUrl = "android.resource://dev.cirrus.port.debug/" + resources[i % resources.size])
        }
        lateinit var owner: TrackScroll
        var long by mutableStateOf(false)
        val many = List(SHORT_TRACK_LIST + 1) { tracks[it % tracks.size] }
        ui.runOnIdle {
            ui.activity.setContent {
                val rows = if (long) many else tracks
                MotionColumn(Modifier.height(110.dp).width(200.dp).testTag("window"), trackCovers = rows) {
                    items(rows.size) { index ->
                        val viewport = requireNotNull(LocalTrackScroll.current)
                        SideEffect { owner = viewport }
                        ListArtwork(rows[index].cover, "Art $index", Modifier.size(48.dp), side = 48.dp, listIndex = index)
                    }
                }
            }
        }
        ui.waitForIdle()
        ui.waitUntil(8000) { ui.runOnUiThread {
            tracks.all { owner.memory.preview(it.cover) != null }
        } }
        val first = requireNotNull(owner.memory.preview(tracks[0].cover))
        assertTrue(owner.memory.hasShown(tracks.first().cover))
        assertFalse("Prefetch consumed the first fade", owner.memory.hasShown(tracks[5].cover))
        ui.onNodeWithTag("window").performScrollToIndex(9)
        ui.onNodeWithContentDescription("Art 0").assertDoesNotExist()
        ui.onNodeWithTag("window").performScrollToIndex(0)
        ui.onNodeWithContentDescription("Art 0").assertIsDisplayed()
        assertSame(first, owner.memory.preview(tracks[0].cover))
        ui.runOnIdle { long = true }
        ui.runOnIdle { assertTrue("Long lists must stay lazy", owner.feed!!.tiny.isEmpty()) }
    }

    @Test fun successfulCoversRemainReturnVisitsAfterEvictionButErrorsCanRetry() {
        val context = ui.activity
        lateinit var owner: TrackScroll
        lateinit var scope: CoroutineScope
        ui.runOnIdle { context.setContent {
            val state = rememberLazyListState()
            scope = rememberCoroutineScope()
            owner = remember(state) { TrackScroll(state, context) }
        } }
        ui.runOnIdle {
            val failed = owner.Cover("bad", 0)
            failed.admit(scope)
            failed.finish()
            assertFalse(owner.memory.hasShown("bad"))
            repeat(200) { i ->
                val target = ArtworkMemory.Target("art-$i", 48, false)
                owner.memory.loaded(target, MemoryCache.Key("image-$i"), null)
                assertFalse(owner.memory.hasShown("art-$i"))
                owner.memory.present("art-$i")
            }
            assertTrue(owner.memory.hasShown("art-0"))
            assertNull(owner.memory.key(ArtworkMemory.Target("art-0", 48, false)))
            assertFalse(owner.memory.hasShown("new-art"))
        }
    }
}
