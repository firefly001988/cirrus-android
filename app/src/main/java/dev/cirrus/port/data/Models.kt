package dev.cirrus.port.data

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

/** Converts NetEase's legacy http:// artwork URLs to HTTPS, which Android permits by default. */
fun String.asHttps(): String = if (startsWith("http://")) "https://" + removePrefix("http://") else this

fun JSONObject.nstr(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

fun JSONObject.objects(key: String): List<JSONObject> {
    val array = optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}

fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

@Immutable
data class ArtistRef(
    val id: Long = 0,
    val name: String = "",
    val avatarUrl: String = "",
    val description: String = "",
)

@Immutable
data class AlbumRef(
    val id: Long = 0,
    val name: String = "",
    val coverUrl: String = "",
    val artist: String = "",
    val artists: List<ArtistRef> = emptyList(),
    val publishTime: Long = 0,
    val trackCount: Int = 0,
    val description: String = "",
    val type: String = "",
    val company: String = "",
    val explicit: Boolean = false,
)

/**
 * `Cirrus.Application.Models.NewReleaseItem`: a single or album released by a subscribed artist.
 * Mirrors `ArtistNewWork.ToBusinessModel` -> `AlbumReference.FromNewRelease`.
 */
@Immutable
data class NewReleaseRef(
    val album: AlbumRef,
    val isSingle: Boolean,
)

const val COPYRIGHT_NOTICE = "因版权限制，暂时无法播放这首歌"

@Immutable
data class Track(
    val id: Long,
    val name: String,
    val artists: List<ArtistRef> = emptyList(),
    val album: AlbumRef? = null,
    val coverUrl: String = "",
    val durationMs: Long = 0,
    val fee: Int = 0,
    val alias: String = "",
    /** `TrackItem.Subtitle`: `TitleTranslations` + `Alias`, joined with "; " and distinct. */
    val subtitle: String = "",
    val explicit: Boolean = false,
    val copyrightUnavailable: Boolean = false,
) {
    val vip: Boolean get() = fee == 1
    val playable: Boolean get() = id > 0 && !copyrightUnavailable
    val artistsText: String get() = artists.joinToString(" / ") { it.name }.ifBlank { "未知表演者" }
    val albumName: String get() = album?.name.orEmpty()
    val cover: String get() = coverUrl.ifBlank { album?.coverUrl.orEmpty() }
}

@Immutable
data class PlaylistRef(
    val id: Long,
    val name: String,
    val coverUrl: String = "",
    val trackCount: Int = 0,
    val playCount: Long = 0,
    val creatorName: String = "",
    val creatorId: Long = 0,
    val creatorAvatar: String = "",
    val description: String = "",
    val subscribed: Boolean = false,
    val updateTime: Long = 0,
    val specialType: Int = 0,
    val sharedCreatorIds: List<Long> = emptyList(),
)

@Immutable
data class PlaylistDetail(val playlist: PlaylistRef, val tracks: List<Track>) {
    // Compute with the loaded data on the repository dispatcher, before the first UI frame.
    val durationMs = tracks.sumOf { it.durationMs }
}

@Immutable
data class AlbumDetail(val album: AlbumRef, val tracks: List<Track>)

@Immutable
data class ArtistDetail(
    val artist: ArtistRef,
    val tracks: List<Track>,
    val albums: List<AlbumRef> = emptyList(),
    val aliases: List<String> = emptyList(),
    val trackCount: Int = 0,
    val albumCount: Int = 0,
    val following: Boolean = false,
    val similar: List<ArtistRef> = emptyList(),
)

@Immutable
data class UserProfile(
    val userId: Long = 0,
    val nickname: String = "",
    val avatarUrl: String = "",
    val signature: String = "",
    val followers: Int = 0,
    val following: Int = 0,
    val level: Int = 0,
    val vipType: Int = 0,
    val backgroundUrl: String = "",
    val playlistCount: Int = 0,
    val listenSongs: Int = 0,
)

@Immutable
data class BannerItem(
    val id: Long = 0,
    val imageUrl: String = "",
    val bigImageUrl: String = "",
    val targetId: Long = 0,
    val targetType: Int = 0,
    val title: String = "",
    val typeTitle: String = "",
    val url: String = "",
) {
    val cover: String get() = bigImageUrl.ifBlank { imageUrl }.asHttps()
}

@Immutable
data class ChartRef(
    val id: Long,
    val name: String,
    val coverUrl: String = "",
    val updateFrequency: String = "",
)

@Immutable
data class HotSearch(val keyword: String, val score: Long = 0)

internal fun parseSearchSuggestions(response: JSONObject): List<String> =
    response.optJSONObject("result")?.objects("allMatch").orEmpty()
        .mapNotNull { (it.opt("keyword") as? String)?.trim() }
        .filter { it.isNotEmpty() && '\n' !in it && '\r' !in it }
        .distinctBy { it.lowercase() }

@Immutable
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String = "",
    val durationMs: Long = 0L,
    /** Word-by-word (yrc/B2B) timing fragments; empty for plain LRC lines. */
    val fragments: List<LyricFragment> = emptyList(),
    val romanization: String = "",
)

