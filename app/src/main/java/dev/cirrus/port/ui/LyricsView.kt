package dev.cirrus.port.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.scrollToIndex
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.data.LyricFragment
import dev.cirrus.port.data.LyricLine
import dev.cirrus.port.data.LyricMode
import dev.cirrus.port.data.LyricSource
import dev.cirrus.port.data.LyricStyle
import dev.cirrus.port.data.secondaryText
import dev.cirrus.port.R
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Port of the Windows player's GlidyScroller + LyricLineControl (`Views/PlaybackControlView.xaml`,
 * `Controls/GlidyScroller.cs`, `Controls/LyricLineControl.xaml(.cs)`):
 *
 * - every lyric item reserves height × 1.03 plus 24 dip spacing; the active line grows to 1.03,
 * - the highlighted line is anchored at 38.2% of the viewport height (golden ratio),
 * - scrolling glides for 1 s on Composition's default key-frame easing
 *   `cubic-bezier(0.41, 0.52, 0, 0.94)` and staggers items by 60 ms when the jump is shorter than
 *   a viewport (Mac `LyricsGlideAnimator` / Win `GlidyScroller.OnHighlightedChildIndexChanged`),
 * - inactive clarity is `0.7·(1−x)² + 0.1` where x is the line's normalised distance to the
 *   viewport edge (above = 38.2%, below = 61.8%),
 * - lines render bold white at 60% opacity; the active line goes to 100% (or sweeps white
 *   word-by-word through the yrc fragments), translation is 0.7× the base size at 60%,
 * - dragging previews every line at full clarity, then resumes following playback.
 */
private val LYRIC_LINE_HEIGHT_STYLE = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

// Without an explicit LineHeightStyle Compose ignores `lineHeight`; without includeFontPadding=false
// the CJK fallback font's extra padding makes the line box taller than the WinUI 1.333 em box.
private val LYRIC_PLATFORM_STYLE = PlatformTextStyle(includeFontPadding = false)

internal const val GLIDY_SCALE = 1.03f
private const val GLIDY_ANCHOR = 0.382f
private const val GLIDY_SPACING_DP = 24f
const val LYRIC_TEXT_OPACITY = 0.6f
const val LYRIC_TRANSLATION_SCALE = 0.7f

/**
 * `LyricsPanel.swift` → `LyricsGlideAnimator.easing`:
 * "Composition's default key-frame easing, which the WinUI scroller's animations use".
 * The WinUI `CreateScalarKeyFrameAnimation()` + `InsertKeyFrame(1f, …)` calls in
 * `GlidyScroller.OnHighlightedChildIndexChanged` and `LyricLineControl.OnPlaybackPositionUpdated`
 * do not pass an explicit easing function, so they use this curve. v1.3/v1.4 used LinearEasing,
 * which is exactly why the glide felt stiff and unchanged between those two releases.
 */
internal val COMPOSITION_EASING = CubicBezierEasing(0.41f, 0.52f, 0f, 0.94f)

/** `LyricsScroller.resumeFollowingDelay` / Mac's 2 s auto-resume. */
private const val RESUME_FOLLOWING_MS = 2000L

/**
 * `LyricLineView.swift`: `.spring(duration: 0.6, bounce: 0.1)` for `isActive` (scale + text
 * opacity), `.spring(duration: 0.25)` for `clarity`. The comment there says "Grow into place over
 * roughly the time the lines take to glide, rather than snapping" — the WinUI 150/200 ms critically
 * damped springs used through v1.4 snapped the active line into place while the list was still
 * gliding, which read as harsh. stiffness ≈ (2π / duration)², bounce 0.1 ≈ dampingRatio 0.8.
 */
internal val ACTIVE_SPRING: AnimationSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 110f)
internal val CLARITY_SPRING: AnimationSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 630f)

/** Keep the original springs and their durations, sampling them alongside
 * the word sweep instead of running separate full-rate Compose animations. */
@Composable
private fun lyricSpring(target: Float, spec: AnimationSpec<Float>, label: String): State<Float> {
    if (!LocalAdvancedEffects.current) return rememberUpdatedState(target)
    val frames = LocalPlaybackFrames.current
    val value = remember { Animatable(target, Float.VectorConverter, label = label) }
    LaunchedEffect(target, frames) {
        if (value.value != target) withContext(frames ?: EmptyCoroutineContext) {
            value.animateTo(target, spec)
        }
    }
    return value.asState()
}

