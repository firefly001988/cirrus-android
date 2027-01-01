package dev.cirrus.port.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.KeyboardShortcuts
import dev.cirrus.port.data.availableIn
import dev.cirrus.port.data.LyricLine
import dev.cirrus.port.data.lyricModes
import dev.cirrus.port.data.Track
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.PlayerViewMode
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Colours sampled from the original Windows (WinUI dark) playback drawer.
private val PlayerWhite = Color(0xFFFFFFFF)
private val PlayerArtist = Color(0xCCFFFFFF)
internal val PlayerIconTint = Color(0xE6FFFFFF)
private val PlayerIconTertiary = Color(0x99FFFFFF)
private val PlayerPlaceholder = Color(0xD1FFFFFF)
private val PlayerCrimson = Color(0xFFDC143C)
private val PlayerSliderTrack = Color(0x3FFFFFFF)
private val PlayerSegmentedFill = Color(0x07FFFFFF)
private val PlayerSegmentedBorder = Color(0x1AFFFFFF)
private val PlayerSegmentedSelected = Color(0x16FFFFFF)
private val PlayerSegmentedIndicator = Color(0xFF9BC1FE)

/** Continuous lightness ramp for bright artwork. */
internal fun foregroundDarkness(lightness: Float): Float {
    val t = ((lightness - 0.50f) / 0.24f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Keep the original dark-player foreground, including on nearly white covers.
 * Use the brightest palette stop rather than a single average over the whole display. */
internal fun playerScrimFloor(tones: List<Color>): Float {
    if (tones.isEmpty()) return .2f
    var low = .2f
    var high = .68f
    repeat(8) {
        val mid = (low + high) * .5f
        val mask = Color.Black.copy(alpha = mid)
        val tooBright = tones.any {
            val background = mask.compositeOver(it)
            val label = Color.White.copy(alpha = .76f).compositeOver(background)
            (label.luminance() + .05f) / (background.luminance() + .05f) < 4.55f
        }
        if (tooBright) low = mid else high = mid
    }
    return high
}

/**
 * Full-screen playback drawer modelled on the Windows client (`Views/PlaybackControlView.xaml`):
 * a 192×32 collapse chevron, then the `PlaybackControlPanel` with a cover/core column and an
 * optional lyrics or queue column.
 */
@Composable
fun PlayerScreen(vm: CirrusViewModel) {
    val track = vm.currentTrack
    val dynamicBackground = vm.dynamicBackground && LocalAdvancedEffects.current
    val transition = LocalPlayerTransition.current
    Box(Modifier.fillMaxSize()) {
        // The dock's acrylic is the expanding surface. Blend the album
        // material into it only over the second half of the actual area.
        Box(Modifier.matchParentSize().graphicsLayer {
            if (transition?.connected == true) alpha = transition.tint(size)
        }.background(Color(0xFF101114))) {
            PlayerBackdrop(
                coverUrl = track?.cover.orEmpty(),
                playing = vm.playback.isPlaying,
                dynamicBackground = dynamicBackground,
                onColorsChanged = { vm.updatePlayerAmbient(it) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        CirrusTheme(darkTheme = true, displayFont = vm.displayFont) {
            BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                val short = maxHeight < 480.dp
                val wide = maxWidth >= 600.dp || (short && maxWidth >= 480.dp)
                val barHeight = if (short) 36.dp else 56.dp
                val available = (maxHeight - barHeight).coerceAtLeast(0.dp)
                val minimum = if (wide) 202.dp else 288.dp
                val bodyHeight = maxOf(available, minimum)
                val width = maxWidth
                Column(Modifier.fillMaxSize()) {
                    CollapseBar(onCollapse = { vm.showPlayer = false }, height = barHeight)
                    // Very short split windows may be shorter than the controls alone.
                    // Make every action reachable without scaling icons below target size.
                    val overflow = if (available < minimum) Modifier.verticalScroll(rememberScrollState()) else Modifier
                    Box(Modifier.fillMaxWidth().weight(1f).then(overflow)) {
                        Box(Modifier.fillMaxWidth().height(bodyHeight)) {
                            if (track == null) {
                                Text(
                                    "当前没有正在播放的歌曲", Modifier.align(Alignment.Center),
                                    color = PlayerArtist, fontSize = 14.sp,
                                )
                            } else if (wide) {
                                val densityLevel = when {
                                    bodyHeight < 380.dp || width < 600.dp -> 2
                                    bodyHeight < 560.dp -> 1
                                    else -> 0
                                }
                                val compact = densityLevel == 2
                                val inset = if (compact) 12.dp else 32.dp
                                Box(Modifier.fillMaxSize().padding(horizontal = inset, vertical = if (compact) 4.dp else 16.dp)) {
                                    WidePlayer(
                                        vm, track, vm.playerViewMode, densityLevel, Modifier.fillMaxSize(),
                                        compact = compact, useHeaderArt = bodyHeight < 272.dp,
                                    )
                                }
                            } else PhonePlayer(vm, track, width, bodyHeight)
                        }
                    }
                }
            }
        }
    }
}

/**
 * A cross-faded backdrop: the Isolation four-colour wave when dynamic backgrounds are enabled,
 * or the previous static blurred-artwork fallback when the setting is off (or animations are off).
 */
@Composable
private fun PlayerBackdrop(
    coverUrl: String,
    playing: Boolean,
    dynamicBackground: Boolean,
    modifier: Modifier = Modifier,
    onLightnessChanged: (Float) -> Unit = {},
    onColorsChanged: (List<Color>) -> Unit = {},
) {
    Crossfade(
        targetState = dynamicBackground,
        animationSpec = tween(durationMillis = 420),
        modifier = modifier,
        label = "playerBackdrop",
    ) { enabled ->
        Box(Modifier.fillMaxSize()) {
            if (enabled) {
                var scrim by remember { mutableFloatStateOf(.28f) }
                IsolationBackground(
                    coverUrl = coverUrl,
                    playing = playing,
                    onLightnessChanged = onLightnessChanged,
                    onColorsChanged = { tones ->
                        scrim = playerScrimFloor(tones)
                        onColorsChanged(tones)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = maxOf(.30f, scrim)),
                                Color.Black.copy(alpha = scrim),
                                Color.Black.copy(alpha = maxOf(.48f, scrim)),
                                Color.Black.copy(alpha = .81f),
                            )
                        )
                    )
                )
            } else {
                if (coverUrl.isNotBlank() && LocalAdvancedEffects.current && android.os.Build.VERSION.SDK_INT >= 31) {
                    PlayerCoverImage(
                        url = coverUrl,
                        description = null,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.38f }
                            .blur(56.dp, BlurredEdgeTreatment.Unbounded),
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color(0x9E0E1016), Color(0xC20E1016), Color(0xEB0E1016))
                        )
                    )
                )
            }
        }
    }
}

