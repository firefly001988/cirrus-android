package dev.cirrus.port

import android.content.ComponentName
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.player.PlayMode
import dev.cirrus.port.player.PlaybackManager
import dev.cirrus.port.player.PlaybackService
import dev.cirrus.port.player.SessionQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** The activity and its ViewModel may be gone while Media3 is still playing. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackRestorationTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun reattachingPreservesLinksAndQueueEditsButNeverResurrectsAClearedSession() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CirrusApplication
        val source = PlaybackSource(SourceKind.Playlist, 47, "Summer")
        val tracks = List(1_000) { i ->
            Track(1_000L + i, "Track $i", listOf(ArtistRef(440, "Cirrus")), AlbumRef(108, "Sky"), durationMs = 120_000)
        }
        // Keep the session idle. No media is prepared or requested.
        val art = "android.resource://${app.packageName}/${R.drawable.menu_browse}"
        val items = tracks.map {
            MediaItem.Builder().setMediaId(it.id.toString()).setUri(art).build()
        }
        val remote = ui.runOnUiThread {
            MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        }.get(10, TimeUnit.SECONDS)
        val first = PlaybackManager(app)
        val second = PlaybackManager(app)
        val calls = mutableListOf<Long>()
        try {
            ui.runOnUiThread {
                remote.setMediaItems(items, 739, 0)
                app.sessionQueue = SessionQueue(tracks, source)
                first.onTrackChanged = { calls.add(it) }
                first.connect()
                first.connect()
            }
            ui.waitUntil(12_000) { first.connected && first.queue.size == tracks.size }
            ui.runOnUiThread {
                first.connect()
                assertEquals(listOf(1_739L), calls)
                assertEquals(source, first.source)
                assertEquals(tracks[739], first.queue[first.currentIndex])
                assertTrue(first.addNext(tracks[0].copy(id = 3400L)))
                assertTrue(first.addLast(tracks[1].copy(id = 3401L)))
            }
            ui.waitUntil(10_000) { ui.runOnUiThread { remote.mediaItemCount == 1_002 } }
            ui.runOnUiThread {
                first.release()
                remote.seekTo(740, 0)
                second.connect()
            }
            ui.waitUntil(12_000) { second.connected && second.currentTrackId == 3400L }
            ui.runOnUiThread {
                assertEquals(1_002, second.queue.size)
                assertEquals(source, second.source)
                assertEquals(tracks[0].copy(id = 3400L), second.queue[second.currentIndex])
                assertEquals(3401L, second.queue.last().id)
                assertEquals(120_000L, second.durationMs)
                assertFalse(remote.playWhenReady)
                second.seekTo(33_333L)
            }
            ui.waitUntil(10_000) { ui.runOnUiThread { remote.currentPosition == 33_333L } }
            ui.runOnUiThread {
                assertEquals(Player.STATE_IDLE, remote.playbackState)
                assertFalse(remote.playWhenReady)
                remote.moveMediaItem(1, 4)
            }
            ui.waitUntil(10_000) { second.queue.getOrNull(4)?.id == tracks[1].id }
            ui.runOnUiThread {
                assertEquals(3400L, second.currentTrackId)
                remote.clearMediaItems()
            }
            ui.waitUntil(10_000) { second.queue.isEmpty() }
            ui.runOnUiThread {
                second.connect()
                assertNull(second.currentTrackId)
                assertNull(second.source)
                assertNull(app.sessionQueue)
                assertTrue(second.queue.isEmpty())
            }
        } finally {
            ui.runOnUiThread {
                first.release()
                second.release()
                remote.clearMediaItems()
                remote.release()
                app.sessionQueue = null
            }
        }
    }

    @Test fun newActivityShowsTheLiveQueueWithoutPlayingOrSeekingAgain() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = silentWav(app.cacheDir, seconds = 90)
        val art = Uri.parse("android.resource://${app.packageName}/${R.drawable.menu_browse}")
        val items = listOf("Lake", "Sky").mapIndexed { index, name ->
            MediaItem.Builder().setMediaId((491L + index).toString()).setUri(Uri.fromFile(file))
                .setMediaMetadata(
                    MediaMetadata.Builder().setTitle(name).setArtist("Cirrus Studio")
                        .setAlbumTitle("Air").setArtworkUri(art).build(),
                )
                .build()
        }
        val remote = ui.runOnUiThread {
            MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        }.get(10, TimeUnit.SECONDS)
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val lyricRequests = mutableListOf<Long>()
        val created = ActivityLifecycleCallback { activity, stage ->
            if (activity is MainActivity && stage == Stage.CREATED) {
                val model = ViewModelProvider(activity)[CirrusViewModel::class.java]
                model.playback.onTrackChanged = { lyricRequests.add(it) }
                model.push(Route.Settings)
            }
        }
        try {
            ui.runOnUiThread {
                monitor.addLifecycleCallback(created)
                remote.setMediaItems(items, 1, 15_000)
                remote.repeatMode = Player.REPEAT_MODE_ALL
                remote.prepare()
                remote.play()
            }
            ui.waitUntil(10_000) { ui.runOnUiThread { remote.isPlaying && remote.currentPosition >= 15_100 } }

            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                lateinit var model: CirrusViewModel
                screen.onActivity { model = ViewModelProvider(it)[CirrusViewModel::class.java] }
                val playback = model.playback
                ui.waitUntil(10_000) { playback.connected && playback.currentTrackId == 492L }
                ui.waitForIdle()
                assertEquals(listOf(491L, 492L), playback.queue.map { it.id })
                assertEquals("Sky", model.currentTrack?.name)
                assertEquals("Cirrus Studio", model.currentTrack?.artistsText)
                assertEquals("Air", model.currentTrack?.albumName)
                assertEquals(art.toString(), model.currentTrack?.cover)
                assertEquals(PlayMode.RepeatAll, playback.mode)
                assertEquals(90_000L, playback.durationMs)
                assertTrue(playback.positionMs >= 15_100)
                assertTrue(playback.isPlaying)
                ui.onNodeWithContentDescription("打开播放页").assertIsDisplayed()
                ui.onNodeWithText("Sky", useUnmergedTree = true).assertIsDisplayed()
                screen.moveToState(Lifecycle.State.CREATED)
                // Audio must keep advancing, but the stopped screen must not
                // keep its 250 ms UI polling job alive.
                val frozen = ui.runOnUiThread { playback.positionMs }
                val backgroundStart = ui.runOnUiThread { remote.currentPosition }
                ui.waitUntil(5_000) { ui.runOnUiThread { remote.currentPosition >= backgroundStart + 800 } }
                ui.runOnUiThread { assertEquals(frozen, playback.positionMs) }
                screen.moveToState(Lifecycle.State.RESUMED)
                ui.waitUntil(5_000) { playback.positionMs >= backgroundStart + 800 }
                screen.moveToState(Lifecycle.State.CREATED)
                ui.runOnUiThread {
                    remote.pause()
                    remote.seekTo(0, 23_000)
                }
                screen.moveToState(Lifecycle.State.RESUMED)
                ui.waitUntil(10_000) { playback.currentTrackId == 491L && !playback.isPlaying }
                ui.onNodeWithText("Lake", useUnmergedTree = true).assertIsDisplayed()
                assertEquals(listOf(492L, 491L), lyricRequests)
            }

            // Closing the activity clears the first ViewModel. The remote still owns the session.
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                lateinit var model: CirrusViewModel
                screen.onActivity { model = ViewModelProvider(it)[CirrusViewModel::class.java] }
                ui.waitUntil(10_000) { model.playback.connected && model.playback.currentTrackId == 491L }
                ui.onNodeWithContentDescription("打开播放页").assertIsDisplayed()
                assertFalse(model.playback.isPlaying)
                assertEquals(23_000L, model.playback.positionMs)
                assertEquals(listOf(492L, 491L, 491L), lyricRequests)
                ui.onNodeWithContentDescription("下一曲").performClick()
                ui.waitUntil(10_000) { model.currentTrack?.id == 492L }
                ui.onNodeWithText("Sky", useUnmergedTree = true).assertIsDisplayed()
            }
        } finally {
            ui.runOnUiThread {
                monitor.removeLifecycleCallback(created)
                remote.pause()
                remote.repeatMode = Player.REPEAT_MODE_OFF
                remote.clearMediaItems()
                remote.release()
            }
            file.delete()
        }
    }
}
