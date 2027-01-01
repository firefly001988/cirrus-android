package dev.cirrus.port.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ApiException
import dev.cirrus.port.data.ArtistAlbumGroup
import dev.cirrus.port.data.ArtistDetail
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.artistGroup
import dev.cirrus.port.data.headerSubtitle
import dev.cirrus.port.data.loadAlbumPages
import dev.cirrus.port.data.releaseYear
import kotlinx.coroutines.launch

@Composable
fun ArtistDetailScreen(vm: CirrusViewModel, route: Route.Artist) {
    val loader = rememberLoader(route.id, vm.profile?.userId) { vm.api.getArtistDetail(route.id) }
    Box(Modifier.fillMaxSize()) {
        when (val state = loader.state) {
            LoadState.Loading -> FluentProgressBar(Modifier.align(Alignment.TopCenter))
            is LoadState.Error -> ErrorView(state.message, loader.retry, Modifier.align(Alignment.Center))
            is LoadState.Success -> ArtistPage(vm, state.value)
        }
    }
}

/** Publish the header and tracks first. The catalogue and related artists can finish independently. */
@Composable
private fun ArtistPage(vm: CirrusViewModel, initial: ArtistDetail) {
    val id = initial.artist.id
    var albums by remember(id) { mutableStateOf(initial.albums) }
    var similar by remember(id) { mutableStateOf(initial.similar) }
    var needsLogin by remember(id) { mutableStateOf(false) }
    var albumError by remember(id) { mutableStateOf(false) }
    var retry by remember(id) { mutableIntStateOf(0) }
    LaunchedEffect(id, retry) {
        albumError = false
        val (_, error) = safeCall(Unit) {
            loadAlbumPages(fetch = { vm.api.getArtistAlbums(id, it) }) { albums = it }
        }
        albumError = error != null
    }
    LaunchedEffect(id, vm.profile?.userId) {
        val (items, error) = safeCall(emptyList<ArtistRef>()) { vm.api.getSimilarArtists(id) }
        similar = items
        needsLogin = (error as? ApiException)?.code == 301
    }
    ArtistDetailContent(
        vm, initial.copy(albums = albums, similar = similar),
        retryAlbums = if (albumError) ({ retry += 1 }) else null,
        similarNeedsLogin = needsLogin,
    )
}

