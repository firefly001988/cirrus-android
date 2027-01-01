package dev.cirrus.port.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.UserProfile
import dev.cirrus.port.data.formatPlayCount
import dev.cirrus.port.groupPlaylists
import dev.cirrus.port.listeningChartTitle
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal data class ProfileData(
    val user: UserProfile,
    val playlists: List<PlaylistRef>,
    val loading: Boolean = false,
    val playlistError: Boolean = false,
    val playlistRevision: Int = 0,
)

@Composable
fun ProfileScreen(vm: CirrusViewModel, route: Route.User) {
    val own = route.id == vm.profile?.userId
    val loader = rememberLoader(route.id, own) {
        vm.api.getUserDetail(route.id) ?: throw dev.cirrus.port.data.ApiException("用户不存在或已无法访问")
    }
    Box(Modifier.fillMaxSize()) {
        when (val state = loader.state) {
            LoadState.Loading -> FluentProgressBar(Modifier.align(Alignment.TopCenter))
            is LoadState.Error -> ErrorView(state.message, loader.retry, Modifier.align(Alignment.Center).padding(top = 56.dp))
            is LoadState.Success -> if (own) {
                ProfileContent(
                    vm, ProfileData(
                        state.value, vm.playlistLibrary.all, loading = vm.playlistsLoading,
                        playlistError = vm.playlistLoadError, playlistRevision = vm.playlistRevision,
                    ),
                )
            } else PublicProfileContent(vm, state.value)
        }
        // UserDetailView.xaml has no page header row: back navigation is in MainWindow TitleBar.
    }
}

/** A visitor's list is independent from quick access. Keep earlier pages on
 * screen if a later request fails, and retry the profile that is being viewed. */
@Composable
internal fun PublicProfileContent(
    vm: CirrusViewModel,
    user: UserProfile,
    load: suspend (Long, (List<PlaylistRef>) -> Unit) -> List<PlaylistRef> = vm.api::getUserPlaylists,
) {
    var playlists by remember(user.userId) { mutableStateOf(emptyList<PlaylistRef>()) }
    var revision by remember(user.userId) { mutableIntStateOf(0) }
    val request = rememberLoader(user.userId) {
        var firstPage = true
        fun publish(items: List<PlaylistRef>) {
            playlists = items
            if (firstPage) revision++
            firstPage = false
        }
        val result = load(user.userId) { page ->
            if (page.size > playlists.size) publish(page)
        }
        publish(result)
    }
    ProfileContent(
        vm, ProfileData(
            user, playlists, loading = request.state is LoadState.Loading,
            playlistError = request.state is LoadState.Error, playlistRevision = revision,
        ),
        retryPlaylists = request.retry,
    )
}

private sealed interface PreferenceSlot {
    data object TopChart : PreferenceSlot
    data class Playlist(val playlist: PlaylistRef) : PreferenceSlot
}

/** `UserDetailViewModel.OnSizeChanged`: Ceiling((width - 16) / 240) cards per row. */
internal fun upstreamCardColumns(width: Dp): Int = fitCardColumns(width, 240.dp)

/** `LibraryViewModel.FitCardWidth`: width / Ceiling((width - 16) / maxCardWidth). */
internal fun fitCardColumns(width: Dp, maxCardWidth: Dp): Int =
    kotlin.math.ceil((width - 16.dp).value / maxCardWidth.value).toInt().coerceAtLeast(1)

/**
 * LibraryView and ChartView use a single Segmented control. Keep the selected
 * item's 3 dp indicator independent of text measurement and outside reflow.
 */
