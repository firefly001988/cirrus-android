package dev.cirrus.port.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.AlbumDetail
import dev.cirrus.port.data.PlaylistDetail
import dev.cirrus.port.data.formatTotalDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun PlaylistDetailScreen(vm: CirrusViewModel, route: Route.Playlist) {
    val loader = rememberLoader(route.id) { vm.api.getPlaylistDetail(route.id) }
    Box(Modifier.fillMaxSize()) {
        when (val state = loader.state) {
            LoadState.Loading -> FluentProgressBar(Modifier.align(Alignment.TopCenter))
            is LoadState.Error -> ErrorView(state.message, loader.retry, Modifier.align(Alignment.Center).padding(top = 56.dp))
            is LoadState.Success -> PlaylistDetailContent(vm, state.value)
        }
        // Upstream PlaylistDetailView.xaml has no page header row: back navigation lives in
        // MainWindow TitleBar, and the detail header card is part of the page content.
    }
}

/** `PlaylistDetailView.xaml.cs` / `AlbumDetailView.xaml.cs`: expanded 272 dp → compact 76 dp at offset >= 272. */
internal val DETAIL_HEADER_EXPANDED_HEIGHT = 272.dp
internal val DETAIL_HEADER_COMPACT_HEIGHT = 76.dp
private val DETAIL_HEADER_VIEW_MARGIN = 16.dp
private val DETAIL_HEADER_COVER_EXPANDED = 240.dp
private val DETAIL_HEADER_COVER_COMPACT = 60.dp
private val DETAIL_HEADER_MAX_WIDTH = 1000.dp

@Composable
private fun subtitleColor(text: AnnotatedString, action: (() -> Unit)?) =
    if (action != null || text.getLinkAnnotations(0, text.length).isNotEmpty()) LocalCirrusColors.current.accent
    else LocalCirrusColors.current.textSecondary

@Composable
private fun Modifier.subtitleAction(action: (() -> Unit)?): Modifier {
    if (action == null) return this
    val input = remember { MutableInteractionSource() }
    return fluentSubtleFill(input).fluentFocusRing(input).fluentSpaceKey(input, onClick = action)
        .clickable(input, indication = null, role = Role.Button, onClick = action)
}

private data class DetailHeading(val title: String, val subtitle: AnnotatedString, val compactBody: Dp)

@Composable
private fun detailHeading(title: String, subtitle: AnnotatedString): DetailHeading {
    val density = LocalDensity.current
    // Nonlinear font scaling and CJK fallback can make the actual line boxes
    // taller than the two requested lineHeight values. Measure once at the
    // compact endpoint, never at intermediate frames of the transition.
    val measurer = rememberTextMeasurer(cacheSize = 2)
    val baseStyle = LocalTextStyle.current
    val compactBody = remember(title, subtitle, baseStyle, measurer, density) {
        val titlePx = measurer.measure(
            title.ifBlank { "歌单" },
            style = baseStyle.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
            maxLines = 1, softWrap = false,
        ).size.height
        val subtitlePx = measurer.measure(
            subtitle, style = baseStyle.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
            maxLines = 1, softWrap = false,
        ).size.height
        with(density) {
            maxOf(DETAIL_HEADER_COVER_COMPACT, (titlePx + subtitlePx).toDp() + 2.dp.roundToPx().toDp() * 2)
        }
    }
    return DetailHeading(title, subtitle, compactBody)
}

/**
 * Upstream geometry from `PlaylistDetailView.xaml` / `AlbumDetailView.xaml` and
 * `PlaylistDetailView.xaml.cs` / `AlbumDetailView.xaml.cs`:
 * `ViewHeader` Margin=16, Padding="16" → "8 280 8 8", ColumnSpacing 16 → 8,
 * `Translation.Y = Clamp(ScrollViewer.Translation.Y, -272, 0)`;
 * `HeaderCoverImage` 240 → 60 (corner 8 → 4, `VerticalAlignment="Center"`),
 * `HeaderTitleTextBlock` 24 → 20, `HeaderCreatorButton` 20 → 16,
 * `HeaderTextContainer.Margin` "0 0 0 36" → "0", `HeaderActionButtons` Column 1/Bottom → Column 2/Center,
 * `HeaderExtendedInfoContainer` / `AdditionalActionsContainer` Hide 200 ms, Show 400 ms.
 *
 * `DualStateBorderComposition.CreateHeaderCard` + `ToggleCompact`:
 * ExpandedDimensions (0, 0, W-32, 272, 1, 8) → CompactDimensions (8, 8, min(W,1000)-64, 76, 1, 8)
 * animated 400 ms, solid card → acrylic crossfade 200 ms. The compact bar therefore sits 16 dp
 * further inside than the expanded card, with 8 dp inner padding around the 60 dp cover.
 */