@Composable
internal fun ArtistDetailContent(
    vm: CirrusViewModel,
    detail: ArtistDetail,
    retryAlbums: (() -> Unit)? = null,
    similarNeedsLogin: Boolean = false,
) {
    val artist = detail.artist
    val subtitle = remember(artist, detail.aliases, detail.trackCount, detail.albumCount) { detail.headerSubtitle() }
    val catalogue = remember(detail.albums) { detail.albums.groupBy { it.artistGroup } }
    val source = remember(artist) { PlaybackSource(SourceKind.Artist, artist.id, artist.name, artist.avatarUrl) }
    val tracks = detail.tracks
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var following by remember(artist.id, detail.following) { mutableStateOf(detail.following) }
    var updating by remember(artist.id) { mutableStateOf(false) }
    val toggleFollow: () -> Unit = {
        if (!vm.isLoggedIn) {
            vm.showLogin = true
        } else if (!updating) {
            updating = true
            val next = !following
            scope.launch {
                try {
                    val success = safeCall(false) { vm.api.setArtistFollowed(artist.id, next) }.first
                    if (success) following = next
                    vm.showToast(when {
                        !success -> "未能更改关注状态，请稍后重试"
                        next -> "已关注${artist.name}"
                        else -> "已取消关注${artist.name}"
                    })
                } finally { updating = false }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val paneWidth = maxWidth
        val inset = if (paneWidth < 420.dp) 12.dp else 16.dp
        val innerWidth = paneWidth - inset * 2
        val narrow = innerWidth < 560.dp
        val actions: @Composable () -> Unit = {
            ArtistActions(vm, artist, following, updating, toggleFollow, showIcon = paneWidth >= 292.dp)
        }
        val avatar = minOf(if (narrow) 144.dp else 200.dp, (maxHeight * 0.38f).coerceAtLeast(96.dp))
        val titleHeight = with(LocalDensity.current) { (if (narrow) 34.sp else 42.sp).toDp() }
        val lines = artistSubtitleLines(subtitle, innerWidth)
        val subtitleHeight = with(LocalDensity.current) { 19.sp.toDp() * lines.size }
        val actionsTop = avatar + 8.dp + titleHeight + subtitleHeight + 8.dp
        val actionHeight = with(LocalDensity.current) { maxOf(40.dp, 20.sp.toDp() + 8.dp) }
        val separateActions = narrow || tracks.isEmpty()
        val heroHeight = actionsTop + if (separateActions) actionHeight + 12.dp else 0.dp
        val spacing = 16.dp
        val firstSection = heroHeight + if (tracks.isEmpty()) spacing else 0.dp
        val collapse = (firstSection + PAGE_HEADER_TOP - PAGE_CONTENT_TOP).coerceAtLeast(1.dp)
        val density = LocalDensity.current
        val estimated = with(density) { heroHeight.roundToPx() + if (tracks.isEmpty()) 0 else actionHeight.roundToPx() }
        var headerPx by remember(estimated, paneWidth) { mutableIntStateOf(estimated) }
        MotionColumn(
            scrollAnchor = pageScrollAnchor(collapse, PAGE_HEADER_HEIGHT, with(density) { headerPx.toDp() } + spacing),
            state = list, modifier = Modifier.fillMaxSize().recordBackdrop(LocalPageBackdrop.current),
            contentPadding = PaddingValues(start = inset, end = inset, top = 16.dp, bottom = PlayerBarReserve),
            verticalArrangement = Arrangement.spacedBy(spacing),
        ) {
            item(key = "artist-header") {
                Column(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }) {
                    // The list reserves the expanded header's footprint throughout the transition.
                    Spacer(Modifier.height(heroHeight))
                    if (tracks.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = actionHeight),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SectionHeader("热门歌曲", Modifier.weight(1f))
                            FluentButton(
                                "播放全部", { vm.playTracks(tracks, 0, source) }, primary = true,
                                leadingGlyph = Glyphs.Play, compact = narrow, minHeight = 32.dp, fontSize = 14.sp,
                            )
                        }
                    }
                }
            }
            if (tracks.isNotEmpty()) {
                item(key = "artist-tracks") {
                    TrackListFrame {
                        HorizontalTrackGrid(
                            onNavigate = vm::push,
                            tracks = tracks, onPlay = { vm.playTracks(tracks, it, source) },
                            onMore = { track, anchor -> vm.openTrackMenu(track, anchor) },
                            isCurrent = { vm.playback.currentTrackId == it },
                            isPlaying = vm.playback.isPlaying,
                            itemWidth = (innerWidth - 24.dp).coerceIn(160.dp, 400.dp),
                            metadata = TrackMetadata.Album,
                        )
                    }
                }
            }
            ArtistAlbumGroup.entries.forEach { group ->
                val albums = catalogue[group].orEmpty()
                if (albums.isNotEmpty()) item(key = group.name) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader(group.title)
                        ArtistReleases(vm, albums, if (narrow) 148.dp else 200.dp)
                    }
                }
            }
            if (retryAlbums != null) item(key = "retry-albums") {
                FluentButton("重新加载专辑", retryAlbums, compact = true)
            }
            if (artist.description.isNotBlank() || detail.similar.isNotEmpty() || similarNeedsLogin) item(key = "artist-info") {
                ArtistInfo(vm, artist.description, detail.similar, innerWidth, similarNeedsLogin)
            }
        }
        ArtistHeader(
            artist, lines, list, paneWidth, innerWidth, narrow, avatar, titleHeight, subtitleHeight, actionHeight, collapse,
            Modifier.align(Alignment.TopCenter), actions,
        )
    }
}

/** Keep the complete song and album counts when aliases no longer fit
 * beside them. Each part is measured in the actual display font. */
@Composable
private fun artistSubtitleLines(subtitle: String, width: Dp): List<String> {
    if (subtitle.isBlank()) return emptyList()
    val measurer = rememberTextMeasurer()
    val pixels = with(LocalDensity.current) { width.roundToPx() }
    val style = LocalTextStyle.current.copy(fontSize = 13.sp, lineHeight = 19.sp)
    return remember(measurer, subtitle, pixels, style) {
        fun fits(label: String) = measurer.measure(label, style, softWrap = false).size.width <= pixels
        if (fits(subtitle)) return@remember listOf(subtitle)
        val parts = subtitle.split("  |  ", limit = 2)
        val counts = parts.last()
        buildList {
            if (parts.size > 1) add(parts.first())
            if (!fits(counts) && "首歌曲 · " in counts) addAll(counts.split(" · ", limit = 2))
            else add(counts)
        }
    }
}