@Composable
internal fun CollectionSegments(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    itemWidth: Dp,
    icons: List<String> = emptyList(),
) {
    val colors = LocalCirrusColors.current
    val indicator = animateDpAsState(
        (itemWidth + 1.dp) * selected + (itemWidth - 20.dp) / 2,
        tween(LAYOUT_IMPLICIT_MS, easing = FLYOUT_EASING), label = "collectionIndicator",
    )
    val showIcons = icons.size == labels.size && itemWidth >= with(LocalDensity.current) { 14.sp.toDp() * 3 } + 26.dp
    Box(
        Modifier.height(maxOf(32.dp, with(LocalDensity.current) { 20.sp.toDp() } + 12.dp))
            .clip(ControlShape).background(if (colors.isDark) colors.controlFillTertiary else colors.cardTertiary)
            .border(1.dp, colors.controlStroke, ControlShape),
    ) {
        Row(Modifier.selectableGroup()) {
            labels.forEachIndexed { index, label ->
                val active = selected == index
                val input = remember { MutableInteractionSource() }
                var clipped by remember(label) { mutableStateOf(false) }
                Row(
                    Modifier.width(itemWidth).fillMaxHeight().clip(ControlShape)
                        .background(if (active) colors.controlFill else Color.Transparent)
                        .fluentSubtleFill(input).fluentFocusRing(input)
                        .fluentTooltip(label, input, enabled = clipped)
                        .fluentSpaceKey(input) { if (!active) onSelect(index) }
                        .selectable(
                            selected = active, interactionSource = input, indication = null, role = Role.Tab,
                            onClick = { if (!active) onSelect(index) },
                        )
                        .padding(bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                ) {
                    if (showIcons) CirrusIcon(icons[index], size = 14.dp, tint = colors.textPrimary)
                    Text(
                        label, color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { clipped = it.isLineEllipsized(0) },
                    )
                }
                if (index < labels.lastIndex) {
                    Spacer(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 8.dp).background(colors.controlStroke))
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomStart)
                .offset { IntOffset(indicator.value.roundToPx(), -2.dp.roundToPx()) }
                .width(20.dp).height(3.dp).clip(RoundedCornerShape(1.5.dp)).background(colors.accent),
        )
    }
}

/** UserDetailView groups music preferences, created playlists and collected
 * playlists beneath a single folding profile header. */
@Composable
internal fun ProfileContent(
    vm: CirrusViewModel,
    data: ProfileData,
    retryPlaylists: () -> Unit = vm::refreshPlaylists,
) {
    val user = data.user
    val library = remember(user.userId, data.playlists) { groupPlaylists(user.userId, data.playlists) }
    val profileCreated = remember(library) { library.profileCreated }
    val preferenceSlots = buildList<PreferenceSlot> {
        if (user.userId > 0L) add(PreferenceSlot.TopChart)
        addAll(library.preferences.map { PreferenceSlot.Playlist(it) })
    }
    var showCreated by rememberSaveable(user.userId) { mutableStateOf(true) }
    var showCollected by rememberSaveable(user.userId) { mutableStateOf(true) }
    val state = rememberLazyListState()
    val expandedHeight = with(LocalDensity.current) {
        USER_HEADER_COLLAPSE + (20.sp.toDp() - 20.dp).coerceAtLeast(0.dp) * 7
    }
    val travel = expandedHeight - PAGE_HEADER_HEIGHT
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val compact = usesNarrowDetailHeader(maxWidth)
        val available = maxWidth - 32.dp
        val columns = if (compact) galleryColumns(available, circular = false) else upstreamCardColumns(available)
        val gap = 16.dp
        val pinnedHeight = PAGE_HEADER_TOP + PAGE_HEADER_HEIGHT
        val headerSpace = expandedHeight + 24.dp - pinnedHeight
        // Each square cover and the gap above it provide a lower bound on row height.
        val minRow = (available + gap) / columns
        val created = rememberPlaylistReveal(user.userId, showCreated, state, minRow)
        val collected = rememberPlaylistReveal(user.userId, showCollected, state, minRow)
        MotionColumn(
            state = state,
            refreshKey = data.playlistRevision,
            scrollAnchor = pageScrollAnchor(travel, PAGE_HEADER_HEIGHT, headerSpace),
            modifier = Modifier.fillMaxSize().recordBackdrop(LocalPageBackdrop.current),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pinnedHeight, bottom = PlayerBarReserve),
        ) {
            // LazyColumn anchors the first key below its top padding. Only
            // the pinned bar stays fixed. The expanding part scrolls away,
            // so reopening a section cannot pin the *following* row and
            // push the heading the user just tapped behind the header.
            item("profile-header-space") {
                Spacer(Modifier.height(headerSpace))
            }
            if (preferenceSlots.isNotEmpty()) {
                item(key = "taste-header") {
                    Text(
                        "音乐偏好", color = LocalCirrusColors.current.textSecondary,
                        fontSize = if (compact) 18.sp else 24.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() },
                    )
                }
                item(key = "taste-grid") {
                    CardGrid(preferenceSlots, columns, Modifier.padding(top = gap), horizontalGap = gap, verticalGap = gap) { slot ->
                        when (slot) {
                            PreferenceSlot.TopChart -> TopChartCard(vm, user)
                            is PreferenceSlot.Playlist -> PlaylistCard(vm, slot.playlist)
                        }
                    }
                }
            }
            var nextGap = if (preferenceSlots.isEmpty()) 0.dp else gap
            fun section(
                title: String, entries: List<PlaylistRef>, open: Boolean,
                reveal: PlaylistReveal, toggle: () -> Unit,
            ) {
                if (entries.isEmpty()) return
                val top = nextGap
                nextGap = gap
                item("heading-$title") {
                    PlaylistHeading(title, entries.size, open, toggle, small = false, topGap = top)
                }
                val rows = (entries.size + columns - 1) / columns
                playlistRows(reveal, rows, gap, key = { "row-$title-${entries[it * columns].id}" }) { index ->
                    val first = index * columns
                    val row = entries.subList(first, minOf(first + columns, entries.size))
                    CardGrid(row, columns, horizontalGap = gap) { PlaylistCard(vm, it) }
                }
            }
            section("创建的歌单", profileCreated, showCreated, created) { showCreated = !showCreated }
            section("收藏的歌单", library.collected, showCollected, collected) { showCollected = !showCollected }
            if (data.playlistError) {
                item("retry-playlists") {
                    Column(Modifier.padding(top = nextGap).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (library.all.isEmpty()) "暂时无法加载歌单。" else "部分歌单加载失败。",
                            color = LocalCirrusColors.current.textSecondary, fontSize = 14.sp, lineHeight = 20.sp,
                        )
                        LinkButton("重新加载歌单", retryPlaylists, leadingGlyph = Glyphs.ArrowSync)
                    }
                }
            } else if (data.loading) {
                item("loading-playlists") { LoadingView(Modifier.fillMaxWidth().padding(top = nextGap).height(84.dp)) }
            } else if (preferenceSlots.isEmpty() && library.all.isEmpty()) {
                item(key = "empty") {
                    StateView(
                        title = "还没有歌单",
                        description = "创建或收藏的歌单会显示在这里。",
                        glyph = Glyphs.Collections,
                    )
                }
            }
        }
        ProfileHeader(vm, user, state, expandedHeight, travel)
    }
}

