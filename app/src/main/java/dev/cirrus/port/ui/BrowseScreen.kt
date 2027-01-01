package dev.cirrus.port.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.BannerItem
import dev.cirrus.port.data.ChartRef
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.formatPlayCount
import java.net.URI
import kotlin.math.abs
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class BrowseData(
    val banners: List<BannerItem>,
    val playlists: List<PlaylistRef>,
    val newTracks: List<Track>,
    val newAlbums: List<AlbumRef>,
    val charts: List<ChartRef>,
    val artists: List<ArtistRef>,
)

@Composable
fun BrowseScreen(vm: CirrusViewModel) {
    val loader = rememberLoader(Unit) {
        coroutineScope {
            val banners = async { safeCall(emptyList<BannerItem>()) { vm.api.getBanners() } }
            val playlists = async { safeCall(emptyList<PlaylistRef>()) { vm.api.getTopPlaylists(20) } }
            val tracks = async { safeCall(emptyList<Track>()) { vm.api.getNewTracks() } }
            val albums = async { safeCall(emptyList<AlbumRef>()) { vm.api.getNewAlbums() } }
            val charts = async { safeCall(emptyList<ChartRef>()) { vm.api.getCharts() } }
            val artists = async { safeCall(emptyList<ArtistRef>()) { vm.api.getTopArtists(15) } }

            val (b, be) = banners.await()
            val (p, pe) = playlists.await()
            val (t, te) = tracks.await()
            val (al, ale) = albums.await()
            val (c, ce) = charts.await()
            val (ar, are) = artists.await()
            val firstError = listOf(be, pe, te, ale, ce, are).firstOrNull { it != null }
            if (firstError != null && (b.isEmpty() && p.isEmpty() && t.isEmpty() && al.isEmpty() && c.isEmpty() && ar.isEmpty())) {
                throw firstError
            }
            BrowseData(b, p, t, al, c, ar)
        }
    }

    CollectionPage(title = "发现", loading = loader.state is LoadState.Loading) { list, top ->
        when (val state = loader.state) {
            LoadState.Loading -> Unit // PageHeaderBar owns the progress indicator.
            is LoadState.Error -> CollectionState(top, vm.currentTrack != null) { ErrorView(state.message, loader.retry) }
            is LoadState.Success -> {
                val data = state.value
                if (data.banners.isEmpty() && data.playlists.isEmpty() && data.newTracks.isEmpty() &&
                    data.newAlbums.isEmpty() && data.charts.isEmpty() && data.artists.isEmpty()
                ) {
                    CollectionState(top, vm.currentTrack != null) {
                        StateView(
                            "暂无发现内容", "稍后再来看看，或刷新重试。", glyph = Glyphs.Disc,
                            actionText = "刷新", onAction = loader.retry,
                        )
                    }
                } else {
                    BrowseContent(vm, data, list, top)
                }
            }
        }
    }
}

