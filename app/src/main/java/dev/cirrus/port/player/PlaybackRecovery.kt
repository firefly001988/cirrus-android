package dev.cirrus.port.player

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener

/** Observe the playback looper, not the controller's extrapolated time.
 * A stalled decoder can leave STATE_READY and playWhenReady set indefinitely. */
@UnstableApi
internal class PlaybackRecovery(
    private val player: ExoPlayer,
    private val renderers: PlaybackRenderers,
    private val output: OutputProgress,
    private val extractors: PlaybackExtractors? = null,
    private val onRestart: () -> Unit,
) : Player.Listener, AnalyticsListener, Runnable {
    private val handler = Handler(player.applicationLooper)
    private var decoder: String? = null

    fun attach() {
        player.addListener(this)
        player.addAnalyticsListener(this)
        onIsPlayingChanged(player.isPlaying)
    }

    fun release() {
        handler.removeCallbacks(this)
        player.removeAnalyticsListener(this)
        player.removeListener(this)
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime, decoderName: String,
        initializedTimestampMs: Long, initializationDurationMs: Long,
    ) {
        decoder = decoderName
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        handler.removeCallbacks(this)
        output.reset()
        if (isPlaying) handler.postDelayed(this, POLL_MS)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        output.reset(newItem = true)
        renderers.stalledFlacDecoder = null
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int,
    ) {
        if (reason != Player.DISCONTINUITY_REASON_INTERNAL) output.reset()
    }

    override fun run() {
        if (!player.isPlaying) return
        if (player.isCurrentMediaItemSeekable &&
            output.stalled(SystemClock.elapsedRealtime(), player.currentPosition, player.duration)) {
            restart(output.resumeAtMs)
        } else handler.postDelayed(this, POLL_MS)
    }

    /** Stop and prepare the same item to release a stuck decoder. A new
     * extractor starts from the timestamp, never a byte offset in another file. */
    internal fun restart(positionMs: Long) {
        if (!player.isPlaying || player.currentMediaItem == null) return
        val index = player.currentMediaItemIndex
        when (player.audioFormat?.sampleMimeType) {
            MimeTypes.AUDIO_RAW -> extractors?.retryWithPlatform()
            MimeTypes.AUDIO_FLAC -> renderers.stalledFlacDecoder = decoder
        }
        player.stop()
        player.seekTo(index, positionMs)
        player.prepare()
        onRestart()
    }

    private companion object {
        const val POLL_MS = 750L
    }
}
