package dev.cirrus.port.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.R
import dev.cirrus.port.data.Track
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Decode once for both endpoints. The small player also warms the palette so the
 * first visible frame of the reveal can already use this track's colours. */
@Stable
internal class PlayerCover(val url: String, val painter: Painter) {
    var palette by mutableStateOf<List<OklabColor>?>(null)
}

internal val LocalPlayerCover = staticCompositionLocalOf<PlayerCover?> { null }
private const val PLAYER_COVER_PIXELS = 1280

@Composable
internal fun rememberPlayerCover(track: Track?, preparePalette: Boolean): PlayerCover? {
    val url = track?.cover?.takeIf { it.isNotBlank() } ?: return null
    val context = LocalContext.current
    val fallback = painterResource(R.drawable.default_album_artwork)
    val request = remember(context, url) {
        ImageRequest.Builder(context).data(url).size(PLAYER_COVER_PIXELS, PLAYER_COVER_PIXELS)
            .allowHardware(false).crossfade(180).build()
    }
    val painter = rememberAsyncImagePainter(
        model = request, placeholder = fallback, error = fallback, contentScale = ContentScale.Crop,
    )
    val cover = remember(url, painter) { PlayerCover(url, painter) }
    val loaded = (painter.state as? AsyncImagePainter.State.Success)?.result
    LaunchedEffect(cover, loaded, preparePalette) {
        if (preparePalette && loaded != null && cover.palette == null && loaded.request.data == url) {
            cover.palette = artworkPalette(loaded.drawable) ?: DefaultAmbientPalette
        }
    }
    return cover
}

@Composable
internal fun PlayerCoverImage(url: String, description: String?, modifier: Modifier) {
    val cover = LocalPlayerCover.current
    if (cover != null && cover.url == url) {
        Image(cover.painter, description, modifier, contentScale = ContentScale.Crop)
    } else {
        CirrusImage(url, description, modifier, ContentScale.Crop)
    }
}

/** Coordinates are in root pixels, including the window insets and the current pane width. */
internal fun LayoutCoordinates.coverBounds(): Rect = Rect(
    localToRoot(Offset.Zero), localToRoot(Offset(size.width.toFloat(), size.height.toFloat())),
)

// One non-linear clock makes a gentle start, picks up speed, then gives
// the material time to settle. Reverse it to follow the same path back.
internal const val CONNECTED_PLAYER_MS = 620
internal val PlayerOpenEase = CubicBezierEasing(.37f, 0f, .30f, 1f)
internal val PlayerCloseEase = Easing { 1f - PlayerOpenEase.transform(1f - it) }

// Give the card a head start and let the cover catch up. Both functions
// consume the same already-eased progress and agree at each endpoint.
internal fun windowExpansion(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return p + .36f * p * (1f - p)
}

internal fun artworkAt(from: Rect, to: Rect, progress: Float): Rect {
    val p = progress.coerceIn(0f, 1f)
    return androidx.compose.ui.geometry.lerp(from, to, p - .40f * p * (1f - p))
}

internal fun playerWindowAt(bar: Rect, size: Size, fraction: Float): Rect =
    androidx.compose.ui.geometry.lerp(bar, Rect(Offset.Zero, size), windowExpansion(fraction))

/** Transition between materials using actual coverage, independent of screen aspect
 * ratio and sidebar width. Both ends have zero slope. */
internal fun artworkTintFraction(rect: Rect, screen: Size): Float {
    if (screen.isEmpty()) return 0f
    val coverage = (rect.width / screen.width) * (rect.height / screen.height)
    // The card covers the first half quickly and slows at the far edge.
    // Compensate for this quadratic slowdown before easing the blend. A
    // plain smoothstep on area compressed the light-to-dark change into
    // just a few frames, leaving most of the settling time unused.
    val remaining = (2f * (1f - coverage)).coerceIn(0f, 1f)
    return smoothReveal(1f - sqrt(remaining))
}

/** Status and navigation icons can be over different materials while the
 * card is expanding. Switch each only when the dark surface reaches it. */