@Composable
internal fun BrowseContent(vm: CirrusViewModel, data: BrowseData, list: LazyListState, top: Dp) {
    val newTracksSource = remember { PlaybackSource(SourceKind.BrowseNew) }
    val adaptive = LocalAdaptiveLayout.current
    val compact = adaptive.isCompact
    val sectionGap = 16.dp
    MotionColumn(
        state = list, modifier = Modifier.fillMaxSize().recordBackdrop(LocalPageBackdrop.current),
        // Keep the first shelf at the regular list inset, clear of the sticky title.
        scrollAnchor = if (data.banners.isEmpty()) pageScrollAnchor()
            else pageScrollAnchor().copy(index = 1, offset = 0),
        contentPadding = PaddingValues(start = PAGE_CONTENT_HORIZONTAL, end = PAGE_CONTENT_HORIZONTAL, top = top, bottom = PlayerBarReserve),
        verticalArrangement = Arrangement.spacedBy(sectionGap),
    ) {
        if (data.banners.isNotEmpty()) {
            item(key = "banners") {
                // LazyColumn still places items inside its top padding. Fold the
                // last strip into the header, then remove the hit target as well.
                val effects = LocalAdvancedEffects.current
                val banner = Modifier.fillMaxWidth().layout { measurable, constraints ->
                    val card = measurable.measure(constraints)
                    val extent = card.height + sectionGap.roundToPx()
                    val fade = 32.dp.toPx()
                    layout(card.width, card.height) {
                        val left = extent - list.firstVisibleItemScrollOffset
                        if (list.firstVisibleItemIndex == 0 && left > 0) {
                            card.placeWithLayer(0, 0) {
                                alpha = if (effects) (left / fade).coerceAtMost(1f) else 1f
                            }
                        }
                    }
                }
                Box(banner, contentAlignment = Alignment.Center) {
                    BannerCarousel(
                        vm, data.banners,
                        modifier = if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(max = 795.dp).fillMaxWidth(),
                    )
                }
            }
        }

        if (data.playlists.isNotEmpty()) {
            item(key = "featured") {
                Column {
                    SectionHeader("精选歌单")
                    Spacer(Modifier.height(16.dp))
                    // BrowseView.xaml FeaturedPlaylistsPanel: ListView with
                    // ItemsWrapGrid Orientation="Vertical" MaximumRowsOrColumns="2" Margin="-8"
                    // and NavigatiableDisplayCard Width="200" Margin="8": 20 items fill two rows
                    // top-to-bottom per column, then scroll horizontally.
                    HorizontalWrapRow(
                        items = data.playlists,
                        coverUrl = { it.coverUrl },
                        rows = 2,
                        cardWidth = 200.dp,
                    ) { playlist ->
                        MediaCard(
                            title = playlist.name,
                            subtitle = "${playlist.trackCount}首歌曲",
                            imageUrl = playlist.coverUrl,
                            badge = playlist.playCount.takeIf { it > 0 }?.let(::formatPlayCount),
                            onClick = { vm.push(Route.Playlist(playlist.id, playlist)) },
                        )
                    }
                }
            }
        }

        if (data.newTracks.isNotEmpty()) {
            item(key = "new-tracks") {
                Column {
                    SectionHeader(
                        title = "新歌速递",
                        actionText = "播放全部",
                        actionGlyph = Glyphs.Play,
                        onAction = { vm.playTracks(data.newTracks, 0, newTracksSource) },
                    )
                    Spacer(Modifier.height(16.dp))
                    // BrowseView.xaml NewTracksPanel: ListView Style=TrackListViewHorizontalStyle
                    // (rounded CardBackground/CardStroke frame, Padding=8), ItemsWrapGrid
                    // MaximumRowsOrColumns=5, 400 dp items.
                    TrackListFrame {
                        HorizontalTrackGrid(
                            onNavigate = vm::push,
                            tracks = data.newTracks,
                            onPlay = { index -> vm.playTracks(data.newTracks, index, newTracksSource) },
                            onMore = { track, anchor -> vm.openTrackMenu(track, anchor) },
                            isCurrent = { id -> vm.playback.currentTrackId == id },
                            isPlaying = vm.playback.isPlaying,
                            compact = compact,
                        )
                    }
                }
            }
        }

        if (data.newAlbums.isNotEmpty()) {
            item(key = "new-albums") {
                Column {
                    SectionHeader("最新专辑")
                    Spacer(Modifier.height(16.dp))
                    // NewAlbumsPanel: ListView + ItemsStackPanel Orientation="Horizontal" Margin="-8",
                    // NavigatiableDisplayCard Width="200" Margin="8" -> single horizontally
                    // scrolling row of 200 dp album cards.
                    MotionRow(
                        posters = posterFeed(data.newAlbums, 200.dp) { it.coverUrl },
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(data.newAlbums) { _, album ->
                            MediaCard(
                                title = album.name,
                                subtitle = album.artist.ifBlank { "未知表演者" },
                                imageUrl = album.coverUrl,
                                explicit = album.explicit,
                                modifier = Modifier.width(200.dp),
                                onClick = { vm.push(Route.Album(album.id, album)) },
                            )
                        }
                    }
                }
            }
        }

        if (data.charts.isNotEmpty()) {
            item(key = "charts") {
                Column {
                    SectionHeader("排行榜")
                    Spacer(Modifier.height(16.dp))
                    // ChartsPanel: ItemsWrapGrid Orientation="Vertical" Height="204" Margin="-4 0"
                    // with ChartNavigationDisplayCardStyle Width="240" Height="60" Margin="4"
                    // CornerRadius="4" -> three rows per column, scrolling horizontally.
                    HorizontalWrapRow(
                        items = data.charts,
                        rows = 3,
                        cardWidth = 240.dp,
                        horizontalGap = 8.dp,
                        verticalGap = 8.dp,
                    ) { chart ->
                        ChartCard(chart) { vm.push(Route.Chart(chart.id, chart.name)) }
                    }
                }
            }
        }

        if (data.artists.isNotEmpty()) {
            item(key = "top-artists") {
                Column {
                    SectionHeader("热门表演者")
                    Spacer(Modifier.height(12.dp))
                    // TopArtistsPanel: ItemsStackPanel Orientation="Horizontal", Item Padding=4,
                    // CircleNavigationDisplayCardStyle Width="128" CornerRadius="60".
                    MotionRow(
                        posters = posterFeed(data.artists, 112.dp) { it.avatarUrl },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(data.artists.size) { index ->
                            val artist = data.artists[index]
                            MediaCard(
                                title = artist.name,
                                subtitle = "",
                                imageUrl = artist.avatarUrl,
                                circular = true, circularInset = 8.dp,
                                titleAlignment = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.width(128.dp),
                                onClick = { vm.push(Route.Artist(artist.id, artist)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** BrowseBanner.FromNetworkBanner sends resource IDs to native detail pages
 * before considering a web fallback. Inert banners have no click target. */
internal sealed interface BannerTarget {
    data class Detail(val route: Route) : BannerTarget
    data class Song(val id: Long) : BannerTarget
    data class Link(val address: String) : BannerTarget
}

internal fun BannerItem.target(): BannerTarget? {
    if (targetId > 0L) when (targetType) {
        1 -> return BannerTarget.Song(targetId)
        10 -> return BannerTarget.Detail(Route.Album(targetId))
        100 -> return BannerTarget.Detail(Route.Artist(targetId))
        1000 -> return BannerTarget.Detail(Route.Playlist(targetId))
    }
    if (url.isBlank()) return null
    val link = runCatching { URI(url.trim()) }.getOrNull() ?: return null
    if (link.host.isNullOrBlank() || (!link.scheme.equals("https", true) && !link.scheme.equals("http", true))) return null
    return BannerTarget.Link(link.toString())
}

private val bannerEasing = CubicBezierEasing(.6f, 0f, .4f, 1f)

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun BannerCarousel(vm: CirrusViewModel, banners: List<BannerItem>, modifier: Modifier = Modifier) {
    if (banners.isEmpty()) return
    val colors = LocalCirrusColors.current
    val uriHandler = LocalUriHandler.current
    val multiple = banners.size > 1
    // Keep a landing page and its visible neighbour on each side. Wrapping
    // from the last banner to the first then moves exactly one card forward.
    val inset = if (multiple) 2 else 0
    val pagerState = rememberPagerState(initialPage = inset) { banners.size + inset * 2 }
    fun realPage(index: Int) = (index - inset).mod(banners.size)
    LaunchedEffect(pagerState, banners.size) {
        if (!multiple) return@LaunchedEffect
        snapshotFlow { if (pagerState.isScrollInProgress) null else pagerState.currentPage }.collect { index ->
            if (index != null && index !in inset until inset + banners.size) {
                pagerState.scrollToPage(realPage(index) + inset)
            }
        }
    }
    val scope = rememberCoroutineScope()
    val hoverInput = remember { MutableInteractionSource() }
    val hovered by hoverInput.collectIsHoveredAsState()
    val input = remember { MutableInteractionSource() }
    val pressed by input.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val keyboardFocus = focused && LocalFluentInput.current.keyboardActive
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val page = realPage(pagerState.currentPage)
    val current = banners[page]
    val target = remember(current) { current.target() }
    fun activate(item: BannerItem, action: BannerTarget?) {
        when (action) {
            is BannerTarget.Detail -> vm.push(action.route)
            is BannerTarget.Song -> vm.playTracks(
                listOf(Track(action.id, item.title.ifBlank { "精选推荐" }, coverUrl = item.cover)),
                source = PlaybackSource(SourceKind.BrowseNew, title = "发现", artworkUrl = item.cover),
            )
            is BannerTarget.Link -> try {
                uriHandler.openUri(action.address)
            } catch (_: IllegalArgumentException) {
                vm.showToast("无法打开此链接")
            }
            null -> Unit
        }
    }
    val open = { activate(current, target) }
    val effects = LocalAdvancedEffects.current
    suspend fun move(direction: Int) {
        if (!multiple || pagerState.isScrollInProgress) return
        val index = (pagerState.currentPage + direction).coerceIn(0, pagerState.pageCount - 1)
        if (effects) pagerState.animateScrollToPage(index, animationSpec = tween(1_000, easing = bannerEasing))
        else pagerState.scrollToPage(index)
    }
    val turn by rememberUpdatedState<(Int) -> Unit> { direction -> scope.launch { move(direction) } }
    val autoRotate = effects && multiple && LocalPageVisible.current && LocalWindowInfo.current.isWindowFocused &&
        !hovered && !keyboardFocus && !pressed
    LaunchedEffect(banners, autoRotate) {
        if (!autoRotate) return@LaunchedEffect
        while (true) {
            delay(5_000)
            // Pointer entry pauses future rotations without stranding an
            // already moving panel between cards.
            scope.launch { move(1) }
        }
    }
    Column(modifier = modifier.listElementMotion(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().hoverable(hoverInput)
                .pointerInput(multiple, rtl) {
                    if (!multiple) return@pointerInput
                    val hitWidth = 48.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val point = down.position
                        if (point.x > hitWidth && point.x < size.width - hitWidth) return@awaitEachGesture
                        if (abs(point.y - size.height / 2f) > hitWidth / 2) return@awaitEachGesture
                        // Keep the gesture if the arrow receiving the press is
                        // removed when input changes from keyboard to touch.
                        // Observe before descendants consume or cancel the down.
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pointer = event.changes.singleOrNull { it.id == down.id } ?: break
                            val delta = pointer.position - point
                            if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) > abs(delta.x)) break
                            if (abs(delta.x) > viewConfiguration.touchSlop) {
                                pointer.consume()
                                turn(if ((delta.x > 0f) != rtl) -1 else 1)
                                break
                            }
                            if (!pointer.pressed) break
                        }
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (!multiple || event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
                    val down = event.type == KeyEventType.KeyDown
                    when (event.key) {
                        Key.DirectionRight -> if (down) turn(if (rtl) -1 else 1)
                        Key.DirectionLeft -> if (down) turn(if (rtl) 1 else -1)
                        Key.MoveHome, Key.MoveEnd -> if (down) {
                            val position = if (event.key == Key.MoveHome) 0 else banners.lastIndex
                            scope.launch { pagerState.scrollToPage(position + inset) }
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                },
        ) {
            // CirculatedFlipView: 8 dp between cards, 60 dp of leading and
            // trailing context on desktop, scaled down on a phone.
            val side = if (multiple) minOf(60.dp, maxWidth * .10f) else 0.dp
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = side),
                pageSpacing = 8.dp,
                modifier = Modifier.fillMaxWidth().clip(CardShape)
                    .semantics { stateDescription = "第${page + 1}张，共${banners.size}张" }
                    .onFocusChanged { focused = it.hasFocus }
                    .fluentFocusRing(input, CardShape)
                    .fluentSpaceKey(input, enabled = target != null, onClick = open)
                    .then(
                        if (target != null) Modifier.clickable(input, indication = null, role = Role.Button, onClick = open)
                        else Modifier.focusable(enabled = multiple, interactionSource = input)
                    ),
            ) { index ->
                val banner = banners[realPage(index)]
                // Peeking images have their own pointer target. Only the centre
                // card is keyboard-focusable and exposed as the current slide.
                val preview = if (index == pagerState.currentPage) Modifier else {
                    val previewInput = remember { MutableInteractionSource() }
                    Modifier.clearAndSetSemantics {}.focusProperties { canFocus = false }
                        .clickable(previewInput, indication = null) { activate(banner, banner.target()) }
                }
                Box(
                    modifier = preview.fillMaxWidth()
                        .aspectRatio(2.7f)
                        .clip(CardShape)
                        .background(colors.cardSecondary)
                        .border(1.dp, colors.stroke, CardShape),
                ) {
                    var tone by remember(banner.imageUrl) { mutableStateOf<Color?>(null) }
                    CirrusImage(
                        banner.imageUrl.ifBlank { banner.bigImageUrl }, banner.title, Modifier.fillMaxSize(), ContentScale.Fit,
                        // Coil's crossfade otherwise includes the square album placeholder
                        // in its intrinsic height. Let the wide card provide its own fill.
                        showPlaceholder = false,
                        onArtwork = if (banner.typeTitle.isNotBlank() && LocalAdvancedEffects.current) {
                            { bitmap -> tone = badgeTone(bitmap, bottom = true) }
                        } else null,
                    )
                    if (banner.typeTitle.isNotBlank()) {
                        PlaylistBadge(
                            banner.typeTitle,
                            Modifier.align(Alignment.BottomEnd).padding(8.dp),
                            accent = true,
                            artworkTone = tone,
                        )
                    }
                }
            }
            if (multiple) {
                for (direction in listOf(-1, 1)) {
                    androidx.compose.animation.AnimatedVisibility(
                        hovered || keyboardFocus,
                        modifier = Modifier.align(if (direction < 0) Alignment.CenterStart else Alignment.CenterEnd),
                        enter = fadeIn(tween(CONTROL_STATE_MS)), exit = fadeOut(tween(CONTROL_STATE_MS)),
                    ) {
                        FlipArrow(direction < 0, rtl) { turn(direction) }
                    }
                }
            }
        }
        if (multiple) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(banners.size) { index ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .size(if (index == page) 6.dp else 4.dp)
                            .clip(CircleShape)
                            .background(
                                if (index == page) colors.accent
                                else colors.textTertiary.copy(alpha = 0.35f)
                            )
                    )
                }
            }
        }
    }
}

/** CirculatedFlipView.xaml draws a 16 × 38 chevron button, inset by 16.
 * Keep the Android hit target larger while preserving one tab stop for the pager. */
@Composable
private fun FlipArrow(previous: Boolean, rtl: Boolean, onClick: () -> Unit) {
    val colors = LocalCirrusColors.current
    val input = remember { MutableInteractionSource() }
    val pressed by input.collectIsPressedAsState()
    val hovered by input.collectIsHoveredAsState()
    val description = if (previous) "上一张" else "下一张"
    val scale by animateFloatAsState(if (pressed) .8f else 1f, tween(CONTROL_STATE_MS), label = "flipButton")
    Box(
        Modifier.size(48.dp).focusProperties { canFocus = false }
            .semantics { contentDescription = description }
            .fluentTooltip(description, input)
            .clickable(input, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(16.dp, 38.dp).clip(ControlShape)
                .background(colors.flyout.copy(alpha = if (hovered || colors.highContrast) 1f else .86f))
                .border(1.dp, colors.controlStroke, ControlShape),
            contentAlignment = Alignment.Center,
        ) {
            FluentChevron(
                expanded = false,
                modifier = Modifier.rotate(if (previous != rtl) 90f else -90f).scale(scale),
                tint = if (pressed) colors.textSecondary else colors.textPrimary,
            )
        }
    }
}

/**
 * `ChartNavigationDisplayCardStyle`: RootGrid Padding=4 ColumnSpacing=4, square bordered cover,
 * title 14 Medium + subtitle 12 Secondary, Height=60 (card Width=240, CornerRadius=4).
 */
@Composable
private fun ChartCard(chart: ChartRef, onClick: () -> Unit) {
    val colors = LocalCirrusColors.current
    val input = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier.listElementMotion()
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(ControlShape)
            .fluentSubtleFill(input)
            .fluentFocusRing(input)
            .fluentSpaceKey(input, onClick = onClick)
            .clickable(input, indication = null, role = Role.Button, onClick = onClick)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(ControlShape)
                .background(colors.cardSecondary)
                .border(1.dp, colors.stroke, ControlShape),
        ) {
            CirrusImage(chart.coverUrl, chart.name, Modifier.fillMaxSize(), ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = chart.name,
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = chart.updateFrequency.ifBlank { "网易云排行榜" },
                color = colors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
