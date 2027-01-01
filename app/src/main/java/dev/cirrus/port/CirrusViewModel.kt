package dev.cirrus.port

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import dev.cirrus.port.data.AddTracksResult
import dev.cirrus.port.data.AmllCache
import dev.cirrus.port.data.AmllMirror
import dev.cirrus.port.data.AmllRepository
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.ListeningPeriod
import dev.cirrus.port.data.LoadedLyrics
import dev.cirrus.port.data.LyricLine
import dev.cirrus.port.data.LyricLoader
import dev.cirrus.port.data.LyricMode
import dev.cirrus.port.data.LyricSource
import dev.cirrus.port.data.LyricStyle
import dev.cirrus.port.data.NeteaseApi
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.UserProfile
import dev.cirrus.port.player.PlaybackManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppTab(val label: String) {
    Search("搜索"), ForYou("个性推荐"), Browse("发现"), Library("我的收藏"), CloudDrive("音乐云盘")
}

enum class ThemeMode { System, Light, Dark }

internal const val DEFAULT_PLAYBACK_FRAME_RATE = 30
internal val playbackFrameRates = listOf(0, 24, 30, 60, 90, 120)
// Reuse the original key so an explicit "follow screen" (0) also survives upgrades.
private const val PLAYBACK_RATE_KEY = "background_frame_rate"

/** Mirrors upstream `PlaybackControlViewMode`: Cover = single column, Lyrics / Queue = two columns. */
enum class PlayerViewMode { Cover, Lyrics, Queue }

/** Upstream `PlaybackSourceKind`, limited to the sources this port can produce. */
enum class SourceKind { Playlist, Album, Artist, DailyMix, BrowseNew, CloudDrive, Search, Chart, UserChart }

internal fun listeningChartTitle(nickname: String): String =
    nickname.trim().takeIf { it.isNotEmpty() }?.let { "${it}的听歌排行" } ?: "听歌排行"

/**
 * Where the current playback queue came from. Drives the queue pane's source card and the
 * player's "前往来源（…）" menu item (upstream `PlaybackSourceHelper`).
 */
@Immutable
data class PlaybackSource(
    val kind: SourceKind,
    val id: Long = 0L,
    val title: String = "",
    val artworkUrl: String = "",
    val period: ListeningPeriod = ListeningPeriod.Week,
) {
    val eyebrow: String
        get() = when (kind) {
            SourceKind.Playlist -> "播放自歌单"
            SourceKind.Album -> "播放自专辑"
            SourceKind.Artist -> "播放自歌手"
            SourceKind.Search -> "播放自搜索"
            SourceKind.Chart, SourceKind.UserChart -> "播放自榜单"
            else -> "播放自"
        }

    val displayTitle: String
        get() = when (kind) {
            SourceKind.Playlist -> title.ifBlank { "歌单" }
            SourceKind.Album -> title.ifBlank { "专辑" }
            SourceKind.Artist -> title.ifBlank { "歌手" }
            SourceKind.DailyMix -> "每日推荐"
            SourceKind.BrowseNew -> title.ifBlank { "新歌速递" }
            SourceKind.Chart -> title.ifBlank { "榜单" }
            SourceKind.UserChart -> listeningChartTitle(title)
            SourceKind.CloudDrive -> "音乐云盘"
            SourceKind.Search -> title.ifBlank { "搜索" }
        }

    val canNavigate: Boolean
        get() = when (kind) {
            SourceKind.Playlist, SourceKind.Album, SourceKind.Artist, SourceKind.Chart, SourceKind.UserChart -> id > 0L
            SourceKind.DailyMix, SourceKind.BrowseNew, SourceKind.CloudDrive -> true
            SourceKind.Search -> title.isNotBlank()
        }

    val menuText: String get() = "前往来源（$displayTitle）"
}

/** Upstream `QuickAccessViewModel.FavList`: the signed-in user's specialType=5 liked playlist. */
internal fun findLikedPlaylist(playlists: List<PlaylistRef>): PlaylistRef? =
    playlists.firstOrNull { it.specialType == 5 }
        ?: playlists.firstOrNull { it.name == "我喜欢的音乐" }