/** The same avatar, title and controls move into the acrylic row when the first section reaches it. */
@Composable
private fun ArtistHeader(
    artist: ArtistRef,
    subtitleLines: List<String>,
    list: LazyListState,
    paneWidth: Dp,
    innerWidth: Dp,
    narrow: Boolean,
    avatar: Dp,
    titleHeight: Dp,
    subtitleHeight: Dp,
    actionHeight: Dp,
    collapse: Dp,
    modifier: Modifier,
    actions: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val travel = with(density) { collapse.roundToPx() }
    val collapsed by remember(list, travel) {
        derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset >= travel }
    }
    val (progress, acrylic) = headerTransition(collapsed)
    val compactWidth = if (narrow) paneWidth - 16.dp else minOf(paneWidth, PAGE_HEADER_MAX_WIDTH) - 64.dp
    val width = lerpDp(innerWidth, compactWidth, progress)
    val pad = if (narrow) 10.dp else 16.dp
    val compactAvatar = when {
        paneWidth < 280.dp -> 36.dp
        narrow -> 40.dp
        else -> 50.dp
    }
    // Interpolate the two endpoints in the same 400 ms layout clock as
    // the other detail headers. Easing the already-eased progress again
    // made the outer controls overshoot the narrowing card on wide screens.
    var actionWidth by remember(artist.id) { mutableIntStateOf(0) }
    val buttons = with(density) { actionWidth.toDp() }
    val side = lerpDp(avatar, compactAvatar, progress)
    val avatarX = lerpDp((innerWidth - avatar) / 2, pad, progress)
    val avatarY = (PAGE_HEADER_HEIGHT - compactAvatar) / 2 * progress
    val actionShift = ((compactWidth - buttons) / 2 - pad) * progress

    // The name starts below the avatar. It can move into the same row
    // once there is room between the moving image and the actions.
    val gap = 8.dp
    val expandedSize = if (narrow) 26.sp else 32.sp
    val compactSize = if (narrow) 17.sp else 24.sp
    val measurer = rememberTextMeasurer()
    val nameStyle = LocalTextStyle.current.copy(fontSize = expandedSize, fontWeight = FontWeight.SemiBold)
    // Use the expanded text width for the origin. Recentring the name on
    // every font-size change would move its leading edge in the wrong direction.
    val nameWidth = remember(artist.name, measurer, nameStyle, density) {
        with(density) { measurer.measure(artist.name, nameStyle, maxLines = 1, softWrap = false).size.width.toDp() }
    }
    val expandedStart = ((innerWidth - nameWidth) / 2).coerceAtLeast(0.dp)
    val compactStart = pad + compactAvatar + gap
    val compactEnd = pad + buttons + gap
    val room = (compactWidth - compactStart - compactEnd).coerceAtLeast(1.dp)
    val overlap = (avatar + buttons) / 2 + gap * 2
    val reserve = minOf(maxOf(avatar, nameWidth), room * (2f / 3f))
    val join = (overlap + reserve) / (overlap + room)
    val stacked = (progress / join).coerceAtMost(1f)
    val lift = ((progress - join) / (1f - join)).coerceIn(0f, 1f)
    // Interpolate to the two edges at the meeting point, then follow them.
    // Multiplying the moving edges by progress causes a sideways wobble.
    fun titleInset(size: Dp, start: Dp, end: Dp): Dp {
        val atJoin = lerpDp((innerWidth + size) / 2 + gap, end, join)
        return lerpDp(lerpDp(start, atJoin, stacked), end, lift)
    }
    val nameStart = titleInset(avatar, expandedStart, compactStart)
    val nameEnd = titleInset(buttons, 0.dp, compactEnd)
    val compactLine = with(density) { (compactSize.value + 8f).sp.toDp() }
    val nameHeight = lerpDp(titleHeight, compactLine, progress) + (PAGE_HEADER_HEIGHT - compactLine) * lift
    val titleTop = avatarY + side + gap * (1f - progress) - (PAGE_HEADER_HEIGHT + compactAvatar) / 2 * lift
    val actionInset = (PAGE_HEADER_HEIGHT - actionHeight) / 2
    val rowTop = titleTop + nameHeight + (subtitleHeight + gap) * (1f - progress) - (PAGE_HEADER_HEIGHT - actionInset) * lift
    Box(
        modifier.offset(y = PAGE_HEADER_TOP)
            .width(width).height(rowTop + actionHeight + actionInset * lift)
            .translatedHeader {
                val scroll = if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset else travel
                // Only compensate the distance still scrolled. A fast return to
                // the top must not carry the compact actions over Play All.
                -scroll.coerceIn(0, travel) * (1f - progress)
            }
            // On wide screens the fully expanded action row shares its
            // sides with the list's Play All button.
            .then(if (narrow || collapsed || progress > 0f) Modifier.headerInput(list) else Modifier),
    ) {
        if (acrylic > 0f) AcrylicSurface(
            modifier = Modifier.matchParentSize().graphicsLayer { alpha = acrylic },
            source = LocalPageBackdrop.current,
        ) {}
        Box(Modifier.offset(x = avatarX, y = avatarY)) { ArtistAvatar(artist, side) }
        Box(
            Modifier.offset(y = titleTop).fillMaxWidth().height(nameHeight)
                .padding(start = nameStart, end = nameEnd),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                artist.name, modifier = Modifier.semantics { heading() }, color = LocalCirrusColors.current.textPrimary,
                style = nameStyle,
                fontSize = lerp(expandedSize, compactSize, progress),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (subtitleHeight > 0.dp) {
            val subtitleTop = titleTop + nameHeight
            val available = (rowTop - subtitleTop).coerceAtLeast(0.dp)
            CollapsingReveal(
                visible = !collapsed,
                collapseProgress = maxOf(progress, 1f - available / subtitleHeight),
                modifier = Modifier.offset(y = subtitleTop),
            ) {
                if (progress < 1f) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    subtitleLines.forEach { line ->
                        Text(
                            line, color = LocalCirrusColors.current.textSecondary, fontSize = 13.sp,
                            lineHeight = 19.sp, maxLines = 1, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Box(
            Modifier.offset(y = rowTop).fillMaxWidth().height(actionHeight),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.offset(x = actionShift).onSizeChanged { actionWidth = it.width }) { actions() }
        }
    }
}

@Composable
private fun ArtistAvatar(artist: ArtistRef, size: Dp) {
    val colors = LocalCirrusColors.current
    CirrusImage(
        artist.avatarUrl, "表演者头像",
        Modifier.size(size).clip(CircleShape).background(colors.cardSecondary).border(1.dp, colors.stroke, CircleShape),
        ContentScale.Crop,
    )
}

@Composable
private fun ArtistActions(
    vm: CirrusViewModel,
    artist: ArtistRef,
    following: Boolean,
    updating: Boolean,
    toggleFollow: () -> Unit,
    showIcon: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        FluentButton(
            if (following) "已关注" else "关注", toggleFollow, enabled = !updating,
            primary = !following, leadingGlyph = if (following && showIcon) Glyphs.Checkmark else null,
            leadingIcon = if (!following && showIcon) Icons.Rounded.Add else null,
            compact = true, minHeight = 32.dp, fontSize = 14.sp,
        )
        DetailMoreButton(vm, "https://music.163.com/artist?id=${artist.id}", "表演者菜单", menuWidth = 250.dp)
    }
}

/** Home and End belong to the release row when one of its cards has focus.
 * A distant card is only composed once the horizontal list has reached it. */
@Composable
private fun ArtistReleases(vm: CirrusViewModel, albums: List<AlbumRef>, side: Dp) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var pending by remember(albums) { mutableIntStateOf(-1) }
    MotionRow(
        state = list,
        posters = posterFeed(albums, side) { it.coverUrl },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.onPreviewKeyEvent { event ->
            if (event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
            val destination = when (event.key) {
                Key.MoveHome -> 0
                Key.MoveEnd -> albums.lastIndex
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                scope.launch {
                    list.scrollToItem(destination)
                    pending = destination
                }
            }
            true
        },
    ) {
        itemsIndexed(albums, key = { _, album -> album.id }) { index, album ->
            val requester = remember { FocusRequester() }
            ArtistAlbum(vm, album, side, Modifier.focusRequester(requester))
            if (pending == index) LaunchedEffect(index) {
                requester.requestFocus()
                pending = -1
            }
        }
    }
}

@Composable
private fun ArtistAlbum(vm: CirrusViewModel, album: AlbumRef, side: Dp, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val hovering = interaction.contentHovered()
    var focused by remember(album.id) { mutableStateOf(false) }
    var menu by remember(album.id) { mutableStateOf(false) }
    var starting by remember(album.id) { mutableStateOf(false) }
    MediaCard(
        title = album.name, subtitle = remember(album.publishTime) { album.releaseYear() },
        imageUrl = album.coverUrl, explicit = album.explicit,
        modifier = modifier.width(side).hoverable(interaction).onFocusChanged { focused = it.hasFocus },
        onClick = { vm.push(Route.Album(album.id, album)) },
        onLongClick = { menu = true },
        artworkOverlay = {
            val visible = hovering || menu || (focused && LocalFluentInput.current.keyboardActive)
            AnimatedVisibility(
                visible, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                enter = fadeIn(tween(CONTROL_STATE_MS)), exit = fadeOut(tween(CONTROL_STATE_MS)),
            ) {
                AlbumOverlayButton(Glyphs.Play, "播放${album.name}") {
                    if (!starting) {
                        starting = true
                        scope.launch {
                            try {
                                val result = safeCall(null) { vm.api.getAlbumDetail(album.id) }.first
                                if (result == null) vm.showToast("暂时无法加载专辑")
                                else vm.playTracks(result.tracks, 0, PlaybackSource(SourceKind.Album, album.id, album.name, album.coverUrl))
                            } finally { starting = false }
                        }
                    }
                }
            }
            // Keep the anchor mounted throughout the popup's exit, including on touch devices.
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(32.dp)) {
                AnimatedVisibility(visible, enter = fadeIn(tween(CONTROL_STATE_MS)), exit = fadeOut(tween(CONTROL_STATE_MS))) {
                    AlbumOverlayButton(Glyphs.MoreHorizontal, "专辑菜单") { menu = true }
                }
                ShareLinkMenu(vm, "https://music.163.com/album?id=${album.id}", menu, { menu = false }, 250.dp)
            }
        },
    )
}

@Composable
private fun AlbumOverlayButton(glyph: String, description: String, onClick: () -> Unit) {
    val input = remember { MutableInteractionSource() }
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.46f))
            .fluentSubtleFill(input, dark = true, shape = CircleShape)
            .fluentFocusRing(input, shape = CircleShape, dark = true)
            .fluentTooltip(description, input, dark = true)
            .fluentSpaceKey(input, onClick = onClick)
            .clickable(input, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { CirrusIcon(glyph, tint = Color.White, size = 16.dp) }
}