@Composable
private fun CollapsingDetailHeader(
    collapsed: Boolean,
    scrollOffsetPx: State<Float>,
    contentWidth: Dp,
    coverUrl: String,
    heading: DetailHeading,
    onSubtitleClick: (() -> Unit)? = null,
    extendedInfo: @Composable () -> Unit,
    primaryActions: @Composable RowScope.() -> Unit,
    additionalActions: @Composable RowScope.() -> Unit,
) {
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current
    val (title, subtitle, compactBody) = heading
    // One shared 400 ms progress drives every geometry property from HeaderLayoutStates and
    // DualStateBorderComposition.ToggleCompact, so no property chases another animated target.
    val (progress, acrylicAlpha) = headerTransition(collapsed)
    if (usesNarrowDetailHeader(contentWidth)) {
        NarrowDetailHeader(
            contentWidth, scrollOffsetPx, progress, acrylicAlpha, collapsed,
            coverUrl, title, subtitle, onSubtitleClick, extendedInfo, primaryActions, additionalActions,
        )
        return
    }
    val expandedWidth = contentWidth - DETAIL_HEADER_VIEW_MARGIN * 2
    val compactWidth = minOf(contentWidth, DETAIL_HEADER_MAX_WIDTH) - 64.dp
    val headerWidth = lerpDp(expandedWidth, compactWidth, progress)
    val bodyHeight = lerpDp(DETAIL_HEADER_COVER_EXPANDED, compactBody, progress)
    val actionHeight = with(density) { maxOf(36.dp, 20.sp.toDp() + 8.dp) }
    val borderHeight = lerpDp(DETAIL_HEADER_EXPANDED_HEIGHT, compactBody + 16.dp, progress)
    val padH = lerpDp(DETAIL_HEADER_VIEW_MARGIN, 8.dp, progress)
    val columnSpacing = lerpDp(16.dp, 8.dp, progress)
    val coverSize = lerpDp(DETAIL_HEADER_COVER_EXPANDED, DETAIL_HEADER_COVER_COMPACT, progress)
    val coverRadius = lerpDp(8.dp, 4.dp, progress)
    val titleSize = androidx.compose.ui.util.lerp(24f, 20f, progress)
    val subtitleSize = androidx.compose.ui.util.lerp(20f, 16f, progress)
    val textBottomPad = lerpDp(actionHeight + 4.dp, 0.dp, progress)

    // HeaderActionButtons: Column 1/Bottom -> Column 2/Center, anchored by the primary buttons
    // only; AdditionalActionsContainer fades independently so it cannot shift their trajectory.
    var primaryWidthPx by remember { mutableFloatStateOf(0f) }
    val primaryWidth = with(density) { primaryWidthPx.toDp() }
    val compactContentWidth = compactWidth - 16.dp
    val actionsX = lerpDp(240.dp + 16.dp, (compactContentWidth - primaryWidth).coerceAtLeast(0.dp), progress)
    val actionsY = lerpDp(DETAIL_HEADER_COVER_EXPANDED - actionHeight, (compactBody - actionHeight) / 2f, progress)
    val textEndPad = lerpDp(0.dp, primaryWidth + 8.dp, progress)

    val revealPx = with(density) { SHOW_TRANSLATION_Y.roundToPx() }
    val slidePx = with(density) { SHOW_TRANSLATION_X.roundToPx() }
    // Translate the entire measured surface. A large offset on children
    // would place compact controls outside their hit-test parent.
    val actionsScroll = rememberScrollState()
    LaunchedEffect(collapsed) { if (collapsed) actionsScroll.scrollTo(0) }
    Box(
        modifier = Modifier.offset(y = DETAIL_HEADER_VIEW_MARGIN)
            .size(headerWidth, borderHeight)
            .graphicsLayer { translationY = -scrollOffsetPx.value * (1f - progress) }
            .clip(CardShape).background(colors.cardFill).border(1.dp, colors.cardStroke, CardShape),
    ) {
        if (acrylicAlpha > 0f) {
            AcrylicSurface(
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = acrylicAlpha },
                source = LocalPageBackdrop.current,
            ) {}
        }
        // Center the cover independently from the labels.
        Box(
            modifier = Modifier
                .offset(x = padH, y = padH)
                .size(headerWidth - padH * 2, bodyHeight),
        ) {
            val coverShape = RoundedCornerShape(coverRadius)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(coverSize)
                    .clip(coverShape)
                    .background(colors.cardSecondary)
                    .border(1.dp, colors.stroke, coverShape),
            ) {
                CirrusImage(coverUrl, title, Modifier.fillMaxSize(), ContentScale.Crop)
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = coverSize + columnSpacing, end = textEndPad, bottom = textBottomPad),
                verticalArrangement = Arrangement.spacedBy(0.dp, BiasAlignment.Vertical(1f - progress)),
            ) {
                Text(
                    text = title.ifBlank { "歌单" },
                    color = colors.textPrimary,
                    fontSize = titleSize.sp,
                    lineHeight = (titleSize + 8f - 2f * progress).sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { heading() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = subtitleColor(subtitle, onSubtitleClick),
                    fontSize = subtitleSize.sp, lineHeight = (subtitleSize + 4f).sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .offset(x = (-4).dp)
                        .clip(ControlShape)
                        .subtitleAction(onSubtitleClick)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                CollapsingReveal(
                    visible = !collapsed,
                    collapseProgress = progress,
                    slideFromY = revealPx,
                ) {
                    if (progress < 1f) Column(Modifier.verticalScroll(rememberScrollState())) { extendedInfo() }
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = actionsX, y = actionsY)
                    .width((headerWidth - padH * 2 - actionsX).coerceAtLeast(0.dp))
                    .horizontalScroll(actionsScroll),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.onSizeChanged { primaryWidthPx = it.width.toFloat() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) { primaryActions() }
                AnimatedVisibility(
                    visible = !collapsed,
                    enter = horizontalRevealEnter(slidePx),
                    exit = verticalRevealExit(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) { additionalActions() }
                }
            }
        }
    }
}

