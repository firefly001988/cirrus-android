package dev.cirrus.port.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.ApiException
import dev.cirrus.port.data.ListeningPeriod
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.UserPlaybackRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

private sealed interface RecordResult {
    data class Loaded(val records: List<UserPlaybackRecord>) : RecordResult
    data object Private : RecordResult
    data object SignIn : RecordResult
    data class Failed(val message: String) : RecordResult
}

/** ChartView.xaml and UserPlaybackChartSession. Each profile and viewing
 * account has its own in-memory results. The second period loads on demand. */
@Composable
internal fun UserChartScreen(
    vm: CirrusViewModel,
    route: Route.UserChart,
    onPlay: (List<Track>, Int, PlaybackSource) -> Unit = vm::playTracks,
    load: suspend (Long, ListeningPeriod) -> List<UserPlaybackRecord> = vm.api::getUserPlaybackRecords,
) {
    val uid = route.userId
    val account = vm.profile?.userId
    val period = route.period
    val results = remember(uid, account) { mutableStateMapOf<ListeningPeriod, RecordResult>() }
    val result = results[period]
    val loading = result == null
    val refresh = { results.remove(period); Unit }
    LaunchedEffect(uid, account, period, loading) {
        if (!loading) return@LaunchedEffect
        val response = try {
            RecordResult.Loaded(load(uid, period))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when ((e as? ApiException)?.code) {
                -200 -> RecordResult.Private
                301 -> RecordResult.SignIn
                else -> RecordResult.Failed(e.message ?: "无法加载听歌排行，请稍后重试。")
            }
        }
        ensureActive()
        if (response == RecordResult.Private || response == RecordResult.SignIn) results.clear()
        results[period] = response
    }

    val rows = (result as? RecordResult.Loaded)?.records.orEmpty()
    val tracks = remember(rows) { rows.map { it.track } }
    val source = PlaybackSource(SourceKind.UserChart, uid, route.nickname, route.avatarUrl, period)
    val compact = LocalCompactLayout.current
    val segmentWidth = with(LocalDensity.current) { 14.sp.toDp() * 4 + if (compact) 12.dp else 32.dp }
    val list = key(uid, account, period) { rememberLazyListState() }
    CollectionPage(
        title = source.displayTitle, list = list, loading = loading,
        controlsWidth = segmentWidth * 2 + if (compact) 104.dp else 156.dp,
        fixedActions = {
            FluentIconButton(
                Glyphs.ArrowSync, refresh, description = "刷新", glyphSize = 16.dp,
                buttonSize = 32.dp, chrome = true, enabled = !loading,
            )
        },
        actions = {
            CollectionSegments(
                labels = ListeningPeriod.entries.map { it.label },
                selected = period.ordinal,
                onSelect = { route.period = ListeningPeriod.entries[it] },
                itemWidth = segmentWidth,
            )
            if (tracks.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                FluentButton(
                    if (compact) "播放" else "播放全部",
                    onClick = { onPlay(tracks, 0, source) }, primary = true,
                    leadingGlyph = if (compact) null else Glyphs.Play,
                    compact = true, minHeight = 32.dp, fontSize = 14.sp,
                )
            }
            Spacer(Modifier.width(8.dp))
        },
    ) { state, top ->
        if (tracks.isNotEmpty()) {
            TrackCollection(
                vm, state, top, tracks, source, records = rows, onPlay = onPlay,
                showMore = maxWidth >= 320.dp,
            )
        } else if (!loading) {
            CollectionState(top, vm.currentTrack != null) {
                when (result) {
                    is RecordResult.Loaded -> StateView(
                        "暂无听歌记录",
                        if (period == ListeningPeriod.Week) "最近七天没有播放过歌曲。" else "这位用户还没有可查看的听歌记录。",
                        glyph = Glyphs.Collections,
                    )
                    RecordResult.Private -> StateView("听歌排行未公开", "这位用户设置了听歌记录的查看权限。", glyph = Glyphs.Collections)
                    RecordResult.SignIn -> StateView(
                        "登录后查看听歌排行", "请先登录网易云音乐账号。", glyph = Glyphs.Collections,
                        actionText = "登录", onAction = { vm.showLogin = true },
                    )
                    is RecordResult.Failed -> ErrorView(result.message, refresh)
                }
            }
        }
    }
}
