package dev.cirrus.port.player

import android.util.AtomicFile
import androidx.core.util.tryWrite
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.ListeningPeriod
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

internal data class SavedPlayback(val queue: SessionQueue, val index: Int, val positionMs: Long)

/**
 * App-private, local-only playback metadata. The queue is streamed one track
 * per line so a long playlist never needs to fit in a single preferences entry.
 * The service serializes all access on its background worker.
 */
internal class PlaybackStore(directory: File) {
    private val playlist = AtomicFile(File(directory, "playback-queue.jsonl"))
    private val cursor = AtomicFile(File(directory, "playback-position.json"))
    private var written: SessionQueue? = null

    fun clear() {
        written = null
        cursor.delete()
        playlist.delete()
    }

    fun save(state: SavedPlayback) {
        val current = state.queue.tracks[state.index]
        val mark = JSONObject().put("index", state.index).put("track", current.id)
            .put("position", state.positionMs.coerceAtLeast(0L))
        if (written === state.queue && playlist.baseFile.exists()) {
            cursor.tryWrite { it.write(mark.toString().toByteArray()) }
            return
        }

        // Include the initial cursor with the new queue. An interrupted queue
        // replacement must not use a cursor belonging to a different playlist.
        cursor.delete()
        mark.put("version", 1).put("count", state.queue.tracks.size)
        state.queue.source?.let { source ->
            mark.put("source", JSONObject().put("kind", source.kind.name).put("id", source.id)
                .put("title", source.title).put("art", source.artworkUrl).put("period", source.period.name))
        }
        playlist.tryWrite { stream ->
            val writer = stream.bufferedWriter()
            writer.appendLine(mark.toString())
            for (track in state.queue.tracks) writer.appendLine(track.toStoredJson().toString())
            writer.flush()
        }
        written = state.queue
    }

    fun read(): SavedPlayback? {
        // On older Android versions openRead also recovers an interrupted
        // replacement when only the backup file is present.
        val input = try {
            playlist.openRead()
        } catch (_: FileNotFoundException) {
            return null
        }
        return input.bufferedReader().use { reader ->
            val header = JSONObject(reader.readLine() ?: return null)
            if (header.optInt("version") != 1) return null
            val tracks = reader.lineSequence().map { JSONObject(it).toStoredTrack() }.toList()
            if (tracks.isEmpty() || tracks.size != header.getInt("count")) return null
            val source = header.optJSONObject("source")?.let {
                PlaybackSource(
                    kind = SourceKind.valueOf(it.getString("kind")), id = it.getLong("id"),
                    title = it.getString("title"), artworkUrl = it.getString("art"),
                    period = ListeningPeriod.valueOf(it.getString("period")),
                )
            }
            val extra = runCatching { JSONObject(cursor.readFully().decodeToString()) }.getOrNull()
            val mark = extra?.takeIf { tracks.getOrNull(it.optInt("index", -1))?.id == it.optLong("track") } ?: header
            val index = mark.getInt("index")
            val selected = tracks.getOrNull(index) ?: return null
            if (selected.id != mark.getLong("track")) return null
            val position = mark.optLong("position").coerceAtLeast(0L)
            val queue = SessionQueue(tracks, source)
            written = queue
            SavedPlayback(queue, index, if (selected.durationMs > 0) minOf(position, selected.durationMs) else position)
        }
    }

    private fun Track.toStoredJson() = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("artists", JSONArray().apply {
            artists.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("art", it.avatarUrl)) }
        })
        album?.let { put("album", JSONObject().put("id", it.id).put("name", it.name).put("art", it.coverUrl)) }
        put("art", coverUrl)
        put("duration", durationMs)
        put("fee", fee)
        put("alias", alias)
        put("subtitle", subtitle)
        put("explicit", explicit)
        if (copyrightUnavailable) put("unavailable", true)
    }

    private fun JSONObject.toStoredTrack() = Track(
        id = getLong("id").also { require(it > 0) },
        name = getString("name"),
        artists = objects("artists").map { ArtistRef(it.getLong("id"), it.getString("name"), it.optString("art")) },
        album = optJSONObject("album")?.let { AlbumRef(it.getLong("id"), it.getString("name"), it.optString("art")) },
        coverUrl = optString("art"),
        durationMs = optLong("duration").coerceAtLeast(0),
        fee = optInt("fee"), alias = optString("alias"), subtitle = optString("subtitle"),
        explicit = optBoolean("explicit"), copyrightUnavailable = optBoolean("unavailable"),
    )
}