// A desktop header needs room for the 240 dp image, the action row and both card margins.
// The Windows window minimum is 800 dp. Below the two-column minimum, put details and actions
// on their own rows while retaining the same compact card, scroll threshold and motion.
internal fun usesNarrowDetailHeader(width: Dp) =
    width < 600.dp

internal fun narrowCoverSize(width: Dp): Dp =
    ((width - 48.dp) * 0.36f).coerceIn(76.dp, 120.dp)

/** A fixed 272 dp header clips a partial description line with Android's
 * non-linear large text scaling. Reserve the same extent in the list and
 * in the moving header, including the row of commands and the preview gap. */
@Composable
private fun expandedDetailHeight(width: Dp): Dp {
    if (!usesNarrowDetailHeader(width)) return DETAIL_HEADER_EXPANDED_HEIGHT
    return with(LocalDensity.current) {
        val title = maxOf(narrowCoverSize(width), 24.sp.toDp() * 2 + 20.sp.toDp() + 4.dp)
        val commands = maxOf(36.dp, 20.sp.toDp() + 8.dp)
        val preview = 16.sp.toDp() * 3 + 20.dp
        maxOf(DETAIL_HEADER_EXPANDED_HEIGHT, 38.dp + title + preview + commands)
    }
}

@Composable
private fun narrowCompactHeight() = with(LocalDensity.current) {
    maxOf(DETAIL_HEADER_COMPACT_HEIGHT, 20.sp.toDp() + 16.sp.toDp() + 16.dp)
}