enum class LyricMode { Original, Translation, Romanization }

/** The original timed line is always visible. Only offer secondary text present in this track. */
fun lyricModes(lines: List<LyricLine>): List<LyricMode> = buildList {
    add(LyricMode.Original)
    if (lines.any { it.translation.isNotBlank() }) add(LyricMode.Translation)
    if (lines.any { it.romanization.isNotBlank() }) add(LyricMode.Romanization)
}

fun LyricMode.availableIn(modes: List<LyricMode>): LyricMode = when {
    this in modes -> this
    this == LyricMode.Romanization && LyricMode.Translation in modes -> LyricMode.Translation
    else -> LyricMode.Original
}

fun LyricLine.secondaryText(mode: LyricMode): String = when (mode) {
    LyricMode.Original -> ""
    LyricMode.Translation -> translation
    LyricMode.Romanization -> romanization
}

@Immutable
data class LyricFragment(val startMs: Long, val durationMs: Long, val text: String)

@Immutable
data class QrLogin(val key: String, val url: String)

data class QrStatus(val code: Int, val message: String = "", val cookie: String? = null)

fun parseArtist(o: JSONObject?): ArtistRef? {
    if (o == null) return null
    return ArtistRef(
        id = o.optLong("id").let { if (it > 0) it else o.optLong("userId") },
        name = o.nstr("name") ?: o.nstr("nickname") ?: "未知表演者",
        avatarUrl = (o.nstr("picUrl") ?: o.nstr("avatarUrl") ?: o.nstr("img1v1Url") ?: "").asHttps(),
        description = o.nstr("briefDesc") ?: "",
    )
}

fun parseArtists(array: JSONArray?): List<ArtistRef> =
    array.objects().mapNotNull { parseArtist(it) }

fun parseAlbum(o: JSONObject?, fallbackArtist: String = ""): AlbumRef? {
    if (o == null) return null
    val artists = parseArtists(o.optJSONArray("artists")).ifEmpty {
        listOfNotNull(parseArtist(o.optJSONObject("artist")))
    }
    val mark = o.optLong("mark")
    return AlbumRef(
        id = o.optLong("id"),
        name = o.nstr("name") ?: "",
        coverUrl = (o.nstr("picUrl") ?: o.nstr("coverImgUrl") ?: o.nstr("blurPicUrl") ?: "").asHttps(),
        artist = artists.joinToString(" / ") { it.name }.ifBlank {
            o.optJSONObject("artist")?.nstr("name") ?: fallbackArtist
        },
        artists = artists,
        publishTime = o.optLong("publishTime"),
        trackCount = o.optInt("size").takeIf { it > 0 } ?: o.optInt("trackCount"),
        description = o.nstr("description") ?: o.nstr("briefDesc") ?: "",
        type = o.nstr("type") ?: o.nstr("subType") ?: "",
        company = o.nstr("company") ?: "",
        explicit = (mark and 0xFFFFFFL) == 0x102000L || o.optBoolean("explicit", false),
    )
}

/** Playlist/detail responses may carry a second, differently ordered array.
 * Never assign another track's privileges by position when an ID is present. */
internal fun JSONArray?.tracksWithPrivileges(
    privileges: JSONArray? = null,
    fallback: Map<Long, JSONObject> = emptyMap(),
): List<Track> {
    val songs = this ?: return emptyList()
    val byId = privileges.byTrackId()
    return buildList(songs.length()) {
        for (index in 0 until songs.length()) {
            val item = songs.optJSONObject(index) ?: continue
            val id = item.optLong("id")
            val positional = if (privileges?.length() == songs.length()) {
                privileges.optJSONObject(index)?.takeIf { it.optLong("id") == 0L }
            } else null
            parseTrack(item, byId[id] ?: positional ?: fallback[id])?.let(::add)
        }
    }
}

internal fun JSONArray?.byTrackId(): Map<Long, JSONObject> {
    val array = this ?: return emptyMap()
    return buildMap(array.length()) {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optLong("id")
            if (id > 0) put(id, item)
        }
    }
}

