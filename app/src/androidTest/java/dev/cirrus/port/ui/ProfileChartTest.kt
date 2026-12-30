package dev.cirrus.port.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.captureDeviceFrame
import dev.cirrus.port.data.*
import dev.cirrus.port.sameDestination
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Exercise the real profile, navigation and record views using only local metadata. */
class ProfileChartTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val vm get() = ViewModelProvider(ui.activity)[CirrusViewModel::class.java]
    private fun icon(res: Int) = "android.resource://dev.cirrus.port.debug/$res"
    private val guest = UserProfile(98231L, "云间", icon(R.drawable.ic_launcher_art), listenSongs = 146)
    private val route = Route.UserChart(guest.userId, guest.nickname, guest.avatarUrl)
    private val weekly = listOf("晴空", "航线", "午后", "海港", "远山", "夜色").mapIndexed { i, name ->
        val art = icon(listOf(R.drawable.menu_browse, R.drawable.menu_station, R.drawable.menu_library)[i % 3])
        val song = Track(
            800L + i, name, listOf(ArtistRef(90, "Cirrus Studio")), AlbumRef(91, "云层之上", art),
            coverUrl = art, durationMs = 180_000L,
        )
        UserPlaybackRecord(song, 36L - i * 6, 100 - 16 * i)
    }
    private val all = listOf(
        UserPlaybackRecord(weekly[2].track.copy(id = 901L, name = "慢行"), 128, 100),
        UserPlaybackRecord(weekly[0].track, 58, 45),
    )

    private fun render(content: @Composable BoxScope.() -> Unit) {
        ui.runOnIdle {
            ui.activity.setContent {
                CirrusTheme(darkTheme = false) {
                    MicaBackground {
                        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                            val layout = adaptiveLayoutFor(maxWidth, maxHeight)
                            CompositionLocalProvider(
                                LocalCompactLayout provides layout.isCompact, LocalAdaptiveLayout provides layout,
                            ) { Box(Modifier.fillMaxSize(), content = content) }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
    }

    private fun frame(name: String) {
        ui.mainClock.advanceTimeBy(500)
        ui.captureDeviceFrame(name, "corrections")
    }

    @Test fun endpointUsesExactProfileAndPeriodAndPreservesTheRecordOrder() {
        val uid = 6_000_000_003L
        val request = listeningRecordRequest(uid, ListeningPeriod.Week)
        assertEquals(uid, request.getLong("uid"))
        assertEquals(1, request.getInt("type"))
        assertEquals(0, listeningRecordRequest(uid, ListeningPeriod.AllTime).getInt("type"))
        assertThrows(IllegalArgumentException::class.java) { listeningRecordRequest(0, ListeningPeriod.Week) }
        val data = JSONObject("""{
          "weekData":[
            {"playCount":10,"score":110,"song":{"id":7,"name":"A","ar":[{"id":9,"name":"Studio"}]}},
            {"score":50,"song":null},
            {"playCount":1,"song":{"id":0}},
            {"playCount":-3,"score":-4,"song":{"id":5,"name":"B"}}
          ],
          "allData":[{"playCount":4100000000,"score":64,"song":{"id":42,"name":"C","duration":150000}}]
        }""")
        val week = parseUserPlaybackRecords(data, ListeningPeriod.Week)
        assertEquals(listOf(7L, 5L), week.map { it.track.id })
        assertEquals("Studio", week.first().track.artistsText)
        assertEquals(listOf(100, 0), week.map { it.score })
        assertEquals(listOf(10L, 0L), week.map { it.plays })
        val item = parseUserPlaybackRecords(data, ListeningPeriod.AllTime).single()
        assertEquals(42L, item.track.id)
        assertEquals(4_100_000_000L, item.plays)
        assertEquals(150_000L, item.track.durationMs)
        assertTrue(parseUserPlaybackRecords(JSONObject("""{"allData":[]}"""), ListeningPeriod.Week).isEmpty())
    }

    @Test fun profileOpensItsOwnChartAndSwitchingPeriodsDoesNotLoseTheUser() {
        val model = ui.runOnIdle { vm }
        val playlists = listOf(PlaylistRef(93L, "午后散步", guest.avatarUrl, creatorId = guest.userId))
        val requests = mutableListOf<Pair<Long, ListeningPeriod>>()
        var played: Triple<List<Long>,Int,PlaybackSource>? = null
        ui.runOnIdle { model.push(Route.User(guest.userId)) }
        render {
            val target = model.backStack.lastOrNull()
            if (target is Route.UserChart) {
                UserChartScreen(model, target, onPlay = { tracks, index, source ->
                    played = Triple(tracks.map { it.id }, index, source)
                }) { id, period ->
                    requests.add(id to period)
                    if (period == ListeningPeriod.Week) weekly else all
                }
            } else ProfileContent(model, ProfileData(guest, playlists))
        }
        val card = ui.onNodeWithText("云间的听歌排行")
        card.assertIsDisplayed()
        frame("profile")
        card.performClick()
        ui.waitForIdle()
        ui.runOnIdle { assertEquals(route, model.backStack.last()) }
        ui.onNodeWithText("最近七天").assertIsSelected()
        ui.onNodeWithText("晴空").assertIsDisplayed()
        ui.onNodeWithContentDescription("播放 36 次", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("飙升榜").assertDoesNotExist()
        frame("week")
        ui.onNodeWithText("所有时间").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("慢行").assertIsDisplayed()
        ui.onNodeWithText("所有时间").assertIsSelected()
        frame("all-time")
        // The centre of the merged row may be an independent album or
        // artist link. Touch the title itself to exercise the row command.
        ui.onNodeWithText("晴空", useUnmergedTree = true).performTouchInput { click(center) }
        ui.runOnIdle {
            assertEquals(route, model.backStack.last())
            val (ids,index,source) = requireNotNull(played)
            assertEquals(listOf(901L,800L), ids)
            assertEquals(1, index)
            assertEquals(SourceKind.UserChart, source.kind)
            assertEquals("云间的听歌排行", source.displayTitle)
            assertEquals(guest.userId, source.id)
            assertEquals(ListeningPeriod.AllTime, source.period)
            assertFalse(model.playback.isPlaying)
        }
        ui.onNode(hasText("播放") or hasText("播放全部")).performClick()
        ui.runOnIdle { assertEquals(0, requireNotNull(played).second) }
        ui.onNodeWithText("最近七天").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("慢行").assertDoesNotExist()
        assertEquals(listOf(guest.userId to ListeningPeriod.Week, guest.userId to ListeningPeriod.AllTime), requests)
        ui.onNodeWithContentDescription("刷新").performClick()
        ui.waitForIdle()
        assertEquals(3, requests.size)
        assertEquals(guest.userId to ListeningPeriod.Week, requests.last())
        ui.runOnIdle {
            val source = requireNotNull(played).third
            val originalDepth = model.backStack.size
            model.openPlaybackSource(source)
            assertEquals(originalDepth, model.backStack.size)
            assertEquals(ListeningPeriod.AllTime, (model.backStack.last() as Route.UserChart).period)
            model.back()
            assertEquals(Route.User(guest.userId), model.backStack.last())
            model.openPlaybackSource(source)
            assertEquals(route.copy(initialPeriod = ListeningPeriod.AllTime), model.backStack.last())
            assertFalse(route.sameDestination(Route.Chart(guest.userId, "公共榜单")))
            val depth = model.backStack.size
            model.openPlaybackSource(source)
            assertEquals(depth, model.backStack.size)
        }
        ui.waitForIdle()
        ui.onNodeWithText("所有时间").assertIsSelected()
        ui.onNodeWithText("慢行").assertIsDisplayed()
    }

    @Test fun privateEmptyAndFailedChartsCannotFallBackToAPublicPlaylist() {
        val model = ui.runOnIdle { vm }
        var attempts = 0
        render {
            UserChartScreen(model, route) { uid, period ->
                check(uid == guest.userId)
                when (++attempts) {
                    1 -> throw ApiException("private", -200)
                    2 -> throw ApiException("暂时无法连接")
                    3 -> throw ApiException("login", 301)
                    else -> if (period == ListeningPeriod.Week) emptyList() else all
                }
            }
        }
        ui.onNodeWithText("听歌排行未公开").assertIsDisplayed()
        ui.onNodeWithText("飙升榜").assertDoesNotExist()
        frame("private")
        ui.onNodeWithContentDescription("刷新").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("重试").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("登录后查看听歌排行").assertIsDisplayed()
        ui.onNodeWithContentDescription("刷新").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("暂无听歌记录").assertIsDisplayed()
        frame("empty")
        ui.onNodeWithText("所有时间").performClick()
        ui.waitForIdle()
        ui.onNodeWithText("慢行").assertIsDisplayed()
    }

    @Test fun switchingProfilesAndLateResponsesCannotMixRecordLists() {
        val model = ui.runOnIdle { vm }
        val late = CompletableDeferred<List<UserPlaybackRecord>>()
        var profile by mutableStateOf(route)
        render {
            UserChartScreen(model, profile) { uid, _ -> if (uid == guest.userId) late.await() else all }
        }
        ui.runOnIdle { profile = Route.UserChart(52, "另一位用户") }
        ui.waitForIdle()
        ui.onNodeWithText("慢行").assertIsDisplayed()
        ui.runOnIdle { late.complete(weekly) }
        ui.waitForIdle()
        ui.onNodeWithText("海港").assertDoesNotExist()
        ui.onNodeWithText("另一位用户的听歌排行").assertIsDisplayed()
    }
}