internal fun darkSystemIconsAt(
    frame: Rect, tint: Float, edgeWidth: Float, centerY: Float,
): Boolean {
    if (tint >= 1f) return false
    val depth = minOf(centerY - frame.top, frame.bottom - centerY)
    return tint * smoothReveal(depth / edgeWidth.coerceAtLeast(1f)) < .55f
}

@Stable
internal class PlayerTransition {
    val progress = Animatable(0f)
    val artworkInput = MutableInteractionSource()
    var dock by mutableStateOf(Rect.Zero)
    var paneVisible by mutableStateOf(false)
    var bar by mutableStateOf(Rect.Zero)
    var source by mutableStateOf(Rect.Zero)
    var destination by mutableStateOf<Rect?>(null)
    var connected by mutableStateOf(false)
    internal var miniFocus: FocusRequester? = null
    internal var collapseFocus: FocusRequester? = null
    val cover: Rect get() = artworkAt(source, destination ?: source, progress.value)
    fun tint(screen: Size) = artworkTintFraction(playerWindowAt(bar, screen, progress.value), screen)
}

internal val LocalPlayerTransition = staticCompositionLocalOf<PlayerTransition?> { null }

/** A player may have no queue, or a mini bar may disappear on a route change.
 * Store only requesters belonging to currently mounted controls. */
@Composable
internal fun Modifier.playerFocusTarget(mini: Boolean): Modifier {
    val motion = LocalPlayerTransition.current ?: return this
    val focus = remember { FocusRequester() }
    DisposableEffect(motion, focus, mini) {
        if (mini) motion.miniFocus = focus else motion.collapseFocus = focus
        onDispose {
            if (motion.miniFocus === focus) motion.miniFocus = null
            if (motion.collapseFocus === focus) motion.collapseFocus = null
        }
    }
    return focusRequester(focus)
}

/** Long-pressing the dock starts relative scrubbing, so a stationary finger
 * never jumps to the absolute time under it. Leave normal taps and upward
 * swipes to the child controls until the platform long-press timeout. */
@Composable
internal fun Modifier.holdToSeek(
    trackId: Long, length: Long,
    position: () -> Long, onPreview: (Long?) -> Unit, onSeek: (Long) -> Unit,
): Modifier {
    val mediaId by rememberUpdatedState(trackId)
    val duration by rememberUpdatedState(length)
    val current by rememberUpdatedState(position)
    val preview by rememberUpdatedState(onPreview)
    val seek by rememberUpdatedState(onSeek)
    // Keep ownership of release even when playback advances mid-hold.
    // Restarting pointerInput on a track change would leak a tap to the dock.
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val id = mediaId
            val total = duration
            if (total <= 0L) return@awaitEachGesture
            if (down.type != PointerType.Touch && down.type != PointerType.Stylus) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            val earlyEnd = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val tip = event.changes.singleOrNull() ?: break
                    if (tip.id != down.id || !tip.pressed || tip.isConsumed ||
                        (tip.position - down.position).getDistance() > slop) break
                }
            }
            if (earlyEnd != null) return@awaitEachGesture

            val start = current().coerceIn(0L, total)
            val width = size.width.coerceAtLeast(1)
            var moved = false
            var cancelled = id != mediaId || total != duration
            if (!cancelled) preview(start)
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val tip = event.changes.singleOrNull()
                    if (cancelled || tip == null || tip.id != down.id || tip.isConsumed ||
                        id != mediaId || total != duration) {
                        cancelled = true
                        preview(null)
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) break
                        continue
                    }
                    val travel = tip.position.x - down.position.x
                    moved = moved || kotlin.math.abs(travel) > slop
                    val target = (start + total * (travel.toDouble() / width)).toLong().coerceIn(0L, total)
                    // Consume release as well, including a hold without movement.
                    tip.consume()
                    if (!tip.pressed) {
                        if (moved) seek(target)
                        break
                    }
                    if (moved) preview(target)
                }
            } finally {
                preview(null)
            }
        }
    }
}

