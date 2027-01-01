package dev.cirrus.port.player

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import dev.cirrus.port.CirrusApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The service owns the playhead even while no screen is attached. Read Media3
 * only on its main looper and serialize file work across service restarts. */
internal class PlaybackResume(
    private val app: CirrusApplication,
    private val prefs: SharedPreferences = app.getSharedPreferences("cirrus_session", Context.MODE_PRIVATE),
    private val store: PlaybackStore = PlaybackStore(app.noBackupFilesDir),
) : Player.Listener {
    var enabled by mutableStateOf(prefs.getBoolean("remember_playback_queue", false))
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(1)
    private var player: Player? = null
    private var restoring: Job? = null
    private var periodic: Job? = null
    private var queue: SessionQueue? = null

    fun setRememberQueue(value: Boolean) {
        if (enabled == value) return
        enabled = value
        prefs.edit().putBoolean("remember_playback_queue", value).apply()
        if (value) {
            checkpoint()
            updateTicker()
        } else {
            restoring?.cancel()
            periodic?.cancel()
            queue = null
            scope.launch(io) { store.clear() }
        }
    }

    fun attach(value: Player) {
        player = value
        value.addListener(this)
        if (!enabled) return
        if (value.mediaItemCount != 0) {
            checkpoint()
            updateTicker()
            return
        }
        restoring = scope.launch {
            val (state, items) = withContext(io) {
                try {
                    store.read()?.let { it to it.queue.tracks.map { track -> track.toMediaItem() } }
                } catch (e: Exception) {
                    Log.w("PlaybackResume", "Could not read the saved queue", e)
                    store.clear()
                    null
                }
            } ?: return@launch
            // The UI sets sessionQueue before its setMediaItems command crosses
            // the controller boundary. Never overwrite that pending selection.
            if (!enabled || player !== value || value.mediaItemCount != 0 || app.sessionQueue != null) return@launch
            restoring = null
            app.sessionQueue = state.queue
            // Set the timeline and position, leaving ExoPlayer idle until Play.
            value.pause()
            value.setMediaItems(items, state.index, state.positionMs)
        }
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (!enabled || reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return
        // A new selection or explicit clear always wins over a pending disk read.
        restoring?.cancel()
        queue = null
        if (timeline.isEmpty) scope.launch(io) { store.clear() }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (!enabled || player !== this.player) return
        if (events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_TIMELINE_CHANGED,
            )
        ) checkpoint()
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) updateTicker()
    }

    private fun updateTicker() {
        periodic?.cancel()
        if (enabled && player?.isPlaying == true) periodic = scope.launch {
            while (isActive) {
                delay(5_000)
                checkpoint()
            }
        }
    }

    fun checkpoint() {
        if (!enabled) return
        val active = player ?: return
        val index = active.currentMediaItemIndex
        if (index !in 0 until active.mediaItemCount) return
        val snapshot = queue ?: active.readQueue(app.sessionQueue).also { queue = it }
        if (snapshot.tracks.getOrNull(index)?.id?.toString() != active.currentMediaItem?.mediaId) return
        val state = SavedPlayback(snapshot, index, active.currentPosition.coerceAtLeast(0))
        scope.launch(io) {
            try {
                store.save(state)
            } catch (e: Exception) {
                Log.w("PlaybackResume", "Could not save playback position", e)
            }
        }
    }

    fun detach() {
        checkpoint()
        player?.removeListener(this)
        restoring?.cancel()
        periodic?.cancel()
        player = null
        queue = null
    }
}
