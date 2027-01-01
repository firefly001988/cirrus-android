package dev.cirrus.port.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.data.AlbumDetail
import dev.cirrus.port.data.PlaylistDetail
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.formatTotalDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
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

private class DetailActionWidths {
    var primary by mutableIntStateOf(0)
    var extra by mutableIntStateOf(0)
}

private data class DetailActionLayout(
    val widths: DetailActionWidths,
    val compactWidth: Dp,
    val search: PlaylistSearch? = null,
    val fieldWidth: Dp = 0.dp,
    val expansion: State<Float>? = null,
    val replaceCommands: Float = 0f,
)

/** Reserve the trailing search button outside the scrollable commands. Measure
 * both endpoints, then follow the same clock as the header and its title. */
@Composable
private fun detailActionLayout(
    search: PlaylistSearch?,
    expandedRoom: Dp,
    compactRoom: Dp,
    progress: State<Float>,
): DetailActionLayout {
    val widths = remember { DetailActionWidths() }
    val primary = with(LocalDensity.current) { widths.primary.toDp() }
    if (search == null) return DetailActionLayout(widths, primary)
    val expansion = playlistSearchProgress(search)
    val closedCommands = primary + 40.dp
    // Closed search has a fixed footprint and needs no per-frame field layout.
    if (!search.expanded && expansion.value == 0f) return DetailActionLayout(widths, closedCommands, search)
    val collapse = progress.value
    val extra = with(LocalDensity.current) { widths.extra.toDp() }
    val spare = expandedRoom - primary - extra - 12.dp
    val foldedSpare = compactRoom - primary - 8.dp - 112.dp
    val share = spare >= 184.dp
    val foldedShare = foldedSpare >= 184.dp
    val expandedField = if (share) minOf(spare, 300.dp) else expandedRoom
    val compactField = minOf(272.dp, if (foldedShare) foldedSpare else compactRoom).coerceAtLeast(32.dp)
    val openCommands = if (foldedShare) primary + 8.dp + compactField else compactField
    val replace = androidx.compose.ui.util.lerp(if (share) 0f else 1f, if (foldedShare) 0f else 1f, collapse)
    return DetailActionLayout(
        // The expanded header never moves its title or cover for a search.
        // Only the action row needs to observe that animation.
        widths, if (collapse == 0f) closedCommands else lerpDp(closedCommands, openCommands, expansion.value),
        search, lerpDp(expandedField, compactField, collapse), expansion, replace,
    )
}