@Composable
private fun ArtistInfo(
    vm: CirrusViewModel,
    description: String,
    similar: List<ArtistRef>,
    width: Dp,
    needsLogin: Boolean,
) {
    val about: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader("简介")
            DescriptionFlyout(description, artist = true)
        }
    }
    val related: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader("相似表演者")
            if (needsLogin) {
                FluentButton("登录后查看", { vm.showLogin = true }, compact = true, minHeight = 32.dp)
            } else MotionRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                posters = posterFeed(similar, if (width < 420.dp) 96.dp else 112.dp) { it.avatarUrl },
            ) {
                items(similar, key = { it.id }) { other ->
                    MediaCard(
                        title = other.name, subtitle = "", imageUrl = other.avatarUrl,
                        circular = true, titleAlignment = TextAlign.Center,
                        modifier = Modifier.width(if (width < 420.dp) 104.dp else 128.dp),
                        circularInset = if (width < 420.dp) 4.dp else 8.dp,
                        onClick = { vm.push(Route.Artist(other.id, other)) },
                    )
                }
            }
        }
    }
    when {
        description.isBlank() -> related()
        similar.isEmpty() && !needsLogin -> about()
        width < 620.dp -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { about(); related() }
        else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(minOf(600.dp, (width - 12.dp) * 0.4f))) { about() }
            Box(Modifier.weight(1f)) { related() }
        }
    }
}
