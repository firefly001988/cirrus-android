package dev.cirrus.port.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.cirrus.port.data.Track

enum class PlayMode { Sequential, RepeatAll, RepeatOne, Shuffle }

/**
 * Pure track-navigation decision. The upstream "restart current track when position > 3 s"
 * branch is deliberately absent: previous always targets the previous queue entry (or nothing),
 * and never seeks the current track back to zero.
 */
internal object PlaybackNavigation {
    fun previousIndex(currentIndex: Int): Int? = (currentIndex - 1).takeIf { it >= 0 }

    fun nextIndex(currentIndex: Int, itemCount: Int): Int? =
        (currentIndex + 1).takeIf { it in 0 until itemCount }
}

/**
 * UI-facing playback state backed by a MediaController connected to PlaybackService.
 * All state mutations happen on the main thread through Media3 callbacks.
 */
class PlaybackManager(context: Context) {
    private val appContext = context.applicationContext
    private var controller: MediaController? = null
    private var released = false
    private var pendingTracks: List<Track>? = null
    private var pendingIndex: Int = 0

    var connected by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var currentTrackId by mutableStateOf<Long?>(null)
        private set
    private var sessionFormat by mutableStateOf(Bundle.EMPTY)
    fun streamLabelFor(id: Long): String = if (id == currentTrackId) sessionFormat.streamLabel(id) else ""

