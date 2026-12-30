package dev.cirrus.port

import dev.cirrus.port.data.PlaylistRef

/** A playlist shown in quick access is not automatically a valid target for "添加到歌单". */
internal data class PlaylistLibrary(
    val all: List<PlaylistRef> = emptyList(),
    val liked: PlaylistRef? = null,
    val created: List<PlaylistRef> = emptyList(),
    val collected: List<PlaylistRef> = emptyList(),
    val editable: List<PlaylistRef> = emptyList(),
) {
    // UserDetailSession also puts annual charts in the separate music preferences section.
    val preferences get() = all.filter { it == liked || (it.specialType == 20 && it in created) }
    val profileCreated get() = created.filterNot { it.specialType == 20 }
}

internal fun groupPlaylists(owner: Long, playlists: List<PlaylistRef>): PlaylistLibrary {
    val unique = playlists.filter { it.id > 0 }.distinctBy { it.id }
    val own = unique.filter { it.creatorId == owner && owner > 0 }
    val liked = findLikedPlaylist(own) ?: unique.firstOrNull {
        it.specialType == 5 && it.creatorId == 0L && !it.subscribed
    }
    val (created, collected) = unique.filterNot { it == liked }.partition { p ->
        owner > 0 && (p.creatorId == owner || (p.specialType == 300 && owner in p.sharedCreatorIds))
    }
    return PlaylistLibrary(
        all = unique, liked = liked, created = created, collected = collected,
        editable = created.filter { it.creatorId == owner && it.specialType == 0 },
    )
}

/** Offset counts received rows, including overlap. Stop if the service repeats a page. */
internal suspend fun collectPlaylistPages(
    fetch: suspend (offset: Int) -> Pair<List<PlaylistRef>, Boolean>,
    publish: (List<PlaylistRef>) -> Unit = {},
): List<PlaylistRef> {
    val unique = linkedMapOf<Long, PlaylistRef>()
    var offset = 0
    while (true) {
        val (page, more) = fetch(offset)
        val count = unique.size
        for (item in page) if (item.id > 0) unique.putIfAbsent(item.id, item)
        if (count == unique.size) break
        publish(unique.values.toList())
        if (!more) break
        offset += page.size
    }
    return unique.values.toList()
}