@Composable
private fun DetailHeaderActions(
    layout: DetailActionLayout,
    modifier: Modifier,
    collapsed: Boolean,
    primary: @Composable RowScope.() -> Unit,
    additional: @Composable RowScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val slidePx = with(LocalDensity.current) { SHOW_TRANSLATION_X.roundToPx() }
    LaunchedEffect(collapsed) { if (collapsed) scroll.scrollTo(0) }
    val progress = layout.expansion?.value ?: 0f
    val width = lerpDp(32.dp, layout.fieldWidth, progress)
    val commandAlpha = 1f - layout.replaceCommands * (progress / .85f).coerceAtMost(1f)
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        if (commandAlpha > 0f) {
            val inset = if (layout.search == null) 0.dp else width + 8.dp
            Row(
                Modifier.fillMaxWidth().padding(end = inset).horizontalScroll(scroll)
                    .graphicsLayer { alpha = commandAlpha },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    Modifier.onSizeChanged { layout.widths.primary = it.width },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    content = primary,
                )
                AnimatedVisibility(
                    visible = !collapsed,
                    enter = horizontalRevealEnter(slidePx),
                    exit = verticalRevealExit(),
                ) {
                    Row(
                        Modifier.onSizeChanged { layout.widths.extra = it.width },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        content = additional,
                    )
                }
            }
        }
        layout.search?.let { search ->
            PlaylistSearchField(
                search, progress, width, layout.fieldWidth,
                with(LocalDensity.current) { maxOf(32.dp, 20.sp.toDp() + 8.dp) },
                Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

/** Measure the moving surface at its actual size, keeping the clip, pointer
 * target and accessibility bounds together. Only layout consumes the clock. */
private data class HeaderFrame(val width: Dp, val height: Dp, val x: Dp = 0.dp, val y: Dp = 0.dp)

private fun Modifier.headerFrame(
    progress: State<Float>, expanded: HeaderFrame, compact: HeaderFrame,
): Modifier = layout { child, constraints ->
    val t = progress.value
    val width = constraints.constrainWidth(lerpDp(expanded.width, compact.width, t).roundToPx())
    val height = constraints.constrainHeight(lerpDp(expanded.height, compact.height, t).roundToPx())
    val item = child.measure(Constraints.fixed(width, height))
    layout(width, height) {
        item.placeRelative(
            lerpDp(expanded.x, compact.x, t).roundToPx(),
            lerpDp(expanded.y, compact.y, t).roundToPx(),
        )
    }
}

/** The cover has one resolution throughout a collapse. Only its layer
 * scales. Draw the border at the visible size so it stays one dp wide. */
private fun Modifier.headerCover(
    progress: State<Float>, expanded: Dp, compact: Dp, stroke: Color,
): Modifier = graphicsLayer {
    clip = true
    shape = RoundedCornerShape(lerpDp(8.dp, 4.dp, progress.value))
}.drawWithContent {
    drawContent()
    val width = 1.dp.toPx()
    val inset = width / 2
    val radius = lerpDp(8.dp, 4.dp, progress.value).toPx() - inset
    drawRoundRect(
        stroke, Offset(inset, inset), Size(size.width - width, size.height - width),
        CornerRadius(radius), style = Stroke(width),
    )
}.layout { child, constraints ->
    val side = lerpDp(expanded, compact, progress.value).roundToPx()
        .coerceAtMost(minOf(constraints.maxWidth, constraints.maxHeight))
    val full = expanded.roundToPx().coerceAtLeast(1)
    val image = child.measure(Constraints.fixed(full, full))
    layout(side, side) {
        image.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = side.toFloat() / full
            scaleY = scaleX
        }
    }
}

/** Shape text at the two resting sizes only. Scale the existing glyphs on
 * intermediate frames, still respecting the changing room for ellipsis. */
private fun Modifier.headerTextScale(from: TextUnit, to: TextUnit, progress: State<Float>): Modifier =
    layout { child, constraints ->
        val p = progress.value
        val scale = if (p <= 0f || p >= 1f) 1f else androidx.compose.ui.util.lerp(1f, to.toPx() / from.toPx(), p)
        val text = child.measure(
            constraints.copy(
                maxWidth = if (constraints.hasBoundedWidth) (constraints.maxWidth / scale).roundToInt()
                    else constraints.maxWidth,
                maxHeight = if (constraints.hasBoundedHeight) (constraints.maxHeight / scale).roundToInt()
                    else constraints.maxHeight,
            ),
        )
        val width = constraints.constrainWidth((text.width * scale).roundToInt())
        val height = constraints.constrainHeight((text.height * scale).roundToInt())
        layout(width, height) {
            text.placeWithLayer(0, 0) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
            }
        }
    }

/** During a scroll collapse the bottom of the card stays at the compact
 * baseline. Give the acrylic one fixed sampling rectangle there instead of
 * reallocating a full expanding blur buffer on every animation frame. */
