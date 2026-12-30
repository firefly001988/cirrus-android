package dev.cirrus.port.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** Keep the anchor visible when space permits. WinUI flips the popup to the other edge if needed. */
internal class FlyoutPosition(
    private val gap: Int,
    private val alignEnd: Boolean,
    private val preferAbove: Boolean,
    private val onPlacement: (above: Boolean) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val width = popupContentSize.width
        val height = popupContentSize.height
        val alignRight = alignEnd != (layoutDirection == LayoutDirection.Rtl)
        val preferred = if (alignRight) anchorBounds.right - width else anchorBounds.left
        val space = (windowSize.width - width).coerceAtLeast(0)
        // A trailing-edge command menu can flip sides at a small trigger.
        // Fields, text descriptions and same-width steppers keep their edge.
        val x = if (alignEnd && width > anchorBounds.width) {
            val inset = (gap * 2).coerceIn(0, space / 2)
            val safe = inset..(space - inset)
            val alternate = if (alignRight) anchorBounds.left else anchorBounds.right - width
            when {
                preferred in safe -> preferred
                alternate in safe -> alternate
                else -> (anchorBounds.center.x - width / 2).coerceIn(safe)
            }
        } else preferred.coerceIn(0, space)
        val above = anchorBounds.top - gap
        val below = windowSize.height - anchorBounds.bottom - gap
        val up = when {
            preferAbove && above >= height -> true
            !preferAbove && below >= height -> false
            else -> above > below
        }
        onPlacement(up)
        return IntOffset(
            x,
            (if (up) above - height else anchorBounds.bottom + gap)
                .coerceIn(0, (windowSize.height - height).coerceAtLeast(0)),
        )
    }
}

/** One interruptible MenuPopupThemeTransition for menus hosted in Android Popup windows. */
@Composable
internal fun AnchoredFlyout(
    open: Boolean,
    onDismiss: () -> Unit,
    preferAbove: Boolean = false,
    alignEnd: Boolean = true,
    focusable: Boolean = true,
    onClosed: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val distance = with(density) { FLYOUT_REVEAL.toPx() }
    val gap = with(density) { (if (preferAbove) 6.dp else 4.dp).roundToPx() }
    var above by remember { mutableStateOf(preferAbove) }
    val placement = remember(gap, preferAbove, alignEnd) { FlyoutPosition(gap, alignEnd, preferAbove) { above = it } }
    val motion = rememberPopupMotion(open, waitForLayout = true, onClosed = onClosed)
    if (open || motion.mounted) {
        Popup(
            popupPositionProvider = placement,
            onDismissRequest = onDismiss,
            properties = PopupProperties(focusable = focusable),
        ) {
            // Popup starts a new Android composition. Keep the anchor's font
            // scale so controls do not shrink when crossing the window boundary.
            CompositionLocalProvider(LocalDensity provides density) {
                Box(
                    Modifier.observeFluentInput().onGloballyPositioned { motion.positioned = true }.graphicsLayer {
                        alpha = motion.opacity
                        translationY = (1f - motion.reveal) * if (above) distance else -distance
                    }.shadow(12.dp, CardShape),
                ) { content() }
            }
        }
    }
}