@Composable
fun GlidyLyrics(
    lines: List<LyricLine>,
    baseFontSize: Int,
    mode: LyricMode,
    position: Long,
    isPlaying: Boolean,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    wordHighlighting: Boolean = true,
    style: LyricStyle = LyricStyle.Word,
    source: LyricSource? = null,
) {
    if (lines.isEmpty()) return
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val fontResolver = LocalFontFamilyResolver.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val seekState by rememberUpdatedState(onSeek)

    val clock = remember(lines) { LyricClock(lines) }
    val effects = LocalAdvancedEffects.current
    val frames = LocalPlaybackFrames.current
    val contrast = LocalHighTextContrast.current
    val family = MaterialTheme.typography.bodyLarge.fontFamily
    val smoothPosition = remember(clock) { mutableLongStateOf(position) }
    // Re-anchor on seek, pause, resume and each player tick. A paused lyric
    // must not keep polling or drift by the time spent paused.
    val frameSync = wordHighlighting && remember(clock) { lines.any { it.fragments.isNotEmpty() } }
    LaunchedEffect(clock, position, isPlaying, effects, frameSync, frames) {
        val tickAt = SystemClock.uptimeMillis()
        // The frame that sampled the controller also advanced the words. Fold
        // small clock corrections into the next frame, without drawing twice
        // or lowering a syllable that has just lifted. Seeks still snap now.
        val previous = smoothPosition.longValue
        val tracking = isPlaying && effects && frameSync && previous - position in -80L..80L
        val floor = if (tracking) maxOf(position, previous) else position
        if (!tracking && (position < previous || position >= clock.nextUpdate(previous, frameSync))) {
            smoothPosition.longValue = position
        }
        if (clock.timed && isPlaying && effects) {
            while (isActive) {
                // The controller normally publishes progress every 250 ms. Do
                // not keep singing indefinitely when the audio clock stalls.
                val next = clock.nextUpdate(smoothPosition.longValue, frameSync)
                if (next > position + 330L) break
                delay(next - position - (SystemClock.uptimeMillis() - tickAt))
                val done = withPlaybackFrame(frames) {
                    val elapsed = SystemClock.uptimeMillis() - tickAt
                    smoothPosition.longValue = maxOf(floor, position + elapsed.coerceAtMost(330L))
                    elapsed >= 330L
                }
                if (done) break
            }
        }
    }

    val spacingPx = with(density) { GLIDY_SPACING_DP.dp.toPx() }
    val padPx = with(density) { 8.dp.toPx() }
    val transGapPx = with(density) { 4.dp.toPx() }

    BoxWithConstraints(modifier) {
        val viewportW = constraints.maxWidth
        val viewportH = constraints.maxHeight
        val itemW = (viewportW / GLIDY_SCALE).roundToInt().coerceAtLeast(1)
        val contentW = (itemW - padPx * 2f).roundToInt().coerceAtLeast(1)

        // XAML font sizes are DIPs; convert dp → sp so the system font scale cannot alter the
        // desktop proportions, and pin the line box to the WinUI 4/3 em height.
        val mainFontSp = with(density) { baseFontSize.dp.toSp() }
        val mainLineSp = with(density) { (baseFontSize * 4f / 3f).dp.toSp() }
        val transFontDp = baseFontSize * LYRIC_TRANSLATION_SCALE
        val transFontSp = with(density) { transFontDp.dp.toSp() }
        val transLineSp = with(density) { (transFontDp * 4f / 3f).dp.toSp() }
        val mainStyle = remember(mainFontSp, mainLineSp, family) {
            TextStyle(
                fontFamily = family,
                fontSize = mainFontSp,
                lineHeight = mainLineSp,
                lineHeightStyle = LYRIC_LINE_HEIGHT_STYLE,
                platformStyle = LYRIC_PLATFORM_STYLE,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        val transStyle = remember(transFontSp, transLineSp, family) {
            TextStyle(
                fontFamily = family,
                fontSize = transFontSp,
                lineHeight = transLineSp,
                lineHeightStyle = LYRIC_LINE_HEIGHT_STYLE,
                platformStyle = LYRIC_PLATFORM_STYLE,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
        }
        // Shape only the rows in or near the viewport. TextMeasurer keeps
        // recently used paragraphs for a reversal, while off-screen rows just
        // keep their measured height. Nothing here runs on playback ticks.
        val mainBoxPx = baseFontSize * 4f / 3f * density.density
        val transBoxPx = transFontDp * 4f / 3f * density.density
        fun measure(text: String, style: TextStyle) = measurer.measure(
            text = text, style = style, softWrap = true, constraints = Constraints(maxWidth = contentW),
            layoutDirection = layoutDirection, density = density, fontFamilyResolver = fontResolver,
        )
        fun translation(i: Int) = lines[i].secondaryText(mode).takeIf { it.isNotBlank() }
        val credit = source?.let { "歌词来源 · ${it.label}" }
        val creditStyle = TextStyle(
            color = Color.White.copy(alpha = if (contrast) .9f else .60f),
            fontFamily = family, fontSize = 12.sp, lineHeight = 17.sp,
        )
        val tail = remember(credit, creditStyle, contentW, measurer) {
            if (credit == null) 0f else measure(credit, creditStyle).size.height + spacingPx * 1.25f
        }
        var firstUntimed by remember(clock) { mutableIntStateOf(0) }
        val book = remember(clock, mode, contentW, mainStyle, transStyle, measurer, layoutDirection, viewportH, tail) {
            val first = if (clock.timed) {
                // Keep the controller's 250 ms tick out of the layout content.
                // Rebuilding after a resize starts at the current visual line.
                val match = clock.match(smoothPosition.longValue)
                (if (match.first < 0) match.next else match.first).coerceIn(lines.indices)
            } else firstUntimed
            LyricLayout(
                height = viewportH,
                spacing = spacingPx,
                estimated = IntArray(lines.size) { i ->
                    (mainBoxPx + if (translation(i) == null) 0f else transGapPx + transBoxPx).roundToInt()
                },
                firstAnchor = first,
                trailingHeight = tail,
            ) { i ->
                val main = measure(lines[i].text, mainStyle).lineCount * mainBoxPx
                val second = translation(i)?.let { transGapPx + measure(it, transStyle).lineCount * transBoxPx }
                (main + (second ?: 0f)).roundToInt()
            }
        }
        val page = book.page
        val heights = page.heights
        val offsets = page.tops
        val contentLength = page.length
        val focus by remember(clock, book) {
            derivedStateOf {
                val actual = book.page
                lyricFocusAt(lines, smoothPosition.longValue, actual.tops, actual.heights, viewportH, actual.length, clock)
            }
        }
        fun offsetFor(index: Int) = book.page.run { lyricTargetOffset(index, tops, heights, viewportH, limit) }

        // Reading without timestamps is a document. Preserve its top line
        // across font-size and translation changes instead of following time.
        val scroll = remember(book) {
            LyricViewport(offsets, viewportH, page.limit, if (clock.timed) offsetFor(focus.anchor) else offsets[firstUntimed])
        }
        LaunchedEffect(scroll) {
            if (!clock.timed) snapshotFlow { scroll.rowAt(0f) }.collect { firstUntimed = it }
        }
        var browsing by remember(scroll) { mutableStateOf(false) }
        var dragging by remember(scroll) { mutableStateOf(false) }
        var interaction by remember(scroll) { mutableIntStateOf(0) }
        LaunchedEffect(scroll, browsing, dragging, interaction) {
            if (clock.timed && browsing && !dragging) {
                delay(RESUME_FOLLOWING_MS)
                browsing = false
            }
        }
        LaunchedEffect(scroll, browsing, effects) {
            if (!effects) scroll.jumpTo(scroll.target)
            if (clock.timed && !browsing) {
                snapshotFlow { focus.anchor }.collect { anchor ->
                    book.ensure(book.around(anchor), scroll)
                    scroll.moveTo(offsetFor(anchor), anchor, effects)
                }
            }
        }
        val plan = scroll.glide
        LaunchedEffect(scroll, plan, frames) {
            if (plan != null) {
                // Manual scrolling follows input at the display's cadence.
                if (browsing || frames == null) scroll.play(plan)
                else withContext(frames) { scroll.play(plan) }
            }
        }
        val visible by remember(scroll) { derivedStateOf { scroll.visibleRows() } }
        LaunchedEffect(scroll) {
            snapshotFlow { visible }.collect { range ->
                book.ensure((range.first - 3)..(range.last + 3), scroll)
            }
        }
        fun preview(target: Float): Boolean {
            if (!target.isFinite()) return false
            val start = scroll.target
            val next = target.coerceIn(0f, scroll.limit)
            if (start == next) return false
            browsing = true
            interaction++
            scroll.moveTo(next, animate = effects)
            return true
        }
        fun seek(index: Int) {
            val time = lines[index].timeMs
            if (time >= 0) {
                browsing = false
                seekState(time)
            }
        }
        val keyboardStep = with(density) { 72.dp.toPx() }
        val input = if (page.limit <= 0f) Modifier else Modifier
            .semantics {
                verticalScrollAxisRange = ScrollAxisRange({ scroll.target }, { scroll.limit })
                scrollBy { _, distance -> preview(scroll.target + distance) }
                scrollToIndex { index ->
                    if (index !in lines.indices) return@scrollToIndex false
                    book.ensure(book.around(index), scroll)
                    preview(book.page.tops[index])
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.isAltPressed || event.isCtrlPressed || event.isMetaPressed) return@onPreviewKeyEvent false
                val target = when (event.key) {
                    Key.PageUp -> scroll.target - viewportH * .8f
                    Key.PageDown -> scroll.target + viewportH * .8f
                    Key.MoveHome -> 0f
                    Key.MoveEnd -> {
                        book.ensure(book.around(lines.lastIndex), scroll)
                        scroll.limit
                    }
                    Key.DirectionDown -> if (!clock.timed) scroll.target + keyboardStep else return@onPreviewKeyEvent false
                    Key.DirectionUp -> if (!clock.timed) scroll.target - keyboardStep else return@onPreviewKeyEvent false
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) preview(target)
                true
            }
            .focusable(enabled = !clock.timed)
            .pointerInput(scroll, effects) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll) continue
                        val pointer = event.changes.firstOrNull { !it.isConsumed && it.scrollDelta.y != 0f } ?: continue
                        if (preview(scroll.target + pointer.scrollDelta.y * 120.dp.toPx())) pointer.consume()
                    }
                }
            }
            .pointerInput(scroll) {
                detectVerticalDragGestures(
                    onDragStart = { point ->
                        scroll.stopAt(point.y)
                        dragging = true
                        browsing = true
                        interaction++
                    },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, dragAmount ->
                    change.consume()
                    scroll.jumpTo(scroll.target - dragAmount)
                }
            }

        val rows = visible.map { index ->
            val line = lines[index]
            key(index) {
                val layout = remember(book) { measure(line.text, mainStyle) }
                val transLayout = remember(book) { translation(index)?.let { measure(it, transStyle) } }
                // Suppress only the sweep. Word-only responses still own the
                // line clock, visible text, translation and reading.
                val fragments = if (wordHighlighting && effects) line.fragments else emptyList()
                val motion = remember(layout, fragments, style) {
                    if (fragments.isNotEmpty() && fragments.sumOf { it.text.length } == line.text.length) {
                        LyricLineMotion(layout, fragments, baseFontSize * density.density, style)
                    } else null
                }
                val fragBounds = remember(layout, fragments, motion) {
                    // Keep a fallback for legacy data whose text and timing offsets disagree.
                    if (fragments.isEmpty() || motion != null) null else fragmentBounds(layout, fragments)
                }
                val started by remember(clock, fragments) {
                    derivedStateOf { fragments.isNotEmpty() && smoothPosition.longValue >= fragments.first().startMs }
                }
                val clarity = if (browsing || !clock.timed || contrast) 1f else lyricClarity(
                    index = index,
                    focus = focus,
                    offsets = offsets,
                    heights = heights,
                    contentLength = contentLength,
                    viewportHeight = viewportH,
                )
                val active = focus.contains(index)
                val clarityAnim = lyricSpring(clarity, CLARITY_SPRING, "lyricClarity")
                val scale = lyricSpring(if (active) GLIDY_SCALE else 1f, ACTIVE_SPRING, "lyricScale")
                LyricDrawing(
                    index, layout, transLayout, fragments, fragBounds, motion,
                    motion != null && started, active, clarityAnim, scale,
                )
            }
        }

        // The unbounded background and clipped foreground share the same
        // measured paragraph, glide, scale and clock. Shadows can safely extend
        // around the first and last glyph without expanding any touch target.
        if (!contrast && rows.any { it.active && it.motion?.hasGlow == true }) {
            Canvas(Modifier.fillMaxSize()) {
                for (row in rows) {
                    val light = row.motion ?: continue
                    if (!row.active) continue
                    val y = scroll.y(row.index)
                    val zoom = row.scale.value
                    val top = (row.layout.lineCount * mainBoxPx - row.layout.size.height) * .5f
                    translate(top = y) {
                        scale(zoom, zoom, Offset.Zero) {
                            translate(left = padPx, top = top) {
                                light.drawLight(
                                    this, smoothPosition.longValue, row.clarity.value.coerceIn(0f, 1f),
                                    viewportTop = -y / zoom - top,
                                    viewportBottom = (viewportH - y) / zoom - top,
                                )
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize().clipToBounds().then(input).pointerInput(scroll) {
            detectTapGestures { tap ->
                // A line handles its own taps. In the gap, use the current
                // presentation position, never a glide's future destination.
                val index = scroll.rowAt(tap.y + spacingPx * .5f)
                val relative = tap.y - scroll.y(index)
                if (relative >= -spacingPx * .5f && relative <= book.page.heights[index] * GLIDY_SCALE + spacingPx * .5f) {
                    seek(index)
                }
            }
        }) {
            for (row in rows) {
                val index = row.index
                key(index) {
                    LyricLineItem(
                        row = row,
                        itemWidth = with(density) { itemW.toDp() },
                        itemHeight = with(density) { heights[index].toDp() },
                        viewportHeight = viewportH,
                        pad = 8.dp,
                        transGap = 4.dp,
                        mainBoxHeight = row.layout.lineCount.coerceAtLeast(1) * mainBoxPx,
                        transBoxHeight = (row.secondary?.lineCount ?: 0).coerceAtLeast(1) * transBoxPx,
                        // Timed words share a frame-synchronized clock across styles.
                        positionProvider = { smoothPosition.longValue },
                        yProvider = { scroll.y(index) },
                        onClick = if (lines[index].timeMs >= 0L) ({ seek(index) }) else null,
                    )
                }
            }
            if (credit != null && lines.lastIndex in visible) {
                Text(
                    text = credit,
                    style = creditStyle,
                    modifier = Modifier.width(with(density) { itemW.toDp() }).padding(horizontal = 8.dp)
                        .graphicsLayer {
                            translationY = scroll.y(lines.lastIndex) + heights.last() * GLIDY_SCALE + spacingPx * .75f
                        },
                )
            }
        }
    }
}

/**
 * Result of the upstream `SyncLyrics` pass: `active` is the matched line (`-1` in a gap),
 * `minIndex` is `highlightedLines.Min()` (an `i - 0.5` gap index when nothing is active),
 * `anchor` is `(int)Math.Ceiling(min)` → the scroller's HighlightedChildIndex, and
 * `clarityCenter` / `above` / `below` come from `newOffset = GetElementOffset(min)`.
 */
internal data class LyricFocus(
    val active: Int,
    val minIndex: Float,
    val anchor: Int,
    val clarityCenter: Float,
    val above: Float,
    val below: Float,
    val simultaneous: List<Int> = emptyList(),
) {
    fun contains(index: Int) = active == index || index in simultaneous
}

/** Port of `GlidyScroller.GetElementOffset(float idx)` (`Ceiling(idx*2)/2` integer division). */
internal fun elementCenter(
    idx: Float,
    offsets: FloatArray,
    heights: IntArray,
    contentLength: Float,
): Float {
    val realIdx = ceil(idx * 2.0).toInt()
    if (realIdx < 0) return 0f
    val half = realIdx / 2
    if (half >= offsets.size) return contentLength
    return offsets[half] + heights[half] * 0.5f
}

/** Port of `LyricsExtensions.MatchPosition` + `PlaybackControlView.SyncLyrics`. */
internal fun lyricFocusAt(
    lines: List<LyricLine>,
    positionMs: Long,
    offsets: FloatArray,
    heights: IntArray,
    viewportH: Int,
    contentLength: Float,
    clock: LyricClock = LyricClock(lines),
): LyricFocus {
    if (lines.isEmpty()) return LyricFocus(-1, -0.5f, 0, 0f, viewportH.toFloat(), 0f)
    val match = clock.match(positionMs)
    val minIndex = if (match.first >= 0) match.first.toFloat() else match.next - 0.5f
    val newOffset = elementCenter(minIndex, offsets, heights, contentLength)
    val below = min(contentLength - newOffset, viewportH * (1f - GLIDY_ANCHOR))
    val above = viewportH - below
    val anchor = ceil(minIndex.toDouble()).toInt().coerceIn(0, lines.lastIndex)
    return LyricFocus(match.first, minIndex, anchor, newOffset, above, below, match.additional)
}

/** Port of `GlidyScroller.OnHighlightedChildIndexChanged`'s `actualOffset`. */
internal fun lyricTargetOffset(
    anchor: Int,
    offsets: FloatArray,
    heights: IntArray,
    viewportH: Int,
    maxOffset: Float,
): Float {
    if (heights.isEmpty()) return 0f
    val a = anchor.coerceIn(0, heights.lastIndex)
    val center = offsets[a] + heights[a] * 0.5f
    return (center - viewportH * GLIDY_ANCHOR).coerceIn(0f, maxOffset)
}

/** Port of `SyncLyrics`' StaticClarity: `0.7·(1−x)² + 0.1`, x normalised by `above`/`below`. */
internal fun lyricClarity(
    index: Int,
    focus: LyricFocus,
    offsets: FloatArray,
    heights: IntArray,
    contentLength: Float,
    viewportHeight: Int,
): Float {
    if (focus.active >= 0 && index in focus.active..(focus.simultaneous.lastOrNull() ?: focus.active)) return 1f
    if (heights.isEmpty()) return LYRIC_TEXT_OPACITY
    val newOffset = focus.clarityCenter
    val x = if (index < focus.minIndex) {
        val nextCenter = elementCenter((index + 1).toFloat(), offsets, heights, contentLength)
        if (focus.above <= 0f) 1f else (newOffset - nextCenter) / focus.above
    } else if (index > focus.minIndex) {
        val center = elementCenter(index.toFloat(), offsets, heights, contentLength)
        if (focus.below <= 0f) 1f else (center - newOffset) / focus.below
    } else {
        0f
    }
    val clamped = x.coerceIn(0f, 1f)
    return 0.7f * (1f - clamped) * (1f - clamped) + 0.1f
}

private class LyricDrawing(
    val index: Int,
    val layout: TextLayoutResult,
    val secondary: TextLayoutResult?,
    val fragments: List<LyricFragment>,
    val fragBounds: FloatArray?,
    val motion: LyricLineMotion?,
    val started: Boolean,
    val active: Boolean,
    val clarity: State<Float>,
    val scale: State<Float>,
)

@Composable
private fun LyricLineItem(
    row: LyricDrawing,
    itemWidth: Dp,
    itemHeight: Dp,
    viewportHeight: Int,
    pad: Dp,
    transGap: Dp,
    mainBoxHeight: Float,
    transBoxHeight: Float,
    positionProvider: () -> Long,
    yProvider: () -> Float,
    onClick: (() -> Unit)?,
) {
    val contrast = LocalHighTextContrast.current
    val layout = row.layout
    val transLayout = row.secondary
    val fragments = row.fragments
    val fragBounds = row.fragBounds
    val motion = row.motion
    val active = row.active
    val primary = if (contrast) .86f else LYRIC_TEXT_OPACITY
    val secondary = if (contrast) .82f else LYRIC_TEXT_OPACITY
    val input = remember { MutableInteractionSource() }
    val description = remember(layout, transLayout) {
        listOfNotNull(layout.layoutInput.text.text, transLayout?.layoutInput?.text?.text).joinToString("\n")
    }
    // `LyricLineView.swift` drives both `.scaleEffect` and the primary text's opacity from the
    // same `.animation(.spring(duration: 0.6, bounce: 0.1), value: isActive)`, so the line grows
    // and brightens over roughly the same second as the glide instead of snapping.
    val targetAlpha = if (active && fragBounds == null && motion == null) 1f else primary
    val textAlpha by lyricSpring(targetAlpha, ACTIVE_SPRING, "lyricTextAlpha")
    val clarityAnim by row.clarity
    val scale by row.scale
    val action = if (onClick == null) Modifier else Modifier
        .fluentFocusRing(input, dark = true)
        .fluentSubtleFill(input, dark = true)
        .fluentSpaceKey(input, onClick = onClick)
        .clickable(
            interactionSource = input,
            indication = null,
            role = Role.Button,
            onClickLabel = "跳至这一句",
            onClick = onClick,
        )
    Box(
        modifier = Modifier
            .width(itemWidth)
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .height(itemHeight)
            .graphicsLayer {
                translationY = yProvider()
                // A few cropped strokes of an inactive row should disappear
                // smoothly at the viewport edge. Keep all full rows unchanged.
                alpha = if (motion?.hasGlow == true && !active && !contrast) {
                    val visible = min(viewportHeight - translationY, translationY + itemHeight.toPx() * scale)
                    smoothReveal(visible / (mainBoxHeight / layout.lineCount.coerceAtLeast(1)))
                } else 1f
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
            .semantics {
                contentDescription = description
                if (onClick != null) selected = active
            }
            .then(action)
            .drawBehind {
                val c = clarityAnim.coerceIn(0f, 1f)
                val a = textAlpha.coerceIn(0f, 1f)
                val mainTop = (mainBoxHeight - layout.size.height) * 0.5f
                translate(left = pad.toPx()) {
                    translate(top = mainTop) {
                        // Only the current lines read the frame clock in the draw pass.
                        if (motion != null) {
                            val time = if (active) positionProvider() else if (row.started) Long.MAX_VALUE else -1L
                            motion.drawLetters(this, time, active, c * a, c)
                        } else if (active && fragBounds != null) {
                            drawClassicText(layout, c * a, c, karaokeTargetX(fragments, fragBounds, positionProvider()))
                        } else {
                            drawText(layout, alpha = c * a)
                        }
                    }
                    if (transLayout != null) {
                        val transTop = mainBoxHeight + transGap.toPx() + (transBoxHeight - transLayout.size.height) * 0.5f
                        drawText(
                            textLayoutResult = transLayout,
                            alpha = c * secondary,
                            topLeft = Offset(0f, transTop),
                        )
                    }
                }
            },
    )
}

private fun karaokeTargetX(fragments: List<LyricFragment>, bounds: FloatArray, positionMs: Long): Float {
    if (fragments.isEmpty() || bounds.size < 2) return 0f
    val first = fragments.first()
    if (positionMs <= first.startMs) return 0f
    val last = fragments.last()
    if (positionMs >= last.startMs + last.durationMs) return bounds[bounds.lastIndex]
    var index = 0
    while (index + 1 < fragments.size && fragments[index + 1].startMs <= positionMs) index++
    val fragment = fragments[index]
    val fraction = karaokeFraction(positionMs, fragment.startMs, fragment.durationMs)
    val left = bounds[index.coerceAtMost(bounds.lastIndex)]
    val right = bounds[(index + 1).coerceAtMost(bounds.lastIndex)]
    return left + (right - left) * fraction
}

private fun fragmentBounds(layout: TextLayoutResult, fragments: List<LyricFragment>): FloatArray? {
    val bounds = FloatArray(fragments.size + 1)
    var charOffset = 0
    for (i in fragments.indices) {
        charOffset += fragments[i].text.length
        bounds[i + 1] = globalXForOffset(layout, charOffset)
    }
    return if (bounds.last() > 1f) bounds else null
}

/** Maps a character offset to a 1-D x coordinate along the wrapped text (lines laid end to end). */
private fun globalXForOffset(layout: TextLayoutResult, offset: Int): Float {
    val textLength = layout.layoutInput.text.length
    if (textLength == 0) return 0f
    val clamped = offset.coerceIn(0, textLength)
    var sum = 0f
    if (clamped >= textLength) {
        for (line in 0 until layout.lineCount) {
            sum += (layout.getLineRight(line) - layout.getLineLeft(line)).coerceAtLeast(0f)
        }
        return sum
    }
    val targetLine = layout.getLineForOffset(clamped)
    for (line in 0 until targetLine) {
        sum += (layout.getLineRight(line) - layout.getLineLeft(line)).coerceAtLeast(0f)
    }
    val box = runCatching { layout.getBoundingBox(clamped) }.getOrNull() ?: return sum
    return sum + (box.left - layout.getLineLeft(targetLine)).coerceAtLeast(0f)
}

private val LyricMode.label: String
    get() = when (this) {
        LyricMode.Original -> "原文"
        LyricMode.Translation -> "翻译"
        LyricMode.Romanization -> "罗马音"
    }

private val LyricMode.icon: Int
    get() = when (this) {
        LyricMode.Original -> R.drawable.ic_fluent_text_align_left_20_filled
        LyricMode.Translation -> R.drawable.ic_fluent_translate_20_filled
        LyricMode.Romanization -> R.drawable.ic_fluent_text_case_lowercase_20_filled
    }

/** PlaybackControlView.xaml's 40 × 40 floating control, split into two independent actions. */
@Composable
internal fun LyricsSettingsButtons(
    vm: CirrusViewModel,
    mode: LyricMode,
    modes: List<LyricMode>,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            LyricsAction(
                R.drawable.ic_fluent_text_font_size_20_filled, "歌词字号",
                state = "${vm.lyricsFontSize}", active = open,
            ) { open = true }
            AnchoredFlyout(open, onDismiss = { open = false }, preferAbove = true) {
                CompositionLocalProvider(LocalMenuAmbient provides MenuAmbient(true, vm.playerAmbientColors)) {
                    MenuSurface {
                        Column(Modifier.width(40.dp).padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            StepButton(
                                up = true,
                                enabled = vm.lyricsFontSize < CirrusViewModel.MAX_LYRICS_FONT,
                                description = "增大歌词字号",
                                onClick = vm::increaseLyricsFontSize,
                            )
                            StepButton(
                                up = false,
                                enabled = vm.lyricsFontSize > CirrusViewModel.MIN_LYRICS_FONT,
                                description = "减小歌词字号",
                                onClick = vm::decreaseLyricsFontSize,
                            )
                        }
                    }
                }
            }
        }
        val next = modes[(modes.indexOf(mode) + 1) % modes.size]
        LyricsAction(
            mode.icon, "歌词显示模式", state = mode.label, enabled = modes.size > 1,
            action = "切换到${next.label}",
        ) {
            vm.updateLyricMode(next)
            vm.showToast("歌词 · ${next.label}")
        }
    }
}

@Composable
private fun LyricsAction(
    icon: Int,
    description: String,
    state: String,
    active: Boolean = false,
    enabled: Boolean = true,
    action: String? = null,
    onClick: () -> Unit,
) {
    val input = remember { MutableInteractionSource() }
    val pressed by input.collectIsPressedAsState()
    val hovered by input.collectIsHoveredAsState()
    val opacity by animateFloatAsState(
        when {
            !enabled -> 0.035f
            pressed -> 0.05f
            hovered || active -> 0.12f
            else -> 0.065f
        }, tween(CONTROL_STATE_MS), label = "lyricsButtonFill",
    )
    Box(
        Modifier.size(40.dp)
            .fluentTooltip(action ?: "$description · $state", input, enabled && !active, dark = true)
            .fluentFocusRing(input, enabled = enabled, dark = true)
            .fluentSpaceKey(input, enabled, onClick)
            .clip(ControlShape)
            .background(Color.White.copy(alpha = opacity))
            .border(1.dp, Color(0x1AFFFFFF), ControlShape)
            .clickable(input, indication = null, enabled = enabled, role = Role.Button, onClickLabel = action, onClick = onClick)
            .semantics { contentDescription = description; stateDescription = state },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(icon, animationSpec = tween(CONTROL_STATE_MS), label = "lyricModeGlyph") {
            Icon(painterResource(it), null, Modifier.size(20.dp), tint = if (enabled) PlayerIconTint else Color(0x66FFFFFF))
        }
    }
}

@Composable
private fun StepButton(up: Boolean, enabled: Boolean, description: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    val input = remember { MutableInteractionSource() }
    val tint = if (enabled) Color.White else Color(0x5DFFFFFF)
    Box(
        modifier = Modifier
            .size(32.dp)
            .fluentFocusRing(input, shape, enabled, dark = true)
            .fluentSpaceKey(input, enabled, onClick)
            .fluentSubtleFill(input, enabled, dark = true, shape = shape)
            .clip(shape)
            .background(Color(0x17FFFFFF))
            .border(1.dp, Color(0x1FFFFFFF), shape)
            .clickable(input, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(12.dp)) {
            val path = Path().apply {
                if (up) {
                    moveTo(size.width * 0.1f, size.height * 0.68f)
                    lineTo(size.width * 0.5f, size.height * 0.3f)
                    lineTo(size.width * 0.9f, size.height * 0.68f)
                } else {
                    moveTo(size.width * 0.1f, size.height * 0.32f)
                    lineTo(size.width * 0.5f, size.height * 0.7f)
                    lineTo(size.width * 0.9f, size.height * 0.32f)
                }
            }
            drawPath(path, color = tint, style = Stroke(width = 1.6.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
}
