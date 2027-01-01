package dev.cirrus.port.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex

/** `ForYouView/BrowseView/LibraryView/CloudDriveView/ChartView`: ViewHeader Height 76, Margin 0 16. */
internal val PAGE_HEADER_HEIGHT = 76.dp
internal val PAGE_HEADER_TOP = 16.dp
// Section headings use the outer margin. The page title, tokens and media start one inset later.
internal val SEARCH_TITLE_INSET = 16.dp
internal val SEARCH_DATA_INSET = 16.dp
internal val PAGE_HEADER_MAX_WIDTH = 1000.dp

/** `StackPanel Padding="16 104 16 84"` (ForYou/Browse) / `TrackListView Padding="16 108 16 88"` (CloudDrive). */
internal val PAGE_CONTENT_TOP = 104.dp
internal val PAGE_CONTENT_HORIZONTAL = 16.dp

internal fun lerpDp(start: Dp, stop: Dp, fraction: Float): Dp {
    val t = fraction.coerceIn(0f, 1f)
    return start + (stop - start) * t
}

/** Use actual list geometry so jumps, restored scroll positions and changed content
 * padding follow the same path as touch scrolling. The first item stays in the
 * visible-items list while it scrolls through the space reserved for the header. */
@Composable
internal fun rememberPageOffset(list: LazyListState, height: Dp): State<Float> {
    val limit = with(LocalDensity.current) { height.toPx() }
    return remember(list, limit) {
        derivedStateOf {
            val first = list.layoutInfo.visibleItemsInfo.firstOrNull()
            when {
                first == null -> 0f
                first.index > 0 -> -limit
                else -> first.offset.toFloat().coerceIn(-limit, 0f)
            }
        }
    }
}

/** Use the content pane after the navigation rail and sidebar have been deducted.
 * Reserve enough room for both the expanded and the narrower compact layout. */
internal fun headerActionsNeedRow(width: Dp, titleWidth: Dp, controlsWidth: Dp): Boolean {
    val usable = if (width < 600.dp) width - 64.dp else minOf(width, PAGE_HEADER_MAX_WIDTH) - 112.dp
    return controlsWidth > 0.dp && titleWidth + 8.dp + controlsWidth > usable
}

@Composable
internal fun CollectionPage(
    title: String,
    loading: Boolean = false,
    list: LazyListState = rememberLazyListState(),
    controlsWidth: Dp = 0.dp,
    fixedActions: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable BoxWithConstraintsScope.(LazyListState, Dp) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val titleWidth = with(density) { 24.sp.toDp() * title.length.coerceIn(2, 6) }
        val wrap = actions != null && headerActionsNeedRow(maxWidth, titleWidth, controlsWidth)
        val height = if (wrap) with(density) { maxOf(108.dp, 32.sp.toDp() + 20.sp.toDp() + 56.dp) } else PAGE_HEADER_HEIGHT
        val offset = rememberPageOffset(list, height)
        val actionRow: @Composable RowScope.() -> Unit = {
            actions?.invoke(this)
            if (!wrap) fixedActions?.invoke(this)
        }
        content(list, PAGE_CONTENT_TOP + height - PAGE_HEADER_HEIGHT)
        PageHeaderBar(
            title = title,
            height = height,
            modifier = Modifier.align(Alignment.TopCenter),
            parallaxY = offset,
            listState = list,
            loading = loading,
            trailing = if (wrap) fixedActions else actionRow,
            belowTitle = if (wrap) {
                {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actionRow,
                    )
                }
            } else null,
        )
    }
}

/** The compact WinUI information panel stays centred at normal sizes and scrolls
 * as a unit when text scaling or a short landscape window needs more space. */
@Composable
internal fun CollectionState(
    top: Dp,
    playerVisible: Boolean,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = top)) {
        Box(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .padding(bottom = if (playerVisible) PlayerBarReserve else 0.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.widthIn(max = 360.dp).fillMaxWidth()) { content() }
        }
    }
}

/** Cache the moving card, not the scrolling page beneath it. Translation
 * stays in the layer phase so drag deltas never invalidate the header tree. */
@Composable
internal fun Modifier.translatedHeader(offset: () -> Float): Modifier {
    val composite = LocalAdvancedEffects.current
    return graphicsLayer {
        translationY = offset()
        if (composite) compositingStrategy = CompositingStrategy.Offscreen
    }
}

/** The transparent WinUI ViewHeader participates in hit testing. Attach the
 * input target inside the moving surface, never to its expanded layout slot.
 * A drag or wheel scroll still moves the list that is currently on screen. */
internal fun Modifier.headerInput(list: LazyListState? = null): Modifier =
    if (list == null) pointerInput(Unit) { detectTapGestures { } }
    else scrollable(list, Orientation.Vertical, reverseDirection = true)