@Composable
private fun NarrowDetailHeader(
    width: Dp,
    scrollOffsetPx: State<Float>,
    progress: Float,
    acrylicAlpha: Float,
    collapsed: Boolean,
    coverUrl: String,
    title: String,
    subtitle: AnnotatedString,
    onSubtitleClick: (() -> Unit)?,
    extendedInfo: @Composable () -> Unit,
    primaryActions: @Composable RowScope.() -> Unit,
    additionalActions: @Composable RowScope.() -> Unit,
) {
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current
    val expandedHeight = expandedDetailHeight(width)
    val margin = lerpDp(8.dp, 16.dp, progress)
    val compactHeight = narrowCompactHeight()
    val actionHeight = with(density) { maxOf(36.dp, 20.sp.toDp() + 8.dp) }
    val height = lerpDp(expandedHeight, compactHeight, progress)
    val pad = lerpDp(if (width < 280.dp) 8.dp else 16.dp, 8.dp, progress)
    val cover = lerpDp(narrowCoverSize(width), if (width < 280.dp) 40.dp else 48.dp, progress)
    val gap = lerpDp(12.dp, 8.dp, progress)
    val contentWidth = (width - (margin + pad) * 2).coerceAtLeast(0.dp)
    val compactWidth = width - 48.dp
    var primaryPx by remember { mutableFloatStateOf(0f) }
    val primaryWidth = with(density) { primaryPx.toDp() }
    val actionsX = lerpDp(0.dp, (compactWidth - primaryWidth).coerceAtLeast(0.dp), progress)
    val actionsY = lerpDp(expandedHeight - 16.dp - actionHeight, (compactHeight - actionHeight) / 2, progress)
    // Android applies a different scale curve to each sp size. Let the row
    // measure its two labels separately instead of estimating a combined height.
    val top = lerpDp(16.dp, 0.dp, progress)
    val titleRowMinimum = lerpDp(narrowCoverSize(width), compactHeight, progress)
    val bodyHeight = lerpDp(expandedHeight - 38.dp - actionHeight, compactHeight, progress)
    val actionsScroll = rememberScrollState()
    LaunchedEffect(collapsed) { if (collapsed) actionsScroll.scrollTo(0) }
    Box(
        Modifier.offset(y = DETAIL_HEADER_VIEW_MARGIN)
            .width(width - margin * 2).height(height)
            .graphicsLayer { translationY = -scrollOffsetPx.value * (1f - progress) }
            .clip(CardShape)
            .background(colors.cardFill)
            .border(1.dp, colors.cardStroke, CardShape),
    ) {
        if (acrylicAlpha > 0f) {
            AcrylicSurface(
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = acrylicAlpha },
                source = LocalPageBackdrop.current,
            ) {}
        }
        val artworkShape = RoundedCornerShape(lerpDp(8.dp, 4.dp, progress))
        Column(Modifier.offset(x = pad, y = top).width(contentWidth).height(bodyHeight)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = titleRowMinimum)
                    .padding(end = (primaryWidth + 8.dp) * progress),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                CirrusImage(
                    coverUrl, title,
                    Modifier.size(cover).clip(artworkShape).border(1.dp, colors.cardStroke, artworkShape),
                    ContentScale.Crop,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        title.ifBlank { "歌单" }, color = colors.textPrimary, modifier = Modifier.semantics { heading() },
                        fontSize = (20f - 4f * progress).sp, lineHeight = (24f - 4f * progress).sp,
                        fontWeight = FontWeight.SemiBold, maxLines = if (collapsed || progress > .5f) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        subtitle, color = subtitleColor(subtitle, onSubtitleClick),
                        fontSize = (14f - 2f * progress).sp, lineHeight = (20f - 4f * progress).sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp).clip(ControlShape).subtitleAction(onSubtitleClick),
                    )
                }
            }
            if (progress < 1f) {
                Column(
                    Modifier.fillMaxWidth().weight(1f)
                        .graphicsLayer { alpha = 1f - acrylicAlpha; clip = true },
                ) { extendedInfo() }
            }
        }
        Row(
            modifier = Modifier.offset(x = pad + actionsX, y = actionsY)
                .width((contentWidth - actionsX).coerceAtLeast(0.dp))
                .height(actionHeight).horizontalScroll(actionsScroll),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                Modifier.onSizeChanged { primaryPx = it.width.toFloat() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) { primaryActions() }
            AnimatedVisibility(
                visible = !collapsed,
                enter = horizontalRevealEnter(with(density) { SHOW_TRANSLATION_X.roundToPx() }),
                exit = verticalRevealExit(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) { additionalActions() }
            }
        }
    }
}

/**
 * `TrackListView Padding="16 304 16 80"` with the single `ViewHeader` morphing on top:
 * scrolling translates the expanded header with the content until the list reaches the
 * inset 76 dp compact bar via `CollapsingDetailHeader`. The rounded track card stays continuous.
 */