/**
 * The whole 56 dip header strip (24 dip title-bar compensation + Windows' 32 dip button row) is
 * the touch target for collapsing the drawer; the Fluent chevron (E70D) stays visually centred in
 * the lower 32 dip row exactly like the desktop 192×32 button.
 */
@Composable
private fun CollapseBar(onCollapse: () -> Unit, height: Dp) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .playerControls()
            .pointerInput(onCollapse) { detectTapGestures { onCollapse() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier.size(width = 192.dp, height = 32.dp)
                .playerFocusTarget(mini = false).playerButton("收起播放页", onCollapse),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(width = 20.dp, height = 20.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.08f, size.height * 0.36f)
                    lineTo(size.width * 0.5f, size.height * 0.68f)
                    lineTo(size.width * 0.92f, size.height * 0.36f)
                }
                drawPath(
                    path = path,
                    color = Color(0xFFF2F2F2),
                    style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

/**
 * WinUI text styles use 4/3 em line boxes in device-independent pixels. Compose needs an explicit
 * [LineHeightStyle] (otherwise `lineHeight` is ignored) and `includeFontPadding = false` (otherwise
 * the CJK fallback font inflates the box); converting dp → sp keeps the desktop proportions when
 * the user changes the system font scale.
 */
private val WinLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)
private val WinPlatformStyle = PlatformTextStyle(includeFontPadding = false)

@Composable
private fun winTextStyle(fontSizeDp: Float, lineHeightDp: Float, weight: FontWeight, color: Color = PlayerWhite): TextStyle {
    val density = LocalDensity.current
    val family = MaterialTheme.typography.bodyLarge.fontFamily
    return remember(fontSizeDp, lineHeightDp, weight, color, density, family) {
        TextStyle(
            fontFamily = family,
            fontSize = with(density) { fontSizeDp.dp.toSp() },
            lineHeight = with(density) { lineHeightDp.dp.toSp() },
            lineHeightStyle = WinLineHeightStyle,
            platformStyle = WinPlatformStyle,
            fontWeight = weight,
            color = color,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// PlaybackControlPanel (port of Layout/PlaybackControlPanel.cs)
// ---------------------------------------------------------------------------------------------

private data class PanelColumns(val col1: Int, val col2: Int, val single: Int, val gap: Int)

private fun panelColumns(mode: PlayerViewMode, width: Int, height: Int, density: Float, compact: Boolean): PanelColumns {
    val gap = ((if (compact) 16f else 32f) * density).roundToInt()
    if (compact) {
        val primary = min((width - gap) / 2, (340f * density).roundToInt())
        val detail = min(width - gap - primary, (primary * 1.5f).roundToInt())
        return PanelColumns(primary, if (mode == PlayerViewMode.Cover) 0 else detail, primary, gap)
    }
    val shortSideDp = min(width, height) / density
    val maxCoverDp = max((floor(shortSideDp / 200f) + 1f) * 100f, 300f)
    val maxCover = (maxCoverDp * density).roundToInt()
    val single = min(width, maxCover)
    val col1 = if (mode == PlayerViewMode.Cover) {
        single
    } else {
        min(((width - gap) * 0.5f).roundToInt(), maxCover)
    }
    val col2 = if (mode == PlayerViewMode.Cover) {
        0
    } else {
        min(width - gap - col1, (maxCover * 1.5f).roundToInt())
    }
    return PanelColumns(col1, col2, single, gap)
}

// Fluent "Default" motion curve (cubic-bezier(0.1, 0.9, 0.2, 1)); the toolkit implicit animations
// used by the Windows playback view leave Default/EaseInOut to Composition, which follows the
// Fluent motion guidelines for entering/exiting and offset transitions.
private val PanelModeEasing = CubicBezierEasing(0.1f, 0.9f, 0.2f, 1f)

private data class PaneRect(val y: Int, val w: Int, val h: Int)

private data class PanelGeometry(
    val cover: Int,
    val artX: Float,
    val artY: Float,
    val coreX: Float,
    val coreY: Float,
    val pane: PaneRect?,
    val slide: Float,
)

private fun panelGeometry(
    mode: PlayerViewMode, width: Int, height: Int, cols: PanelColumns, coreHeight: Int, density: Float,
    compact: Boolean, embedded: Boolean,
): PanelGeometry {
    // A short landscape display has room beside the controls, but not above
    // them. The same cover moves into the track header when lyrics open.
    if (compact && mode == PlayerViewMode.Cover) {
        val art = minOf(height, width - cols.gap - cols.col1)
        val start = (width - cols.col1 - cols.gap - art) / 2f
        return PanelGeometry(
            art, start, (height - art) / 2f, start + art + cols.gap,
            (height - coreHeight) / 2f, null, 0f,
        )
    }
    val cover = if (embedded) (48f * density).roundToInt() else max(0, min(cols.col1, height - coreHeight))
    val stackHeight = if (embedded) 0 else cover
    val totalHeight = stackHeight + coreHeight
    val hasPane = mode != PlayerViewMode.Cover && cols.col2 > 0
    val totalWidth = cols.col1 + if (hasPane) cols.gap + cols.col2 else 0
    val originX = (width - totalWidth) / 2f
    val originY = (height - totalHeight) / 2f
    val pane = if (hasPane) {
        PaneRect(
            y = if (compact) 0 else originY.roundToInt(),
            w = cols.col2,
            h = if (compact) height else totalHeight,
        )
    } else null
    val slide = if (hasPane) ((cols.single + cols.col2 - cols.col1) * 0.5f).coerceAtLeast(0f) else 0f
    return PanelGeometry(
        cover = cover,
        artX = if (embedded) originX else originX + (cols.col1 - cover) / 2f,
        artY = originY + if (embedded) 2f * density else 0f,
        coreX = originX,
        coreY = originY + stackHeight,
        pane = pane,
        slide = slide,
    )
}

/** One reversible position controls the artwork, controls and incoming pane.
 * Measure both endpoints against the same core height; there is no target
 * placement on screen before an animation has had a chance to start. */
@Composable
private fun WidePlayer(
    vm: CirrusViewModel,
    track: Track,
    mode: PlayerViewMode,
    densityLevel: Int,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    useHeaderArt: Boolean = false,
) {
    val paneOpen = mode != PlayerViewMode.Cover
    val reveal by animateFloatAsState(
        if (paneOpen) 1f else 0f,
        // An on-screen cover starts at rest. The steep flyout curve can
        // skip half the path on the first frame after mounting a queue.
        tween(LAYOUT_IMPLICIT_MS, easing = PlayerOpenEase),
        label = "playerPanelLayout",
    )
    var lastPane by remember { mutableStateOf(if (paneOpen) mode else PlayerViewMode.Lyrics) }
    if (paneOpen) SideEffect { lastPane = mode }
    val paneMode = if (paneOpen) mode else lastPane
    var paneSlide by remember { mutableIntStateOf(0) }

    val artworkSlot: @Composable () -> Unit = {
        ExpandedArtwork(vm, track, Modifier.fillMaxSize())
    }
    val coreSlot: @Composable () -> Unit = {
        PlayerCore(
            vm, track, densityLevel, Modifier.fillMaxWidth().playerControls(followCover = true),
            artworkInset = if (useHeaderArt) 56.dp * (reveal * reveal) else 0.dp,
        )
    }
    val paneSlot: @Composable () -> Unit = {
        if (paneOpen || reveal > 0f) {
            PlayerRightPane(
                vm, paneMode, paneSlide,
                Modifier.fillMaxSize().graphicsLayer { alpha = reveal }.playerControls(),
            )
        }
    }

    Layout(
        modifier = modifier,
        contents = listOf(artworkSlot, coreSlot, paneSlot),
    ) { (artItems, coreItems, paneItems), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val p = reveal
        val single = panelColumns(PlayerViewMode.Cover, width, height, density, compact)
        val split = panelColumns(paneMode, width, height, density, compact)
        val coreWidth = lerp(single.col1, split.col1, p)
        val core = coreItems.first().measure(Constraints(minWidth = coreWidth, maxWidth = coreWidth, maxHeight = height))
        val from = panelGeometry(PlayerViewMode.Cover, width, height, single, core.height, density, compact, false)
        val to = panelGeometry(paneMode, width, height, split, core.height, density, compact, useHeaderArt)

        val coreX = lerp(from.coreX, to.coreX, p)
        // Landscape phones start side by side. Land the whole square
        // before the controls slide underneath. The easing stays within
        // the remaining space and has zero velocity at the landing point.
        val pose = if (compact) {
            val landingEdge = to.artX + to.cover + 8.dp.toPx()
            val travel = (from.coreX - landingEdge).coerceAtLeast(1f)
            val remaining = ((coreX - landingEdge) / travel).coerceIn(0f, 1f)
            1f - remaining * remaining * (2f - remaining)
        } else p
        val artX = lerp(from.artX, to.artX, pose)
        val artY = lerp(from.artY, to.artY, pose)
        val coreY = lerp(from.coreY, to.coreY, pose)
        val side = lerp(from.cover, to.cover, pose).coerceAtLeast(1)
        val artwork = artItems.first().measure(Constraints.fixed(side, side))
        val rect = to.pane
        paneSlide = to.slide.roundToInt()
        val pane = if (rect != null) paneItems.firstOrNull()?.measure(Constraints.fixed(rect.w, rect.h)) else null
        layout(width, height) {
            artwork.place(artX.roundToInt(), artY.roundToInt())
            core.place(coreX.roundToInt(), coreY.roundToInt())
            if (pane != null && rect != null) {
                pane.place(coreX.roundToInt() + coreWidth + split.gap, rect.y)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Core column: artwork footer, transport and the Cover / Lyrics / Queue segmented control
// ---------------------------------------------------------------------------------------------

internal data class CoreSpacing(val padding: Dp, val transport: Dp) {
    // The title's top/bottom padding and the space above the tab strip
    // change along with the transport when a tall phone shows the cover.
    fun heightPx(density: Density): Int = with(density) {
        2 * padding.roundToPx() + (padding - 8.dp).coerceAtLeast(0.dp).roundToPx() + transport.roundToPx()
    }
}

private fun coreSpacing(level: Int) = when (level) {
    2 -> CoreSpacing(2.dp, 52.dp)
    1 -> CoreSpacing(8.dp, 76.dp)
    else -> CoreSpacing(16.dp, 92.dp)
}

@Composable
private fun animatedCoreSpacing(level: Int): CoreSpacing {
    val target = coreSpacing(level)
    val spec = tween<Dp>(LAYOUT_IMPLICIT_MS, easing = PlayerOpenEase)
    val padding by animateDpAsState(target.padding, spec, label = "corePadding")
    val transport by animateDpAsState(target.transport, spec, label = "transportHeight")
    return CoreSpacing(padding, transport)
}

@Composable
internal fun PlayerCore(
    vm: CirrusViewModel,
    track: Track,
    densityLevel: Int,
    modifier: Modifier = Modifier,
    streamLabel: String = vm.playback.streamLabelFor(track.id),
    artworkInset: Dp = 0.dp,
    spacing: CoreSpacing = animatedCoreSpacing(densityLevel),
) {
    val playback = vm.playback
    val rowPadding = spacing.padding
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = artworkInset, top = rowPadding, bottom = (rowPadding - 8.dp).coerceAtLeast(0.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerTrackInfo(vm, track, Modifier.weight(1f))
            CoreIconButton(
                description = if (vm.isLiked(track.id)) "取消喜欢" else "喜欢",
                onClick = { vm.toggleLike(track) },
            ) {
                Icon(
                    imageVector = if (vm.isLiked(track.id)) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = null,
                    tint = if (vm.isLiked(track.id)) PlayerCrimson else PlayerIconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
            var moreAnchor by remember { mutableStateOf(Rect.Zero) }
            CoreIconButton(
                description = "更多操作",
                onClick = { vm.openTrackMenu(track, moreAnchor, fromPlayer = true) },
                modifier = Modifier.onGloballyPositioned { moreAnchor = it.boundsInWindow() },
            ) {
                CirrusIcon(Glyphs.MoreHorizontal, size = 20.dp, tint = PlayerIconTint)
            }
        }
        val duration = (playback.durationMs.takeIf { it > 0 } ?: track.durationMs).coerceAtLeast(0)
        var preview by remember(track.id, duration) { mutableStateOf<Long?>(null) }
        val elapsedSeconds by remember(track.id, duration) {
            derivedStateOf { (preview ?: playback.positionMs) / 1000L }
        }
        val totalTime = remember(duration) { mediaTime(duration) }
        PlayerTimeline(vm, track, onPreview = { preview = it }, compact = densityLevel == 2) {
            PlaybackTimes(mediaTime(elapsedSeconds * 1000L), totalTime, streamLabel)
        }
        PlayerTransport(vm, densityLevel, spacing.transport)
        Box(
            modifier = Modifier.fillMaxWidth().padding(top = rowPadding),
            contentAlignment = Alignment.Center,
        ) {
            PlayerSegmented(mode = vm.playerViewMode, onSelect = vm::updatePlayerViewMode)
        }
    }
}

/** Reserve the same space for both timestamps so a change from 9:59 to 10:00
 * never pulls the format caption away from the centre of the slider. */
@Composable
private fun PlaybackTimes(elapsed: String, duration: String, streamLabel: String) {
    val timeStyle = winTextStyle(14f, 18.67f, FontWeight.Medium)
    Layout(modifier = Modifier.fillMaxWidth(), content = {
        Text(elapsed, style = timeStyle, maxLines = 1)
        Text(duration, style = timeStyle, maxLines = 1)
        if (streamLabel.isNotBlank()) {
            val caption = remember(streamLabel) {
                buildAnnotatedString {
                    append(streamLabel)
                    // Use the reference's warm accent only for a reported lossless tier.
                    val tier = streamLabel.substringBefore(" · ")
                    if (tier == "无损" || tier == "高解析度无损" || tier == "超清母带") {
                        addStyle(SpanStyle(color = Color(0xFFFFBB93), fontWeight = FontWeight.SemiBold), 0, tier.length)
                    }
                    streamLabel.forEachIndexed { index, c ->
                        if (c == '·' && index in 1 until streamLabel.lastIndex) {
                            addStyle(SpanStyle(color = Color(0x70FFFFFF), letterSpacing = 1.sp), index - 1, index + 2)
                        }
                    }
                }
            }
            Text(
                caption,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = winTextStyle(11f, 14f, FontWeight.Medium, PlayerArtist),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }) { children, constraints ->
        val width = constraints.maxWidth
        val half = constraints.copy(minWidth = 0, maxWidth = width / 2)
        val start = children[0].measure(half)
        val end = children[1].measure(half)
        val margin = maxOf(start.width, end.width) + 6.dp.roundToPx()
        val caption = children.getOrNull(2)?.measure(
            constraints.copy(minWidth = 0, maxWidth = (width - 2 * margin).coerceAtLeast(0)),
        )
        val h = maxOf(start.height, end.height, caption?.height ?: 0)
        layout(width, h) {
            start.placeRelative(0, (h - start.height) / 2)
            end.placeRelative(width - end.width, (h - end.height) / 2)
            caption?.placeRelative((width - caption.width) / 2, (h - caption.height) / 2)
        }
    }
}

@Composable
private fun CoreIconButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: (@Composable () -> Unit),
) {
    Box(
        modifier = modifier.size(40.dp).playerButton(description, onClick),
        contentAlignment = Alignment.Center,
    ) {
        glyph()
    }
}

@Composable
private fun PlayerTrackInfo(vm: CirrusViewModel, track: Track, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = track,
        contentKey = { it.id },
        transitionSpec = {
            fadeIn(tween(durationMillis = 420, delayMillis = 70)) togetherWith fadeOut(tween(durationMillis = 220))
        },
        modifier = modifier,
        label = "trackInfoCrossfade",
    ) { shown ->
        Column(Modifier.fillMaxWidth()) {
            val titleStyle = winTextStyle(20f, 26.67f, FontWeight.Bold)
            val artistStyle = winTextStyle(16f, 21.33f, FontWeight.Normal, PlayerArtist)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = shown.name,
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (shown.vip) VipBadge(onArtwork = true)
                if (shown.explicit) {
                    Spacer(Modifier.width(4.dp))
                    CirrusIcon(Glyphs.Explicit, size = 20.dp, tint = PlayerIconTertiary)
                }
            }
            Text(
                text = shown.links(TrackMetadata.Credits, vm::push),
                style = artistStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Extends the slider 4 dip past both sides of the core column (upstream Margin="-4,0"). */
private fun Modifier.glidyBleed(): Modifier = layout { measurable, constraints ->
    val bleed = 4.dp.roundToPx()
    val fixedHeight = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
    val placeable = measurable.measure(
        Constraints.fixed(constraints.maxWidth + bleed * 2, fixedHeight)
    )
    layout(constraints.maxWidth, placeable.height) {
        placeable.place(-bleed, 0)
    }
}

/**
 * Port of `GlidySlider`: a rounded pill without a thumb. Idle it is a half-height, half-opacity
 * track; while pressed (touch drag) it expands to full height with a solid foreground segment.
 */
@Composable
internal fun PlayerTimeline(
    vm: CirrusViewModel,
    track: Track,
    modifier: Modifier = Modifier,
    trackColor: Color = PlayerSliderTrack,
    progressColor: Color = PlayerWhite,
    mini: MiniTimelineGeometry? = null,
    interactive: Boolean = true,
    onPreview: (Long?) -> Unit = {},
    heldPosition: Long? = null,
    compact: Boolean = false,
    readout: (@Composable () -> Unit)? = null,
) {
    val playback = vm.playback
    val length = (playback.durationMs.takeIf { it > 0 } ?: track.durationMs).coerceAtLeast(0)
    val duration = length.coerceAtLeast(1L)
    val preview by rememberUpdatedState(onPreview)
    val interaction = remember(track.id) { MutableInteractionSource() }
    var hovered by remember(track.id, length) { mutableStateOf(false) }
    val focused by interaction.collectIsFocusedAsState()
    val keyboard = LocalFluentInput.current
    val highContrast = LocalHighTextContrast.current
    var pressing by remember(track.id, length) { mutableStateOf(false) }
    var dragging by remember(track.id, length) { mutableStateOf(false) }
    var dragRatio by remember(track.id) { mutableFloatStateOf(0f) }
    val expansion by animateFloatAsState(
        targetValue = if (dragging || pressing || hovered || (focused && keyboard.keyboardActive)) 1f else 0f,
        // GlidySlider.cs BuildSpringVector3Animation + CompositionAnimationExtensions defaults
        // (period 150 ms, damping 0.8 -> stiffness ~1755).
        animationSpec = spring(dampingRatio = GLIDY_SLIDER_SPRING_DAMPING, stiffness = 1755f),
        label = "timelineExpansion",
    )
    val seekState by rememberUpdatedState<(Float) -> Unit> { ratio -> playback.seekTo((ratio * duration).toLong()) }

    // In the resting mini bar, the thin line is decorative. Let taps there open the player.
    // Keep the hit target mounted during a drag even if the pointer temporarily leaves the bar.
    val input = if (interactive || dragging) {
        val seekPosition = heldPosition ?: if (dragging) (dragRatio * duration).toLong() else playback.positionMs
        val readoutText = remember(seekPosition / 1000L, length) {
            "${mediaTime(seekPosition)} / ${mediaTime(length)}"
        }
        Modifier
            .fluentRangeInput(
                "播放进度", readoutText,
                seekPosition.toFloat(), 0f..length.toFloat(), 5000f, 30_000f,
                enabled = length > 0L, dark = mini == null || LocalCirrusColors.current.isDark,
                interaction = interaction,
            ) { playback.seekTo(it.toLong()) }
            // Android can deliver an out-of-bounds Move before it sends
            // hover exit. Observe coordinates without consuming the gesture.
            .pointerInput(length, track.id) {
                if (length == 0L) return@pointerInput
                try {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pointer = event.changes.firstOrNull() ?: continue
                            val pos = pointer.position
                            hovered = (pointer.type == PointerType.Mouse || pointer.type == PointerType.Stylus) &&
                                event.type != PointerEventType.Exit &&
                                pos.x >= 0f && pos.x < size.width && pos.y >= 0f && pos.y < size.height
                        }
                    }
                } finally { hovered = false }
            }
            .pointerInput(length, track.id) {
                if (length == 0L) return@pointerInput
                detectTapGestures(
                    onPress = {
                        pressing = true
                        try { tryAwaitRelease() } finally { pressing = false }
                    },
                    onTap = { offset ->
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        seekState(ratio)
                    },
                )
            }
            .pointerInput(length, track.id) {
                if (length == 0L) return@pointerInput
                try {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            dragRatio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            preview((dragRatio * duration).toLong())
                        },
                        onDragEnd = {
                            dragging = false
                            seekState(dragRatio)
                            preview(null)
                        },
                        onDragCancel = { dragging = false; preview(null) },
                    ) { change, _ ->
                        change.consume()
                        dragRatio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        preview((dragRatio * duration).toLong())
                    }
                } finally {
                    // Pointer input may be disposed if the stream duration changes mid-drag.
                    if (dragging) {
                        dragging = false
                        preview(null)
                    }
                }
            }
    } else Modifier
    Column(modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (mini != null) 16.dp else 24.dp)
                .then(if (mini == null) Modifier.glidyBleed() else Modifier)
                .then(input),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // A normal media tick moves the rail by about a pixel. Restarting
                // a spring for every tick schedules extra frames, even in the dock.
                val shownRatio = when {
                    heldPosition != null -> heldPosition.toFloat() / duration
                    dragging -> dragRatio
                    else -> playback.positionMs.toFloat() / duration
                }.coerceIn(0f, 1f)
                val e = expansion.coerceIn(0f, 1f)
                val h = minOf(16.dp.toPx(), size.height)
                val fullWidth = size.width
                val idleHeight = mini?.thickness?.toPx() ?: (h * 0.5f)
                val trackHeight = idleHeight + (h - idleHeight) * e
                val trackWidth = if (mini != null) fullWidth else fullWidth - (h * 0.5f) * (1f - e)
                val left = (fullWidth - trackWidth) * 0.5f
                val hover = mini?.expansion ?: 1f
                // Full player: grow upwards and lift the lower edge by the
                // same amount as the time row. The gesture region stays put.
                val top = if (mini == null) size.height - trackHeight - timeRowLift(e)
                    else (h - trackHeight) * 0.5f * hover
                drawPlaybackRail(
                    trackColor, progressColor.copy(alpha = if (highContrast) 1f else 1f - 0.5f * hover * (1f - e)),
                    Offset(left, top), Size(trackWidth, trackHeight), shownRatio,
                )
            }
        }
        if (readout != null) {
            Box(
                Modifier.fillMaxWidth()
                    .padding(top = TIME_ROW_GAP, bottom = if (compact) 0.dp else TIME_ROW_GAP)
                    .offset { IntOffset(0, -timeRowLift(expansion).roundToInt()) },
            ) { readout() }
        }
    }
}

/** GlidySlider uses one capsule for both layers. Reveal a full-height
 * foreground through the same contour without adding a moving thumb. */
internal fun DrawScope.drawPlaybackRail(
    track: Color, fill: Color, origin: Offset, rail: Size, fraction: Float,
) {
    if (rail.isEmpty()) return
    val radius = CornerRadius(rail.minDimension / 2f)
    drawRoundRect(track, origin, rail, radius)
    val width = rail.width * fraction.coerceIn(0f, 1f)
    if (width > 0f) {
        clipRect(right = origin.x + width) { drawRoundRect(fill, origin, rail, radius) }
    }
}

// Half the change from the resting 8 dp track to the expanded 16 dp track.
private val TIME_ROW_GAP = 4.dp
private fun Density.timeRowLift(expansion: Float): Float =
    TIME_ROW_GAP.toPx() * expansion.coerceIn(0f, 1f)

@Composable
private fun PlayerTransport(vm: CirrusViewModel, densityLevel: Int, transportHeight: Dp, modifier: Modifier = Modifier) {
    val playback = vm.playback
    Row(
        modifier = modifier.fillMaxWidth().height(transportHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoreIconButton(
            description = "切换播放模式",
            onClick = {
                playback.cycleMode()
                vm.showToast(playModeLabel(playback.mode))
            },
        ) {
            CirrusIcon(playModeIcon(playback.mode), size = 20.dp, tint = PlayerIconTint)
        }
        val tight = densityLevel == 2
        val side = if (tight) 40.dp else 48.dp
        val gap = if (tight) 4.dp else 12.dp
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransportButton(Glyphs.Rewind, side, 32.dp, "上一曲", KeyboardShortcuts.ACTION_PREVIOUS) { playback.previous() }
            Spacer(Modifier.width(gap))
            TransportButton(
                glyph = if (playback.isPlaying) Glyphs.Pause else Glyphs.Play,
                buttonSize = if (tight) 48.dp else 60.dp,
                glyphSize = 40.dp,
                description = if (playback.isPlaying) "暂停" else "播放",
                shortcut = KeyboardShortcuts.ACTION_PLAY_PAUSE,
            ) { playback.togglePlayPause() }
            Spacer(Modifier.width(gap))
            TransportButton(Glyphs.FastForward, side, 32.dp, "下一曲", KeyboardShortcuts.ACTION_NEXT) { playback.next() }
        }
        AudioPanelButton(vm, inPlayer = true, color = PlayerIconTint, size = 40.dp)
    }
}

@Composable
private fun TransportButton(
    glyph: String, buttonSize: Dp, glyphSize: Dp, description: String, shortcut: String, onClick: () -> Unit,
) {
    // The outer box reserves the visual slot but is NOT clickable. Only the exact icon-sized
    // area handles taps, so the flank areas beside previous/next are completely inert — no
    // enlarged touch padding can turn a flank tap into a previous/next or seek-to-start action.
    Box(modifier = Modifier.size(buttonSize), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.size(glyphSize).playerButton(description, onClick, tooltip = KeyboardShortcuts.hint(description, shortcut)),
            contentAlignment = Alignment.Center,
        ) {
            CirrusIcon(glyph, size = glyphSize, tint = PlayerIconTint)
        }
    }
}

private fun segmentedGlyph(mode: PlayerViewMode): String = when (mode) {
    PlayerViewMode.Cover -> Glyphs.Disc
    PlayerViewMode.Lyrics -> Glyphs.SlideText
    PlayerViewMode.Queue -> Glyphs.AppsList
}

private fun segmentedLabel(mode: PlayerViewMode): String = when (mode) {
    PlayerViewMode.Cover -> "封面"
    PlayerViewMode.Lyrics -> "歌词"
    PlayerViewMode.Queue -> "播放队列"
}

/** CommunityToolkit `Segmented`: 3 × 42×32 items, 4 dip radius, accent pill straddling the bottom edge. */
@Composable
private fun PlayerSegmented(mode: PlayerViewMode, onSelect: (PlayerViewMode) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(4.dp)
    val focus = remember { PlayerViewMode.entries.map { FocusRequester() } }
    val contrast = LocalHighTextContrast.current
    val indicator by animateDpAsState(
        42.dp * mode.ordinal + 13.dp, tween(COMBO_PILL_MS, easing = COMBO_EASING),
        label = "playerModeIndicator",
    )
    Box(modifier) {
        Box(
            modifier = Modifier
                .width(42.dp * PlayerViewMode.entries.size)
                .height(32.dp)
                .clip(shape)
                .background(PlayerSegmentedFill),
        ) {
            Row(Modifier.matchParentSize().selectableGroup()) {
                PlayerViewMode.entries.forEach { item ->
                    val selected = item == mode
                    val fill by animateColorAsState(
                        if (selected) { if (contrast) Color(0xFF73D8FF) else PlayerSegmentedSelected } else Color.Transparent,
                        tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "playerModeFill",
                    )
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .fillMaxHeight()
                            .background(fill)
                            .focusRequester(focus[item.ordinal])
                            .onPreviewKeyEvent { event ->
                                if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return@onPreviewKeyEvent false
                                val delta = when (event.key) {
                                    Key.DirectionLeft -> -1
                                    Key.DirectionRight -> 1
                                    Key.MoveHome -> -item.ordinal
                                    Key.MoveEnd -> focus.lastIndex - item.ordinal
                                    else -> return@onPreviewKeyEvent false
                                }
                                if (event.type == KeyEventType.KeyDown) {
                                    val next = (item.ordinal + delta + focus.size) % focus.size
                                    focus[next].requestFocus()
                                    onSelect(PlayerViewMode.entries[next])
                                }
                                true
                            }
                            .playerButton(segmentedLabel(item), { onSelect(item) }, role = Role.Tab)
                            .semantics { this.selected = selected },
                        contentAlignment = Alignment.Center,
                    ) {
                        CirrusIcon(segmentedGlyph(item), size = 24.dp, tint = if (contrast && selected) Color.Black else PlayerWhite)
                    }
                }
            }
            Box(Modifier.matchParentSize().border(1.dp, if (contrast) Color.White else PlayerSegmentedBorder, shape))
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset { IntOffset(indicator.roundToPx(), 1.5.dp.roundToPx()) }
                .size(width = 16.dp, height = 3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(if (contrast) Color.White else PlayerSegmentedIndicator),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Right column: lyrics or upcoming queue, swapped with the upstream 400 ms slide + fade
// ---------------------------------------------------------------------------------------------

@Composable
private fun PlayerRightPane(vm: CirrusViewModel, mode: PlayerViewMode, slidePx: Int, modifier: Modifier = Modifier) {
    val end = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -slidePx else slidePx
    AnimatedContent(
        targetState = mode,
        transitionSpec = {
            // Queue is the last tab. Move both panes in the same direction,
            // reversing the path when returning to the lyrics.
            val offset = if (targetState == PlayerViewMode.Queue) end else -end
            val exitMs = if (initialState == PlayerViewMode.Queue) 300 else 400
            (slideInHorizontally(tween(400, easing = PanelModeEasing)) { offset } +
                fadeIn(tween(400, easing = PanelModeEasing))) togetherWith
                (slideOutHorizontally(tween(400, easing = PanelModeEasing)) { -offset } +
                    fadeOut(tween(exitMs, easing = PanelModeEasing)))
        },
        modifier = modifier,
        label = "playerRightPane",
    ) { shown ->
        when (shown) {
            PlayerViewMode.Queue -> PlayerQueuePane(vm, Modifier.fillMaxSize())
            else -> PlayerLyricsPane(vm, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun PlayerLyricsPane(
    vm: CirrusViewModel,
    modifier: Modifier = Modifier,
    lyrics: List<LyricLine> = vm.lyrics,
) {
    val modes = remember(lyrics) { lyricModes(lyrics) }
    val mode = vm.lyricMode.availableIn(modes)
    Box(modifier) {
        if (lyrics.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (vm.lyricsFailed) {
                    Text(
                        "重新加载歌词", color = PlayerWhite, fontSize = 14.sp,
                        modifier = Modifier.clip(ControlShape).clickable(role = Role.Button, onClick = vm::retryLyrics)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                } else {
                    Text(if (vm.lyricsLoading) "正在加载歌词…" else "暂无歌词", color = PlayerPlaceholder, fontSize = 13.sp)
                }
            }
        } else {
            GlidyLyrics(
                lines = lyrics,
                baseFontSize = vm.lyricsFontSize,
                mode = mode,
                position = vm.playback.positionMs,
                isPlaying = vm.playback.isPlaying && LocalWindowInfo.current.isWindowFocused,
                onSeek = { vm.playback.seekTo(it) },
                wordHighlighting = vm.wordHighlighting && !vm.batterySaver,
                style = vm.lyricStyle,
                source = vm.lyricsSource,
                modifier = Modifier.fillMaxSize().padding(end = 48.dp),
            )
        }
        LyricsSettingsButtons(vm, mode, modes, Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun PlayerQueuePane(vm: CirrusViewModel, modifier: Modifier = Modifier) {
    // PlaybackControlView.xaml uses a dark scrim over the flowing backdrop: queue text stays
    // white regardless of the ambient artwork lightness.
    val primary = PlayerWhite
    val secondary = Color(0xC5FFFFFF)
    val playback = vm.playback
    // SnapshotStateList.toList() shares the immutable snapshot. Avoid copying
    // the entire queue into the first frame of the tab switch.
    val queue = playback.queue.toList()
    val start = (playback.currentIndex + 1).coerceIn(0, queue.size)
    val upcoming = queue.subList(start, queue.size)
    val source = vm.playbackSource
    Column(modifier) {
        if (source != null) {
            QueueSourceCard(
                source = source,
                primary = primary,
                secondary = secondary,
                onClick = { vm.openPlaybackSource(source) },
                modifier = Modifier.padding(end = 16.dp, bottom = 12.dp),
            )
        }
        if (upcoming.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp, vertical = 24.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Text("没有更多待播放的歌曲", color = secondary, fontSize = 13.sp)
            }
        } else {
            MotionColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(end = 16.dp),
                // The pane owns the entire slide and fade, including its source card.
                animateItems = false,
                trackCovers = upcoming,
            ) {
                itemsIndexed(upcoming, key = { index, track -> "${track.id}_$index" }) { index, track ->
                    TrackRow(
                        onNavigate = vm::push,
                        track = track,
                        listIndex = index,
                        onClick = { playback.playAt(start + index) },
                        onMore = { anchor -> vm.openTrackMenu(track, anchor, fromPlayer = true) },
                        showMoreButton = false,
                        showCover = true,
                        showAlbum = false,
                        metadata = TrackMetadata.Credits,
                        primaryTint = primary,
                        secondaryTint = secondary,
                    )
                }
            }
        }
    }
}

/** Upstream `PlaybackControlView` queue header: 44 dip artwork, eyebrow + title and a chevron. */
@Composable
private fun QueueSourceCard(
    source: PlaybackSource,
    primary: Color,
    secondary: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigable = source.canNavigate
    val input = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (navigable) Modifier.fluentFocusRing(input, shape, dark = true)
                    .fluentSubtleFill(input, shape = shape, dark = true)
                    .fluentSpaceKey(input, onClick = onClick)
                    .clickable(input, indication = null, role = Role.Button, onClickLabel = "前往来源", onClick = onClick)
                else Modifier,
            )
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(ControlShape)
                .background(Color(0x14FFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            if (source.artworkUrl.isNotBlank()) {
                CirrusImage(source.artworkUrl, source.displayTitle, Modifier.fillMaxSize(), ContentScale.Crop)
            } else {
                MenuGlyphIcon(MenuGlyph.Source, secondary, Modifier.size(18.dp))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = source.eyebrow,
                color = secondary,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = source.displayTitle,
                color = primary,
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (navigable) {
            MenuGlyphIcon(MenuGlyph.ChevronRight, secondary, Modifier.size(10.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Phone (compact width < 600 dp): Windows styling stacked into a single column
// ---------------------------------------------------------------------------------------------

@Composable
private fun PhonePlayer(vm: CirrusViewModel, track: Track, maxWidth: Dp, maxHeight: Dp) {
    val mode = vm.playerViewMode
    val stacked = mode != PlayerViewMode.Cover
    val short = maxHeight < 468.dp
    // Keep a single composition for the cover, timeline and transport. The two previous branches
    // replaced them immediately, losing the pane before its exit and reloading the cover artwork.
    val centered by animateFloatAsState(
        if (stacked) 0f else 1f,
        tween(LAYOUT_IMPLICIT_MS, easing = PlayerOpenEase), label = "phoneCoverLayout",
    )
    var lastPane by remember { mutableStateOf(if (stacked) mode else PlayerViewMode.Lyrics) }
    if (stacked) SideEffect { lastPane = mode }
    val paneMode = if (stacked) mode else lastPane
    val paneOpacity by animateFloatAsState(
        if (stacked) 1f else 0f,
        tween(if (!stacked && paneMode == PlayerViewMode.Queue) 300 else SHOW_MS, easing = PlayerOpenEase),
        label = "phonePaneOpacity",
    )
    val stackedArt = if (short) 48.dp else minOf(maxWidth - 32.dp, 230.dp, maxHeight * 0.23f)
    val coverArt = if (short) minOf(maxWidth - 32.dp, maxHeight - 206.dp).coerceAtLeast(48.dp)
        else minOf(maxWidth - 32.dp, 300.dp, maxHeight * 0.30f).coerceAtLeast(96.dp)
    // In a short split window move the controls below the thumbnail
    // before enlarging it. Both movements reverse on the same clock.
    val pose = if (short) smoothReveal((centered - .4f) / .6f) else centered
    val art = lerpDp(stackedArt, coverArt, pose)
    val dock = if (short) 1f - pose else 0f
    val below = if (short) smoothReveal(centered / .4f) else 1f
    val inset = if (short) 56.dp * (1f - smoothReveal((centered - .25f) / .3f)) else 0.dp
    val densityLevel = when {
        maxHeight < 520.dp -> 2
        maxHeight < 760.dp || stacked -> 1
        else -> 0
    }
    val spacing = animatedCoreSpacing(densityLevel)
    val stackedSpacing = coreSpacing(if (maxHeight < 520.dp) 2 else 1)
    val artInset = (art + lerpDp(12.dp, 14.dp, centered)) * below
    val stackedInset = if (short) 0.dp else stackedArt + 12.dp
    val slidePx = with(LocalDensity.current) { 150.dp.roundToPx() }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = if (short) 4.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Divide free space above/below the core, from 0:1 in Queue to 1:1 in Cover.
        if (centered > 0f) Spacer(Modifier.weight(centered * 0.5f))
        // Keep one cover and one transport composition. On short phones the
        // cover docks beside the title to free space for lyrics and queue rows.
        Box(Modifier.fillMaxWidth()) {
            ExpandedArtwork(
                vm, track,
                Modifier.offset(x = ((maxWidth - 32.dp - art) / 2) * (1f - dock), y = 2.dp * dock)
                    .size(art),
            )
            PlayerCore(
                vm, track, densityLevel,
                Modifier.padding(top = artInset).playerControls(followCover = true),
                artworkInset = inset, spacing = spacing,
            )
        }
        // Pin the queue to its final baseline while the cover changes the
        // space above it. Clip to the free area so rows never cover controls.
        val paneWeight = 1f - centered * .5f
        Box(Modifier.fillMaxWidth().weight(paneWeight).playerControls(followCover = true)) {
            if (stacked || centered < 1f) {
                val anchor = if (paneMode != PlayerViewMode.Queue) Modifier else Modifier.clipToBounds()
                    .layout { child, constraints ->
                        val height = constraints.maxHeight
                        val free = (height / paneWeight).roundToInt()
                        val artDelta = artInset.roundToPx() - stackedInset.roundToPx()
                        val controlsDelta = spacing.heightPx(this) - stackedSpacing.heightPx(this)
                        val targetHeight = (free + artDelta + controlsDelta).coerceAtLeast(0)
                        val pane = child.measure(Constraints.fixed(constraints.maxWidth, targetHeight))
                        layout(pane.width, height) { pane.place(0, height - targetHeight) }
                    }
                PlayerRightPane(
                    vm, paneMode, slidePx,
                    Modifier.fillMaxSize().then(anchor).padding(top = 2.dp).graphicsLayer {
                        translationX = centered * slidePx
                        alpha = paneOpacity
                    },
                )
            }
        }
    }
}

@Composable
internal fun AnimatedArtwork(track: Track, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = track,
        contentKey = { it.id },
        transitionSpec = {
            (fadeIn(tween(durationMillis = 520, delayMillis = 60)) + scaleIn(
                animationSpec = tween(durationMillis = 520),
                initialScale = 1.035f,
            )) togetherWith fadeOut(tween(durationMillis = 280))
        },
        modifier = modifier,
        label = "artworkCrossfade",
    ) { shown ->
        PlayerCoverImage(shown.cover, shown.name, Modifier.fillMaxSize())
    }
}
