package dev.cirrus.port.ui
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.NewReleaseRef
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.formatPlayCount
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private data class ForYouData(
    val dailySongs: List<Track>,
    val playlists: List<PlaylistRef>,
    val releases: List<NewReleaseRef>,
)

/**
 * Ported section-for-section from `Views/ForYouView.xaml`:
 * DailyMixPanel (5-row horizontal track grid, 400 dp items), DailyPlaylistsPanel (200 dp cards,
 * play-count badge top-right), NewReleasesPanel (200 dp album cards, single/album badge top-left).
 */
@Composable
fun ForYouScreen(vm: CirrusViewModel) {
    if (!vm.isLoggedIn) {
        AccountLoginState(
            vm, "个性推荐", "登录以查看个性推荐",
            "登录后，你的每日推荐、推荐歌单和关注的歌手新作会显示在这里。", Glyphs.HeartPulse,
        )
        return
    }

    val loader = rememberLoader(vm.profile?.userId, vm.isLoggedIn) {
        coroutineScope {
            val songs = async { safeCall(emptyList<Track>()) { vm.api.getDailySongs() } }
            val playlists = async { safeCall(emptyList<PlaylistRef>()) { vm.api.getDailyPlaylists() } }
            val fresh = async { safeCall(emptyList<NewReleaseRef>()) { vm.api.getSubscribedArtistsNewWorks() } }
            val (s, se) = songs.await()
            val (p, pe) = playlists.await()
            val (n, ne) = fresh.await()
            val firstError = listOf(se, pe, ne).firstOrNull { it != null }
            if (firstError != null && s.isEmpty() && p.isEmpty() && n.isEmpty()) throw firstError
            ForYouData(s, p, n)
        }
    }

    CollectionPage(
        title = "个性推荐", loading = loader.state is LoadState.Loading,
        controlsWidth = with(LocalDensity.current) { 14.sp.toDp() * 2 } + 52.dp,
        actions = {
            FluentButton(
                text = "刷新", onClick = loader.retry, enabled = loader.state !is LoadState.Loading,
                leadingGlyph = Glyphs.ArrowSync, minHeight = 32.dp, fontSize = 14.sp,
            )
        },
    ) { list, top ->
        when (val state = loader.state) {
            LoadState.Loading -> Unit // PageHeaderBar owns the progress indicator.
            is LoadState.Error -> CollectionState(top, vm.currentTrack != null) { ErrorView(state.message, loader.retry) }
            is LoadState.Success -> ForYouContent(vm, state.value, list, top)
        }
    }
}

@Composable
private fun ForYouContent(vm: CirrusViewModel, data: ForYouData, list: LazyListState, top: Dp) {
    val dailyMixSource = remember { PlaybackSource(SourceKind.DailyMix) }
    // Views/ForYouView.xaml: NewReleasesPanel binds NewReleaseItem (Album + IsSingle) from
    // ForYouSession subscribed-artists-new-works (30 works, deduplicated by album and title).
    val releases = data.releases
    val compact = LocalAdaptiveLayout.current.isCompact
    if (data.dailySongs.isEmpty() && data.playlists.isEmpty() && releases.isEmpty()) {
        CollectionState(top, vm.currentTrack != null) {
            StateView(
                title = "暂时没有推荐",
                description = "稍后再来看看，或刷新重试。",
                glyph = Glyphs.HeartPulse,
            )
        }
        return
    }
    MotionColumn(
        scrollAnchor = pageScrollAnchor(),
        state = list, modifier = Modifier.fillMaxSize().recordBackdrop(LocalPageBackdrop.current),
        contentPadding = PaddingValues(start = PAGE_CONTENT_HORIZONTAL, end = PAGE_CONTENT_HORIZONTAL, top = top, bottom = PlayerBarReserve),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (data.dailySongs.isNotEmpty()) {
            item(key = "daily") {
                Column {
                    SectionHeader(
                        title = "每日推荐",
                        actionText = "播放全部",
                        actionGlyph = Glyphs.Play,
                        onAction = { vm.playTracks(data.dailySongs, 0, dailyMixSource) },
                    )
                    Spacer(Modifier.height(16.dp))
                    // ListView Style=TrackListViewHorizontalStyle Padding="-4 0":
                    // ItemsWrapGrid Orientation=Vertical MaximumRowsOrColumns=5, item Width=400
                    // Margin=4, wrapped in the 8 dp rounded CardBackground/CardStroke ScrollViewer.
                    TrackListFrame {
                        HorizontalTrackGrid(
                            onNavigate = vm::push,
                            tracks = data.dailySongs,
                            onPlay = { index -> vm.playTracks(data.dailySongs, index, dailyMixSource) },
                            onMore = { track, anchor -> vm.openTrackMenu(track, anchor) },
                            isCurrent = { id -> vm.playback.currentTrackId == id },
                            isPlaying = vm.playback.isPlaying,
                            compact = compact,
                        )
                    }
                }
            }
        }
        if (data.playlists.isNotEmpty()) {
            item(key = "daily-playlists") {
                Column {
                    SectionHeader("推荐歌单")
                    Spacer(Modifier.height(16.dp))
                    // ItemsWrapGrid Orientation=Vertical MaximumRowsOrColumns=2 Margin="-8",
                    // NavigatiableDisplayCard Width=200 Margin=8 -> two horizontal rows.
                    HorizontalWrapRow(
                        items = data.playlists,
                        coverUrl = { it.coverUrl },
                        rows = 2,
                        cardWidth = 200.dp,
                    ) { playlist ->
                        MediaCard(
                            title = playlist.name,
                            subtitle = if (playlist.trackCount > 0) "${playlist.trackCount}首歌曲" else playlist.creatorName,
                            imageUrl = playlist.coverUrl,
                            badge = playlist.playCount.takeIf { it > 0 }?.let(::formatPlayCount),
                            onClick = { vm.push(Route.Playlist(playlist.id, playlist)) },
                        )
                    }
                }
            }
        }
        if (releases.isNotEmpty()) {
            item(key = "new-releases") {
                Column {
                    SectionHeader("关注的歌手新作")
                    Spacer(Modifier.height(16.dp))
                    // NewReleasesPanel: ItemsWrapGrid Orientation=Vertical MaximumRowsOrColumns=2
                    // Margin="-8", NavigatiableDisplayCard Width=200 Margin=8, single/album badge top-left.
                    HorizontalWrapRow(
                        items = releases,
                        coverUrl = { it.album.coverUrl },
                        rows = 2,
                        cardWidth = 200.dp,
                    ) { release ->
                        MediaCard(
                            title = release.album.name,
                            subtitle = release.album.artist,
                            imageUrl = release.album.coverUrl,
                            badge = if (release.isSingle) "单曲" else "专辑",
                            badgeAlignment = Alignment.TopStart,
                            explicit = release.album.explicit,
                            onClick = { vm.push(Route.Album(release.album.id, release.album)) },
                        )
                    }
                }
            }
        }
    }
}