@Composable
internal fun DetailScrollLayout(
    hasFooter: Boolean = false,
    wideCompactHeight: Dp = DETAIL_HEADER_COMPACT_HEIGHT,
    header: @Composable (collapsed: Boolean, scrollOffsetPx: State<Float>, contentWidth: Dp) -> Unit,
    tracks: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    val compact = LocalAdaptiveLayout.current.isCompact
    val colors = LocalCirrusColors.current
    val horizontal = if (compact) 8.dp else DETAIL_HEADER_VIEW_MARGIN
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val contentWidth = maxWidth
        val listState = rememberLazyListState()
        // Keep the WinUI 304 dp top margin and 4 dp inner stroke spacing inside the scroll area.
        // WindowInsets.safeDrawing is already applied by the shell. An extra viewport inset cuts
        // every partially visible row off 16 dp above the gesture bar, even mid-scroll.
        val expandedHeight = expandedDetailHeight(contentWidth)
        val topSpace = expandedHeight + DETAIL_HEADER_VIEW_MARGIN * 2 + 4.dp
        val compactHeight = if (usesNarrowDetailHeader(contentWidth)) narrowCompactHeight() else wideCompactHeight
        // The compact card remains visible. Only the part that disappears travels
        // with the list, leaving the first row below the card at scrollbar zero.
        val travel = (expandedHeight - compactHeight).coerceAtLeast(1.dp)
        val collapsePx = with(density) { travel.roundToPx().toFloat() }
        val scrollOffsetPx = remember(listState, collapsePx) {
            derivedStateOf {
                val index = listState.firstVisibleItemIndex
                if (index > 0) collapsePx
                else listState.firstVisibleItemScrollOffset.toFloat().coerceAtMost(collapsePx)
            }
        }
        val collapsed by remember(listState, collapsePx) { derivedStateOf { scrollOffsetPx.value >= collapsePx - .5f } }
        val borderPadTopPx = with(density) { 4.dp.toPx() }
        val cardBottomExtendPx = with(density) { 2.dp.toPx() }
        val strokePx = with(density) { 1.dp.toPx() }
        val radiusPx = with(density) { 8.dp.toPx() }
        val footerPresent = hasFooter

        Box(Modifier.fillMaxSize()) {
            MotionColumn(
                state = listState,
                scrollAnchor = pageScrollAnchor(travel, compactHeight, topSpace),
                modifier = Modifier
                    .fillMaxSize()
                    .recordBackdrop(LocalPageBackdrop.current)
                    .padding(horizontal = horizontal)
                    .drawBehind {
                        // TrackListViewStyle: <StackPanel Margin="16 304 16 80"><Border CornerRadius="8"
                        // Padding="2 4" BorderBrush=CardStroke Background=CardBackground><ItemsPresenter/>
                        // </Border></StackPanel>. The card wraps the whole track list content and scrolls
                        // with it: top rounded edge at the first row, bottom rounded edge only at the end.
                        val info = listState.layoutInfo
                        val list = info.visibleItemsInfo
                        val firstTrack = list.firstOrNull { it.index >= 1 && it.key != "footer" } ?: return@drawBehind
                        val lastTrack = list.lastOrNull { it.index >= 1 && it.key != "footer" }
                        val lastTrackIndex = info.totalItemsCount - 1 - if (footerPresent) 1 else 0
                        val top = if (firstTrack.index == 1) firstTrack.offset - borderPadTopPx else -size.height
                        val bottom = if (lastTrack != null && lastTrack.index == lastTrackIndex && lastTrackIndex >= 1) {
                            (lastTrack.offset + lastTrack.size + cardBottomExtendPx).coerceAtMost(size.height)
                        } else {
                            size.height + 1000f
                        }
                        val height = bottom - top
                        if (height > 0f) {
                            val corner = androidx.compose.ui.geometry.CornerRadius(radiusPx)
                            val offset = androidx.compose.ui.geometry.Offset(0f, top)
                            val cardSize = androidx.compose.ui.geometry.Size(size.width, height)
                            drawRoundRect(colors.cardFill, offset, cardSize, corner)
                            drawRoundRect(
                                colors.cardStroke,
                                offset,
                                cardSize,
                                corner,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(strokePx),
                            )
                        }
                    },
                contentPadding = PaddingValues(bottom = PlayerBarReserve),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                item(key = "detail_top_space") { Spacer(Modifier.height(topSpace)) }
                tracks()
            }
            Box(Modifier.align(Alignment.TopCenter).zIndex(2f)) {
                header(collapsed, scrollOffsetPx, contentWidth)
            }
        }
    }
}

