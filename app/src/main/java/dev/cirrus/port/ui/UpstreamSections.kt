package dev.cirrus.port.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.UserPlaybackRecord
import dev.cirrus.port.data.formatTotalDuration

/** Respect the width left after the rail, sidebar and both page insets.
 * Preserve the original phone density where the labels still have room. */
internal fun galleryColumns(available: Dp, circular: Boolean): Int {
    val phoneColumns = if (circular) 3 else 2
    val minimum = if (circular) 76.dp else 80.dp
    val capacity = ((available + 16.dp) / (minimum + 16.dp)).toInt().coerceAtLeast(1)
    if (available < 540.dp) return minOf(phoneColumns, capacity)
    return fitCardColumns(available, if (circular) 160.dp else 240.dp)
}

/** One lazy item per complete row. Only the first visible rows join the page's
 * entrance animation, and distant covers are not requested until needed. */
internal fun <T> LazyListScope.galleryRows(
    group: String,
    entries: List<T>,
    columns: Int,
    modifier: Modifier = Modifier,
    card: @Composable (T) -> Unit,
) {
    val rows = (entries.size + columns - 1) / columns
    items(count = rows, key = { row -> "$group-$row" }, contentType = { group }) { row ->
        val start = row * columns
        val slice = entries.subList(start, minOf(entries.size, start + columns))
        CardGrid(slice, columns, modifier = modifier, horizontalGap = 16.dp, card = card)
    }
}

/** ChartView and CloudDriveView use one scrolling TrackListView border.
 * Move the border with the first/last track while leaving the footer outside it. */
