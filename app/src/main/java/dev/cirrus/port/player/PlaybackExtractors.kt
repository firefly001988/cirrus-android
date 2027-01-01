package dev.cirrus.port.player

import android.net.Uri
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.decoder.flac.FlacExtractor as NativeFlacExtractor
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.flac.FlacExtractor as PlatformFlacExtractor
import java.util.concurrent.atomic.AtomicBoolean

/** Media3 detects the bundled libFLAC extractor, which emits PCM without
 * relying on a vendor codec. If output stalls on that path, let only the
 * recovery load pass encoded FLAC frames to MediaCodec instead. */
@UnstableApi
internal class PlaybackExtractors : ExtractorsFactory {
    private val defaults = DefaultExtractorsFactory()
    private val retry = AtomicBoolean()

    fun retryWithPlatform() { retry.set(true) }

    override fun createExtractors(): Array<Extractor> = select(defaults.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        select(defaults.createExtractors(uri, responseHeaders))

    private fun select(extractors: Array<Extractor>): Array<Extractor> {
        if (retry.getAndSet(false)) {
            val index = extractors.indexOfFirst { it is NativeFlacExtractor }
            // FLAC is optional on Android 8.0. Keep libFLAC if the device
            // does not provide a suitable platform decoder.
            if (index >= 0 && runCatching {
                    MediaCodecSelector.DEFAULT.getDecoderInfos(MimeTypes.AUDIO_FLAC, false, false).isNotEmpty()
                }.getOrDefault(false)
            ) {
                extractors[index].release()
                extractors[index] = PlatformFlacExtractor()
            }
        }
        return extractors
    }
}
