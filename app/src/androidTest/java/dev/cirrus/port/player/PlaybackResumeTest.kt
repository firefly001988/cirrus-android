package dev.cirrus.port.player

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import dev.cirrus.port.CirrusApplication
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.Track
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Use a separate preference file and an idle local player. Never prepare a stream. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackResumeTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as CirrusApplication
    private val tracks = listOf(Track(301, "Morning"), Track(302, "Noon"), Track(303, "Evening"))
    private val saved = SessionQueue(tracks, PlaybackSource(SourceKind.Playlist, 100, "A day"))

    @Test fun onlyAnEmptySessionRestoresAndDisablingKeepsTheCurrentPlayerIntact() {
        val dir = File(app.cacheDir, "isolated-playback-resume")
        val prefs = app.getSharedPreferences("isolated-playback-resume", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val store = PlaybackStore(dir)
        store.clear()
        val resume = PlaybackResume(app, prefs, store)
        val prior = app.sessionQueue
        val player = ui.runOnUiThread { ExoPlayer.Builder(app).build() }
        fun disconnect() {
            resume.detach()
            player.clearMediaItems()
            app.sessionQueue = null
        }
        try {
            ui.runOnUiThread {
                assertFalse(resume.enabled)
                app.sessionQueue = saved
                player.setMediaItems(tracks.map { it.toMediaItem() }, 1, 33_000L)
                resume.attach(player)
                assertNull(store.read())
                resume.setRememberQueue(true)
                player.seekTo(2, 51_765L)
                disconnect()
                resume.attach(player)
            }
            ui.waitUntil(10_000) { ui.runOnUiThread { player.mediaItemCount == 3 } }
            ui.runOnUiThread {
                assertEquals(2, player.currentMediaItemIndex)
                assertEquals(51_765L, player.currentPosition)
                assertEquals(Player.STATE_IDLE, player.playbackState)
                assertFalse(player.playWhenReady)
                assertEquals(saved, app.sessionQueue)
                disconnect()
                resume.attach(player)
                // The disk read must not win over an explicit replacement.
                player.setMediaItem(tracks[0].toMediaItem(), 5_500L)
                disconnect()
                resume.attach(player)
            }
            ui.waitUntil(10_000) { ui.runOnUiThread { player.mediaItemCount > 0 } }
            ui.runOnUiThread {
                assertEquals(1, player.mediaItemCount)
                assertEquals("301", player.currentMediaItem?.mediaId)
                assertEquals(5_500L, player.currentPosition)
                resume.setRememberQueue(false)
                assertFalse(prefs.getBoolean("remember_playback_queue", true))
                assertEquals(1, player.mediaItemCount)
                assertEquals(5_500L, player.currentPosition)
            }
            ui.waitUntil(10_000) { dir.listFiles().orEmpty().isEmpty() }
            ui.runOnUiThread {
                disconnect()
                resume.attach(player)
                assertEquals(0, player.mediaItemCount)
            }
        } finally {
            ui.runOnUiThread {
                resume.setRememberQueue(false)
                resume.detach()
                player.release()
                app.sessionQueue = prior
            }
            prefs.edit().clear().commit()
            dir.delete()
        }
    }
}
