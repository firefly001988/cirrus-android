package dev.cirrus.port.data

import android.content.SharedPreferences
import dev.cirrus.port.collectPlaylistPages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

class ApiException(message: String, val code: Int? = null) : IOException(message)

/** Outcome of adding tracks to a playlist (upstream `ManipulateTracksResult`). */
enum class AddTracksResult { Added, AlreadyInPlaylist, Rejected }

/**
 * NetEase Cloud Music client. The endpoint shapes, encryption and cookie handling are ported
 * directly from Cirrus' shared .NET networking layer (Apache-2.0).
 */
class NeteaseApi(private val prefs: SharedPreferences) {
    companion object {
        const val COOKIE_KEY = "cookies_json"
        const val DEVICE_KEY = "device_id"
        const val QUALITY_KEY = "audio_quality"
        const val ANONYMOUS_TOKEN = "bf8bfeabb1aa84f9c8c3906c04a04fb864322804c83f5d607e91a04eae463c9436bd1a17ec353cf780b396507a3f7464e8a60f4bbc019437993166e004087dd32d1490298caf655c2353e58daa0bc13cc7d5c198250968580b12c1b8817e3f5c807e650dd04abd3fb8130b7ae43fcc5b"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/113.0.0.0 Safari/537.36 Edg/113.0.1774.57"
        private const val MUSIC_HOST = "https://music.163.com"
        private const val INTERFACE_HOST = "https://interface.music.163.com"
        private const val INTERFACE3_HOST = "https://interface3.music.163.com"
        private const val INTERFACE_PC_HOST = "https://interfacepc.music.163.com"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val loggedIn: Boolean get() = !readCookies()["MUSIC_U"].isNullOrBlank()

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun readCookies(): LinkedHashMap<String, String> {
        val result = linkedMapOf<String, String>()
        val stored = prefs.getString(COOKIE_KEY, null).orEmpty()
        if (stored.isNotBlank()) {
            try {
                val obj = JSONObject(stored)
                for (key in obj.keys()) result[key] = obj.optString(key)
            } catch (_: Exception) {
            }
        }
        return result
    }

    private fun writeCookies(cookies: Map<String, String>) {
        prefs.edit().putString(COOKIE_KEY, JSONObject(cookies as Map<*, *>).toString()).apply()
    }

    private fun deviceId(): String {
        val existing = prefs.getString(DEVICE_KEY, null)
        if (!existing.isNullOrBlank()) return existing
        val created = dev.cirrus.port.data.NeteaseCrypto.uuidToken()
        prefs.edit().putString(DEVICE_KEY, created).apply()
        return created
    }

    private fun mergeSetCookies(jar: MutableMap<String, String>, headers: List<String>) {
        for (header in headers) {
            val pair = header.substringBefore(';')
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val name = pair.substring(0, eq).trim()
            val value = pair.substring(eq + 1).trim()
            val expired = header.contains("Max-Age=0", ignoreCase = true) ||
                header.contains("Expires=Thu, 01 Jan 1970", ignoreCase = true)
            if (value.isEmpty() || expired) jar.remove(name) else jar[name] = value
        }
    }

    private fun parseCookieString(text: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        for (part in text.split(';')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            result[part.substring(0, eq).trim()] = part.substring(eq + 1).trim()
        }
        return result
    }

    private fun cookieHeader(values: Map<String, String>, encode: Boolean): String {
        fun enc(raw: String): String = if (!encode) raw else
            URLEncoder.encode(raw, "UTF-8").replace("+", "%20")
        return values.entries.joinToString("; ") { "${it.key}=${enc(it.value)}" }
    }

    private fun friendly(code: Int, raw: String): String = when {
        raw.isNotBlank() -> raw
        code == 301 -> "请先登录网易云音乐账号"
        code == 400 -> "请求参数有误"
        code == 403 || code == 405 -> "当前地区或账号无权访问该内容"
        code == 404 -> "接口暂不可用"
        else -> "请求失败（$code）"
    }

    private fun ensureSuccess(json: JSONObject, allowCodes: Set<Int> = setOf(200)) {
        val code = json.optInt("code", -1)
        if (code !in allowCodes) {
            throw ApiException(friendly(code, json.nstr("message") ?: json.nstr("msg") ?: ""), code)
        }
    }

    private fun weapiCall(path: String, body: JSONObject, fixCookies: Map<String, String> = emptyMap()): Call {
        val jar = readCookies()
        jar.putAll(fixCookies)
        jar["__remember_me"] = "true"
        if (jar["MUSIC_U"].isNullOrBlank() && jar["MUSIC_A"].isNullOrBlank()) {
            jar["MUSIC_A"] = ANONYMOUS_TOKEN
        }
        body.put("csrf_token", jar["__csrf"].orEmpty())
        val (params, encSecKey) = NeteaseCrypto.weapi(body.toString())
        val form = FormBody.Builder().add("params", params).add("encSecKey", encSecKey).build()
        val request = Request.Builder()
            .url("$MUSIC_HOST/weapi/$path")
            .post(form)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "$MUSIC_HOST/")
            .header("Cookie", cookieHeader(jar, encode = false))
            .build()
        return client.newCall(request)
    }

