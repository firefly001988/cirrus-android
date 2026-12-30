package dev.cirrus.port

import android.content.ComponentName
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.cirrus.port.data.parsePlaylist
import dev.cirrus.port.player.PlaybackService
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PlaybackFormatTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun playlistOwnerAndSharedUsersMatchTheServiceFields() {
        val example = JSONObject("""{"id":77,"name":"Collaboration","userId":9,
            "creator":{},"specialType":300,"sharedUsers":[{"userId":41},{"userId":42}]}""")
        val parsed = parsePlaylist(example)
        assertEquals(9L, parsed.creatorId)
        assertEquals(listOf(41L, 42L), parsed.sharedCreatorIds)
        assertEquals(listOf(parsed), groupPlaylists(42, listOf(parsed)).created)
        assertTrue(groupPlaylists(42, listOf(parsed)).editable.isEmpty())
    }

    /** A valid mono PCM file containing only zero samples. No audio URL or play command. */
    private fun silence(directory: File, hz: Int): File {
        val bytes = 2 * hz
        val wav = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(bytes + 36); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(hz); putInt(bytes)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(bytes)
        }
        return File.createTempFile("stream-format-", ".wav", directory).apply { writeBytes(wav.array()) }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun preparedLocalStreamsPublishOnlyTheirOwnMetadata() {
        val model = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java] }
        val playback = model.playback
        ui.waitUntil(12_000) { playback.connected }
        val app = ui.activity.applicationContext
        val files = listOf(silence(app.cacheDir, 8000), silence(app.cacheDir, 16000))
        val controller = ui.runOnIdle {
            MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
                .buildAsync()
        }.get(10, TimeUnit.SECONDS)
        val previousMode = model.playerViewMode
        val previous = playback.onTrackChanged
        try {
            ui.runOnIdle {
                playback.onTrackChanged = null
                controller.pause()
            }
            files.forEachIndexed { i, file ->
                val id = 99001L + i
                ui.runOnIdle {
                    playback.queue.clear()
                    playback.queue.add(
                        Track(id, "本地静音样本", listOf(ArtistRef(81, "Cirrus Studio")),
                            coverUrl = "android.resource://dev.cirrus.port.debug/" + R.drawable.ic_launcher_art,
                            durationMs = 1000L),
                    )
                    controller.setMediaItem(
                        MediaItem.Builder().setUri(android.net.Uri.fromFile(file)).setMediaId(id.toString()).build(),
                    )
                    controller.prepare()
                }
                ui.waitUntil(10_000) { playback.currentTrackId == id && !playback.buffering && playback.streamLabelFor(id).isNotEmpty() }
                ui.runOnIdle {
                    val display = playback.streamLabelFor(id)
                    assertEquals(Player.STATE_READY, controller.playbackState)
                    assertFalse(controller.isPlaying)
                    assertTrue(display, display.startsWith("PCM"))
                    assertTrue(display, !display.contains("kbps") || display.contains(if (i == 0) "128 kbps" else "256 kbps"))
                    assertTrue(playback.streamLabelFor(id - 1).isEmpty())
                    model.updatePlayerViewMode(PlayerViewMode.Cover)
                    model.showPlayer = true
                }
                val label = ui.runOnIdle { playback.streamLabelFor(id) }
                ui.onNodeWithText(label).assertIsDisplayed()
                if (i == 1) {
                    ui.mainClock.advanceTimeBy(750L)
                    ui.captureDeviceFrame("quality-local", "controls")
                }
            }
            ui.runOnIdle { controller.clearMediaItems() }
            ui.waitUntil(5_000) { playback.streamLabelFor(99002L).isEmpty() }
        } finally {
            ui.runOnUiThread {
                controller.clearMediaItems()
                controller.release()
                model.showPlayer = false
                model.updatePlayerViewMode(previousMode)
                playback.queue.clear()
                playback.onTrackChanged = previous
            }
            files.forEach { it.delete() }
        }
    }
}
