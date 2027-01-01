package dev.cirrus.port.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Only page content can be covered by the mini player. Bounds are observed
 * while drawing a visible bar, never by the list's composition. */
internal val LocalScrollBarPlayer = staticCompositionLocalOf<PlayerTransition?> { null }

// The backing list can change when entering or clearing a filter. Only the
// currently hovered controls need to observe the new rail, not every row.
private val LocalScrollBarHover = compositionLocalOf<State<Boolean>?> { null }

/** Crossing the edge rail must not expose a play action on the row underneath. */
@Composable
internal fun InteractionSource.contentHovered(): Boolean {
    val hovered by collectIsHoveredAsState()
    return hovered && LocalScrollBarHover.current?.value != true
}

// ScrollBar_themeresources.xaml and ScrollViewer_themeresources.xaml.
private const val FADE_MS = 83
private const val EXPAND_MS = 167
private const val HOVER_DELAY = 400L
private const val TOUCH_IDLE = 500L
private const val MOUSE_IDLE = 2000L
private const val BAR_DP = 12f

/** Offset of the first content item at collapse, in LazyList's unpadded coordinates.
 * The rail itself starts below the compact header, in physical viewport coordinates. */
internal data class ScrollAnchor(val index: Int, val offset: Int, val inset: Int) {
    fun reached(info: LazyListLayoutInfo): Boolean {
        val first = info.visibleItemsInfo.firstOrNull { it.index >= index } ?: return false
        return first.index > index || first.offset <= offset
    }
}

@Composable
internal fun pageScrollAnchor(
    collapse: Dp = PAGE_HEADER_HEIGHT,
    compactHeight: Dp = collapse,
    leadingItem: Dp? = null,
): ScrollAnchor = with(LocalDensity.current) {
    ScrollAnchor(
        index = if (leadingItem == null) 0 else 1,
        offset = (leadingItem?.roundToPx() ?: 0) - collapse.roundToPx(),
        inset = PAGE_HEADER_TOP.roundToPx() + compactHeight.roundToPx(),
    )
}

internal data class ScrollMetrics(
    val count: Int,
    val stride: Float,
    val viewport: Float,
    val range: Float,
    val fraction: Float,
    val anchor: ScrollAnchor? = null,
) {
    val visibleRatio get() = viewport / (range + viewport)
}

/** Only the visible interval is measured. Its span includes spaces between
 * rows, but the very last item has no trailing spacing. Insets belong to
 * the content extent, not to the physical position of the thumb. */
internal fun LazyListLayoutInfo.indicatorMetrics(
    canBack: Boolean, canForward: Boolean, anchor: ScrollAnchor? = null,
): ScrollMetrics? {
    if ((!canBack && !canForward) || totalItemsCount <= 0) return null
    val start = anchor?.index ?: 0
    val offset = anchor?.offset ?: 0
    val first = visibleItemsInfo.firstOrNull { it.index >= start } ?: return null
    if (anchor != null && first.index == start && first.offset > offset) return null
    val last = visibleItemsInfo.last()
    val fullHeight = viewportEndOffset.toFloat() - viewportStartOffset
    val viewport = fullHeight - (anchor?.inset ?: 0)
    val rows = last.index - first.index + 1
    if (viewport <= 0f || rows <= 0) return null
    // A cover, carousel or spacer must never enter the average row height.
    val span = last.offset.toFloat() + last.size - first.offset
    val stride = ((span + mainAxisItemSpacing) / rows).coerceAtLeast(1f)
    val range = span + (totalItemsCount - start - rows) * stride +
        beforeContentPadding + offset + afterContentPadding - fullHeight
    if (range <= 0f) return null
    val fraction = when {
        !canBack -> 0f
        !canForward -> 1f
        else -> (((first.index - start) * stride - first.offset + offset) / range).coerceIn(0f, 1f)
    }
    return ScrollMetrics(totalItemsCount, stride, viewport, range, fraction, anchor)
}