private val USER_HEADER_COLLAPSE = 232.dp

/**
 * UserDetailView.xaml ViewHeader + UserDetailView.xaml.cs UpdateHeaders:
 * - expanded: Margin 16 / Padding 16 / ColumnSpacing 16, avatar 200, nickname 32, bio/social/actions
 *   visible, border (0,0,W-32,232) transparent;
 * - compact: avatar 50, nickname 24, 76 dp acrylic bar. Keep that height
 *   out of the scroll distance so the first group remains accessible.
 */
@Composable
private fun ProfileHeader(vm: CirrusViewModel, user: UserProfile, list: LazyListState, expandedHeight: Dp, travel: Dp) {
    val parallaxY = rememberPageOffset(list, travel)
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current
    val collapsePx = with(density) { travel.toPx() }
    // Use the first visible item offset, including the leading content padding.
    val collapsed by remember(parallaxY, collapsePx) {
        derivedStateOf { parallaxY.value <= -(collapsePx - 0.5f) }
    }
    val (progress, acrylicAlpha) = headerTransition(collapsed)
    // Reserve the same extra text space in the list and in the expanded header.
    val revealPx = with(density) { SHOW_TRANSLATION_Y.roundToPx() }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp + expandedHeight)
            .zIndex(2f),
    ) {
        val paneWidth = maxWidth
        val expandedWidth = paneWidth - 32.dp
        val narrow = usesNarrowDetailHeader(paneWidth)
        val compactWidth = minOf(paneWidth, 1000.dp) - if (narrow) 32.dp else 64.dp
        val headerWidth = lerpDp(expandedWidth, compactWidth, progress)
        val boxHeight = lerpDp(expandedHeight, 76.dp, progress)
        val spacing = lerpDp(if (narrow) 12.dp else 16.dp, 8.dp, progress)
        val avatarSize = lerpDp(if (narrow) minOf(narrowCoverSize(paneWidth), 76.dp) else 200.dp, 50.dp, progress)
        val nameSize = if (narrow) 20f - 2f * progress else 32f - 8f * progress
        val padTop = lerpDp(16.dp, 12.dp, progress)
        val padBottom = lerpDp(16.dp, 14.dp, progress)
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 16.dp)
                .width(headerWidth)
                .height(boxHeight)
                .translatedHeader { parallaxY.value * (1f - progress) }
                .headerInput(list),
        ) {
            if (acrylicAlpha > 0f) {
                AcrylicSurface(
                    modifier = Modifier.matchParentSize().graphicsLayer { alpha = acrylicAlpha },
                    source = LocalPageBackdrop.current,
                ) {}
            }
            val avatar: @Composable () -> Unit = {
                Box(
                    modifier = Modifier
                        .size(avatarSize)
                        .clip(CircleShape)
                        .background(colors.cardSecondary),
                ) {
                    CirrusImage(user.avatarUrl, user.nickname, Modifier.fillMaxSize(), ContentScale.Crop, R.drawable.menu_anonymous_person)
                }
            }
            val level: @Composable () -> Unit = {
                if (user.level > 0) {
                    // SubtleFillColorSecondary: 6% of text color (visible 8×2 rounded pill).
                    Text(
                        text = "Lv.${user.level}",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.textPrimary.copy(alpha = 0.06f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            val details: @Composable () -> Unit = {
                ProfileBioFlyout(user.nickname, user.signature, narrow, available = !collapsed)
                Row(
                    modifier = Modifier.offset(x = (-4).dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SocialStat("${user.following}", "正在关注")
                    SocialStat("${user.followers}", "关注者")
                }
            }
            if (narrow) {
                // Keep the nickname next to the avatar. Bio and counts get the full second row
                // instead of being squeezed into the last few dp of a desktop-width header.
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = padTop),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing),
                    ) {
                        avatar()
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                user.nickname, color = colors.textPrimary, fontSize = nameSize.sp,
                                modifier = Modifier.semantics { heading() },
                                lineHeight = (nameSize + 6f).sp, fontWeight = FontWeight.SemiBold, maxLines = if (collapsed) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            CollapsingReveal(!collapsed, progress) { if (progress < 1f) level() }
                        }
                        if (collapsed) ProfileMoreMenu(vm, user)
                    }
                    CollapsingReveal(!collapsed, progress, slideFromY = revealPx) {
                        if (progress < 1f) Column(horizontalAlignment = Alignment.Start) {
                            details()
                            Spacer(Modifier.height(6.dp))
                            if (!collapsed) ProfileMoreMenu(vm, user) else Spacer(Modifier.size(32.dp))
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 16.dp, top = padTop, bottom = padBottom),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing),
                ) {
                    avatar()
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = user.nickname,
                                color = colors.textPrimary,
                                fontSize = nameSize.sp,
                                lineHeight = (nameSize + 8f).sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                            )
                            level()
                        }
                        CollapsingReveal(!collapsed, progress, slideFromY = revealPx) {
                            if (progress < 1f) Column {
                                details()
                                Spacer(Modifier.height(8.dp))
                                if (!collapsed) ProfileMoreMenu(vm, user) else Spacer(Modifier.size(32.dp))
                            }
                        }
                    }
                    if (collapsed) ProfileMoreMenu(vm, user)
                }
            }
        }
    }
}

