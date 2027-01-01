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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.cirrus.port.CirrusApplication
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.data.COPYRIGHT_NOTICE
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

    /** Playlists may display several occurrences of a song. Resolve the tapped
     * row by ID before the player removes duplicate queue entries. */
    fun queueStart(tracks: List<Track>, startIndex: Int): Pair<List<Track>, Int> {
        if (tracks.isEmpty()) return emptyList<Track>() to 0
        val selected = tracks[startIndex.coerceIn(tracks.indices)]
        val unique = tracks.asSequence().filter { it.playable }.distinctBy { it.id }.toList()
        // Play-all can start on a restricted row. A direct row tap is
        // handled by the UI, so only bulk actions fall back to the first.
        val target = if (selected.playable) unique.indexOfFirst { it.id == selected.id } else 0
        return unique to target.coerceAtLeast(0)
    }
}

/**
 * UI-facing playback state backed by a MediaController connected to PlaybackService.
 * All state mutations happen on the main thread through Media3 callbacks.
 */
class PlaybackManager(context: Context) {
    private val appContext = context.applicationContext as CirrusApplication
    private var controller: MediaController? = null
    private var connecting = false
    private var released = false
    private var pendingQueue: SessionQueue? = null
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
            if (controller === this@PlaybackManager.controller) sessionFormat = extras
        }

        override fun onDisconnected(controller: MediaController) {
            if (controller !== this@PlaybackManager.controller) return
            sessionFormat = Bundle.EMPTY
            connected = false
            isPlaying = false
            buffering = false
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
    var source by mutableStateOf<PlaybackSource?>(null)
        private set

    var onMessage: ((String) -> Unit)? = null
    var onTrackChanged: ((Long) -> Unit)? = null

    private val listener = object : Player.Listener {
        private var playlistChanged = false

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            // Preparing the next track updates the timeline too. Only a playlist
            // edit warrants inspecting all its items when the events are delivered.
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) playlistChanged = true
        }

        override fun onEvents(player: Player, events: Player.Events) {
            val c = controller ?: return
            val checkQueue = playlistChanged
            playlistChanged = false
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                )
            ) syncSession(c, checkQueue)
        }

        override fun onPlayerError(error: PlaybackException) {
            buffering = false
            isPlaying = false
            sessionFormat = Bundle.EMPTY
            onMessage?.invoke(error.message ?: "播放失败，请稍后重试")
        }
    }

    /** Reattaching a screen must never replace, seek, play or pause the live session. */
    private fun syncSession(c: MediaController, checkQueue: Boolean = false) {
        val id = c.currentMediaItem?.mediaId?.toLongOrNull()
        val index = c.currentMediaItemIndex.coerceAtLeast(0)
        val changed = id != currentTrackId
        if (c.mediaItemCount == 0) {
            if (currentTrackId != null) queue.clear()
            source = null
            appContext.sessionQueue = null
        } else if (queue.size != c.mediaItemCount || queue.getOrNull(index)?.id != id ||
            (checkQueue && !queue.matchesPlaylist(c))
        ) {
            val restored = c.readQueue(appContext.sessionQueue)
            appContext.sessionQueue = restored
            queue.clear()
            queue.addAll(restored.tracks)
            source = restored.source
        }
        currentIndex = index
        currentTrackId = id
        mode = when {
            c.shuffleModeEnabled -> PlayMode.Shuffle
            c.repeatMode == Player.REPEAT_MODE_ONE -> PlayMode.RepeatOne
            c.repeatMode == Player.REPEAT_MODE_ALL -> PlayMode.RepeatAll
            else -> PlayMode.Sequential
        }
        isPlaying = c.isPlaying
        buffering = c.playbackState == Player.STATE_BUFFERING
        positionMs = c.currentPosition.coerceAtLeast(0)
        durationMs = c.duration.takeIf { it > 0 } ?: queue.getOrNull(index)?.durationMs ?: 0
        if (changed && id != null) onTrackChanged?.invoke(id)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun connect() {
        if (released || connecting) return
        controller?.takeIf { it.isConnected }?.let {
            syncSession(it)
            return
        }
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).setListener(sessionListener).buildAsync()
        connecting = true
        future.addListener({
            connecting = false
            val c = try {
                future.get()
            } catch (e: Exception) {
                onMessage?.invoke(e.message ?: "无法连接播放服务")
                return@addListener
            }
            if (released) {
                c.release()
                return@addListener
            }
            controller = c
            sessionFormat = c.sessionExtras
            c.addListener(listener)
            val pending = pendingQueue
            pendingQueue = null
            if (pending != null) startInternal(pending, pendingIndex)
            else syncSession(c, checkQueue = true)
            connected = true
        }, ContextCompat.getMainExecutor(appContext))
    }

    /** Disconnect the UI and its metadata listener. The playback service owns the player. */
    fun release() {
        released = true
        connected = false
        pendingQueue = null
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        sessionFormat = Bundle.EMPTY
        onTrackChanged = null
        onMessage = null
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0, source: PlaybackSource? = null) {
        val (unique, start) = PlaybackNavigation.queueStart(tracks, startIndex)
        if (unique.isEmpty()) {
            onMessage?.invoke(
                if (tracks.any { it.copyrightUnavailable }) COPYRIGHT_NOTICE else "没有可播放的歌曲"
            )
            return
        }
        val next = SessionQueue(unique, source)
        if (controller == null) {
            pendingQueue = next
            pendingIndex = start
            connect()
            return
        }
        startInternal(next, start)
    }

    private fun startInternal(next: SessionQueue, startIndex: Int) {
        val c = controller ?: return
        val list = next.tracks
        val start = startIndex.coerceIn(list.indices)
        source = next.source
        appContext.sessionQueue = next
        queue.clear()
        queue.addAll(list)
        currentIndex = start
        sessionFormat = Bundle.EMPTY
        positionMs = 0
        durationMs = list[start].durationMs
        c.setMediaItems(list.map { it.toMediaItem() }, start, 0)
        c.playPrepared()
    }

    private fun MediaController.playPrepared() {
        if (playbackState == Player.STATE_IDLE) prepare()
        play()
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        if (c.isPlaying) {
            c.pause()
        } else {
            c.playPrepared()
        }
    }

    fun next() {
        val c = controller ?: return
        val target = PlaybackNavigation.nextIndex(c.currentMediaItemIndex, c.mediaItemCount)
        if (target != null) {
            c.seekTo(target, 0)
            if (directSwitch && !isPlaying) c.playPrepared()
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
        if (directSwitch && !isPlaying) c.playPrepared()
    }

    fun playAt(index: Int) {
        val c = controller ?: return
        if (index !in queue.indices) return
        if (queue[index].copyrightUnavailable) {
            onMessage?.invoke(COPYRIGHT_NOTICE)
            return
        }
        c.seekTo(index, 0)
        c.playPrepared()
    }

    fun seekTo(position: Long) {
        val c = controller ?: return
        val target = position.coerceAtLeast(0)
        // A restored, unprepared timeline supports indexed seeks before the
        // stream has advertised that the current item is seekable.
        if (c.playbackState == Player.STATE_IDLE && c.mediaItemCount > 0) {
            c.seekTo(c.currentMediaItemIndex, target)
        } else c.seekTo(target)
        positionMs = target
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
        if (!track.playable || queue.isEmpty() || queue.any { it.id == track.id }) return false
        val insertAt = (c.currentMediaItemIndex + 1).coerceIn(0, queue.size)
        queue.add(insertAt, track)
        appContext.sessionQueue = SessionQueue(queue.toList(), source)
        c.addMediaItem(insertAt, track.toMediaItem())
        return true
    }

    fun addLast(track: Track): Boolean {
        val c = controller ?: return false
        if (!track.playable || queue.isEmpty() || queue.any { it.id == track.id }) return false
        queue.add(track)
        appContext.sessionQueue = SessionQueue(queue.toList(), source)
        c.addMediaItem(track.toMediaItem())
        return true
    }

    fun tick() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        if (c.currentMediaItemIndex != currentIndex || queue.size != c.mediaItemCount) {
            syncSession(c)
            return
        }
        val actual = appContext.playbackAudio.playingPosition(currentTrackId)
        positionMs = (actual ?: c.currentPosition.coerceAtLeast(0)).let { pos ->
            if (durationMs > 0) pos.coerceAtMost(durationMs) else pos
        }
        val reported = c.duration
        if (reported > 0) durationMs = reported
        val playing = c.isPlaying
        if (playing != isPlaying) isPlaying = playing
    }
}