/** Main-axis coordinates are physical. Only the mapping to item indices is
 * mirrored for RTL shelves or a reverse layout. The rail never changes size
 * during an interaction, even when the thumb widens to show arrow buttons. */
internal data class ScrollRail(
    val length: Float,
    val cap: Float,
    val thumbSize: Float,
    val reverse: Boolean,
) {
    val travel = length - 2 * cap - thumbSize

    fun position(fraction: Float) = cap + (if (reverse) 1f - fraction else fraction) * travel
    fun move(from: Float, pixels: Float): Float =
        (from + (if (reverse) -pixels else pixels) / travel).coerceIn(0f, 1f)
}

internal fun scrollRail(
    available: Float, density: Float, visibleRatio: Float, reverse: Boolean,
): ScrollRail? {
    if (available < 24f * density || density <= 0f) return null
    val cap = (if (available >= 64f * density) BAR_DP else 2f) * density
    val track = available - 2 * cap
    val minSize = minOf(32f * density, track * .75f)
    val thumb = (track * visibleRatio).coerceIn(minSize, track - density)
    return ScrollRail(available, cap, thumb, reverse)
}

/** The mini bar is drawn above the page. Stop before it only if it actually
 * intersects this strip. A shelf passing behind it shouldn't light up the blur. */
internal fun unobstructedLength(strip: Rect, player: Rect, horizontal: Boolean, gap: Float): Float {
    val length = if (horizontal) strip.width else strip.height
    if (player.isEmpty || !strip.overlaps(player)) return length
    return if (horizontal) 0f else (player.top - gap - strip.top).coerceIn(0f, length)
}

private enum class ScrollMode { Unavailable, BeforeList, Idle, Panning, Hover, Press }
private data class ScrollActivity(val mode: ScrollMode, val index: Int = 0, val offset: Int = 0)

/** Freeze the mapping while dragging so an unusually tall header entering or
 * leaving the visible interval doesn't pull the thumb out of the pointer. */
private class ThumbDrag(
    val metrics: ScrollMetrics,
    val rail: ScrollRail,
    val origin: Float,
    info: LazyListLayoutInfo,
) {
    private val start = metrics.anchor?.index ?: 0
    private val originOffset = metrics.anchor?.offset ?: 0
    private val measured = info.visibleItemsInfo.filter { it.index >= start }.map { it.index to it.offset }
    private val end = measured.last().second + info.visibleItemsInfo.last().size + info.mainAxisItemSpacing
    var fraction by mutableFloatStateOf(metrics.fraction)
        private set

    fun move(list: LazyListState, axis: Float) {
        val next = rail.move(metrics.fraction, axis - origin)
        if (next == fraction) return
        fraction = next
        val delta = (next - metrics.fraction) * metrics.range
        val count = minOf(list.layoutInfo.totalItemsCount, metrics.count)
        if (count <= start) return
        // Prefer the exact offsets of visible rows near the grip. For a long
        // seek ask LazyList for one new viewport, not all intermediate rows.
        val nearby = if (delta < end) measured.lastOrNull { it.second <= delta } else null
        val offset = next * metrics.range - originOffset
        val index = when {
            next <= 0f -> start
            next >= 1f -> count - 1
            nearby != null -> nearby.first
            else -> start + (offset / metrics.stride).toInt()
        }.coerceIn(start, count - 1)
        val remainder = when {
            next == 0f -> -originOffset.toFloat()
            next == 1f -> with(list.layoutInfo) {
                val last = visibleItemsInfo.lastOrNull()
                if (last != null && last.index == count - 1) {
                    last.size.toFloat() + afterContentPadding - viewportEndOffset
                } else 0f
            }
            nearby != null -> delta - nearby.second
            else -> offset - (index - start) * metrics.stride
        }
        // A partial leading spacer is intentional, e.g. the 36 dp gap over the first track.
        list.requestScrollToItem(index, remainder.roundToInt().coerceAtLeast(if (index == start) -originOffset else 0))
    }
}