@Composable
private fun SocialStat(count: String, label: String) {
    val colors = LocalCirrusColors.current
    // TextBlockButtonStyle Padding="4 2" inside SocialStatusPanel Margin="-4 0" -> left edge 0.
    Row(
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(count, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Text(label, color = colors.textSecondary, fontSize = 14.sp)
    }
}

/** Upstream "..." MenuFlyout on the user header: share / copy link / open in browser. */
@Composable
private fun ProfileMoreMenu(vm: CirrusViewModel, user: UserProfile) {
    DetailMoreButton(vm, "https://music.163.com/#/user/home?id=${user.userId}", "更多操作")
}

/** UserDetailView.PlaybackRecordTemplate links to the profile being viewed. */
@Composable
private fun TopChartCard(vm: CirrusViewModel, user: UserProfile) {
    val colors = LocalCirrusColors.current
    val compact = LocalCompactLayout.current
    val input = remember { MutableInteractionSource() }
    val open = { vm.push(Route.UserChart(user.userId, user.nickname, user.avatarUrl)) }
    Column(
        modifier = Modifier.listElementMotion()
            .clip(CardShape).fluentSubtleFill(input, shape = CardShape).fluentFocusRing(input, CardShape)
            .fluentSpaceKey(input, onClick = open)
            .clickable(input, indication = null, role = Role.Button, onClick = open),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CardShape)
                .background(colors.cardSecondary)
                .border(1.dp, colors.stroke, CardShape),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // PlaybackRecord.svg uses 30 × (60, 120, 90) bars on a 200-unit square.
                val bar = if (colors.highContrast) colors.textPrimary else Color(0x997F7F7F)
                val w = size.width
                val h = size.height
                val barW = w * .15f
                val radius = CornerRadius(w * .05f)
                val heights = listOf(.30f, .60f, .45f)
                heights.forEachIndexed { i, ratio ->
                    val bh = h * ratio
                    drawRoundRect(
                        color = bar,
                        topLeft = Offset(w * (.20f + i * .225f), h * .80f - bh),
                        size = Size(barW, bh),
                        cornerRadius = radius,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = listeningChartTitle(user.nickname),
            color = colors.textPrimary,
            fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = if (compact) 16.sp else 20.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "累计听歌 ${user.listenSongs} 首",
            color = colors.textSecondary,
            fontSize = if (compact) 11.sp else 12.sp,
            lineHeight = if (compact) 15.sp else 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlaylistCard(vm: CirrusViewModel, playlist: PlaylistRef) {
    MediaCard(
        title = playlist.name.ifBlank { if (playlist.specialType == 5) "我喜欢的音乐" else "歌单" },
        subtitle = "${playlist.trackCount}首歌曲",
        imageUrl = playlist.coverUrl,
        badge = playlist.playCount.takeIf { it > 0 }?.let(::formatPlayCount),
        onClick = { vm.push(Route.Playlist(playlist.id, playlist)) },
    )
}

internal data class LibraryData(val albums: List<AlbumRef>, val artists: List<ArtistRef>)

@Composable
internal fun AccountLoginState(
    vm: CirrusViewModel,
    pageTitle: String,
    prompt: String,
    details: String,
    icon: String,
) {
    CollectionPage(pageTitle) { _, top ->
        CollectionState(top, vm.currentTrack != null) {
            StateView(
                title = prompt, description = details, glyph = icon, actionText = "登录",
                onAction = { vm.showLogin = true },
            )
        }
    }
}

@Composable
fun LibraryScreen(vm: CirrusViewModel) {
    if (!vm.isLoggedIn) {
        AccountLoginState(vm, "我的收藏", "登录以查看收藏", "登录后，你收藏的专辑和关注的歌手会显示在这里。", Glyphs.Collections)
        return
    }
    val loader = rememberLoader(vm.profile?.userId, vm.isLoggedIn) {
        coroutineScope {
            val albums = async { safeCall(emptyList<AlbumRef>()) { vm.api.getSubscribedAlbums() } }
            val artists = async { safeCall(emptyList<ArtistRef>()) { vm.api.getSubscribedArtists() } }
            val (a, ae) = albums.await()
            val (r, re) = artists.await()
            val firstError = ae ?: re
            if (firstError != null && a.isEmpty() && r.isEmpty()) throw firstError
            LibraryData(a, r)
        }
    }
    LibraryContent(vm, loader.state, loader.retry)
}

@Composable
internal fun LibraryContent(vm: CirrusViewModel, state: LoadState<LibraryData>, retry: () -> Unit) {
    var category by rememberSaveable { mutableIntStateOf(0) }
    val listState = key(category) { rememberLazyListState() }
    val artists = category == 1
    val itemWidth = maxOf(80.dp, with(LocalDensity.current) { 14.sp.toDp() * 3 } + 12.dp)
    CollectionPage(
        title = "我的收藏", list = listState, loading = state is LoadState.Loading,
        controlsWidth = itemWidth * 2 + 1.dp,
        actions = {
            CollectionSegments(
                labels = listOf("专辑", "表演者"), icons = listOf(Glyphs.Disc, Glyphs.Artist),
                itemWidth = itemWidth, selected = category, onSelect = { category = it },
            )
        },
    ) { list, top ->
        when (state) {
            LoadState.Loading -> Unit // PageHeaderBar owns the progress indicator.
            is LoadState.Error -> CollectionState(top, vm.currentTrack != null) { ErrorView(state.message, retry) }
            is LoadState.Success -> {
                if (if (artists) state.value.artists.isEmpty() else state.value.albums.isEmpty()) {
                    CollectionState(top, vm.currentTrack != null) {
                        StateView(
                            title = if (artists) "还没有关注歌手" else "还没有收藏专辑",
                            description = if (artists) "你关注的歌手会显示在这里。" else "你收藏的专辑会显示在这里。",
                            glyph = if (artists) Glyphs.Artist else Glyphs.Disc,
                        )
                    }
                } else {
                    val columns = galleryColumns(maxWidth - PAGE_CONTENT_HORIZONTAL * 2, circular = artists)
                    MotionColumn(
                        scrollAnchor = pageScrollAnchor(PAGE_HEADER_HEIGHT + top - PAGE_CONTENT_TOP),
                        state = list, modifier = Modifier.fillMaxSize().recordBackdrop(LocalPageBackdrop.current),
                        contentPadding = PaddingValues(
                            start = PAGE_CONTENT_HORIZONTAL, end = PAGE_CONTENT_HORIZONTAL, top = top, bottom = PlayerBarReserve,
                        ),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (artists) {
                            galleryRows("artists", state.value.artists, columns) { artist ->
                                MediaCard(
                                    title = artist.name, subtitle = "", imageUrl = artist.avatarUrl,
                                    circular = true, titleAlignment = TextAlign.Center,
                                    onClick = { vm.push(Route.Artist(artist.id, artist)) },
                                )
                            }
                        } else {
                            galleryRows("albums", state.value.albums, columns) { album ->
                                MediaCard(
                                    title = album.name, subtitle = album.artist, imageUrl = album.coverUrl,
                                    explicit = album.explicit, onClick = { vm.push(Route.Album(album.id, album)) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CloudDriveScreen(vm: CirrusViewModel) {
    if (!vm.isLoggedIn) {
        AccountLoginState(vm, "音乐云盘", "登录以查看云盘", "登录后，你上传到音乐云盘的歌曲会显示在这里。", Glyphs.Cloud)
        return
    }

    val loader = rememberLoader(vm.profile?.userId, vm.isLoggedIn) { vm.api.getCloudTracks() }
    val tracks = (loader.state as? LoadState.Success)?.value.orEmpty()
    val source = remember { PlaybackSource(SourceKind.CloudDrive) }
    CollectionPage(
        title = "音乐云盘",
        loading = loader.state is LoadState.Loading,
        controlsWidth = if (tracks.isEmpty()) 0.dp else with(LocalDensity.current) { 14.sp.toDp() * 4 } + 52.dp,
        actions = {
            if (tracks.isNotEmpty()) {
                FluentButton(
                    text = "播放全部", onClick = { vm.playTracks(tracks, 0, source) },
                    primary = true, leadingGlyph = Glyphs.Play, minHeight = 32.dp, fontSize = 14.sp,
                )
            }
        },
    ) { list, top ->
        when (val state = loader.state) {
            LoadState.Loading -> Unit // PageHeaderBar owns the progress indicator.
            is LoadState.Error -> CollectionState(top, vm.currentTrack != null) { ErrorView(state.message, loader.retry) }
            is LoadState.Success -> {
                if (tracks.isEmpty()) {
                    CollectionState(top, vm.currentTrack != null) {
                        StateView("云盘里还没有歌曲", "你上传到音乐云盘的歌曲会显示在这里。", glyph = Glyphs.Cloud)
                    }
                } else {
                    TrackCollection(vm, list, top, tracks, source)
                }
            }
        }
    }
}