@Composable
internal fun TrackCollection(
    vm: CirrusViewModel,
    list: LazyListState,
    contentTop: Dp,
    tracks: List<Track>,
    source: PlaybackSource,
    showMore: Boolean = false,
    caption: String? = null,
    records: List<UserPlaybackRecord>? = null,
    onPlay: (List<Track>, Int, PlaybackSource) -> Unit = vm::playTracks,
) {
    val colors = LocalCirrusColors.current
    val total = remember(tracks) { formatTotalDuration(tracks.sumOf { it.durationMs }) }
    val leadingSpace = contentTop + 8.dp
    MotionColumn(
        state = list,
        trackCovers = tracks, firstTrackSlot = 1,
        scrollAnchor = pageScrollAnchor(PAGE_HEADER_HEIGHT + contentTop - PAGE_CONTENT_TOP, leadingItem = leadingSpace),
        modifier = Modifier.fillMaxSize().padding(horizontal = PAGE_CONTENT_HORIZONTAL)
            .recordBackdrop(LocalPageBackdrop.current)
            .drawBehind {
                val visible = list.layoutInfo.visibleItemsInfo
                val gap = 4.dp.toPx()
                val first = visible.firstOrNull { it.index == 1 }
                val last = visible.lastOrNull { it.index == tracks.size }
                val top = first?.let { it.offset - gap } ?: if (list.firstVisibleItemIndex == 0) size.height else -size.height
                val bottom = last?.let { it.offset + it.size + gap } ?: size.height * 2
                if (bottom > top) {
                    val radius = CornerRadius(8.dp.toPx())
                    val origin = Offset(0f, top)
                    val extent = Size(size.width, bottom - top)
                    drawRoundRect(colors.cardFill, origin, extent, radius)
                    drawRoundRect(colors.cardStroke, origin, extent, radius, style = Stroke(1.dp.toPx()))
                }
            },
        contentPadding = PaddingValues(bottom = PlayerBarReserve),
    ) {
        item("top") { Spacer(Modifier.height(leadingSpace)) }
        itemsIndexed(tracks, key = { index, track -> "track-$index-${track.id}" }) { index, track ->
            TrackRow(
                track = track, index = index + 1, listIndex = index + 1, onNavigate = vm::push,
                onClick = { onPlay(tracks, index, source) },
                showArtists = records != null, record = records?.get(index),
                onMore = { anchor -> vm.openTrackMenu(track, anchor) },
                isCurrent = vm.playback.currentTrackId == track.id,
                isPlaying = vm.playback.isPlaying,
                showMoreButton = showMore,
            )
        }
        item("summary") {
            Text(
                text = "共${tracks.size}首歌曲，总时长$total" + caption?.let { " · $it" }.orEmpty(),
                color = colors.textSecondary, fontSize = 14.sp, lineHeight = 20.sp,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

/**
 * `Themes/ListViewStyles.xaml` `TrackListViewHorizontalStyle`: ScrollViewer CornerRadius=8
 * Padding=8 BorderThickness=1 BorderBrush=CardStroke Background=CardBackground around the
 * horizontal track ItemsPresenter (ForYou DailyMixPanel and Browse NewTracksPanel).
 */
@Composable
fun TrackListFrame(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = LocalCirrusColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(colors.cardFill)
            .border(1.dp, colors.cardStroke, CardShape)
            .padding(8.dp),
    ) {
        content()
    }
}

/**
 * `ListView` + `ItemsWrapGrid Orientation="Vertical" MaximumRowsOrColumns="2"`
 * (ForYou DailyPlaylistsPanel / NewReleasesPanel, Browse FeaturedPlaylistsPanel) and the
 * fixed-height 3-row variant used by Browse ChartsPanel: items fill [rows] rows top-to-bottom
 * per column, then scroll horizontally, with card `Width` + `Margin="8"` giving 16 dp gaps.
 */
@Composable
fun <T> HorizontalWrapRow(
    items: List<T>,
    rows: Int,
    cardWidth: Dp,
    modifier: Modifier = Modifier,
    horizontalGap: Dp = 16.dp,
    verticalGap: Dp = 16.dp,
    coverUrl: ((T) -> String)? = null,
    card: @Composable (T) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columnWidth = minOf(cardWidth, maxWidth)
        MotionRow(
            posters = coverUrl?.let { posterFeed(items, columnWidth, rows.coerceAtLeast(1), url = it) },
            horizontalArrangement = Arrangement.spacedBy(horizontalGap),
        ) {
            itemsIndexed(items.chunked(rows.coerceAtLeast(1))) { _, column ->
                Column(verticalArrangement = Arrangement.spacedBy(verticalGap)) {
                    column.forEach { item ->
                        Box(Modifier.width(columnWidth)) { card(item) }
                    }
                }
            }
        }
    }
}

/**
 * Upstream `ItemsWrapGrid Orientation="Vertical" MaximumRowsOrColumns="5"` with
 * `TrackListItem Width="400" Margin="4"`, used by ForYouView/DailyMixPanel and
 * BrowseView/NewTracksPanel. Compose expresses the column-major wrap as a horizontal
 * row of 5-item vertical columns.
 */
@Composable
fun HorizontalTrackGrid(
    tracks: List<Track>,
    onPlay: (index: Int) -> Unit,
    onNavigate: (Route) -> Unit,
    onMore: (Track, Rect) -> Unit,
    isCurrent: (Long) -> Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    rowsPerColumn: Int = 5,
    compact: Boolean = LocalCompactLayout.current,
    itemWidth: Dp = if (compact) 300.dp else 400.dp,
    metadata: TrackMetadata = TrackMetadata.Releases,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columnWidth = minOf(itemWidth, (maxWidth - 8.dp).coerceAtLeast(1.dp))
        MotionRow(
            trackCovers = tracks, rowsPerColumn = rowsPerColumn,
            contentPadding = PaddingValues(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(tracks.chunked(rowsPerColumn)) { col, chunk ->
                Column {
                    chunk.forEachIndexed { row, track ->
                        val index = col * rowsPerColumn + row
                        Box(Modifier.width(columnWidth).padding(4.dp)) {
                            // LatestTrackListItemStyle: columns 48 | * | 40, no index column, no
                            // trailing "…" button (right-click/long-press opens the context menu), and
                            // the secondary line is TrackSourceConverter: "Artists · Album".
                            TrackRow(
                                track = track,
                                listIndex = col,
                                metadata = metadata,
                                onNavigate = onNavigate,
                                showAlbum = false,
                                onClick = { onPlay(index) },
                                onMore = { anchor -> onMore(track, anchor) },
                                isCurrent = isCurrent(track.id),
                                isPlaying = isPlaying,
                                showMoreButton = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