    private val sessionListener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            sessionFormat = extras
        }

        override fun onDisconnected(controller: MediaController) {
            sessionFormat = Bundle.EMPTY
            connected = false
            this@PlaybackManager.controller = null
        }
    }

    var currentIndex by mutableIntStateOf(0)
        private set
    var durationMs by mutableLongStateOf(0)
        private set
    var positionMs by mutableLongStateOf(0)
        private set
    var mode by mutableStateOf(PlayMode.Sequential)
        private set
    /** Upstream `IPlaybackService.IsDirectSwitchEnabled` (Playback/IsDirectSwitchEnabled). */
    var directSwitch by mutableStateOf(true)

    val queue = mutableStateListOf<Track>()

    var onMessage: ((String) -> Unit)? = null
    var onTrackChanged: ((Long) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
            if (playing) buffering = false
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            buffering = playbackState == Player.STATE_BUFFERING
            isPlaying = controller?.isPlaying == true
            if (playbackState == Player.STATE_READY) updateDuration()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val index = controller?.currentMediaItemIndex ?: 0
            if (index in queue.indices) currentIndex = index
            val id = mediaItem?.mediaId?.toLongOrNull()
            currentTrackId = id
            if (id != null) {
                positionMs = 0
                durationMs = queue.getOrNull(index)?.durationMs ?: 0
                onTrackChanged?.invoke(id)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            buffering = false
            isPlaying = false
            sessionFormat = Bundle.EMPTY
            onMessage?.invoke(error.message ?: "播放失败，请稍后重试")
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun connect() {
        if (released || connected || controller != null) return
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).setListener(sessionListener).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                if (released) {
                    c.release()
                    return@addListener
                }
                controller = c
                sessionFormat = c.sessionExtras
                c.addListener(listener)
                connected = true
                isPlaying = c.isPlaying
                buffering = c.playbackState == Player.STATE_BUFFERING
                currentTrackId = c.currentMediaItem?.mediaId?.toLongOrNull()
                currentIndex = c.currentMediaItemIndex.coerceAtLeast(0)
                applyMode(c)
                pendingTracks?.let { tracks ->
                    pendingTracks = null
                    startInternal(tracks, pendingIndex)
                }
            } catch (e: Exception) {
                onMessage?.invoke(e.message ?: "无法连接播放服务")
            }
        }, ContextCompat.getMainExecutor(appContext))
    }

    /** Disconnect the UI and its metadata listener. The playback service owns the player. */
    fun release() {
        released = true
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        sessionFormat = Bundle.EMPTY
        onTrackChanged = null
        onMessage = null
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val c = controller
        if (c == null) {
            pendingTracks = tracks.toList()
            pendingIndex = startIndex.coerceIn(tracks.indices)
            connect()
            return
        }
        startInternal(tracks, startIndex)
    }

    private fun startInternal(tracks: List<Track>, startIndex: Int) {
        val c = controller ?: return
        val list = tracks.distinctBy { it.id }
        if (list.isEmpty()) return
        val start = startIndex.coerceIn(list.indices)
        queue.clear()
        queue.addAll(list)
        currentIndex = start
        sessionFormat = Bundle.EMPTY
        currentTrackId = list[start].id
        positionMs = 0
        durationMs = list[start].durationMs
        c.setMediaItems(list.map(::mediaItem), start, 0)
        c.prepare()
        c.play()
    }

    private fun mediaItem(track: Track): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.name)
            .setArtist(track.artistsText)
            .setAlbumTitle(track.albumName)
            .apply {
                if (track.cover.isNotBlank()) setArtworkUri(track.cover.toUri())
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri("cirrus://track/${track.id}")
            .setMediaMetadata(metadata)
            .build()
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun next() {
        val c = controller ?: return
        val target = PlaybackNavigation.nextIndex(c.currentMediaItemIndex, c.mediaItemCount)
        if (target != null) {
            c.seekTo(target, 0)
            if (directSwitch && !isPlaying) c.play()
        } else {
            onMessage?.invoke("已经是最后一首")
        }
    }

    /**
     * Always jumps to the previous queue entry; no "restart current track" branch exists,
     * regardless of playback position. At the first track it only shows a toast.
     */
    fun previous() {
        val c = controller ?: return
        val target = PlaybackNavigation.previousIndex(c.currentMediaItemIndex)
        if (target == null) {
            onMessage?.invoke("已经是第一首")
            return
        }
        // Media3's seekToPreviousMediaItem() rewinds to zero when currentPosition > 3 s;
        // addressing the previous index directly always skips to the previous track.
        c.seekTo(target, 0)
        if (directSwitch && !isPlaying) c.play()
    }

    fun playAt(index: Int) {
        val c = controller ?: return
        if (index !in queue.indices) return
        c.seekTo(index, 0)
        c.play()
    }

    fun seekTo(position: Long) {
        val c = controller ?: return
        c.seekTo(position.coerceAtLeast(0))
        positionMs = position.coerceAtLeast(0)
    }

    fun cycleMode() {
        mode = when (mode) {
            PlayMode.Sequential -> PlayMode.RepeatAll
            PlayMode.RepeatAll -> PlayMode.RepeatOne
            PlayMode.RepeatOne -> PlayMode.Shuffle
            PlayMode.Shuffle -> PlayMode.Sequential
        }
        applyMode(controller)
    }

    private fun applyMode(c: MediaController?) {
        if (c == null) return
        when (mode) {
            PlayMode.Sequential -> {
                c.shuffleModeEnabled = false
                c.repeatMode = Player.REPEAT_MODE_OFF
            }
            PlayMode.RepeatAll -> {
                c.shuffleModeEnabled = false
                c.repeatMode = Player.REPEAT_MODE_ALL
            }
            PlayMode.RepeatOne -> {
                c.shuffleModeEnabled = false
                c.repeatMode = Player.REPEAT_MODE_ONE
            }
            PlayMode.Shuffle -> {
                c.shuffleModeEnabled = true
                c.repeatMode = Player.REPEAT_MODE_ALL
            }
        }
    }

    fun addNext(track: Track): Boolean {
        val c = controller ?: return false
        if (queue.any { it.id == track.id } || queue.isEmpty()) return false
        val insertAt = (c.currentMediaItemIndex + 1).coerceIn(0, queue.size)
        c.addMediaItem(insertAt, mediaItem(track))
        queue.add(insertAt, track)
        return true
    }

    fun addLast(track: Track): Boolean {
        val c = controller ?: return false
        if (queue.any { it.id == track.id } || queue.isEmpty()) return false
        c.addMediaItem(mediaItem(track))
        queue.add(track)
        return true
    }

    fun tick() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        positionMs = c.currentPosition.coerceAtLeast(0).let { pos ->
            if (durationMs > 0) pos.coerceAtMost(durationMs) else pos
        }
        val reported = c.duration
        if (reported > 0) durationMs = reported
        val playing = c.isPlaying
        if (playing != isPlaying) isPlaying = playing
        val index = c.currentMediaItemIndex
        if (index >= 0 && index != currentIndex) currentIndex = index
    }

    private fun updateDuration() {
        val c = controller ?: return
        val reported = c.duration
        if (reported > 0) durationMs = reported
        else durationMs = queue.getOrNull(currentIndex)?.durationMs ?: durationMs
    }
}