private class ScrollIndicator(
    val list: LazyListState,
    val horizontal: Boolean,
    val rtl: Boolean,
    val density: Float,
    val player: PlayerTransition?,
    val anchor: ScrollAnchor?,
) {
    private val inset = anchor?.inset?.toFloat() ?: 0f
    val opacity = Animatable(0f)
    val expansion = Animatable(0f)
    var coordinates: LayoutCoordinates? = null
    val band = BAR_DP * density
    val atLeft = !horizontal && rtl
    var hover by mutableStateOf(false)
    var pressed by mutableStateOf(false)
    var drag by mutableStateOf<ThumbDrag?>(null)
    private var repeating: Job? = null

    fun activity(focused: Boolean): ScrollActivity {
        val mode = when {
            !focused || !(list.canScrollBackward || list.canScrollForward) -> ScrollMode.Unavailable
            anchor != null && !anchor.reached(list.layoutInfo) -> ScrollMode.BeforeList
            pressed -> ScrollMode.Press
            hover -> ScrollMode.Hover
            list.isScrollInProgress -> ScrollMode.Panning
            else -> return ScrollActivity(ScrollMode.Idle, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        return ScrollActivity(mode)
    }

    suspend fun show(mode: ScrollMode, previous: ScrollMode, effects: Boolean) {
        suspend fun opacityTo(value: Float) {
            if (opacity.value == value) return
            if (effects) opacity.animateTo(value, tween(FADE_MS))
            else opacity.snapTo(value)
        }
        suspend fun widen(value: Float) {
            if (expansion.value == value) return
            if (effects) expansion.animateTo(value, tween(EXPAND_MS, easing = COMBO_EASING))
            else expansion.snapTo(value)
        }
        when (mode) {
            ScrollMode.Unavailable, ScrollMode.BeforeList -> {
                release()
                hover = false
                expansion.snapTo(0f)
                opacity.snapTo(0f)
            }
            ScrollMode.Idle -> {
                // Initial placement, including restored scroll positions, is silent.
                if (previous == ScrollMode.Unavailable) {
                    opacity.snapTo(0f)
                    expansion.snapTo(0f)
                    return
                }
                opacityTo(1f)
                val expanded = expansion.value > 0f
                delay(TOUCH_IDLE)
                if (expanded) {
                    widen(0f)
                    delay(MOUSE_IDLE - TOUCH_IDLE - if (effects) EXPAND_MS else 0)
                }
                opacityTo(0f)
            }
            ScrollMode.Panning -> {
                expansion.snapTo(0f)
                opacityTo(1f)
            }
            ScrollMode.Hover, ScrollMode.Press -> {
                opacityTo(1f)
                if (mode == ScrollMode.Hover && expansion.value == 0f) {
                    delay(HOVER_DELAY - if (effects) FADE_MS else 0)
                }
                widen(1f)
            }
        }
    }

    private fun available(size: Size): Float {
        val length = if (horizontal) size.width else size.height
        val bar = player?.bar?.takeUnless { it.isEmpty } ?: return length
        val root = coordinates?.takeIf { it.isAttached }?.localToRoot(Offset.Zero) ?: return length
        val strip = if (horizontal) {
            Rect(root.x, root.y + size.height - band, root.x + size.width, root.y + size.height)
        } else {
            val left = if (atLeft) root.x else root.x + size.width - band
            Rect(left, root.y, left + band, root.y + size.height)
        }
        return unobstructedLength(strip, bar, horizontal, gap = 4f * density)
    }

    fun metrics(): ScrollMetrics? = list.layoutInfo.indicatorMetrics(list.canScrollBackward, list.canScrollForward, anchor)

    fun rail(size: Size, metrics: ScrollMetrics): ScrollRail? {
        if ((if (horizontal) size.height else size.width) < band) return null
        return scrollRail(available(size) - inset, density, metrics.visibleRatio, (horizontal && rtl) != list.layoutInfo.reverseLayout)
    }

    fun release() {
        repeating?.cancel()
        repeating = null
        pressed = false
        drag = null
    }

    /** Only a primary mouse press on a visible affordance captures a drag.
     * Touch, pen panning, wheel events and secondary clicks stay with the list. */
    fun pointer(event: PointerEvent, size: Size, scope: CoroutineScope) {
        val change = event.changes.firstOrNull() ?: return
        if (change.type != PointerType.Mouse) {
            if (event.type == PointerEventType.Press) {
                hover = false
                release()
            }
            return
        }
        val p = change.position
        val axis = if (horizontal) p.x else p.y - inset
        val edge = when {
            horizontal -> size.height - p.y
            atLeft -> p.x
            else -> size.width - p.x
        }
        val inside = edge in 0f..band && axis >= 0f && event.type != PointerEventType.Exit
        if (!pressed && (!inside || change.isConsumed)) {
            hover = false
            return
        }
        val grip = drag
        val metrics = grip?.metrics ?: metrics()
        val track = metrics?.let { rail(size, it) }
        if (metrics == null || track == null) {
            release()
            hover = false
            return
        }
        val hot = inside && axis <= track.length
        if (pressed) {
            change.consume()
            if (change.pressed) {
                if (grip != null) grip.move(list, axis)
                else if (!hot) repeating?.cancel()
            } else {
                // The last row may be taller than the viewport. Once it is
                // measured, finish the seek with its true remaining distance.
                if (grip?.fraction == 1f && list.canScrollForward) scope.launch {
                    val last = list.layoutInfo.totalItemsCount - 1
                    if (last < 0) return@launch
                    list.scrollToItem(last)
                    val info = list.layoutInfo
                    val end = info.visibleItemsInfo.lastOrNull() ?: return@launch
                    val rest = end.offset + end.size + info.afterContentPadding - info.viewportEndOffset
                    if (rest > 0) list.scrollBy(rest.toFloat())
                }
                release()
                hover = hot
            }
            return
        }
        if (event.type != PointerEventType.Press) {
            if (!change.pressed) hover = hot
            return
        }
        if (!hot || !event.buttons.isPrimaryPressed || opacity.value < .2f) return
        val thumb = track.position(metrics.fraction)
        if (axis in thumb..(thumb + track.thumbSize)) {
            drag = ThumbDrag(metrics, track, axis, list.layoutInfo)
        } else {
            if (expansion.value < .5f) return
            val arrow = track.cap >= band && (axis < track.cap || axis > track.length - track.cap)
            val direction = if ((axis < thumb) != track.reverse) -1f else 1f
            val step = direction * if (arrow) 16f * density else metrics.viewport * .9f
            repeating = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                suspend fun scrollStep(): Float {
                    if (anchor != null && step < 0f) {
                        val position = metrics() ?: return 0f
                        if (position.range * position.fraction <= -step) {
                            list.scrollToItem(anchor.index, -anchor.offset)
                            return 0f
                        }
                    }
                    return list.scrollBy(step)
                }
                if (scrollStep() != 0f && arrow) {
                    delay(HOVER_DELAY)
                    while (scrollStep() != 0f) delay(50L)
                }
            }
        }
        pressed = true
        change.consume()
    }

    fun paint(canvas: DrawScope, colors: CirrusColors) = with(canvas) {
        val alpha = opacity.value
        if (alpha <= 0f || anchor?.reached(list.layoutInfo) == false) return@with
        val grip = drag
        val metrics = grip?.metrics ?: metrics() ?: return@with
        val track = rail(size, metrics) ?: return@with
        val expanded = expansion.value
        val start = track.position(grip?.fraction ?: metrics.fraction)
        val cross = if (horizontal) size.height else size.width
        val scale = this@ScrollIndicator.density
        val inset = (3f + 3f * expanded) * scale
        val center = if (atLeft) inset else cross - inset
        val width = (2f + 4f * expanded) * scale

        fun point(along: Float, across: Float) = if (horizontal) Offset(along, across) else Offset(across, along + this@ScrollIndicator.inset)
        fun pill(offset: Float, length: Float, middle: Float, thickness: Float, color: Color) {
            val origin = point(offset, middle - thickness / 2)
            val extent = if (horizontal) Size(length, thickness) else Size(thickness, length)
            drawRoundRect(color, origin, extent, CornerRadius(thickness / 2))
        }
        if (expanded > 0f) {
            val mid = if (atLeft) band / 2 else cross - band / 2
            val tint = if (colors.highContrast) 1f else .9f
            pill(0f, track.length, mid, band, colors.flyout.copy(alpha = expanded * alpha * tint))
            if (track.cap >= band) {
                val arrow = Path()
                for (sign in listOf(-1f, 1f)) {
                    val at = if (sign < 0f) track.cap / 2 else track.length - track.cap / 2
                    val half = 3.5f * scale
                    val tip = point(at + sign * half * .6f, mid)
                    val a = point(at - sign * half * .6f, mid - half)
                    val b = point(at - sign * half * .6f, mid + half)
                    arrow.moveTo(tip.x, tip.y)
                    arrow.lineTo(a.x, a.y)
                    arrow.lineTo(b.x, b.y)
                    arrow.close()
                }
                val ink = colors.textSecondary
                drawPath(arrow, ink.copy(alpha = alpha * expanded * ink.alpha))
            }
        }
        if (colors.highContrast && expanded < 1f) {
            pill(start - scale, track.thumbSize + 2 * scale, center, width + 2 * scale, colors.mica.copy(alpha = alpha))
        }
        val ink = if (colors.highContrast && pressed) colors.accent else colors.strongStroke
        pill(start, track.thumbSize, center, width, ink.copy(alpha = ink.alpha * alpha))
    }
}

@Composable
internal fun WithScrollIndicator(
    modifier: Modifier,
    list: LazyListState,
    horizontal: Boolean,
    anchor: ScrollAnchor?,
    content: @Composable (Modifier) -> Unit,
) {
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val player = LocalScrollBarPlayer.current
    val effects = LocalAdvancedEffects.current
    val window = LocalWindowInfo.current
    val bar = remember(list, horizontal, rtl, density, player, anchor) {
        ScrollIndicator(list, horizontal, rtl, density, player, anchor)
    }
    // Only the draw pass observes position and animation frames. No state
    // read by the lazy list composition changes while dragging or fading.
    LaunchedEffect(bar, window, effects) {
        var last = ScrollMode.Unavailable
        snapshotFlow { bar.activity(window.isWindowFocused) }.collectLatest { state ->
            val previous = last
            last = state.mode
            bar.show(state.mode, previous, effects)
        }
    }
    val parent = LocalScrollBarHover.current
    val hovering = remember(parent, bar) { derivedStateOf { bar.hover || bar.pressed || parent?.value == true } }
    val host = if (player == null) modifier else modifier.onPlaced { bar.coordinates = it }
    val artwork = LocalTrackScroll.current
    val overlay = host.pointerInput(bar, artwork) {
        coroutineScope {
            val scope = this
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (artwork != null && (event.type == PointerEventType.Press || event.type == PointerEventType.Release)) {
                            artwork.touching = event.changes.any { it.pressed && it.type != PointerType.Mouse }
                        }
                        bar.pointer(event, Size(size.width.toFloat(), size.height.toFloat()), scope)
                    }
                }
            } finally {
                artwork?.touching = false
                bar.hover = false
                bar.release()
            }
        }
    }.drawWithContent {
        drawContent()
        bar.paint(this, colors)
    }
    CompositionLocalProvider(LocalScrollBarHover provides hovering) { content(overlay) }
}
