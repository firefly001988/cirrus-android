package dev.cirrus.port.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** One non-modal description per window. The owning control keeps keyboard
 * focus and its accessible label, and normal taps never summon a tooltip. */
@Stable
internal class FluentTooltipState(val ownerView: android.view.View) {
    internal var visible by mutableStateOf<FluentHint?>(null)

    fun dismiss() { visible = null }
}

internal val LocalFluentTooltip = staticCompositionLocalOf<FluentTooltipState?> { null }
internal data class FluentHint(val owner: Any, val bounds: IntRect, val text: String, val dark: Boolean)

private class HintAnchor {
    var coordinates: LayoutCoordinates? = null

    fun hint(text: String, dark: Boolean): FluentHint? {
        val target = coordinates?.takeIf { it.isAttached } ?: return null
        val r = target.boundsInWindow()
        if (r.isEmpty) return null
        val bounds = IntRect(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt())
        return FluentHint(this, bounds, text, dark)
    }
}

@Composable
internal fun Modifier.fluentTooltip(
    text: String?,
    interaction: InteractionSource,
    enabled: Boolean = true,
    dark: Boolean = LocalCirrusColors.current.isDark,
): Modifier {
    val host = LocalFluentTooltip.current ?: return this
    // Dialogs and flyouts have a separate coordinate space. An activity
    // hint would appear below them and swallow a hold on an unrelated view.
    if (!enabled || text.isNullOrBlank() || LocalView.current !== host.ownerView) return this
    val input = LocalFluentInput.current
    val window = LocalWindowInfo.current
    val anchor = remember(interaction) { HintAnchor() }
    LaunchedEffect(host, anchor, text, dark) {
        interaction.interactions.collectLatest { event ->
            val hover = event is HoverInteraction.Enter
            val keyboard = event is FocusInteraction.Focus && input.keyboardActive
            if (!hover && !keyboard) return@collectLatest
            delay(if (hover) 500L else 700L)
            if (!window.isWindowFocused || (keyboard && !input.keyboardActive)) return@collectLatest
            host.visible = anchor.hint(text, dark) ?: return@collectLatest
            try {
                delay(6000L)
            } finally {
                if (host.visible?.owner === anchor) host.dismiss()
            }
        }
    }
    return onGloballyPositioned { bounds ->
        anchor.coordinates = bounds
        val active = host.visible
        if (active?.owner === anchor) {
            val rect = bounds.boundsInWindow()
            if (rect.left.roundToInt() != active.bounds.left || rect.top.roundToInt() != active.bounds.top) {
                host.dismiss()
            }
        }
    }.pointerInput(host, anchor) {
        // Some Android mouse drivers send exit without a final move. Do not
        // depend on the hover ripple finishing before dismissing the tip.
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type == PointerEventType.Exit || event.type == PointerEventType.Press ||
                    event.type == PointerEventType.Scroll
                ) {
                    if (host.visible?.owner === anchor) host.dismiss()
                }
            }
        }
    }.pointerInput(host, anchor, text, dark) {
        // Let a normal tap, drag, or parent scroll keep its original gesture.
        // After a genuine hold, consume the release so a request for the
        // label cannot also trigger playback or navigation.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.type != PointerType.Touch) return@awaitEachGesture
            awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
            if (!window.isWindowFocused) return@awaitEachGesture
            val tip = anchor.hint(text, dark) ?: return@awaitEachGesture
            host.visible = tip
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            } finally {
                if (host.visible === tip) host.dismiss()
            }
        }
    }
}

internal class HintPosition(private val target: IntRect, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val margin = gap.coerceAtLeast(0)
        val left = target.left + (target.width - popupContentSize.width) / 2
        val top = target.top - gap - popupContentSize.height
        return IntOffset(
            left.coerceIn(margin, (windowSize.width - margin - popupContentSize.width).coerceAtLeast(margin)),
            (if (top >= margin) top else target.bottom + gap)
                .coerceIn(margin, (windowSize.height - margin - popupContentSize.height).coerceAtLeast(margin)),
        )
    }
}

/** The window can retarget hover directly to the next control. Also watch the
 * root so an owner never needs to consume an outside tap or a wheel gesture. */
internal fun Modifier.dismissTooltipOnInput(host: FluentTooltipState) = pointerInput(host) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val rect = host.visible?.bounds ?: continue
            if (event.type == PointerEventType.Exit || event.type == PointerEventType.Scroll ||
                event.type == PointerEventType.Press || event.changes.any {
                    val pos = it.position
                    pos.x < rect.left || pos.x >= rect.right || pos.y < rect.top || pos.y >= rect.bottom
                }
            ) host.dismiss()
        }
    }
}.onPreviewKeyEvent { event ->
    if (event.type == KeyEventType.KeyDown && host.visible != null) {
        host.dismiss()
        event.key == Key.Escape
    } else false
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun FluentTooltipLayer(host: FluentTooltipState) {
    val hint = host.visible ?: return
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    val insets = WindowInsets.safeDrawing
    val window = LocalWindowInfo.current
    LaunchedEffect(window.isWindowFocused) { if (!window.isWindowFocused) host.dismiss() }
    key(hint.owner) {
        val motion = rememberPopupMotion(true)
        val colors = cirrusColors(hint.dark, LocalHighTextContrast.current)
        val effects = LocalAdvancedEffects.current
        val fill = colors.flyout
        val ink = colors.textPrimary
        val stroke = if (colors.highContrast) colors.textPrimary
            else if (hint.dark) Color(0x28FFFFFF) else Color(0x18000000)
        // A tooltip is paint-only. A separate Android popup window can grab
        // pointer hover and suppress the original control's ACTION_HOVER_EXIT.
        Layout(modifier = Modifier.fillMaxSize(), content = {
            Text(
                hint.text, color = ink, fontSize = 12.sp, lineHeight = 16.sp,
                modifier = Modifier.widthIn(max = 270.dp)
                    .graphicsLayer { alpha = if (effects) motion.opacity else 1f }
                    .shadow(if (effects) 6.dp else 0.dp, ControlShape)
                    .background(fill, ControlShape).border(1.dp, stroke, ControlShape)
                    .semantics { invisibleToUser() }.padding(horizontal = 9.dp, vertical = 6.dp),
            )
        }) { children, limits ->
            val left = insets.getLeft(this, layoutDirection)
            val top = insets.getTop(this)
            val area = IntSize(
                (limits.maxWidth - left - insets.getRight(this, layoutDirection)).coerceAtLeast(0),
                (limits.maxHeight - top - insets.getBottom(this)).coerceAtLeast(0),
            )
            val tip = children.single().measure(limits.copy(
                minWidth = 0, minHeight = 0,
                maxWidth = (area.width - 2 * gap).coerceAtLeast(0),
                maxHeight = (area.height - 2 * gap).coerceAtLeast(0),
            ))
            val anchor = hint.bounds.translate(IntOffset(-left, -top))
            val point = HintPosition(anchor, gap).calculatePosition(
                anchor, area, layoutDirection, IntSize(tip.width, tip.height),
            )
            layout(limits.maxWidth, limits.maxHeight) {
                tip.place(point.x + left, point.y + top)
            }
        }
    }
}
