package dev.cirrus.port.player

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track

/** Artist/album IDs and source links are local to Cirrus and need not be sent
 * to notification controllers. The player remains authoritative when active. */
internal data class SessionQueue(val tracks: List<Track>, val source: PlaybackSource?)

internal fun Track.toMediaItem(): MediaItem {
    val metadata = MediaMetadata.Builder()
        .setTitle(name)
        .setArtist(artistsText)
        .setAlbumTitle(albumName)
        .apply { if (cover.isNotBlank()) setArtworkUri(cover.toUri()) }
        .build()
    return MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri("cirrus://track/$id")
        .setMediaMetadata(metadata)
        .build()
}

internal fun List<Track>.matchesPlaylist(player: Player): Boolean =
    size == player.mediaItemCount && indices.all { this[it].id == player.getMediaItemAt(it).mediaId.toLongOrNull() }

/** Preserve one entry per media item, including items added by another controller. */
internal fun Player.readQueue(saved: SessionQueue?): SessionQueue {
    if (saved != null && saved.tracks.matchesPlaylist(this)) return saved
    val known = saved?.tracks?.associateBy { it.id }.orEmpty()
    val tracks = List(mediaItemCount) { index ->
        val item = getMediaItemAt(index)
        val id = item.mediaId.toLongOrNull() ?: 0L
        known[id] ?: item.toTrack(id)
    }
    return SessionQueue(tracks, null)
}

private fun MediaItem.toTrack(id: Long): Track {
    val cover = mediaMetadata.artworkUri?.toString().orEmpty()
    val artist = mediaMetadata.artist?.toString().orEmpty()
    val album = mediaMetadata.albumTitle?.toString().orEmpty()
    return Track(
        id = id,
        name = mediaMetadata.title?.toString() ?: mediaMetadata.displayTitle?.toString().orEmpty(),
        artists = if (artist.isBlank()) emptyList() else listOf(ArtistRef(name = artist)),
        album = album.takeIf { it.isNotBlank() }?.let { AlbumRef(name = it, coverUrl = cover) },
        coverUrl = cover,
    )
}
