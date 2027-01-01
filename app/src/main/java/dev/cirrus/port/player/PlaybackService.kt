package dev.cirrus.port.player

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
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
    private val output = OutputProgress()
    private var recovery: PlaybackRecovery? = null
    private val audio get() = (application as CirrusApplication).playbackAudio
    private val resume get() = (application as CirrusApplication).playbackResume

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
        val resolving = DataSource.Factory {
            val stream = PlaybackStream(api::resolveAudioBlocking, SystemClock::elapsedRealtime)
            ResolvingDataSource(base.createDataSource()) { spec ->
                if (spec.uri.scheme != "cirrus") return@ResolvingDataSource spec
                val id = spec.uri.lastPathSegment?.toLongOrNull() ?: throw IOException("无效的曲目")
                val audio = stream.open(id, spec.position)
                formatPublisher.resolved(id, audio.info)
                spec.withUri(audio.url.toUri())
            }
        }

        val renderers = PlaybackRenderers(this, audio, output)
        val extractors = PlaybackExtractors()
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving, extractors))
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
        recovery = PlaybackRecovery(player, renderers, output, extractors) {
            audio.restarts.tryEmit(Unit)
        }.also { it.attach() }

        mediaSession = MediaSession.Builder(this, player).build().also(formatPublisher::attach)
        resume.attach(player)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        resume.checkpoint()
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        recovery?.release()
        recovery = null
        resume.detach()
        (application as CirrusApplication).sessionQueue = null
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
