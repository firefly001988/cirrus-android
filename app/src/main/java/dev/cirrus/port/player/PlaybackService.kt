package dev.cirrus.port.player

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.cirrus.port.CirrusApplication
import dev.cirrus.port.data.NeteaseApi
import java.io.IOException

/**
 * Background playback hosted by Media3. Queue items use cirrus://track/<id> URIs which are
 * resolved to short-lived NetEase audio CDN URLs on the ExoPlayer loader thread.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val formatPublisher = StreamInfoPublisher()
    private val audio get() = (application as CirrusApplication).playbackAudio

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences("cirrus_session", Context.MODE_PRIVATE)
        val api = NeteaseApi(prefs)

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(NeteaseApi.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val base = DefaultDataSource.Factory(this, http)
        val resolving = ResolvingDataSource.Factory(base) { dataSpec ->
            if (dataSpec.uri.scheme == "cirrus") {
                val trackId = dataSpec.uri.lastPathSegment?.toLongOrNull()
                    ?: throw IOException("无效的曲目")
                val stream = api.resolveAudioBlocking(trackId)
                formatPublisher.resolved(trackId, stream?.info)
                if (stream == null) throw IOException("无法获取播放地址，可能需要登录或受版权限制")
                dataSpec.withUri(stream.url.toUri())
            } else {
                dataSpec
            }
        }

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .build()
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true
        )
        player.setHandleAudioBecomingNoisy(true)
        player.setWakeMode(C.WAKE_MODE_LOCAL)
        audio.attach(player)

        mediaSession = MediaSession.Builder(this, player).build().also(formatPublisher::attach)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        audio.detach()
        formatPublisher.release()
        mediaSession?.let { session ->
            session.player.release()
            session.release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