/** A pending track context menu: the track, the "…" button bounds (window coordinates), and the variant. */
@Immutable
data class TrackMenuRequest(
    val track: Track,
    val anchor: Rect,
    /** Playback bar / player menus have no play actions and include "前往来源". */
    val fromPlayer: Boolean,
)

sealed interface Route {
    data class SearchResults(val keyword: String) : Route
    data class Playlist(val id: Long, val initial: PlaylistRef? = null) : Route
    data class Album(val id: Long, val initial: AlbumRef? = null) : Route
    data class Artist(val id: Long, val initial: ArtistRef? = null) : Route
    data class User(val id: Long) : Route
    data class Chart(val id: Long, val title: String) : Route
    data class UserChart(
        val userId: Long,
        val nickname: String,
        val avatarUrl: String = "",
        val initialPeriod: ListeningPeriod = ListeningPeriod.Week,
    ) : Route {
        // A tab change stays within this back-stack entry. Keeping it outside
        // the constructor also keeps the page animation key stable.
        var period by mutableStateOf(initialPeriod)
            internal set
    }
    data object Settings : Route
}

/** A queue/source link can refer to the same detail already beneath the player.
 * Compare by destination, not by the optional cached metadata in the link. */
internal fun Route.sameDestination(other: Route?): Boolean = when (this) {
    is Route.Playlist -> other is Route.Playlist && other.id == id
    is Route.Artist -> other is Route.Artist && other.id == id
    is Route.Album -> other is Route.Album && other.id == id
    is Route.Chart -> other is Route.Chart && other.id == id
    is Route.UserChart -> other is Route.UserChart && other.userId == userId
    is Route.SearchResults -> other is Route.SearchResults && other.keyword.trim() == keyword.trim()
    is Route.User, Route.Settings -> this == other
}

data class QualityOption(val value: String, val label: String, val description: String)

/** Translated from `Strings/zh-Hans/Resources.resw` and `Audio.cs` (upstream AudioQuality enum). */
val qualityOptions = listOf(
    QualityOption("standard", "标准（128 kbps）", "128 kbps"),
    QualityOption("exhigh", "高质量（320 kbps）", "320 kbps"),
    QualityOption("lossless", "无损（最高48 kHz / 16 bit）", "FLAC"),
    QualityOption("hires", "高解析度无损（最高192 kHz / 24 bit）", "Hi-Res"),
    QualityOption("jyeffect", "空间音频（96 kHz / 24 bit）", "Spatial"),
)

class CirrusViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = app.getSharedPreferences("cirrus_session", Context.MODE_PRIVATE)
    val api = NeteaseApi(prefs)
    val playback = PlaybackManager(app)
    internal val audio = (app as CirrusApplication).playbackAudio
    internal val playbackResume = (app as CirrusApplication).playbackResume

    var isLoggedIn by mutableStateOf(api.loggedIn)
        private set
    var profile by mutableStateOf<UserProfile?>(null)
        private set
    var likedIds by mutableStateOf<Set<Long>>(emptySet())
        private set

    var currentTab by mutableStateOf(AppTab.Browse)
    val backStack = mutableStateListOf<Route>()

    var showPlayer by mutableStateOf(false)
    var showLogin by mutableStateOf(false)
    var accountMenuOpen by mutableStateOf(false)
    var trackMenu by mutableStateOf<TrackMenuRequest?>(null)
        private set
    var showLogoutConfirm by mutableStateOf(false)

    /** Current Isolation ambient field; drives background-derived acrylic flyouts in the player. */
    var playerAmbientColors by mutableStateOf<List<Color>>(emptyList())
        private set

    fun updatePlayerAmbient(colors: List<Color>) {
        if (colors.size == playerAmbientColors.size && colors == playerAmbientColors) return
        playerAmbientColors = colors
    }

    /** Where the current queue was started from (shown in the queue pane and the player's "…" menu). */
    val playbackSource: PlaybackSource? get() = playback.source

    internal var playlistLibrary by mutableStateOf(PlaylistLibrary())
        private set
    internal var playlistRevision by mutableIntStateOf(0)
        private set
    internal var playlistsLoading by mutableStateOf(false)
        private set
    internal var playlistLoadError by mutableStateOf(false)
        private set
    val editablePlaylists get() = playlistLibrary.editable
    val likedPlaylist get() = playlistLibrary.liked
    private var playlistsLoadedFor: Long? = null
    private var playlistJob: Job? = null

    var toastMessage by mutableStateOf<String?>(null)
    var toastSerial by mutableIntStateOf(0)
        private set

    var themeMode by mutableStateOf(runCatching { ThemeMode.valueOf(prefs.getString("theme_mode", "System")!!) }.getOrDefault(ThemeMode.System))
        private set
    var lyricMode by mutableStateOf(
        LyricMode.entries.firstOrNull { it.name == prefs.getString("lyric_mode", null) }
            ?: if (prefs.getBoolean("show_translation", true)) LyricMode.Translation else LyricMode.Original,
    )
        private set
    var displayFont by mutableStateOf(prefs.getString("display_font", null) ?: "HarmonyOS Sans SC")
        private set
    var batterySaver by mutableStateOf(prefs.getBoolean("battery_saver", false))
        private set
    var connectedPlayerMotion by mutableStateOf(prefs.getBoolean("connected_player_motion", true))
        private set
    var directionalListMotion by mutableStateOf(prefs.getBoolean("directional_list_motion", true))
        private set
    var wordHighlighting by mutableStateOf(prefs.getBoolean("bxb_lyrics", true))
        private set
    var playbackFrameRate by mutableIntStateOf(
        prefs.getInt(PLAYBACK_RATE_KEY, DEFAULT_PLAYBACK_FRAME_RATE)
            .takeIf { it in playbackFrameRates } ?: DEFAULT_PLAYBACK_FRAME_RATE,
    )
        private set
    var dynamicBackground by mutableStateOf(prefs.getBoolean("dynamic_background", true))
        private set
    /** Upstream Playback/IsDirectSwitchEnabled; Android defaults to direct switch so "previous" skips back. */
    var directSwitch by mutableStateOf(prefs.getBoolean("direct_switch", true))
        private set
    var audioQuality by mutableStateOf(prefs.getString(NeteaseApi.QUALITY_KEY, "exhigh") ?: "exhigh")
        private set
    var playerViewMode by mutableStateOf(
        runCatching { PlayerViewMode.entries[prefs.getInt("player_view_mode", 1)] }.getOrDefault(PlayerViewMode.Lyrics)
    )
        private set

    /** Lyric base font size in sp; upstream default is 24, the reference desktop config uses 32. */
    var lyricsFontSize by mutableIntStateOf(prefs.getInt("lyrics_font_size", 32).coerceIn(MIN_LYRICS_FONT, MAX_LYRICS_FONT))
        private set

    var autoAdaptLyricTiming by mutableStateOf(prefs.getBoolean("auto_adapt_lyric_timing", true))
        private set
    private var loadedLyrics by mutableStateOf<LoadedLyrics?>(null)
    val lyrics: List<LyricLine> get() = loadedLyrics?.linesFor(autoAdaptLyricTiming, lyricMode).orEmpty()
    val lyricsSource: LyricSource? get() = loadedLyrics?.source
    var lyricsTrackId by mutableStateOf<Long?>(null)
        private set
    var lyricsLoading by mutableStateOf(false)
        private set
    var lyricsFailed by mutableStateOf(false)
        private set
    private var lyricsJob: Job? = null
    internal val amll = AmllRepository(AmllCache(app.cacheDir.resolve("amll.db")), viewModelScope)
    internal var amllMirrors by mutableStateOf(AmllMirror.mirrors +
        prefs.getStringSet("amll_custom_mirrors", emptySet()).orEmpty().sorted().mapNotNull(AmllMirror::custom))
        private set
    internal var amllMirror by mutableStateOf(amllMirrors.find { it.key == prefs.getString("amll_mirror", null) })
        private set
    internal var fastestAmllMirror by mutableStateOf(
        AmllMirror.mirrors.find { it.key == prefs.getString("fastest_amll_mirror", null) },
    )
        private set
    private val lyricLoader = LyricLoader(
        netease = api::getLyricVersions,
        amll = { id, duration -> amll.get(id, duration, amllMirror ?: fastestAmllMirror) },
    )
    var lyricStyle by mutableStateOf(
        LyricStyle.entries.firstOrNull { it.name == prefs.getString("lyric_style", null) } ?: LyricStyle.Word,
    )
        private set
    var preferAmll by mutableStateOf(prefs.getBoolean("prefer_amll", true))
        private set

    val currentTrack: Track?
        get() = playback.queue.getOrNull(playback.currentIndex)

    init {
        playback.directSwitch = directSwitch
        playback.onMessage = { showToast(it) }
        viewModelScope.launch { audio.restarts.collect { showToast("音频输出中断，正在从原位置恢复播放") } }
        playback.onTrackChanged = { loadLyrics(it) }
        viewModelScope.launch {
            // Cirrus opens the signed-in user's detail page on startup; signed-out users land on Discover.
            refreshAccount(openProfile = true, initial = true)
        }
    }

    override fun onCleared() {
        playback.release()
        super.onCleared()
    }

    fun showToast(message: String) {
        toastMessage = message
        toastSerial += 1
    }

    fun selectTab(tab: AppTab) {
        currentTab = tab
        backStack.clear()
        showPlayer = false
        accountMenuOpen = false
    }

    fun push(route: Route) {
        if (!route.sameDestination(backStack.lastOrNull())) backStack.add(route)
        accountMenuOpen = false
        showPlayer = false
    }

    fun back(): Boolean {
        if (backStack.isNotEmpty()) {
            backStack.removeAt(backStack.lastIndex)
            return true
        }
        return false
    }

    fun playTracks(tracks: List<Track>, startIndex: Int = 0, source: PlaybackSource? = null) {
        playback.playTracks(tracks, startIndex, source)
    }

    fun openTrackMenu(track: Track, anchor: Rect, fromPlayer: Boolean = false) {
        trackMenu = TrackMenuRequest(track, anchor, fromPlayer)
        if (isLoggedIn && playlistsLoadedFor != profile?.userId) {
            profile?.userId?.let { loadPlaylists(it) }
        }
    }

    fun closeTrackMenu() {
        trackMenu = null
    }

    /**
     * Upstream `QuickAccessView.xaml` FavList button (`NavigateCommand` with `QuickAccess.FavList`):
     * opens the account's "我喜欢的音乐" playlist detail, not the "我的收藏" library tab.
     */
    fun openLikedPlaylist() {
        if (!isLoggedIn) {
            showToast("请先登录网易云音乐账号")
            return
        }
        val uid = profile?.userId ?: return
        likedPlaylist?.let {
            push(Route.Playlist(it.id, it))
            return
        }
        viewModelScope.launch {
            runCatching { api.getUserPlaylists(uid) }
                .onSuccess { list ->
                    if (profile?.userId != uid) return@onSuccess
                    playlistLibrary = groupPlaylists(uid, list)
                    val fav = playlistLibrary.liked
                    if (fav != null) {
                        push(Route.Playlist(fav.id, fav))
                    } else {
                        showToast("未找到“我喜欢的音乐”歌单")
                    }
                }
                .onFailure { showToast(it.message ?: "加载歌单失败") }
        }
    }

    fun openPlaybackSource(source: PlaybackSource) {
        if (!source.canNavigate) return
        closeTrackMenu()
        when (source.kind) {
            SourceKind.Playlist -> push(Route.Playlist(source.id))
            SourceKind.Album -> push(Route.Album(source.id))
            SourceKind.Artist -> push(Route.Artist(source.id))
            SourceKind.DailyMix -> selectTab(AppTab.ForYou)
            SourceKind.BrowseNew -> selectTab(AppTab.Browse)
            SourceKind.CloudDrive -> selectTab(AppTab.CloudDrive)
            SourceKind.Search -> push(Route.SearchResults(source.title.trim()))
            SourceKind.Chart -> push(Route.Chart(source.id, source.displayTitle))
            SourceKind.UserChart -> {
                val page = backStack.lastOrNull() as? Route.UserChart
                if (page?.userId == source.id) {
                    page.period = source.period
                    showPlayer = false
                    accountMenuOpen = false
                } else push(Route.UserChart(source.id, source.title, source.artworkUrl, source.period))
            }
        }
    }

    private fun resetPlaylists() {
        playlistJob?.cancel()
        playlistJob = null
        playlistsLoadedFor = null
        playlistLibrary = PlaylistLibrary()
        playlistsLoading = false
        playlistLoadError = false
    }

    internal fun refreshPlaylists() {
        profile?.userId?.let { loadPlaylists(it) }
    }

    private fun loadPlaylists(uid: Long) {
        playlistJob?.cancel()
        playlistsLoadedFor = uid
        playlistsLoading = true
        playlistLoadError = false
        playlistJob = viewModelScope.launch {
            try {
                var firstPage = true
                fun publish(page: List<PlaylistRef>) {
                    playlistLibrary = groupPlaylists(uid, page)
                    if (firstPage) playlistRevision++
                    firstPage = false
                }
                val result = api.getUserPlaylists(uid) { page ->
                    if (profile?.userId == uid && page.size > playlistLibrary.all.size) {
                        publish(page)
                    }
                }
                if (profile?.userId == uid) publish(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (profile?.userId == uid) {
                    playlistsLoadedFor = null
                    playlistLoadError = true
                }
            } finally {
                if (isActive && profile?.userId == uid) playlistsLoading = false
            }
        }
    }

    fun addTrackToPlaylist(playlist: PlaylistRef, track: Track) {
        if (!isLoggedIn) {
            showToast("请先登录网易云音乐账号")
            return
        }
        viewModelScope.launch {
            when (api.addTracksToPlaylist(playlist.id, listOf(track.id))) {
                AddTracksResult.Added -> showToast("已添加到“${playlist.name}”。")
                AddTracksResult.AlreadyInPlaylist -> showToast("歌曲已在“${playlist.name}”中。")
                AddTracksResult.Rejected -> showToast("添加到“${playlist.name}”失败。")
            }
        }
    }

    /** Both UI entry points await creation. An add-track failure must not create a duplicate on retry. */
    suspend fun createPlaylist(name: String, isPrivate: Boolean, track: Track? = null): String? {
        val uid = profile?.userId ?: return "请先登录网易云音乐账号"
        val created = try {
            api.createPlaylist(name, isPrivate)?.copy(creatorId = uid)
                ?: return "歌单创建失败，请重试。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return error.message ?: "歌单创建失败，请重试。"
        }
        if (uid != profile?.userId) return "账户已变更"
        playlistLibrary = groupPlaylists(uid, listOf(created) + playlistLibrary.all)
        if (track == null) {
            showToast("已创建歌单「$name」")
        } else {
            val result = try {
                api.addTracksToPlaylist(created.id, listOf(track.id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                AddTracksResult.Rejected
            }
            if (uid == profile?.userId) showToast(
                when (result) {
                    AddTracksResult.Added -> "已添加到“${created.name}”。"
                    AddTracksResult.AlreadyInPlaylist -> "歌曲已在“${created.name}”中。"
                    AddTracksResult.Rejected -> "歌单已创建，但歌曲添加失败。"
                },
            )
        }
        if (uid == profile?.userId) loadPlaylists(uid)
        return null
    }

    fun toggleLike(track: Track) {
        if (!isLoggedIn) {
            showToast("请先登录网易云音乐账号")
            return
        }
        val shouldLike = track.id !in likedIds
        likedIds = if (shouldLike) likedIds + track.id else likedIds - track.id
        viewModelScope.launch {
            try {
                api.setTrackLiked(track.id, shouldLike)
                if (shouldLike) likedIds = likedIds + track.id else likedIds = likedIds - track.id
            } catch (e: Exception) {
                likedIds = if (shouldLike) likedIds - track.id else likedIds + track.id
                showToast(e.message ?: "操作失败，请稍后重试")
            }
        }
    }

    fun isLiked(trackId: Long): Boolean = trackId in likedIds

    fun refreshAccount(openProfile: Boolean = false, initial: Boolean = false) {
        viewModelScope.launch {
            if (!api.loggedIn) {
                isLoggedIn = false
                profile = null
                likedIds = emptySet()
                resetPlaylists()
                return@launch
            }
            try {
                val user = api.getCurrentUser()
                if (user == null) {
                    if (initial) {
                        isLoggedIn = false
                        profile = null
                        resetPlaylists()
                    } else {
                        showToast("未能获取账号信息，请稍后重试")
                    }
                    return@launch
                }
                val userChanged = profile?.userId != user.userId
                isLoggedIn = true
                profile = user
                if (userChanged) {
                    resetPlaylists()
                }
                if (user.userId > 0) {
                    if (playlistsLoadedFor != user.userId) loadPlaylists(user.userId)
                    likedIds = try {
                        api.getLikedIds(user.userId)
                    } catch (_: Exception) {
                        emptySet()
                    }
                }
                if (openProfile) {
                    backStack.clear()
                    currentTab = AppTab.Browse
                    backStack.add(Route.User(user.userId))
                }
            } catch (e: Exception) {
                if (initial) showToast(e.message ?: "恢复登录状态失败")
                else showToast(e.message ?: "未能获取账号信息")
            }
        }
    }

    fun onLoggedIn() {
        showLogin = false
        isLoggedIn = true
        showToast("登录成功")
        refreshAccount(openProfile = true)
    }

    fun logout() {
        viewModelScope.launch {
            api.logout()
            isLoggedIn = false
            profile = null
            likedIds = emptySet()
            resetPlaylists()
            backStack.clear()
            currentTab = AppTab.Browse
            showLogoutConfirm = false
            accountMenuOpen = false
            showToast("已退出当前账户")
        }
    }

    fun updateThemeMode(value: ThemeMode) {
        themeMode = value
        prefs.edit().putString("theme_mode", value.name).apply()
    }

    fun updateLyricMode(value: LyricMode) {
        lyricMode = value
        prefs.edit().putString("lyric_mode", value.name).apply()
    }

    fun updateDisplayFont(value: String) {
        displayFont = value
        prefs.edit().putString("display_font", value).apply()
    }

    fun updateBatterySaver(value: Boolean) {
        batterySaver = value
        prefs.edit().putBoolean("battery_saver", value).apply()
    }

    fun updateConnectedPlayerMotion(value: Boolean) {
        connectedPlayerMotion = value
        prefs.edit().putBoolean("connected_player_motion", value).apply()
    }

    fun updateDirectionalListMotion(value: Boolean) {
        directionalListMotion = value
        prefs.edit().putBoolean("directional_list_motion", value).apply()
    }

    fun updateLyricStyle(value: LyricStyle) {
        lyricStyle = value
        prefs.edit().putString("lyric_style", value.name).apply()
    }

    fun updateAutoAdaptLyricTiming(value: Boolean) {
        autoAdaptLyricTiming = value
        prefs.edit().putBoolean("auto_adapt_lyric_timing", value).apply()
    }

    internal fun updateAmllMirrors(
        mirrors: List<AmllMirror>,
        selected: String,
        fastest: AmllMirror? = fastestAmllMirror,
    ) {
        val previous = amllMirror ?: fastestAmllMirror
        amllMirrors = mirrors
        amllMirror = mirrors.find { it.key == selected }
        fastestAmllMirror = fastest?.takeUnless { it.custom }
        prefs.edit()
            .putStringSet("amll_custom_mirrors", mirrors.filter { it.custom }.map { it.key }.toSet())
            .putString("amll_mirror", amllMirror?.key ?: AmllMirror.AUTO)
            .putString("fastest_amll_mirror", fastestAmllMirror?.key)
            .apply()
        if (previous?.key == (amllMirror ?: fastestAmllMirror)?.key) return
        amll.stopUpdating()
        lyricLoader.clear()
        if (preferAmll) playback.currentTrackId?.let(::loadLyrics)
    }

    internal fun clearAmllCache() {
        lyricLoader.clear()
        viewModelScope.launch {
            amll.clear()
            showToast("AMLL 缓存已清除")
        }
    }

    fun updatePreferAmll(value: Boolean) {
        if (preferAmll == value) return
        preferAmll = value
        prefs.edit().putBoolean("prefer_amll", value).apply()
        if (!value) amll.stopUpdating()
        playback.currentTrackId?.let(::loadLyrics)
    }

    fun updateWordHighlighting(value: Boolean) {
        wordHighlighting = value
        prefs.edit().putBoolean("bxb_lyrics", value).apply()
    }

    fun updatePlaybackFrameRate(value: Int) {
        if (value !in playbackFrameRates || value == playbackFrameRate) return
        playbackFrameRate = value
        prefs.edit().putInt(PLAYBACK_RATE_KEY, value).apply()
    }

    fun updateDynamicBackground(value: Boolean) {
        dynamicBackground = value
        prefs.edit().putBoolean("dynamic_background", value).apply()
    }

    fun updateDirectSwitch(value: Boolean) {
        directSwitch = value
        playback.directSwitch = value
        prefs.edit().putBoolean("direct_switch", value).apply()
    }

    fun updatePlayerViewMode(mode: PlayerViewMode) {
        if (playerViewMode == mode) return
        playerViewMode = mode
        prefs.edit().putInt("player_view_mode", mode.ordinal).apply()
    }

    fun increaseLyricsFontSize() {
        if (lyricsFontSize >= MAX_LYRICS_FONT) return
        lyricsFontSize = (lyricsFontSize + LYRICS_FONT_STEP).coerceAtMost(MAX_LYRICS_FONT)
        prefs.edit().putInt("lyrics_font_size", lyricsFontSize).apply()
    }

    fun decreaseLyricsFontSize() {
        if (lyricsFontSize <= MIN_LYRICS_FONT) return
        lyricsFontSize = (lyricsFontSize - LYRICS_FONT_STEP).coerceAtLeast(MIN_LYRICS_FONT)
        prefs.edit().putInt("lyrics_font_size", lyricsFontSize).apply()
    }

    companion object {
        const val MIN_LYRICS_FONT = 16
        const val MAX_LYRICS_FONT = 40
        const val LYRICS_FONT_STEP = 4
    }

    fun updateAudioQuality(value: String) {
        audioQuality = value
        prefs.edit().putString(NeteaseApi.QUALITY_KEY, value).apply()
    }

    fun clearCache() {
        lyricLoader.clear()
        viewModelScope.launch {
            amll.clear()
            withContext(Dispatchers.IO) {
                runCatching { getApplication<Application>().cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
            }
            runCatching { getApplication<Application>().imageLoader.memoryCache?.clear() }
            showToast("缓存已清除")
        }
    }

    fun retryLyrics() {
        if (!lyricsLoading) playback.currentTrackId?.let(::loadLyrics)
    }

    private fun loadLyrics(trackId: Long) {
        lyricsJob?.cancel()
        lyricsFailed = false
        if (trackId <= 0) {
            loadedLyrics = null
            lyricsTrackId = null
            lyricsLoading = false
            return
        }
        lyricsJob = viewModelScope.launch {
            lyricsLoading = true
            if (lyricsTrackId != trackId) {
                loadedLyrics = null
            }
            lyricsTrackId = trackId
            try {
                val duration = currentTrack?.takeIf { it.id == trackId }?.durationMs?.takeIf { it > 0 }
                    ?: playback.durationMs
                val loaded = lyricLoader.load(trackId, duration, preferAmll)
                if (isActive && playback.currentTrackId == trackId) {
                    loadedLyrics = loaded
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (isActive && playback.currentTrackId == trackId) {
                    loadedLyrics = null
                    lyricsFailed = true
                    showToast(e.message ?: "歌词加载失败")
                }
            } finally {
                if (isActive && playback.currentTrackId == trackId) lyricsLoading = false
            }
        }
    }
}