fun parseTrack(o: JSONObject, privilege: JSONObject? = null): Track? {
    val id = o.optLong("id").takeIf { it > 0 } ?: return null
    val rights = privilege ?: o.optJSONObject("privilege")
    // Cirrus TrackPermission.st = -200. A zero playback bitrate alone can
    // also mean a membership or album purchase is required.
    val unavailable = rights?.optInt("st") == -200 || o.optInt("st") == -200 ||
        (o.optJSONObject("noCopyrightRcmd") != null && rights?.optBoolean("cs") != true &&
            (rights?.optInt("pl") ?: 0) <= 0)
    val artists = parseArtists(o.optJSONArray("ar") ?: o.optJSONArray("artists"))
    val album = parseAlbum(o.optJSONObject("al") ?: o.optJSONObject("album"), artists.joinToString(" / ") { it.name })
    val aliasArray = o.optJSONArray("alias") ?: o.optJSONArray("alia")
    val translationArray = o.optJSONArray("tns") ?: o.optJSONArray("transNames")
    val duration = o.optLong("dt").takeIf { it > 0 } ?: o.optLong("duration")
    val mark = o.optLong("mark")
    fun strings(array: org.json.JSONArray?): List<String> =
        if (array == null) emptyList()
        else (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() && it != "null" }
    val subtitle = (strings(translationArray) + strings(aliasArray)).distinct().joinToString("; ")
    return Track(
        id = id,
        name = o.nstr("name") ?: "未知歌曲",
        artists = artists,
        album = album,
        coverUrl = (o.nstr("picUrl") ?: album?.coverUrl ?: "").asHttps(),
        durationMs = duration,
        fee = o.optInt("fee", rights?.optInt("fee") ?: 0),
        copyrightUnavailable = unavailable,
        alias = aliasArray?.optString(0).orEmpty().takeUnless { it == "null" } ?: "",
        subtitle = subtitle,
        explicit = (mark and 0xFF0000L) == 0x140000L || o.optBoolean("explicit", false),
    )
}

fun parsePlaylist(o: JSONObject): PlaylistRef {
    val creator = o.optJSONObject("creator")
    return PlaylistRef(
        id = o.optLong("id"),
        name = o.nstr("name") ?: o.nstr("title") ?: "",
        coverUrl = (o.nstr("coverImgUrl") ?: o.nstr("picUrl") ?: o.nstr("coverUrl") ?: "").asHttps(),
        trackCount = o.optInt("trackCount"),
        playCount = o.optLong("playCount").takeIf { it > 0 } ?: o.optLong("playcount"),
        creatorName = creator?.nstr("nickname") ?: o.nstr("copywriter") ?: "",
        creatorId = o.optLong("userId").takeIf { it > 0 } ?: creator?.optLong("userId") ?: 0L,
        creatorAvatar = (creator?.nstr("avatarUrl") ?: "").asHttps(),
        description = o.nstr("description") ?: "",
        subscribed = o.optBoolean("subscribed"),
        updateTime = o.optLong("updateTime").takeIf { it > 0 } ?: o.optLong("trackUpdateTime"),
        specialType = o.optInt("specialType"),
        sharedCreatorIds = o.objects("sharedUsers").mapNotNull { user ->
            user.optLong("userId").takeIf { it > 0 }
        },
    )
}

fun parseUser(o: JSONObject, level: Int? = null, listenSongs: Int? = null): UserProfile = UserProfile(
    userId = o.optLong("userId"),
    nickname = o.nstr("nickname") ?: "网易云用户",
    avatarUrl = (o.nstr("avatarUrl") ?: "").asHttps(),
    signature = o.nstr("signature") ?: "",
    followers = o.optInt("followeds"),
    following = o.optInt("follows"),
    level = level ?: o.optInt("level"),
    vipType = o.optInt("vipType"),
    backgroundUrl = (o.nstr("backgroundUrl") ?: "").asHttps(),
    playlistCount = o.optInt("playlistCount"),
    listenSongs = listenSongs ?: o.optInt("listenSongs"),
)

/** Both public entry points use the same timestamp parser and offset convention. */
fun parseLyrics(original: String?, translation: String? = null): List<LyricLine> =
    parseLyricsWithB2B(original, translation)

fun formatPlayCount(value: Long): String = when {
    value >= 100_000_000 -> "%.1f亿".format(value / 100_000_000.0).replace(".0", "")
    value >= 10_000 -> "%.1f万".format(value / 10_000.0).replace(".0", "")
    else -> value.toString()
}

/**
 * Matches the upstream `TimeSpanConverter` (`m\:ss`): no leading zero on minutes, two-digit seconds.
 */
fun formatDuration(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format((sec / 60) % 60, sec % 60)
}

fun formatTotalDuration(ms: Long): String {
    val mins = ms / 60_000
    return if (mins >= 60) "${mins / 60}小时${mins % 60}分钟" else "${mins}分钟"
}