/** The same interruptible implicit layout clock drives every detail header. */
@Composable
internal fun headerTransitionStates(collapsed: Boolean): Pair<State<Float>, State<Float>> {
    val progress = animateFloatAsState(
        targetValue = if (collapsed) 1f else 0f,
        animationSpec = tween(ACRYLIC_DIMENSION_MS, easing = FLYOUT_EASING),
        label = "headerProgress",
    )
    val acrylicAlpha = animateFloatAsState(
        targetValue = if (collapsed) 1f else 0f,
        animationSpec = tween(ACRYLIC_HEADER_COLLAPSE_MS, easing = FLYOUT_EASING),
        label = "pageHeaderAcrylic",
    )
    return progress to acrylicAlpha
}

@Composable
internal fun headerTransition(collapsed: Boolean): Pair<Float, Float> {
    val (progress, opacity) = headerTransitionStates(collapsed)
    return progress.value to opacity.value
}

/**
 * Upstream `ViewHeader` for ForYou / Browse / Library / CloudDrive:
 * - `HeaderLayoutStates`: Expanded Height=76 Padding="16 0"; Compact Height=152 Padding="24 76 24 0".
 * - `Translation.Y = Clamp(ScrollViewer.Translation.Y, -76, 0)`; collapse at offset >= 76.
 * - `DualStateBorderComposition.CreateHeaderBar`: acrylic + card stroke fade in over 200 ms while
 *   dimensions morph from (0,0,W-32,76) to (-8,0,min(W,1000)-64,76) over 400 ms.
 *
 * The compact bar sits at the same vertical position (top 16, height 76); the 152 dp height +
 * 76 dp top padding upstream is the Composition way of sliding the scrolled-out header back in.
 */
@Composable
fun PageHeaderBar(
    title: String,
    modifier: Modifier = Modifier,
    parallaxY: State<Float>? = null,
    loading: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    /** Expanded/compact bar height: 76 for ForYou/Browse/Library/CloudDrive/Settings, 120 for SearchResult. */
    height: Dp = PAGE_HEADER_HEIGHT,
    listState: LazyListState? = null,
    /** Extra row inside the bar (SearchResult TokenView category chips), 16 dp below the title. */
    belowTitle: (@Composable () -> Unit)? = null,
) {
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current
    val collapsePx = with(density) { height.toPx() }
    // Raw scroll offset (unclamped, <= 0). Upstream: UpdateHeaders(VerticalOffset >= 76) chooses
    // the state, while Translation.Y = Clamp(Translation.Y, -76, 0) only bounds the translation.
    // Observe only the state boundary in composition. Raw deltas belong to the draw layer,
    // otherwise every scroll frame recomposes the whole screen, including all cover rows.
    val collapsed by remember(parallaxY, collapsePx) {
        derivedStateOf { (parallaxY?.value ?: 0f) <= -(collapsePx - 0.5f) }
    }
    val (progress, acrylicAlpha) = headerTransition(collapsed)
    // Clamp(-scroll, -76, 0) + slide back down into the bar as the compact state takes over
    // (upstream: Height 76->152 and Padding top 0->76 under the same -76 translation).
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(PAGE_HEADER_TOP + height)
            .zIndex(2f),
    ) {
        val paneWidth = maxWidth
        val expandedWidth = paneWidth - 32.dp
        // Keep the same effective 32 dp content edge in both states on narrow panes.
        // This prevents search chips rewrapping or actions clipping as the bar folds.
        val compactWidth = if (paneWidth < 600.dp) paneWidth - 16.dp
            else minOf(paneWidth, PAGE_HEADER_MAX_WIDTH) - 64.dp
        val headerWidth = lerpDp(expandedWidth, compactWidth, progress)
        val padH = lerpDp(16.dp, 24.dp, progress)
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = PAGE_HEADER_TOP)
                .width(headerWidth)
                .height(height)
                .translatedHeader {
                    (parallaxY?.value ?: 0f).coerceIn(-collapsePx, 0f) + collapsePx * progress
                }
                .headerInput(listState),
        ) {
            // HeaderBackgroundBorder: transparent in Expanded, acrylic + stroke in Compact.
            if (acrylicAlpha > 0f) {
                AcrylicSurface(
                    modifier = Modifier.matchParentSize().graphicsLayer { alpha = acrylicAlpha },
                    source = LocalPageBackdrop.current,
                ) {}
            }
            // Use the same 16 dp outer margin + 16 dp title inset everywhere. Search adds
            // a second row without moving the page title relative to the other screens.
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = padH),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        color = colors.textPrimary,
                        fontSize = 24.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.48).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    if (trailing != null) trailing()
                }
                if (belowTitle != null) {
                    Spacer(Modifier.height(16.dp))
                    belowTitle()
                }
            }
        }
        if (loading) FluentProgressBar(Modifier.align(Alignment.TopCenter))
    }
}
