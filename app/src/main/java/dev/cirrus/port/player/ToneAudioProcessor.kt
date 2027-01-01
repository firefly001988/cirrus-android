package dev.cirrus.port.player

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.nio.ByteBuffer

/** Media3 converts decoded integer PCM to 16-bit before invoking its custom
 * processor chain. Do not reinterpret other formats or compressed payloads. */
@UnstableApi
internal class ToneAudioProcessor(
    private val progress: OutputProgress? = null,
    private val gains: () -> List<Int>,
) : BaseAudioProcessor() {
    private var filter: SmoothEqualizer? = null

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush() {
        progress?.lastPcmMs = -1L
        filter = if (!isActive) null else SmoothEqualizer(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
    }

    override fun onQueueEndOfStream() { progress?.lastPcmMs = -1L }

    override fun onReset() { filter = null }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val output = replaceOutputBuffer(inputBuffer.remaining())
        val engine = filter
        if (engine == null) output.put(inputBuffer) else engine.process(inputBuffer, output, gains())
        output.flip()
        progress?.lastPcmMs = SystemClock.elapsedRealtime()
    }
}

@UnstableApi
internal class PlaybackRenderers(
    context: Context,
    private val audio: PlaybackAudio,
    private val progress: OutputProgress? = null,
) : DefaultRenderersFactory(context) {
    @Volatile var stalledFlacDecoder: String? = null

    init {
        // Prefer the platform FLAC implementation over vendor variants when
        // both exist. Keep all candidates for Media3's decoder fallback.
        setEnableDecoderFallback(true)
        setMediaCodecSelector { mime, secure, tunneling ->
            val choices = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            if (mime == MimeTypes.AUDIO_FLAC && !secure && !tunneling && choices.size > 1) {
                val avoid = stalledFlacDecoder
                choices.sortedBy {
                    when {
                        it.name == avoid -> 2
                        it.name.startsWith("c2.android.") || it.name.startsWith("OMX.google.") -> 0
                        else -> 1
                    }
                }
            } else choices
        }
    }

    override fun buildAudioSink(
        context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = DefaultAudioSink.Builder(context)
        .setEnableFloatOutput(enableFloatOutput)
        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
        .setAudioProcessors(arrayOf(audio.newProcessor(progress)))
        .build()
}
