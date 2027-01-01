package dev.cirrus.port

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import dev.cirrus.port.player.PlaybackAudio
import dev.cirrus.port.player.PlaybackResume
import dev.cirrus.port.player.SessionQueue

/** One loader for avatars, cards and both player surfaces. Decoders inspect the
 * data, since CDN image links often have neither a file suffix nor a GIF MIME type. */
class CirrusApplication : Application(), ImageLoaderFactory {
    internal val playbackAudio by lazy { PlaybackAudio(this) }
    internal val playbackResume by lazy { PlaybackResume(this) }
    // The service can outlive the activity. Keep only the rich, in-process track
    // metadata here. Media3 still owns the playlist order, playhead and transport.
    internal var sessionQueue: SessionQueue? = null

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory())
            else add(GifDecoder.Factory())
        }
        .build()
}