@Composable
private fun BoxScope.DetailAcrylic(
    collapsed: Boolean,
    offset: State<Float>,
    progress: State<Float>,
    opacity: State<Float>,
    expandedWidth: Dp,
    expandedHeight: Dp,
    compactHeight: Dp,
) {
    if (!LocalAdvancedEffects.current && opacity.value <= 0f) return
    val travel = with(LocalDensity.current) { (expandedHeight - compactHeight).roundToPx() }
    // Keep the compact strip ready at zero opacity. It stays the same size
    // through the first scroll, including the final compact frame. Keyboard
    // pinning can collapse a fully visible card, which needs the entire fill.
    val strip by remember(progress, collapsed, offset, travel) {
        derivedStateOf { progress.value == 0f || (collapsed && offset.value >= travel - .5f) }
    }
    val area = if (strip) {
        Modifier.matchParentSize().wrapContentSize(Alignment.BottomCenter, unbounded = true)
            .size(expandedWidth, compactHeight + DETAIL_HEADER_VIEW_MARGIN)
    } else Modifier.matchParentSize()
    AcrylicSurface(
        modifier = area.graphicsLayer { alpha = opacity.value },
        source = LocalPageBackdrop.current,
    ) {}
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
    list: LazyListState,
    contentWidth: Dp,
    coverUrl: String,
    heading: DetailHeading,
    search: PlaylistSearch? = null,
    onSubtitleClick: (() -> Unit)? = null,
    extendedInfo: (@Composable () -> Unit)?,
    primaryActions: @Composable RowScope.() -> Unit,
    additionalActions: @Composable RowScope.() -> Unit,
) {
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current
    val (title, subtitle, compactBody) = heading
    // One shared 400 ms progress drives every geometry property from HeaderLayoutStates and
    // DualStateBorderComposition.ToggleCompact, so no property chases another animated target.
    val (progress, acrylicAlpha) = headerTransitionStates(collapsed)
    if (usesNarrowDetailHeader(contentWidth)) {
        NarrowDetailHeader(
            contentWidth, scrollOffsetPx, list, progress, acrylicAlpha, collapsed,
            coverUrl, title, subtitle, onSubtitleClick, extendedInfo, primaryActions, additionalActions, search,
        )
        return
    }
    val expandedWidth = contentWidth - DETAIL_HEADER_VIEW_MARGIN * 2
    val compactWidth = minOf(contentWidth, DETAIL_HEADER_MAX_WIDTH) - 64.dp
    val expandedBody = expandedWidth - 32.dp
    val compactContent = compactWidth - 16.dp
    val actionHeight = with(density) { maxOf(36.dp, 20.sp.toDp() + 8.dp) }
    val atRestCompact by remember(progress) { derivedStateOf { progress.value >= 1f } }
    val expandedTextX = DETAIL_HEADER_COVER_EXPANDED + 16.dp
    val compactTextX = DETAIL_HEADER_COVER_COMPACT + 8.dp
    val actions = detailActionLayout(
        search, expandedBody - expandedTextX, compactContent - compactTextX, progress,
    )
    val primaryWidth = actions.compactWidth
    val compactActionsX = (compactContent - primaryWidth).coerceAtLeast(0.dp)
    val revealPx = with(density) { SHOW_TRANSLATION_Y.roundToPx() }
    Box(
        modifier = Modifier.offset(y = DETAIL_HEADER_VIEW_MARGIN)
            .headerFrame(
                progress, HeaderFrame(expandedWidth, DETAIL_HEADER_EXPANDED_HEIGHT),
                HeaderFrame(compactWidth, compactBody + 16.dp),
            )
            .translatedHeader { -scrollOffsetPx.value * (1f - progress.value) }
            .clip(CardShape)
            .headerInput(list)
            .background(colors.cardFill).border(1.dp, colors.cardStroke, CardShape),
    ) {
        DetailAcrylic(
            collapsed, scrollOffsetPx, progress, acrylicAlpha,
            expandedWidth, DETAIL_HEADER_EXPANDED_HEIGHT, compactBody + 16.dp,
        )
        Box(
            Modifier.headerFrame(
                progress, HeaderFrame(expandedBody, DETAIL_HEADER_COVER_EXPANDED, 16.dp, 16.dp),
                HeaderFrame(compactContent, compactBody, 8.dp, 8.dp),
            ),
        ) {
            Box(
                Modifier.align(Alignment.CenterStart)
                    .headerCover(progress, DETAIL_HEADER_COVER_EXPANDED, DETAIL_HEADER_COVER_COMPACT, colors.stroke)
                    .background(colors.cardSecondary),
            ) {
                CirrusImage(coverUrl, title, Modifier.fillMaxSize(), ContentScale.Crop)
            }
            Column(
                modifier = Modifier.headerFrame(
                    progress,
                    HeaderFrame(expandedBody - expandedTextX, DETAIL_HEADER_COVER_EXPANDED - actionHeight - 4.dp, expandedTextX),
                    HeaderFrame((compactActionsX - compactTextX - 8.dp).coerceAtLeast(0.dp), compactBody, compactTextX),
                ),
                verticalArrangement = Arrangement.spacedBy(0.dp, Alignment.Vertical { size, space ->
                    ((space - size) * (1f - progress.value / 2)).roundToInt()
                }),
            ) {
                Text(
                    text = title.ifBlank { "歌单" },
                    color = colors.textPrimary,
                    fontSize = if (atRestCompact) 20.sp else 24.sp,
                    lineHeight = if (atRestCompact) 26.sp else 32.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.headerTextScale(24.sp, 20.sp, progress).semantics { heading() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = subtitleColor(subtitle, onSubtitleClick),
                    fontSize = if (atRestCompact) 16.sp else 20.sp,
                    lineHeight = if (atRestCompact) 20.sp else 24.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .offset(x = (-4).dp)
                        .clip(ControlShape)
                        .subtitleAction(onSubtitleClick)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .headerTextScale(20.sp, 16.sp, progress),
                )
                if (extendedInfo != null) {
                    CollapsingReveal(!collapsed, { progress.value }, slideFromY = revealPx) {
                        if (!atRestCompact) Column(Modifier.verticalScroll(rememberScrollState())) { extendedInfo() }
                    }
                }
            }
            DetailHeaderActions(
                actions,
                Modifier.headerFrame(
                    progress,
                    HeaderFrame(expandedBody - expandedTextX, actionHeight, expandedTextX, DETAIL_HEADER_COVER_EXPANDED - actionHeight),
                    HeaderFrame(compactContent - compactActionsX, actionHeight, compactActionsX, (compactBody - actionHeight) / 2),
                ),
                collapsed, primaryActions, additionalActions,
            )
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
    list: LazyListState,
    progress: State<Float>,
    acrylicAlpha: State<Float>,
    collapsed: Boolean,
    coverUrl: String,
    title: String,
    subtitle: AnnotatedString,
    onSubtitleClick: (() -> Unit)?,
    extendedInfo: (@Composable () -> Unit)?,
    primaryActions: @Composable RowScope.() -> Unit,
    additionalActions: @Composable RowScope.() -> Unit,
    search: PlaylistSearch?,
) {
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current
    val expandedHeight = expandedDetailHeight(width)
    val compactHeight = narrowCompactHeight()
    val actionHeight = with(density) { maxOf(36.dp, 20.sp.toDp() + 8.dp) }
    val pad = if (width < 280.dp) 8.dp else 16.dp
    val expandedCover = narrowCoverSize(width)
    val compactCover = if (width < 280.dp) 40.dp else 48.dp
    val expandedWidth = width - 16.dp - pad * 2
    val compactWidth = width - 48.dp
    val actions = detailActionLayout(search, expandedWidth, compactWidth - compactCover - 8.dp, progress)
    val primaryWidth = actions.compactWidth
    val actionsX = (compactWidth - primaryWidth).coerceAtLeast(0.dp)
    val atRestCompact by remember(progress) { derivedStateOf { progress.value >= 1f } }
    val oneLine by remember(progress) { derivedStateOf { progress.value > .5f } }
    Box(
        Modifier.offset(y = DETAIL_HEADER_VIEW_MARGIN)
            .headerFrame(progress, HeaderFrame(width - 16.dp, expandedHeight), HeaderFrame(width - 32.dp, compactHeight))
            .translatedHeader { -scrollOffsetPx.value * (1f - progress.value) }
            .clip(CardShape)
            .headerInput(list)
            .background(colors.cardFill)
            .border(1.dp, colors.cardStroke, CardShape),
    ) {
        DetailAcrylic(
            collapsed, scrollOffsetPx, progress, acrylicAlpha,
            width - 16.dp, expandedHeight, compactHeight,
        )
        Column(
            Modifier.headerFrame(
                progress,
                HeaderFrame(expandedWidth, expandedHeight - 38.dp - actionHeight, pad, 16.dp),
                HeaderFrame(compactWidth, compactHeight, 8.dp),
            ),
        ) {
            Row(
                // Let large fonts grow the row above the interpolated minimum.
                Modifier.layout { child, constraints ->
                    val t = progress.value
                    val min = lerpDp(expandedCover, compactHeight, t).roundToPx()
                    val end = ((primaryWidth + 8.dp) * t).roundToPx()
                    val room = (constraints.maxWidth - end).coerceAtLeast(0)
                    val row = child.measure(constraints.copy(
                        minWidth = room, maxWidth = room, minHeight = constraints.constrainHeight(min),
                    ))
                    layout(constraints.maxWidth, row.height) { row.placeRelative(0, 0) }
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CirrusImage(
                    coverUrl, title, Modifier.headerCover(progress, expandedCover, compactCover, colors.cardStroke),
                    ContentScale.Crop,
                )
                Spacer(Modifier.headerFrame(progress, HeaderFrame(12.dp, 0.dp), HeaderFrame(8.dp, 0.dp)))
                Column(Modifier.weight(1f)) {
                    Text(
                        title.ifBlank { "歌单" }, color = colors.textPrimary,
                        modifier = Modifier.headerTextScale(20.sp, 16.sp, progress).semantics { heading() },
                        fontSize = if (atRestCompact) 16.sp else 20.sp,
                        lineHeight = if (atRestCompact) 20.sp else 24.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = if (collapsed || oneLine) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        subtitle, color = subtitleColor(subtitle, onSubtitleClick),
                        fontSize = if (atRestCompact) 12.sp else 14.sp,
                        lineHeight = if (atRestCompact) 16.sp else 20.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp).clip(ControlShape).subtitleAction(onSubtitleClick)
                            .headerTextScale(14.sp, 12.sp, progress),
                    )
                }
            }
            if (extendedInfo != null && !atRestCompact) {
                Column(
                    Modifier.fillMaxWidth().weight(1f)
                        .graphicsLayer { alpha = 1f - acrylicAlpha.value; clip = true },
                ) { extendedInfo() }
            }
        }
        DetailHeaderActions(
            actions,
            Modifier.headerFrame(
                progress,
                HeaderFrame(expandedWidth, actionHeight, pad, expandedHeight - 16.dp - actionHeight),
                HeaderFrame(compactWidth - actionsX, actionHeight, 8.dp + actionsX, (compactHeight - actionHeight) / 2),
            ),
            collapsed, primaryActions, additionalActions,
        )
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
    fullList: LazyListState = rememberLazyListState(),
    trackCovers: List<Track> = emptyList(),
    search: PlaylistSearch? = null,
    // Blank selects the original position. Null keeps a pending lookup
    // in the results list so its loading row cannot clamp that position.
    filter: String? = "",
    header: @Composable (collapsed: Boolean, scrollOffsetPx: State<Float>, contentWidth: Dp, list: LazyListState) -> Unit,
    tracks: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    val compact = LocalAdaptiveLayout.current.isCompact
    val colors = LocalCirrusColors.current
    val horizontal = if (compact) 8.dp else DETAIL_HEADER_VIEW_MARGIN
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val contentWidth = maxWidth
        // A small result set would clamp the original list's position. Keep
        // its scroll state untouched until the filter is cleared.
        val listState = if (search == null) fullList else {
            val results = rememberLazyListState()
            LaunchedEffect(filter) {
                if (filter != "" && (results.canScrollBackward || results.isScrollInProgress)) {
                    // Schedule the reset with the new rows. Synchronous remeasure
                    // is unsafe inside a subcomposed header and list.
                    results.requestScrollToItem(0)
                }
            }
            if (filter == "") fullList else results
        }
        // Keep the WinUI 304 dp top margin and 4 dp inner stroke spacing inside the scroll area.
        // WindowInsets.safeDrawing is already applied by the shell. An extra viewport inset cuts
        // every partially visible row off 16 dp above the gesture bar, even mid-scroll.
        val expandedHeight = expandedDetailHeight(contentWidth)
        val compactHeight = if (usesNarrowDetailHeader(contentWidth)) narrowCompactHeight() else wideCompactHeight
        // The compact card remains visible. Only the part that disappears travels
        // with the list, leaving the first row below the card at scrollbar zero.
        val travel = (expandedHeight - compactHeight).coerceAtLeast(1.dp)
        val collapsePx = with(density) { travel.roundToPx().toFloat() }
        // Leave room for the top matches when an IME shortens the viewport.
        // Filtering from the folded header also keeps its position stable.
        val sourceFolded by remember(fullList, collapsePx) {
            derivedStateOf { fullList.firstVisibleItemIndex > 0 || fullList.firstVisibleItemScrollOffset >= collapsePx }
        }
        val foldedSearch = filter != "" && sourceFolded
        val dockInset = if (LocalScrollBarPlayer.current == null) 0.dp else PlayerBarReserve
        val pin = foldedSearch || (search?.expanded == true && maxHeight < expandedHeight + 164.dp + dockInset)
        val headerSpace = animateDpAsState(
            if (pin) compactHeight else expandedHeight,
            if (sourceFolded || !LocalAdvancedEffects.current) snap()
            else tween(ACRYLIC_DIMENSION_MS, easing = FLYOUT_EASING),
            label = "detailSearchInset",
        )
        val gap = DETAIL_HEADER_VIEW_MARGIN * 2 + 4.dp
        // Both endpoints place the first track at compactHeight + gap when
        // folded. An animated anchor would recreate the scrollbar and
        // invalidate every visible row as the keyboard slides in and out.
        val anchor = pageScrollAnchor(0.dp, compactHeight, compactHeight + gap)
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
                entranceKey = fullList,
                trackCovers = trackCovers, firstTrackSlot = 1,
                scrollAnchor = anchor,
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
                item(key = "detail_top_space") { Spacer(Modifier.height(headerSpace.value + gap)) }
                tracks()
            }
            Box(Modifier.align(Alignment.TopCenter).zIndex(2f)) {
                header(pin || collapsed, scrollOffsetPx, contentWidth, listState)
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
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    val reserve = with(LocalDensity.current) { (14.sp.toDp() + 16.sp.toDp()) * 4 }
    if (iconOnly || collapsed && width < 124.dp + reserve) {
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
internal fun PlaylistDetailContent(
    vm: CirrusViewModel,
    detail: PlaylistDetail,
    onPlay: (List<Track>, Int, PlaybackSource) -> Unit = vm::playTracks,
) {
    val scope = rememberCoroutineScope()
    val playlist = detail.playlist
    val search = rememberSaveable(playlist.id, saver = PlaylistSearch.Saver) { PlaylistSearch() }
    BackHandler(enabled = search.expanded && !vm.showPlayer && vm.trackMenu == null && !vm.accountMenuOpen) {
        search.close()
    }
    val matches = rememberPlaylistMatches(detail, search)
    val tracks = matches?.tracks.orEmpty()
    val filtering = matches == null || matches.query.isNotEmpty()
    val latest = rememberUpdatedState(matches)
    val fullList = rememberLazyListState()
    // Align the first result with the visible row slots, even after a long
    // scroll. The preceding item is the header spacer. Never follow a live
    // scroll with these keys or the lazy list would keep replacing its rows.
    val firstSlot = remember(fullList, filtering) {
        if (filtering) (fullList.firstVisibleItemIndex - 1).coerceAtLeast(0) else 0
    }
    var subscribed by remember(playlist.id) { mutableStateOf(playlist.subscribed) }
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

    // Keep already visible rows in place during a background scan, but never
    // let an old row start a queue for a different search or occurrence.
    val play: (Int, Track?) -> Unit = play@{ index, expected ->
        val result = latest.value ?: return@play
        if (result.query != search.query.value.trim() || result.tracks.isEmpty()) return@play
        if (expected != null && result.tracks.getOrNull(index) != expected) return@play
        onPlay(result.tracks, index, playbackSource)
    }
    val heading = detailHeading(displayTitle, AnnotatedString(playlist.creatorName.ifBlank { "网易云音乐" }))
    DetailScrollLayout(
        trackCovers = tracks,
        hasFooter = tracks.isNotEmpty() || showUpdated && !filtering,
        search = search,
        filter = matches?.query,
        fullList = fullList,
        wideCompactHeight = heading.compactBody + 16.dp,
        header = { collapsed, scrollOffsetPx, contentWidth, list ->
            val compact = usesNarrowDetailHeader(contentWidth)
            val labelsOnly = contentWidth < 216.dp + with(LocalDensity.current) { 14.sp.toDp() * 7 }
            val narrowPlay = isSmartList && !collapsed && contentWidth < 156.dp + with(LocalDensity.current) { 13.sp.toDp() * 8 }
            CollapsingDetailHeader(
                collapsed = collapsed,
                scrollOffsetPx = scrollOffsetPx,
                list = list,
                contentWidth = contentWidth,
                coverUrl = playlist.coverUrl,
                heading = heading,
                search = search.takeIf { detail.tracks.isNotEmpty() },
                onSubtitleClick = if (playlist.creatorId > 0) {
                    { vm.push(Route.User(playlist.creatorId)) }
                } else null,
                extendedInfo = if (playlist.description.isBlank()) null else {
                    { DescriptionFlyout(playlist.description, available = !collapsed) }
                },
                primaryActions = {
                    DetailPlayButton(
                        contentWidth - 40.dp, collapsed, labelsOnly, tracks.isNotEmpty(),
                        smallLabel = labelsOnly && isSmartList,
                        iconOnly = narrowPlay,
                    ) { play(0, null) }
                    if (isSmartList && (!usesNarrowDetailHeader(contentWidth) || !collapsed)) {
                        // ViewModel.IsIntelligentListSupported -> RedButtonStyle "心动模式".
                        FluentButton(
                            text = "心动模式",
                            onClick = {
                                if (tracks.isEmpty() || matches?.query != search.query.value.trim()) return@FluentButton
                                onPlay(tracks.shuffled(), 0, playbackSource)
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
            if (matches == null) {
                item(key = "search-loading") { FluentProgressBar(Modifier.fillMaxWidth()) }
            } else if (tracks.isEmpty()) {
                item(key = "empty") {
                    StateView(
                        title = if (filtering) "没有匹配的歌曲" else "歌单里还没有歌曲",
                        description = if (filtering) "试试其他歌名、歌手或专辑。" else "换一张歌单，或者稍后再来看看。",
                        glyph = if (filtering) Glyphs.Search else Glyphs.Collections,
                        actionText = if (filtering) "清除筛选" else null,
                        onAction = if (filtering) ({ search.query.value = "" }) else null,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            } else {
                itemsIndexed(
                    tracks, key = { index, _ -> firstSlot + index }, contentType = { _, _ -> "track" },
                ) { index, track ->
                    TrackRow(
                        onNavigate = vm::push,
                        track = track,
                        index = index + 1,
                        listIndex = index + 1,
                        onClick = { play(index, track) },
                        onMore = { anchor -> vm.openTrackMenu(track, anchor) },
                        isCurrent = vm.playback.currentTrackId == track.id,
                        isPlaying = vm.playback.isPlaying,
                        showArtists = true,
                        showMoreButton = false,
                    )
                }
            }
            if (tracks.isNotEmpty() || showUpdated && !filtering) item(key = "footer") {
                PlaylistFooter(
                    count = if (filtering) "匹配${tracks.size}首歌曲" else "共${tracks.size}首歌曲",
                    duration = "总时长${formatTotalDuration(matches?.duration ?: 0L)}",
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
        header = { collapsed, scrollOffsetPx, contentWidth, list ->
            val compact = usesNarrowDetailHeader(contentWidth)
            val labelsOnly = contentWidth < 176.dp + with(LocalDensity.current) { 14.sp.toDp() * 7 }
            CollapsingDetailHeader(
                collapsed = collapsed,
                scrollOffsetPx = scrollOffsetPx,
                list = list,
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