/** Leave at least four title glyphs beside the play action on a folded phone
 * header. The icon retains the full accessible name and keyboard tooltip. */
@Composable
private fun DetailPlayButton(
    width: Dp,
    collapsed: Boolean,
    labelsOnly: Boolean,
    enabled: Boolean,
    smallLabel: Boolean = false,
    onClick: () -> Unit,
) {
    val reserve = with(LocalDensity.current) { (14.sp.toDp() + 16.sp.toDp()) * 4 }
    if (collapsed && width < 124.dp + reserve) {
        val colors = LocalCirrusColors.current
        FluentIconButton(
            Glyphs.Play, onClick, enabled = enabled, description = "播放全部",
            buttonSize = 32.dp, glyphSize = 14.dp, tint = colors.onAccent,
            modifier = Modifier.clip(ControlShape).background(if (enabled) colors.accent else colors.accentDisabled),
        )
    } else {
        FluentButton(
            text = "播放全部", onClick = onClick, primary = true, enabled = enabled,
            leadingGlyph = if (labelsOnly) null else Glyphs.Play,
            compact = usesNarrowDetailHeader(width), minHeight = 32.dp,
            fontSize = if (smallLabel) 13.sp else 14.sp,
        )
    }
}

@Composable
internal fun PlaylistDetailContent(vm: CirrusViewModel, detail: PlaylistDetail) {
    val scope = rememberCoroutineScope()
    val playlist = detail.playlist
    val tracks = detail.tracks
    var subscribed by remember(playlist.id) { mutableStateOf(playlist.subscribed) }
    val totalDuration = remember(tracks) { tracks.sumOf { it.durationMs } }
    // PlaylistDetailViewModel.ApplySnapshot: personal likelist shows MyFavoritesTitle; UpdatedTimeText
    // is hidden for Annual/Mix playlists and when no timestamp exists.
    val isLikelist = playlist.specialType == 5
    val displayTitle = if (isLikelist) "我喜欢的音乐" else playlist.name
    val playbackSource = remember(playlist.id, displayTitle, playlist.coverUrl) {
        PlaybackSource(SourceKind.Playlist, playlist.id, displayTitle, playlist.coverUrl)
    }
    val isOwnPlaylist = vm.profile?.userId == playlist.creatorId
    val subscribable = vm.isLoggedIn && !isOwnPlaylist && !subscribed
    val showUpdated = playlist.specialType != 20 && playlist.specialType != 100 && playlist.updateTime > 0
    val isSmartList = isLikelist
    val link = "https://music.163.com/#/playlist?id=${playlist.id}"

    val heading = detailHeading(displayTitle, AnnotatedString(playlist.creatorName.ifBlank { "网易云音乐" }))
    DetailScrollLayout(
        hasFooter = tracks.isNotEmpty() || showUpdated,
        wideCompactHeight = heading.compactBody + 16.dp,
        header = { collapsed, scrollOffsetPx, contentWidth ->
            val compact = usesNarrowDetailHeader(contentWidth)
            val labelsOnly = contentWidth < 176.dp + with(LocalDensity.current) { 14.sp.toDp() * 7 }
            CollapsingDetailHeader(
                collapsed = collapsed,
                scrollOffsetPx = scrollOffsetPx,
                contentWidth = contentWidth,
                coverUrl = playlist.coverUrl,
                heading = heading,
                onSubtitleClick = if (playlist.creatorId > 0) {
                    { vm.push(Route.User(playlist.creatorId)) }
                } else null,
                extendedInfo = {
                    DescriptionFlyout(playlist.description, available = !collapsed)
                },
                primaryActions = {
                    DetailPlayButton(
                        contentWidth, collapsed, labelsOnly, tracks.isNotEmpty(),
                        smallLabel = labelsOnly && isSmartList,
                    ) { vm.playTracks(tracks, 0, playbackSource) }
                    if (isSmartList && (!usesNarrowDetailHeader(contentWidth) || !collapsed)) {
                        // ViewModel.IsIntelligentListSupported -> RedButtonStyle "心动模式".
                        FluentButton(
                            text = "心动模式",
                            onClick = {
                                if (tracks.isEmpty()) return@FluentButton
                                vm.playTracks(tracks.shuffled(), 0, playbackSource)
                                vm.showToast("心动模式")
                            },
                            red = true,
                            enabled = tracks.isNotEmpty(),
                            leadingGlyph = if (labelsOnly) null else Glyphs.HeartPulse,
                            compact = compact,
                            minHeight = 32.dp,
                            fontSize = if (labelsOnly) 13.sp else 14.sp,
                        )
                    }
                },
                additionalActions = {
                    if (subscribed || subscribable) {
                        FluentButton(
                            text = if (subscribed) "已订阅" else "订阅",
                            onClick = {
                                if (!vm.isLoggedIn) {
                                    vm.showToast("请先登录网易云音乐账号")
                                } else {
                                    val target = !subscribed
                                    subscribed = target
                                    scope.launch {
                                        try {
                                            vm.api.setPlaylistSubscribed(playlist.id, target)
                                            vm.refreshPlaylists()
                                            vm.showToast(if (target) "歌单已订阅。" else "歌单已取消订阅。")
                                        } catch (e: Exception) {
                                            subscribed = !target
                                            vm.showToast(e.message ?: "操作失败，请稍后重试")
                                        }
                                    }
                                }
                            },
                            leadingGlyph = if (labelsOnly) null else if (subscribed) Glyphs.Checkmark else Glyphs.CollectionAdd,
                            compact = compact,
                            minHeight = 32.dp,
                            fontSize = 14.sp,
                        )
                    }
                    DetailMoreButton(vm, link)
                },
            )
        },
        tracks = {
            if (tracks.isEmpty()) {
                item(key = "empty") {
                    StateView(
                        title = "歌单里还没有歌曲",
                        description = "换一张歌单，或者稍后再来看看。",
                        glyph = Glyphs.Collections,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else {
                itemsIndexed(tracks, key = { index, track -> "track-$index-${track.id}" }) { index, track ->
                    TrackRow(
                        onNavigate = vm::push,
                        track = track,
                        index = index + 1,
                        onClick = { vm.playTracks(tracks, index, playbackSource) },
                        onMore = { anchor -> vm.openTrackMenu(track, anchor) },
                        isCurrent = vm.playback.currentTrackId == track.id,
                        isPlaying = vm.playback.isPlaying,
                        showArtists = true,
                        showMoreButton = false,
                    )
                }
            }
            if (tracks.isNotEmpty() || showUpdated) item(key = "footer") {
                PlaylistFooter(
                    count = "共${tracks.size}首歌曲",
                    duration = "总时长${formatTotalDuration(totalDuration)}",
                    updated = if (showUpdated) "更新于${formatDate(playlist.updateTime)}" else null,
                )
            }
        },
    )
}

@Composable
private fun PlaylistFooter(count: String, duration: String, updated: String?) {
    val color = LocalCirrusColors.current.textSecondary
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 12.dp, bottom = 8.dp),
    ) {
        val text = rememberTextMeasurer()
        val style = LocalTextStyle.current
        val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
        val available = constraints.maxWidth
        val summary = "$count，$duration"
        val summaryWidth = text.measure(summary, style.copy(fontSize = 14.sp), softWrap = false).size.width
        val dateWidth = updated?.let { text.measure(it, style.copy(fontSize = 13.sp), softWrap = false).size.width } ?: 0
        if (updated == null || summaryWidth + gap + dateWidth > available) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // Break at the comma rather than splitting a duration such as 1小时12分钟.
                if (summaryWidth > available) {
                    Text(count, color = color, fontSize = 14.sp, lineHeight = 20.sp)
                    Text(duration, color = color, fontSize = 14.sp, lineHeight = 20.sp)
                } else Text(summary, color = color, fontSize = 14.sp)
                if (updated != null) Text(updated, Modifier.align(Alignment.End), color, fontSize = 13.sp)
            }
        } else {
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(summary, Modifier.weight(1f), color, fontSize = 14.sp)
                Text(updated, color = color, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun AlbumDetailScreen(vm: CirrusViewModel, route: Route.Album) {
    val loader = rememberLoader(route.id) { vm.api.getAlbumDetail(route.id) }
    Box(Modifier.fillMaxSize()) {
        when (val state = loader.state) {
            LoadState.Loading -> FluentProgressBar(Modifier.align(Alignment.TopCenter))
            is LoadState.Error -> ErrorView(state.message, loader.retry, Modifier.align(Alignment.Center).padding(top = 56.dp))
            is LoadState.Success -> AlbumDetailContent(vm, state.value)
        }
    }
}

@Composable
internal fun AlbumDetailContent(vm: CirrusViewModel, detail: AlbumDetail) {
    val colors = LocalCirrusColors.current
    val scope = rememberCoroutineScope()
    val album = detail.album
    val tracks = detail.tracks
    val playbackSource = remember(album.id, album.name, album.coverUrl) {
        PlaybackSource(SourceKind.Album, album.id, album.name, album.coverUrl)
    }
    var subscribed by remember(album.id) { mutableStateOf(false) }
    val link = "https://music.163.com/#/album?id=${album.id}"

    // AlbumDetailView.xaml mirrors PlaylistDetailView.xaml ViewHeader + TrackListViewStyle.
    val credits = remember(album, vm) {
        if (album.artists.any { it.name.isNotBlank() }) {
            creditLinks(album.artists, null, TrackMetadata.Artists, vm::push)
        } else AnnotatedString(album.artist.ifBlank { "网易云音乐" })
    }
    val heading = detailHeading(album.name.ifBlank { "专辑" }, credits)
    DetailScrollLayout(
        wideCompactHeight = heading.compactBody + 16.dp,
        header = { collapsed, scrollOffsetPx, contentWidth ->
            val compact = usesNarrowDetailHeader(contentWidth)
            val labelsOnly = contentWidth < 176.dp + with(LocalDensity.current) { 14.sp.toDp() * 7 }
            CollapsingDetailHeader(
                collapsed = collapsed,
                scrollOffsetPx = scrollOffsetPx,
                contentWidth = contentWidth,
                coverUrl = album.coverUrl,
                heading = heading,
                extendedInfo = {
                    if (album.publishTime > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(text = "发布于${formatDate(album.publishTime)}", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    DescriptionFlyout(album.description, available = !collapsed)
                },
                primaryActions = {
                    DetailPlayButton(contentWidth, collapsed, labelsOnly, tracks.isNotEmpty()) {
                        vm.playTracks(tracks, 0, playbackSource)
                    }
                },
                additionalActions = {
                    FluentButton(
                        text = if (subscribed) "已收藏" else "收藏",
                        onClick = {
                            if (!vm.isLoggedIn) {
                                vm.showToast("请先登录网易云音乐账号")
                            } else {
                                val target = !subscribed
                                subscribed = target
                                scope.launch {
                                    try {
                                        vm.api.setAlbumSubscribed(album.id, target)
                                        vm.showToast(if (target) "专辑已收藏。" else "专辑已取消收藏。")
                                    } catch (e: Exception) {
                                        subscribed = !target
                                        vm.showToast(e.message ?: "操作失败，请稍后重试")
                                    }
                                }
                            }
                        },
                        leadingGlyph = if (labelsOnly) null else if (subscribed) Glyphs.Checkmark else Glyphs.CollectionAdd,
                        compact = compact,
                    )
                    DetailMoreButton(vm, link)
                },
            )
        },
        tracks = {
            if (tracks.isEmpty()) {
                item(key = "empty") {
                    StateView(
                        title = "暂无可播放的歌曲",
                        description = "这张专辑可能暂时没有版权，或者稍后再来看看。",
                        glyph = Glyphs.Disc,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else {
                itemsIndexed(tracks, key = { index, track -> "track-$index-${track.id}" }) { index, track ->
                    TrackRow(
                        onNavigate = vm::push,
                        track = track,
                        index = index + 1,
                        onClick = { vm.playTracks(tracks, index, playbackSource) },
                        onMore = { anchor -> vm.openTrackMenu(track, anchor) },
                        isCurrent = vm.playback.currentTrackId == track.id,
                        isPlaying = vm.playback.isPlaying,
                        // AlbumTrackListItemStyle: columns 40 | 3* title | 2* artists | 40 duration.
                        showCover = false,
                        showArtists = true,
                        showAlbum = false,
                        showMoreButton = false,
                    )
                }
            }
        },
    )
}

@Composable
fun BackButton(onClick: () -> Unit) {
    FluentIconButton(
        glyph = Glyphs.ArrowLeft,
        onClick = onClick,
        buttonSize = 34.dp,
        glyphSize = 16.dp,
        tint = LocalCirrusColors.current.textPrimary,
        description = "返回上一页",
    )
}

private fun formatDate(timestamp: Long): String {
    if (timestamp <= 0) return "未知日期"
    return SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()).format(Date(timestamp))
}