/** Vertical drag arbitration leaves the horizontal timeline and nested scrolling lyrics alone. */
internal fun Modifier.playerSwipe(opening: Boolean, onSwipe: () -> Unit) = pointerInput(opening) {
    var travel = 0f
    val threshold = 32.dp.toPx()
    detectVerticalDragGestures(
        onDragStart = { travel = 0f },
        onDragEnd = { if (travel >= threshold) onSwipe() },
    ) { change, dy ->
        change.consume()
        travel += if (opening) -dy else dy
    }
}

/** The player is measured at its final size. Only its artwork moves in root space,
 * above controls and lyrics. Keeping the outer anchor untransformed prevents feedback. */
@Composable
internal fun ExpandedArtwork(vm: CirrusViewModel, track: Track, modifier: Modifier) {
    val motion = LocalPlayerTransition.current
    val input = motion?.artworkInput ?: remember { MutableInteractionSource() }
    val collapse: () -> Unit = { vm.showPlayer = false }
    Box(modifier.zIndex(1f).onGloballyPositioned {
        if (it.size.width > 0 && it.size.height > 0) motion?.destination = it.coverBounds()
    }) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val end = motion?.destination
                if (motion != null && motion.connected && end != null && !end.isEmpty) {
                    val frame = motion.cover
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = frame.left - end.left
                    translationY = frame.top - end.top
                    scaleX = frame.width / end.width
                    scaleY = frame.height / end.height
                }
            }.fluentFocusRing(input, CardShape, enabled = motion?.connected != true, dark = true)
                .clip(CardShape)
                .fluentSpaceKey(input, onClick = collapse)
                .clickable(
                    interactionSource = input, indication = null,
                    role = Role.Button, onClickLabel = "收起播放页", onClick = collapse,
                )
                .semantics { contentDescription = "播放页专辑封面" },
        ) {
            // In connected mode this is the measured destination and hit
            // target. The persistent player owns the only artwork visual.
            if (motion?.connected != true) AnimatedArtwork(track, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun Modifier.playerControls(followCover: Boolean = false): Modifier {
    val motion = LocalPlayerTransition.current ?: return this
    // Let the backdrop gather contrast before the white labels arrive.
    val start = if (LocalCompactLayout.current) .74f else .71f
    return graphicsLayer {
        if (motion.connected) {
            val p = smoothReveal((motion.progress.value - start) / (1f - start))
            alpha = p
            val target = motion.destination
            translationY = if (followCover && target != null) {
                (motion.cover.bottom - target.bottom).coerceAtLeast(0f)
            } else 24.dp.toPx() * (1f - p)
        }
    }
}

/** Keep the dock's real contents in the expanding frame. The page only
 * measures the endpoint, so resizing the frame cannot feed back into it. */
internal fun Modifier.playerFrame(motion: PlayerTransition, dock: Rect) = layout { measurable, constraints ->
    // Keep transport state across the whole trip. Once the opaque page has
    // settled, skip both measurement and drawing of the dock underneath.
    if (motion.connected && motion.progress.value >= 1f) {
        return@layout layout(constraints.maxWidth, constraints.maxHeight) {}
    }
    val size = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
    val rect = if (motion.connected) playerWindowAt(dock, size, motion.progress.value) else dock
    val left = rect.left.roundToInt()
    val top = rect.top.roundToInt()
    val child = measurable.measure(Constraints.fixed(
        (rect.right.roundToInt() - left).coerceAtLeast(1),
        (rect.bottom.roundToInt() - top).coerceAtLeast(1),
    ))
    layout(constraints.maxWidth, constraints.maxHeight) { child.place(left, top) }
}

private val DockLift = 16.dp

/** The transport remains bottom-aligned and the progress accent remains
 * top-aligned. Let both move a little inwards as the frame opens up. */
internal fun Modifier.dockControls(motion: PlayerTransition, timeline: Boolean = false) = graphicsLayer {
    if (motion.connected) {
        val t = miniHandoff(motion.progress.value)
        alpha = 1f - t
        translationY = t * if (timeline) 6.dp.toPx() else -DockLift.toPx()
    }
}

/** Reserve the cover's travel only until it clears the caption vertically.
 * The fixed-width row follows the trailing edge. Its buttons keep their
 * widths and the text can ellipsize inside the remaining space. */
internal fun Modifier.dockCaption(motion: PlayerTransition, viewportWidth: Int) = layout { measurable, constraints ->
    val inset = if (motion.connected && miniHandoff(motion.progress.value) < 1f) {
        val source = motion.source
        val frame = motion.cover
        val bar = motion.bar
        val rtl = layoutDirection == LayoutDirection.Rtl
        val delta = if (rtl) source.left - frame.left else frame.right - source.right
        val trailing = if (rtl) bar.left else viewportWidth - bar.right
        val distance = bar.height + DockLift.toPx()
        val travel = delta * (distance / (source.bottom - frame.bottom).coerceAtLeast(distance))
        (travel - trailing * windowExpansion(motion.progress.value)).roundToInt()
            .coerceIn(0, constraints.maxWidth)
    } else 0
    val text = measurable.measure(constraints.offset(horizontal = -inset))
    layout(text.width + inset, text.height) { text.placeRelative(inset, 0) }
}

/** One artwork node for the dock, both directions of motion and the expanded
 * player. Only the transform changes between the two measured endpoints. */
@Composable
private fun SharedPlayerArtwork(track: Track, motion: PlayerTransition) {
    AnimatedArtwork(
        track,
        // Each endpoint already has its own accessible button. The shared
        // image supplies its pixels and the focus outline, not a third stop.
        Modifier.clearAndSetSemantics { }.layout { measurable, constraints ->
            // Keep one raster size across Cover, Lyrics and Queue. Only the
            // placement layer follows the moving bounds of the hit target.
            val side = if (motion.connected) {
                minOf(constraints.maxWidth, constraints.maxHeight, PLAYER_COVER_PIXELS).coerceAtLeast(1)
            } else motion.source.width.roundToInt().coerceAtLeast(1)
            val art = measurable.measure(Constraints.fixed(side, side))
            layout(constraints.maxWidth, constraints.maxHeight) {
                art.placeWithLayer(0, 0) {
                    val rect = if (motion.connected) motion.cover else motion.source
                    val fraction = if (motion.connected) motion.progress.value else 0f
                    val scale = (rect.width / side).coerceAtLeast(.001f)
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = rect.left
                    translationY = rect.top
                    shape = RoundedCornerShape((4.dp.toPx() + 4.dp.toPx() * smoothReveal(fraction)) / scale)
                    clip = true
                    alpha = if (rect.isEmpty) 0f else 1f
                }
            }
        }.fluentFocusRing(motion.artworkInput, CardShape, enabled = motion.connected, dark = true),
    )
}

/** Both directions start at the current presentation value, including interrupted gestures. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun PlayerDrawer(
    vm: CirrusViewModel, widthPx: Int, heightPx: Int, backdrop: BackdropLayer?,
    onSystemBars: (Boolean, Boolean) -> Unit,
) {
    val motion = checkNotNull(LocalPlayerTransition.current)
    val open = vm.showPlayer
    val input = LocalFluentInput.current
    var sourcePage by remember { mutableStateOf<Any?>(null) }
    val effects = LocalAdvancedEffects.current
    var mounted by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val dark = LocalCirrusColors.current.isDark
    val statusCenter = WindowInsets.statusBars.getTop(density) / 2f
    val navCenter = heightPx - WindowInsets.navigationBars.getBottom(density) / 2f
    val barStyles by remember(dark, widthPx, heightPx, statusCenter, navCenter, density, motion) {
        derivedStateOf {
            val p = motion.progress.value
            when {
                dark -> false to false
                motion.connected -> {
                    val screen = Size(widthPx.toFloat(), heightPx.toFloat())
                    val frame = playerWindowAt(motion.bar, screen, p)
                    val shade = artworkTintFraction(frame, screen)
                    val edge = playerEdgeWidth(windowExpansion(p), density.density)
                    darkSystemIconsAt(frame, shade, edge, statusCenter) to
                        darkSystemIconsAt(frame, shade, edge, navCenter)
                }
                else -> ((1f - p) * heightPx > statusCenter) to ((1f - p) * heightPx >= navCenter)
            }
        }
    }
    // Observe the derived pair during composition so the transition alone
    // can update icon contrast even while every other control is idle.
    val (lightStatus, lightNavigation) = barStyles
    SideEffect { onSystemBars(lightStatus, lightNavigation) }
    LaunchedEffect(open) {
        if (!open && !mounted) return@LaunchedEffect
        if (!mounted) {
            sourcePage = vm.backStack.lastOrNull() ?: vm.currentTab
            motion.connected = vm.connectedPlayerMotion && effects && vm.currentTrack != null && !motion.source.isEmpty && !motion.bar.isEmpty
            motion.destination = null
            mounted = true
        }
        if (open && motion.connected && motion.destination == null) {
            // Let layout supply the exact destination. A very short window may have no artwork.
            withFrameNanos { }
            if (motion.destination == null) withFrameNanos { }
            if (motion.destination?.isEmpty != false) motion.connected = false
        }
        val end = if (open) 1f else 0f
        if (effects) {
            val remaining = abs(motion.progress.value - end)
            val duration = if (motion.connected) drawerDurationMs(remaining, CONNECTED_PLAYER_MS)
                else drawerDurationMs(remaining)
            val easing = when {
                motion.connected -> if (open) PlayerOpenEase else PlayerCloseEase
                open -> DRAWER_OPEN_EASE
                else -> DRAWER_CLOSE_EASE
            }
            motion.progress.animateTo(end, tween(duration, easing = easing))
        } else motion.progress.snapTo(end)
        if (!open) {
            mounted = false
            motion.connected = false
            motion.destination = null
        }
        if (input.keyboardActive) {
            // Wait for the final bounds and for the outgoing focus group to
            // detach, including when system animations have been turned off.
            withFrameNanos { }
            if (input.keyboardActive) {
                if (open) motion.collapseFocus?.requestFocus()
                else if (sourcePage == (vm.backStack.lastOrNull() ?: vm.currentTab)) motion.miniFocus?.requestFocus()
            }
        }
    }
    val track = vm.currentTrack
    val corners = rememberPlayerCorners(widthPx, heightPx)
    val connected = motion.connected && track != null
    val expandedInput = if (mounted) Modifier
        .semantics {
            paneTitle = "正在播放"
            dismiss { vm.showPlayer = false; true }
        }
        .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()
        .playerSwipe(opening = false) { vm.showPlayer = false }
        .pointerInput(motion) {
            detectTapGestures { point ->
                if (motion.connected && motion.cover.contains(point)) vm.showPlayer = !vm.showPlayer
            }
        }
    else Modifier

    // The player remains mounted at the dock. Neither end swaps to a copy
    // of the controls or to a separately composited snapshot of the bar.
    if (track != null && (!motion.paneVisible || mounted)) {
        val frame = if (connected) Modifier.playerReveal(motion, corners, keepDock = true) else Modifier
        Box(Modifier.fillMaxSize().dockShadow(motion).then(frame)) {
            PlayerDock(
                vm, backdrop, motion, widthPx,
                blocked = mounted || open || vm.accountMenuOpen || vm.trackMenu != null,
            )
            if (connected) {
                Box(Modifier.fillMaxSize().then(expandedInput)) { PlayerScreen(vm) }
            }
            SharedPlayerArtwork(track, motion)
        }
    }
    // Preserve the optional legacy slide, including the no-artwork fallback.
    if (mounted && !connected) {
        Box(Modifier.fillMaxSize().playerReveal(motion, corners).then(expandedInput)) {
            PlayerScreen(vm)
        }
    }
}
