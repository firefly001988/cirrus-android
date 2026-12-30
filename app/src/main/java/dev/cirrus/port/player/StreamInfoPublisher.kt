package dev.cirrus.port.player

import android.os.Bundle
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import dev.cirrus.port.data.StreamInfo

private const val EXTRA_TRACK = "dev.cirrus.format.track"
private const val EXTRA_LABEL = "dev.cirrus.format.label"

internal fun Bundle.streamLabel(trackId: Long?): String =
    if (trackId != null && trackId > 0 && getLong(EXTRA_TRACK) == trackId) getString(EXTRA_LABEL).orEmpty() else ""

/** The resolver can be loading the next item. Publish only the active item's public format
 * metadata to the controller, never its URL, and refresh when Media3 reports the selected track. */
@UnstableApi
internal class StreamInfoPublisher : Player.Listener {
    private val resolved = linkedMapOf<Long, StreamInfo>()
    private var session: MediaSession? = null
    private val main = Handler(android.os.Looper.getMainLooper())
    private var published: Pair<Long, String>? = null

    fun attach(value: MediaSession) {
        session = value
        value.player.addListener(this)
    }

    fun release() {
        session?.player?.removeListener(this)
        session = null
        main.removeCallbacksAndMessages(null)
        resolved.clear()
    }

    fun resolved(trackId: Long, info: StreamInfo?) {
        main.post {
            val active = session ?: return@post
            if (info == null) resolved.remove(trackId) else resolved[trackId] = info
            while (resolved.size > 8) resolved.remove(resolved.keys.first())
            if (active.player.currentMediaItem?.mediaId == trackId.toString()) publish(active)
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TRACKS_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAYER_ERROR,
            )
        ) session?.let { publish(it) }
    }

    private fun publish(active: MediaSession) {
        val player = active.player
        val id = player.currentMediaItem?.mediaId?.toLongOrNull() ?: 0L
        if (id == 0L) resolved.clear()
        val selected = player.currentTracks.selectedAudioFormat()
        val label = if (id == 0L || player.playbackState == Player.STATE_IDLE || player.playerError != null) "" else {
            (resolved[id] ?: StreamInfo()).display(selected?.sampleMimeType, selected?.averageBitrate ?: 0)
        }
        val next = id to label
        if (published == next) return
        published = next
        active.setSessionExtras(Bundle().apply {
            putLong(EXTRA_TRACK, id)
            putString(EXTRA_LABEL, label)
        })
    }
}

@UnstableApi
private fun Tracks.selectedAudioFormat(): androidx.media3.common.Format? {
    for (group in groups) {
        if (group.type != C.TRACK_TYPE_AUDIO) continue
        for (index in 0 until group.length) {
            if (group.isTrackSelected(index)) return group.getTrackFormat(index)
        }
    }
    return null
}
