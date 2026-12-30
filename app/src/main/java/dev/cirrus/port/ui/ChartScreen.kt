package dev.cirrus.port.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.ChartRef
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.formatPlayCount

/** Public charts only. Direct links keep their ID even if it is missing
 * from the current list. Personal records use UserChartScreen. */
internal fun publicChartChoices(route: Route.Chart, charts: List<ChartRef>): List<ChartRef> {
    val first = if (route.id > 0L) {
        charts.firstOrNull { it.id == route.id } ?: ChartRef(route.id, route.title)
    } else charts.firstOrNull { it.id > 0L } ?: return emptyList()
    val second = charts.getOrNull(1)?.takeIf { it.id > 0L && it.id != first.id }
    return listOfNotNull(first, second)
}

internal fun chartPlaybackSource(chart: ChartRef, detail: PlaylistRef?): PlaybackSource =
    PlaybackSource(
        SourceKind.Chart,
        detail?.id?.takeIf { it > 0L } ?: chart.id,
        detail?.name?.takeIf { it.isNotBlank() } ?: chart.name.ifBlank { "排行榜" },
        detail?.coverUrl?.takeIf { it.isNotBlank() } ?: chart.coverUrl,
    )

/** ChartView.xaml shares its folding header and track frame with CloudDriveView. */
@Composable
fun ChartScreen(vm: CirrusViewModel, route: Route.Chart) {
    val title = if (route.id <= 0L) "音乐排行榜" else route.title.ifBlank { "排行榜" }
    val chartsLoader = rememberLoader("charts") { vm.api.getCharts() }
    var category by rememberSaveable(route.id) { mutableIntStateOf(0) }
    val charts = (chartsLoader.state as? LoadState.Success)?.value.orEmpty()
    val choices = remember(route, charts) { publicChartChoices(route, charts) }
    val active = choices.getOrNull(category) ?: choices.firstOrNull()
    if (active == null) {
        CollectionPage(title, loading = chartsLoader.state is LoadState.Loading) { _, top ->
            CollectionState(top, vm.currentTrack != null) {
                when (val state = chartsLoader.state) {
                    LoadState.Loading -> Unit // PageHeaderBar owns the progress indicator.
                    is LoadState.Error -> ErrorView(state.message, chartsLoader.retry)
                    is LoadState.Success -> StateView(
                        "暂无榜单", "稍后再来看看，或刷新重试。", glyph = Glyphs.Collections,
                        actionText = "刷新", onAction = chartsLoader.retry,
                    )
                }
            }
        }
        return
    }
    val activeId = active.id
    val loader = rememberLoader(activeId) { vm.api.getPlaylistDetail(activeId) }
    // Both the heading and queue source name the selected public chart.
    val selected = (loader.state as? LoadState.Success)?.value
    val source = remember(active, selected?.playlist) { chartPlaybackSource(active, selected?.playlist) }
    val tracks = selected?.tracks.orEmpty()
    val labels = if (choices.size > 1) choices.map {
        if (it == active) source.displayTitle else it.name.ifBlank { "排行榜" }
    } else emptyList()
    val compact = LocalCompactLayout.current
    val glyph = with(LocalDensity.current) { 14.sp.toDp() }
    val segment = if (compact) maxOf(56.dp, glyph * 3 + 10.dp) else maxOf(96.dp, glyph * 4 + 12.dp)
    val playWidth = if (compact) glyph * 2 + 28.dp else glyph * 4 + 47.dp
    val listState = key(activeId) { rememberLazyListState() }
    CollectionPage(
        title = source.displayTitle, list = listState, loading = loader.state is LoadState.Loading,
        controlsWidth = (if (labels.isNotEmpty()) segment * 2 + 9.dp else 0.dp) + playWidth + 32.dp,
        fixedActions = {
            FluentIconButton(
                Glyphs.ArrowSync, loader.retry, description = "刷新", glyphSize = 16.dp,
                buttonSize = 32.dp, chrome = true, enabled = loader.state !is LoadState.Loading,
            )
        },
        actions = {
            if (labels.isNotEmpty()) {
                CollectionSegments(
                    labels = labels, selected = category, onSelect = { category = it },
                    itemWidth = segment,
                )
                Spacer(Modifier.width(8.dp))
            }
            if (tracks.isNotEmpty()) {
                FluentButton(
                    text = if (compact) "播放" else "播放全部",
                    onClick = { vm.playTracks(tracks, 0, source) },
                    primary = true, leadingGlyph = if (compact) null else Glyphs.Play,
                    compact = true, minHeight = 32.dp, fontSize = 14.sp,
                )
                Spacer(Modifier.width(8.dp))
            }
        },
    ) { list, top ->
        when (val state = loader.state) {
            LoadState.Loading -> Unit // PageHeaderBar owns the progress indicator.
            is LoadState.Error -> CollectionState(top, vm.currentTrack != null) { ErrorView(state.message, loader.retry) }
            is LoadState.Success -> if (tracks.isEmpty()) {
                CollectionState(top, vm.currentTrack != null) {
                    StateView("榜单暂时没有歌曲", "稍后再来看看，或刷新重试。", glyph = Glyphs.Collections)
                }
            } else {
                TrackCollection(
                    vm, list, top, tracks, source, showMore = true,
                    caption = state.value.playlist.playCount.takeIf { it > 0 }?.let { "播放量 ${formatPlayCount(it)}" },
                )
            }
        }
    }
}
