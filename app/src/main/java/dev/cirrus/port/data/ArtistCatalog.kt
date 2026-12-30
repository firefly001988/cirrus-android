package dev.cirrus.port.data

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** ArtistDetailViewModel.FormatAliasSubtitle and FormatStats. Counts refer to the full catalogue. */
internal fun ArtistDetail.headerSubtitle(): String {
    val aliases = aliases.map { it.trim() }
        .filter { it.isNotBlank() && !it.equals(artist.name, ignoreCase = true) }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .joinToString(" · ")
    val counts = buildList {
        if (trackCount > 0) add("$trackCount 首歌曲")
        if (albumCount > 0) add("$albumCount 张专辑")
    }.joinToString(" · ")
    return listOf(aliases, counts).filter { it.isNotBlank() }.joinToString("  |  ")
}

internal enum class ArtistAlbumGroup(val title: String) {
    Albums("专辑"), Singles("EP / 单曲"), Live("现场专辑"),
}

internal val AlbumRef.artistGroup: ArtistAlbumGroup
    get() = when (type.trim().lowercase(Locale.ROOT).replace(" ", "")) {
        "ep", "single", "ep/single", "单曲" -> ArtistAlbumGroup.Singles
        "现场版", "现场专辑", "live" -> ArtistAlbumGroup.Live
        else -> ArtistAlbumGroup.Albums
    }

internal fun AlbumRef.releaseYear(): String =
    if (publishTime > 0) Instant.ofEpochMilli(publishTime).atZone(ZoneId.systemDefault()).year.toString() else ""

/** Preserve the service's release order. A repeated page must not keep the request loop alive. */
internal suspend fun loadAlbumPages(
    fetch: suspend (offset: Int) -> Pair<List<AlbumRef>, Boolean>,
    publish: (List<AlbumRef>) -> Unit,
) {
    val catalogue = linkedMapOf<Long, AlbumRef>()
    var offset = 0
    while (true) {
        val (page, more) = fetch(offset)
        val previous = catalogue.size
        for (album in page) if (album.id > 0) catalogue.putIfAbsent(album.id, album)
        if (catalogue.size == previous) return
        publish(catalogue.values.toList())
        if (!more) return
        offset += page.size
    }
}