    private fun weapiSync(path: String, body: JSONObject, fixCookies: Map<String, String> = emptyMap()): JSONObject {
        weapiCall(path, body, fixCookies).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException("网络请求失败（${response.code}）", response.code)
            val fresh = readCookies()
            mergeSetCookies(fresh, response.headers("Set-Cookie"))
            writeCookies(fresh)
            val json = try {
                JSONObject(text)
            } catch (_: Exception) {
                throw ApiException("服务器返回了无法解析的数据")
            }
            ensureSuccess(json)
            return json
        }
    }

    private fun eapiSync(
        host: String,
        uri: String,
        body: JSONObject,
        headerOverrides: Map<String, String> = emptyMap(),
        allowCodes: Set<Int> = setOf(200),
    ): JSONObject {
        val jar = readCookies()
        val effective = jar + headerOverrides
        val header = JSONObject()
        header.put("osver", effective["osver"] ?: "13")
        header.put("deviceId", deviceId())
        header.put("appver", effective["appver"] ?: "8.10.05")
        header.put("versioncode", effective["versioncode"] ?: "140")
        header.put("mobilename", effective["mobilename"] ?: "Pixel")
        header.put("buildver", effective["buildver"] ?: (System.currentTimeMillis() / 1000).toString())
        header.put("resolution", effective["resolution"] ?: "1080x2340")
        header.put("__csrf", effective["__csrf"].orEmpty())
        header.put("os", effective["os"] ?: "android")
        header.put("channel", effective["channel"] ?: "xiaomi")
        header.put("requestId", "${System.currentTimeMillis()}_${(0..9999).random().toString().padStart(4, '0')}")
        val musicU = jar["MUSIC_U"]
        if (!musicU.isNullOrBlank()) {
            header.put("MUSIC_U", musicU)
        } else {
            header.put("MUSIC_A", ANONYMOUS_TOKEN)
        }
        body.put("header", header)
        val params = NeteaseCrypto.eapi(uri, body.toString())
        val form = FormBody.Builder().add("params", params).build()
        val endpoint = "$host/eapi/${uri.removePrefix("/api/")}"
        val cookieValues = linkedMapOf<String, String>()
        for (key in header.keys()) cookieValues[key] = header.optString(key)
        val request = Request.Builder()
            .url(endpoint)
            .post(form)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "$MUSIC_HOST/")
            .header("Cookie", cookieHeader(cookieValues, encode = true))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException("网络请求失败（${response.code}）", response.code)
            val fresh = readCookies()
            mergeSetCookies(fresh, response.headers("Set-Cookie"))
            writeCookies(fresh)
            val json = try {
                JSONObject(text)
            } catch (_: Exception) {
                throw ApiException("服务器返回了无法解析的数据")
            }
            val bodyCookie = json.nstr("cookie")
            if (!bodyCookie.isNullOrBlank()) {
                val merged = readCookies()
                merged.putAll(parseCookieString(bodyCookie))
                writeCookies(merged)
            }
            ensureSuccess(json, allowCodes)
            return json
        }
    }

    private fun audioUrlSync(trackId: Long, quality: String): ResolvedAudio? {
        val body = JSONObject()
            .put("ids", "[$trackId]")
            .put("level", quality)
            .put("encodeType", "flac")
        val json = eapiSync(
            INTERFACE_HOST, "/api/song/enhance/player/url/v1", body,
            headerOverrides = androidHeaderOverrides()
        )
        val data = json.optJSONObject("data")
        val first = json.optJSONArray("data")?.optJSONObject(0) ?: data
        val entry = first ?: return null
        val url = entry.nstr("url")?.takeIf { it.isNotBlank() } ?: return null
        return ResolvedAudio(
            url.asHttps(),
            StreamInfo(
                level = entry.nstr("level").orEmpty(),
                codec = entry.nstr("encodeType") ?: entry.nstr("type").orEmpty(),
                bitsPerSecond = entry.optInt("br"),
            ),
            lifetimeSeconds = entry.optLong("expi"),
            fileId = entry.nstr("md5"),
            sizeBytes = entry.optLong("size"),
        )
    }

    /** Used by the ExoPlayer resolving data source on its loader thread. */
    internal fun resolveAudioBlocking(trackId: Long, resumeLevel: String? = null): ResolvedAudio? {
        if (!resumeLevel.isNullOrBlank()) return audioUrlSync(trackId, resumeLevel)
        val requested = prefs.getString(QUALITY_KEY, "exhigh") ?: "exhigh"
        val candidates = listOf(requested, "exhigh", "standard").distinct()
        for (quality in candidates) {
            try {
                audioUrlSync(trackId, quality)?.let { return it }
            } catch (_: Exception) {
            }
        }
        return null
    }

    suspend fun getBanners(): List<BannerItem> = io {
        val json = weapiSync("v2/banner/get", JSONObject().put("clientType", "pc"))
        json.optJSONArray("banners").objects().mapIndexedNotNull { index, item ->
            val cover = item.nstr("imageUrl") ?: item.nstr("bigImageUrl") ?: return@mapIndexedNotNull null
            BannerItem(
                id = index.toLong(),
                imageUrl = cover.asHttps(),
                bigImageUrl = item.nstr("bigImageUrl").orEmpty().asHttps(),
                targetId = item.optLong("targetId"),
                targetType = item.optInt("targetType"),
                title = item.nstr("typeTitle") ?: item.nstr("title") ?: "",
                typeTitle = item.nstr("typeTitle") ?: "",
                url = item.nstr("url") ?: "",
            )
        }
    }

    suspend fun getTopPlaylists(limit: Int = 12): List<PlaylistRef> = io {
        val json = weapiSync(
            "playlist/highquality/list",
            JSONObject().put("cat", "全部").put("limit", limit).put("lasttime", 0).put("total", true)
        )
        json.optJSONArray("playlists").objects().map { parsePlaylist(it) }
    }

    suspend fun getNewTracks(): List<Track> = io {
        val json = weapiSync("v1/discovery/new/songs", JSONObject().put("areaId", 0).put("total", true))
        json.optJSONArray("data").tracksWithPrivileges(json.optJSONArray("privileges"))
    }

    suspend fun getNewAlbums(): List<AlbumRef> = io {
        val json = weapiSync("discovery/newAlbum", JSONObject())
        json.optJSONArray("albums").objects().mapNotNull { parseAlbum(it) }
    }

    suspend fun getCharts(): List<ChartRef> = io {
        val json = weapiSync("toplist", JSONObject())
        json.optJSONArray("list").objects().mapNotNull { item ->
            val id = item.optLong("id")
            if (id <= 0) null else ChartRef(
                id = id,
                name = item.nstr("name") ?: "",
                coverUrl = (item.nstr("coverImgUrl") ?: "").asHttps(),
                updateFrequency = item.nstr("updateFrequency") ?: "",
            )
        }
    }

    suspend fun getTopArtists(limit: Int = 15): List<ArtistRef> = io {
        val json = weapiSync("artist/top", JSONObject().put("limit", limit).put("offset", 0).put("total", true))
        json.optJSONArray("artists").objects().mapNotNull { parseArtist(it) }
    }

    suspend fun getHotSearch(): List<HotSearch> = io {
        val json = weapiSync("hotsearchlist/get", JSONObject())
        json.optJSONArray("data").objects().mapNotNull { item ->
            val word = item.nstr("searchWord") ?: return@mapNotNull null
            HotSearch(word, item.optLong("score"))
        }
    }

    /** SearchSession.SuggestKeywordsAsync. Superseded prefixes should not
     * keep sockets busy or change the user's session cookies. */
    suspend fun getSearchSuggestions(input: String): List<String> = withContext(Dispatchers.IO) {
        val keyword = input.trim()
        if (keyword.isEmpty()) return@withContext emptyList()
        val call = weapiCall("search/suggest/keyword", JSONObject().put("s", keyword))
        call.timeout().timeout(4, TimeUnit.SECONDS)
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching {
                        response.use {
                            if (!it.isSuccessful) throw ApiException("搜索建议暂不可用", it.code)
                            val json = JSONObject(it.body?.string().orEmpty())
                            ensureSuccess(json)
                            parseSearchSuggestions(json)
                        }
                    })
                }
            })
        }
    }

    suspend fun search(keyword: String, type: Int, offset: Int = 0, limit: Int = 30): JSONObject = io {
        weapiSync(
            "cloudsearch/pc",
            JSONObject().put("s", keyword).put("type", type).put("limit", limit)
                .put("offset", offset).put("total", true)
        )
    }

    /** The upstream app uses the legacy general-search endpoint for its combined result view. */
    suspend fun searchGeneral(keyword: String, limit: Int = 20): JSONObject = io {
        weapiSync(
            "search/get",
            JSONObject().put("s", keyword).put("type", 1018).put("limit", limit)
                .put("offset", 0).put("total", true)
        )
    }

    suspend fun getPlaylistDetail(id: Long): PlaylistDetail = io {
        val json = weapiSync("v6/playlist/detail", JSONObject().put("id", id).put("n", 100_000).put("s", 8))
        val obj = json.optJSONObject("playlist") ?: throw ApiException("歌单不存在或已无法访问")
        val playlist = parsePlaylist(obj)
        val privileges = json.optJSONArray("privileges") ?: obj.optJSONArray("privileges")
        var tracks = obj.optJSONArray("tracks").tracksWithPrivileges(privileges)
        // v6/playlist/detail only inlines the first 10 tracks for user-created playlists.
        // Resolve the remaining entries from playlist.trackIds through the batch song-detail API.
        val orderedIds = obj.optJSONArray("trackIds")?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.optLong("id")?.takeIf { it > 0 }
            }
        }.orEmpty()
        if (orderedIds.size > tracks.size) {
            val known = tracks.associateBy { it.id }.toMutableMap()
            val missing = orderedIds.filterNot { known.containsKey(it) }
            val rights = privileges.byTrackId()
            for (chunk in missing.chunked(500)) {
                val c = JSONArray()
                for (trackId in chunk) c.put(JSONObject().put("id", trackId))
                try {
                    val detail = weapiSync("v3/song/detail", JSONObject().put("c", c.toString()))
                    detail.optJSONArray("songs").tracksWithPrivileges(detail.optJSONArray("privileges"), rights)
                        .forEach { known[it.id] = it }
                } catch (_: Exception) {
                    // Keep the first page's tracks when the batch-detail endpoint is unavailable.
                }
            }
            val reordered = orderedIds.mapNotNull { known[it] }
            if (reordered.isNotEmpty()) tracks = reordered
        }
        PlaylistDetail(playlist, tracks)
    }

    suspend fun getAlbumDetail(id: Long): AlbumDetail = io {
        val json = weapiSync("v1/album/$id", JSONObject())
        val obj = json.optJSONObject("album") ?: throw ApiException("专辑不存在或已无法访问")
        val album = parseAlbum(obj) ?: throw ApiException("专辑不存在或已无法访问")
        val songs = json.optJSONArray("songs").tracksWithPrivileges(json.optJSONArray("privileges"))
        AlbumDetail(album, songs)
    }

    suspend fun getArtistDetail(id: Long): ArtistDetail = io {
        val json = weapiSync("v1/artist/$id", JSONObject())
        val meta = json.optJSONObject("artist") ?: throw ApiException("表演者不存在或已无法访问")
        val artist = parseArtist(meta) ?: throw ApiException("表演者不存在或已无法访问")
        val aliases = buildList {
            meta.nstr("trans")?.let { add(it) }
            for (field in listOf("transNames", "alias")) {
                val values = meta.optJSONArray(field) ?: continue
                for (i in 0 until values.length()) if (!values.isNull(i)) add(values.optString(i))
            }
        }
        ArtistDetail(
            artist = artist.copy(avatarUrl = meta.nstr("img1v1Url")?.asHttps() ?: artist.avatarUrl),
            tracks = json.optJSONArray("hotSongs").tracksWithPrivileges(json.optJSONArray("privileges")),
            aliases = aliases,
            trackCount = meta.optInt("musicSize"),
            albumCount = meta.optInt("albumSize"),
            following = meta.optBoolean("followed"),
        )
    }

    suspend fun getArtistAlbums(id: Long, offset: Int): Pair<List<AlbumRef>, Boolean> = io {
        val page = weapiSync(
            "artist/albums/$id",
            JSONObject().put("limit", 30).put("offset", offset).put("total", true),
        )
        page.objects("hotAlbums").mapNotNull { parseAlbum(it) } to page.optBoolean("more")
    }

    suspend fun getSimilarArtists(id: Long): List<ArtistRef> = io {
        val json = weapiSync("discovery/simiArtist", JSONObject().put("artistid", id))
        parseArtists(json.optJSONArray("artists")).filter { it.id > 0 && it.id != id }.distinctBy { it.id }
    }

    suspend fun setArtistFollowed(id: Long, follow: Boolean): Boolean = io {
        weapiSync(
            if (follow) "artist/sub" else "artist/unsub",
            JSONObject().put("artistId", id).put("artistIds", "[$id]"),
        ).optInt("code") == 200
    }

    suspend fun getCurrentUser(): UserProfile? = io {
        val json = weapiSync("nuser/account/get", JSONObject())
        val profile = json.optJSONObject("profile") ?: return@io null
        parseUser(profile)
    }

    suspend fun getUserDetail(uid: Long): UserProfile? = io {
        val json = weapiSync("v1/user/detail/$uid", JSONObject())
        val profile = json.optJSONObject("profile") ?: return@io null
        // Upstream UserDetailsApiResponse: [JsonPropertyName("level")] int at root.
        val level = json.optInt("level", json.optJSONObject("level")?.optInt("level") ?: 0)
        parseUser(profile, level, json.optInt("listenSongs"))
    }

    /** Cirrus.Network/Api/User/PlaybackRecord.cs. The service reports
     * private records with code -200, handled separately from an empty list. */
    suspend fun getUserPlaybackRecords(uid: Long, period: ListeningPeriod): List<UserPlaybackRecord> = io {
        val result = weapiSync("v1/play/record", listeningRecordRequest(uid, period))
        parseUserPlaybackRecords(result, period)
    }

    suspend fun getUserPlaylists(
        uid: Long,
        onPage: (List<PlaylistRef>) -> Unit = {},
    ): List<PlaylistRef> = collectPlaylistPages(
        fetch = { offset ->
            io {
                val limit = 100
                val json = weapiSync(
                    "user/playlist",
                    JSONObject().put("uid", uid).put("limit", limit).put("offset", offset),
                )
                val page = json.objects("playlist").map(::parsePlaylist)
                page to json.optBoolean("more", page.size == limit)
            }
        },
        publish = onPage,
    )

    suspend fun getLikedIds(uid: Long): Set<Long> = io {
        val json = weapiSync("song/like/get", JSONObject().put("uid", uid))
        val ids = json.optJSONArray("ids") ?: JSONArray()
        (0 until ids.length()).map { ids.optLong(it) }.filter { it > 0 }.toSet()
    }

    suspend fun setTrackLiked(trackId: Long, liked: Boolean): Boolean = io {
        weapiSync(
            "radio/like",
            JSONObject().put("alg", "itembased").put("trackId", trackId)
                .put("like", liked).put("time", "3"),
            fixCookies = mapOf("os" to "pc", "appver" to "2.9.7")
        )
        true
    }

    /**
     * Adds tracks to one of the signed-in user's own playlists (upstream `Playlist.ManipulateTracksApi`:
     * `/weapi/playlist/manipulate/tracks`, `trackIds` as a JSON array string). Mirrors upstream's
     * retry of status 512 with the ID list duplicated.
     */
    suspend fun addTracksToPlaylist(playlistId: Long, trackIds: List<Long>): AddTracksResult = io {
        if (trackIds.isEmpty()) return@io AddTracksResult.Rejected
        fun request(ids: List<Long>): JSONObject = weapiSync(
            "playlist/manipulate/tracks",
            JSONObject()
                .put("op", "add")
                .put("pid", playlistId)
                .put("trackIds", JSONArray(ids).toString())
                .put("imme", "true")
        )
        try {
            try {
                request(trackIds)
                AddTracksResult.Added
            } catch (e: ApiException) {
                if (e.code == 512) {
                    request(trackIds + trackIds)
                    AddTracksResult.Added
                } else if (e.code == 502) {
                    AddTracksResult.AlreadyInPlaylist
                } else {
                    AddTracksResult.Rejected
                }
            }
        } catch (_: Exception) {
            AddTracksResult.Rejected
        }
    }

    /** Creates a normal playlist for the signed-in user (upstream `Playlist.CreateApi`). */
    suspend fun createPlaylist(name: String, isPrivate: Boolean = false): PlaylistRef? = io {
        val json = weapiSync(
            "playlist/create",
            JSONObject()
                .put("name", name)
                .put("privacy", if (isPrivate) 10 else 0)
                .put("type", "NORMAL")
        )
        val id = json.optLong("id").takeIf { it > 0 }
            ?: json.optJSONObject("playlist")?.optLong("id")
            ?: 0L
        if (id <= 0L) null else PlaylistRef(id = id, name = name, specialType = 0)
    }

    suspend fun setPlaylistSubscribed(id: Long, subscribe: Boolean): Boolean = io {
        weapiSync(
            if (subscribe) "playlist/subscribe" else "playlist/unsubscribe",
            JSONObject().put("id", id)
        )
        true
    }

    suspend fun setAlbumSubscribed(id: Long, subscribe: Boolean): Boolean = io {
        weapiSync(
            if (subscribe) "album/sub" else "album/unsub",
            JSONObject().put("id", id)
        )
        true
    }

    suspend fun getSubscribedAlbums(): List<AlbumRef> = io {
        val json = weapiSync("album/sublist", JSONObject().put("limit", 60).put("offset", 0).put("total", true))
        // Upstream SubscribedAlbumsApiResponse: [JsonPropertyName("data")] Albums
        val array = json.optJSONArray("data") ?: json.optJSONArray("albums")
        array.objects().mapNotNull { parseAlbum(it) }
    }

    suspend fun getSubscribedArtists(): List<ArtistRef> = io {
        val json = weapiSync("artist/sublist", JSONObject().put("limit", 60).put("offset", 0).put("total", true))
        // Upstream SubscribedArtistsApiResponse: [JsonPropertyName("data")] Artists
        val array = json.optJSONArray("data") ?: json.optJSONArray("artists")
        array.objects().mapNotNull { parseArtist(it) }
    }

    suspend fun getDailySongs(): List<Track> = io {
        val json = weapiSync(
            "v3/discovery/recommend/songs",
            JSONObject(),
            fixCookies = mapOf("os" to "ios")
        )
        val daily = json.optJSONObject("data")
        daily?.optJSONArray("dailySongs").tracksWithPrivileges(daily?.optJSONArray("privileges") ?: json.optJSONArray("privileges"))
    }

    suspend fun getDailyPlaylists(): List<PlaylistRef> = io {
        val json = weapiSync("v1/discovery/recommend/resource", JSONObject())
        json.optJSONArray("recommend").objects().map { parsePlaylist(it) }
    }

    suspend fun getPersonalizedNewMusic(): List<Track> = io {
        val json = weapiSync(
            "personalized/newsong",
            JSONObject().put("type", "recommend").put("limit", 20).put("areaId", 0)
        )
        json.optJSONArray("result").objects().mapNotNull { item ->
            parseTrack(item.optJSONObject("song") ?: item, item.optJSONObject("privilege"))
        }
    }

    /**
     * `Cirrus.Network.Api.Account.GetSubscribedArtistsNewWorksAsync(limit=30)`:
     * POST /api/sub/artist/new/works/song/list with limit + startTimestamp, then
     * `ArtistNewWork.ToBusinessModel` and `ForYouSession.DeduplicateReleases`.
     */
    suspend fun getSubscribedArtistsNewWorks(limit: Int = 30): List<NewReleaseRef> = io {
        val json = weapiSync(
            "sub/artist/new/works/song/list",
            JSONObject().put("limit", limit).put("startTimestamp", System.currentTimeMillis())
        )
        val works = json.optJSONObject("data")?.optJSONArray("newWorks") ?: JSONArray()
        val parsed = works.objects().mapNotNull { work ->
            val isSingle = work.optString("blockType") == "song"
            val header = work.optJSONObject("blockTitle")
            val tracks = work.optJSONArray("songLists").objects()
            val firstTrack = tracks.firstOrNull()
            val trackAlbum = firstTrack?.optJSONObject("al") ?: firstTrack?.optJSONObject("album")
            val albumId = work.optLong("albumId").takeIf { it > 0 }
                ?: trackAlbum?.optLong("id")
                ?: 0L
            if (albumId <= 0) return@mapNotNull null
            val title = (if (isSingle) trackAlbum?.nstr("name") else null)
                ?: header?.nstr("resourceName")
                ?: trackAlbum?.nstr("name")
                ?: "未知专辑"
            val cover = (if (isSingle) null else header?.nstr("resourcePicUrl"))
                ?: trackAlbum?.nstr("picUrl")
                ?: header?.nstr("resourcePicUrl")
                ?: ""
            val artistName = header?.nstr("artistName") ?: firstTrack?.optString("artistName").orEmpty()
            val artistId = header?.optLong("artistId") ?: 0L
            val album = AlbumRef(
                id = albumId,
                name = title,
                coverUrl = cover.asHttps(),
                artist = artistName,
                artists = if (artistId > 0) listOf(ArtistRef(id = artistId, name = artistName)) else emptyList(),
                publishTime = work.optLong("publishTime"),
                trackCount = work.optInt("albumSongCount").takeIf { it > 0 } ?: tracks.size,
                explicit = tracks.any { it.optBoolean("explicit", false) || (it.optLong("mark") and 0xFF0000L) == 0x140000L },
            )
            NewReleaseRef(album, isSingle)
        }
        // ForYouSession.DeduplicateReleases: latest first, unique album id and (artist id, title).
        val seenAlbums = mutableSetOf<Long>()
        val seenTitles = mutableSetOf<Pair<Long, String>>()
        parsed.sortedByDescending { it.album.publishTime }.filter { release ->
            val artistId = release.album.artists.firstOrNull()?.id ?: 0L
            val title = release.album.name.trim().lowercase()
            seenAlbums.add(release.album.id) && seenTitles.add(artistId to title)
        }
    }

    suspend fun getCloudTracks(): List<Track> = io {
        val json = weapiSync("v1/cloud/get", JSONObject().put("limit", 100).put("offset", 0))
        json.optJSONArray("data").objects().mapNotNull { item ->
            val simple = item.optJSONObject("simpleSong")
            parseTrack(simple ?: item) ?: run {
                val id = item.optLong("songId")
                if (id <= 0) null else Track(
                    id = id,
                    name = item.nstr("songName") ?: "未知歌曲",
                    artists = listOf(ArtistRef(name = item.nstr("artist") ?: "未知表演者")),
                    album = AlbumRef(name = item.nstr("album") ?: ""),
                    durationMs = 0,
                )
            }
        }
    }

    suspend fun getLyrics(trackId: Long, durationMs: Long = 0L): List<LyricLine> =
        getLyricVersions(trackId, durationMs).lines

    internal suspend fun getLyricVersions(trackId: Long, durationMs: Long): LoadedLyrics = io {
        val response = eapiSync(
            INTERFACE3_HOST, "/api/song/lyric/v1", lyricRequest(trackId),
            headerOverrides = androidHeaderOverrides(),
        )
        parseLyricVersions(response, durationMs)
    }

    suspend fun createQrLogin(): QrLogin = io {
        val json = eapiSync(
            INTERFACE_PC_HOST,
            "/api/login/qrcode/unikey",
            JSONObject().put("type", 3),
            headerOverrides = qrHeaderOverrides(),
        )
        val key = json.nstr("unikey") ?: json.optJSONObject("data")?.nstr("unikey")
            ?: throw ApiException("无法获取登录二维码")
        QrLogin(key, "$MUSIC_HOST/login?codekey=$key")
    }

    suspend fun checkQrLogin(key: String): QrStatus = io {
        val json = eapiSync(
            INTERFACE_PC_HOST,
            "/api/login/qrcode/client/login",
            JSONObject().put("key", key).put("type", 3),
            headerOverrides = qrHeaderOverrides(),
            allowCodes = setOf(200, 800, 801, 802, 803),
        )
        QrStatus(
            code = json.optInt("code"),
            message = json.nstr("message") ?: json.nstr("msg") ?: "",
            cookie = json.nstr("cookie"),
        )
    }

    private fun qrHeaderOverrides(): Map<String, String> = mapOf(
        "os" to "pc",
        "appver" to "3.1.17.204416",
        "osver" to "Microsoft-Windows-10-Professional-build-19045-64bit",
        "channel" to "netease",
    )

    private fun androidHeaderOverrides(): Map<String, String> = mapOf(
        "os" to "android",
        "appver" to "8.10.05",
        "osver" to "13",
        "versioncode" to "140",
        "channel" to "xiaomi",
    )

    suspend fun logout() {
        io {
            try {
                weapiSync("logout", JSONObject())
            } catch (_: Exception) {
            }
            writeCookies(emptyMap())
        }
    }
}
