package dev.cirrus.port.player

import android.net.Uri
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.MainActivity
import dev.cirrus.port.silentWav
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@androidx.annotation.OptIn(UnstableApi::class)
class TonePipelineTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun bundledFlacIsAvailableAndAPlatformRetryDoesNotChangeTheNextSong() {
        val extractors = PlaybackExtractors()
        fun selected(): String {
            val result = extractors.createExtractors()
            return try {
                result.first { it.javaClass.simpleName == "FlacExtractor" }.javaClass.name
            } finally {
                result.forEach { it.release() }
            }
        }
        val bundled = "androidx.media3.decoder.flac.FlacExtractor"
        assertEquals(bundled, selected())
        extractors.retryWithPlatform()
        val retry = selected()
        assertTrue(retry == bundled || retry == "androidx.media3.extractor.flac.FlacExtractor")
        assertEquals(bundled, selected())
    }

    @Test fun formatChangesFlushHistoryAndOffPcmIsBitExact() {
        var levels = List(5) { 0 }
        val progress = OutputProgress()
        val fx = ToneAudioProcessor(progress) { levels }
        val stereo = AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT)
        assertEquals(stereo, fx.configure(stereo))
        fx.flush()
        val input = ByteBuffer.allocateDirect(4096).order(ByteOrder.nativeOrder())
        val source = ShortArray(2048) { i -> ((i * 41) % 26000 - 13000).toShort() }
        fun block(samples: ShortArray): ShortArray {
            input.clear()
            input.asShortBuffer().put(samples)
            fx.queueInput(input)
            assertFalse(input.hasRemaining())
            val result = fx.output
            assertEquals(input.capacity(), result.remaining())
            return ShortArray(samples.size).also { result.asShortBuffer().get(it) }
        }
        assertArrayEquals(source, block(source))
        repeat(100) { i ->
            levels = listOf(if (i % 2 == 0) 1200 else -1200, 0, -350, 100, 0)
            val out = block(source)
            assertTrue(out.any { abs(it.toInt()) > 30 })
            assertTrue(out.all { abs(it.toInt()) < 32767 })
        }
        fx.configure(AudioProcessor.AudioFormat(44100, 1, C.ENCODING_PCM_16BIT))
        fx.flush()
        assertTrue(block(ShortArray(2048)).all { it.toInt() == 0 })
        assertTrue("Digital silence is still valid audio", progress.lastPcmMs >= 0)
        fx.queueEndOfStream()
        assertEquals(-1L, progress.lastPcmMs)
        assertTrue(fx.isEnded)
        fx.reset()
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, fx.configure(
            AudioProcessor.AudioFormat(96000, 2, C.ENCODING_PCM_FLOAT),
        ))
    }

    @Test fun stalledOutputRestartsTheSameQueueEntryOnceAndResumesPlayback() {
        val audio = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java].audio }
        val app = ui.activity.applicationContext
        val file = silentWav(app.cacheDir, hz = 16000, seconds = 9)
        // Feed a frozen output heartbeat to the monitor while Media3 keeps
        // advancing. The service uses the real processor's heartbeat.
        val missingPackets = OutputProgress().apply { lastPcmMs = 10L }
        var restarts = 0
        var recoveredAt = -1L
        lateinit var recovery: PlaybackRecovery
        val player = ui.runOnIdle {
            val renderers = PlaybackRenderers(app, audio)
            ExoPlayer.Builder(app, renderers).build().also { p ->
                p.volume = 0f
                recovery = PlaybackRecovery(p, renderers, missingPackets) {
                    restarts++
                    recoveredAt = p.currentPosition
                }
                recovery.attach()
                val items = List(2) { index ->
                    MediaItem.Builder().setMediaId("fixture-$index").setUri(Uri.fromFile(file)).build()
                }
                p.setMediaItems(items, 1, 1000L)
                p.prepare()
                p.play()
            }
        }
        try {
            ui.waitUntil(11000) { ui.runOnUiThread {
                assertNull(player.playerError)
                restarts == 1 && player.isPlaying && player.currentPosition > recoveredAt + 3200
            } }
            ui.runOnIdle {
                assertEquals(1, restarts)
                assertEquals("fixture-1", player.currentMediaItem?.mediaId)
                assertEquals(2, player.mediaItemCount)
                assertTrue("Restart timestamp $recoveredAt", recoveredAt in 1000L..3500L)
                assertEquals(0f, player.volume, .001f)
            }
        } finally {
            ui.runOnUiThread { recovery.release(); player.release() }
            file.delete()
        }
    }

    @Test fun rapidBandUpdatesLeaveTheLocalPlaybackClockRunning() {
        val audio = ui.runOnIdle { ViewModelProvider(ui.activity)[CirrusViewModel::class.java].audio }
        ui.waitUntil(5000) { !audio.loading }
        val before = ui.runOnIdle { audio.tones }
        val app = ui.activity.applicationContext
        val file = silentWav(app.cacheDir, hz = 48000, seconds = 4)
        var stalls = 0
        var ready = false
        val player = ui.runOnIdle {
            ExoPlayer.Builder(app, PlaybackRenderers(app, audio)).build().apply {
                volume = 0f
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) ready = true
                        if (ready && playbackState == Player.STATE_BUFFERING) stalls++
                    }
                })
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
                play()
            }
        }
        try {
            ui.waitUntil(8000) { ui.runOnUiThread { ready && player.currentPosition > 0 } }
            var last = 0L
            val started = android.os.SystemClock.elapsedRealtime()
            var steps = 0
            ui.waitUntil(9000) {
                ui.runOnUiThread {
                    assertNull(player.playerError)
                    val position = player.currentPosition
                    assertTrue(position >= last)
                    last = position
                    audio.previewBand(steps % 5, if (steps % 2 == 0) -1350 else 1350)
                    ++steps
                    player.playbackState == Player.STATE_ENDED
                }
            }
            val elapsed = android.os.SystemClock.elapsedRealtime() - started
            android.util.Log.i("CirrusToneTest", "steps=$steps durationMs=$elapsed lastMs=$last stalls=$stalls")
            assertTrue("Not enough gain changes", steps >= 10)
            assertTrue("Timeline cut short at $last", last >= 3900)
            assertEquals(0, stalls)
            ui.runOnIdle { assertEquals(before, audio.tones) }
        } finally {
            ui.runOnUiThread {
                audio.previewBand(0, null)
                player.release()
            }
            file.delete()
        }
    }
}
