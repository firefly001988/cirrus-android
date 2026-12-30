package dev.cirrus.port.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp

private class SpacePress(val source: MutableInteractionSource) {
    var focused = false
    var held by mutableStateOf<PressInteraction.Press?>(null)

    fun cancel() {
        val down = held ?: return
        held = null
        source.tryEmit(PressInteraction.Cancel(down))
    }
}

/**
 * Android clickable already handles Enter and DPAD_CENTER. Space belongs to the
 * focused control before it reaches the global playback shortcut. Only a matched,
 * unmodified release on the same control commits the action.
 */
@Composable
internal fun Modifier.fluentSpaceKey(
    interaction: MutableInteractionSource,
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    if (!enabled) return this
    val state = remember(interaction) { SpacePress(interaction) }
    val window = LocalWindowInfo.current
    state.held?.let { down ->
        val foreground = window.isWindowFocused
        DisposableEffect(down, foreground) {
            if (!foreground) state.cancel()
            onDispose { if (state.held === down) state.cancel() }
        }
    }
    return onFocusChanged {
        state.focused = it.isFocused
        if (!it.isFocused) state.cancel()
    }.onKeyEvent { event ->
        if (event.key != Key.Spacebar || !state.focused) return@onKeyEvent false
        val down = state.held
        if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || event.isShiftPressed) {
            state.cancel()
            return@onKeyEvent down != null
        }
        if (!window.isWindowFocused || event.nativeKeyEvent.isCanceled) {
            state.cancel()
        } else if (event.type == KeyEventType.KeyDown && down == null && event.nativeKeyEvent.repeatCount == 0) {
            val press = PressInteraction.Press(Offset.Zero)
            state.held = press
            interaction.tryEmit(press)
        } else if (event.type == KeyEventType.KeyUp && down != null) {
            state.held = null
            interaction.tryEmit(PressInteraction.Release(down))
            onClick()
        }
        true
    }
}

/**
 * WinUI high-visibility focus, inset so clipped list rows and screen edges cannot
 * eat the outline. Use the clickable/toggleable source and place before it.
 * Keyboard focus is independent from pointer hover and selection.
 */
@Composable
internal fun Modifier.fluentFocusRing(
    interaction: InteractionSource,
    shape: Shape = ControlShape,
    enabled: Boolean = true,
    dark: Boolean = LocalCirrusColors.current.isDark,
): Modifier {
    if (!enabled) return this
    val focused by interaction.collectIsFocusedAsState()
    if (!focused || !LocalFluentInput.current.keyboardActive || !LocalWindowInfo.current.isWindowFocused) return this
    return fluentFocusOutline(shape, dark)
}

/** Use directly when a keyboard cursor moves within one focusable presenter. */
internal fun Modifier.fluentFocusOutline(shape: Shape, dark: Boolean): Modifier {
    val outer = if (dark) Color.White else Color(0xE4000000)
    val inner = if (dark) Color(0xB3000000) else Color(0xB3FFFFFF)
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        val primary = Stroke(width = 4.dp.toPx())
        val secondary = Stroke(width = 6.dp.toPx())
        onDrawWithContent {
            drawContent()
            // Only the inside half of each stroke is visible. The nested bands
            // have 2 dp and 1 dp thickness, also on variable-radius silhouettes.
            clipPath(path) {
                drawPath(path, inner, style = secondary)
                drawPath(path, outer, style = primary)
            }
        }
    }
}

/** Transparent button resting state and WinUI SubtleFill interaction brushes. */
@Composable
internal fun Modifier.fluentSubtleFill(
    interaction: InteractionSource,
    enabled: Boolean = true,
    dark: Boolean = LocalCirrusColors.current.isDark,
    shape: Shape = ControlShape,
): Modifier {
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val contrast = LocalHighTextContrast.current
    val colors = cirrusColors(dark, contrast)
    val fill by animateColorAsState(
        targetValue = when {
            !enabled -> Color.Transparent
            contrast && pressed -> colors.controlFillTertiary
            contrast && hovered -> colors.controlFillSecondary
            pressed -> if (dark) Color(0x0AFFFFFF) else Color(0x06000000)
            hovered -> if (dark) Color(0x0FFFFFFF) else Color(0x09000000)
            else -> Color.Transparent
        },
        animationSpec = tween(CONTROL_STATE_MS, easing = FLYOUT_EASING),
        label = "subtleButton",
    )
    return background(fill, shape)
}

/** Normal, pointer-over, pressed and disabled brushes from Button_themeresources.xaml. */
internal fun CirrusColors.buttonFill(
    enabled: Boolean,
    pressed: Boolean,
    hovered: Boolean,
    primary: Boolean = false,
    red: Boolean = false,
): Color = when {
    !enabled -> if (primary || red) accentDisabled else controlFillDisabled
    highContrast && (primary || red) -> lerp(
        if (red) error else accent, textPrimary, if (pressed) .35f else if (hovered) .16f else 0f,
    )
    red -> when {
        pressed -> Color(0xFFCB1523)
        hovered -> Color(0xFFEA3A47)
        else -> Color(0xFFE71B2A)
    }
    primary -> when {
        pressed -> accent.copy(alpha = .8f)
        hovered -> accent.copy(alpha = .9f)
        else -> accent
    }
    pressed -> controlFillTertiary
    hovered -> controlFillSecondary
    else -> controlFill
}

internal fun CirrusColors.selectionFill(
    checked: Boolean, enabled: Boolean, pressed: Boolean, hovered: Boolean,
): Color = when {
    checked -> buttonFill(enabled, pressed, hovered, primary = true)
    !enabled -> Color.Transparent
    highContrast -> buttonFill(enabled, pressed, hovered)
    pressed -> if (isDark) Color(0x12FFFFFF) else Color(0x18000000)
    hovered -> if (isDark) Color(0x0BFFFFFF) else Color(0x0F000000)
    else -> if (isDark) Color(0x19000000) else Color(0x06000000)
}

/** RootGrid brushes shared by TrackListItem and CircleNavigationDisplayCardStyle. */
internal fun CirrusColors.cardInteractionFill(pressed: Boolean, hovered: Boolean): Color = when {
    highContrast && pressed -> controlFillTertiary
    highContrast && hovered -> controlFillSecondary
    pressed -> if (isDark) Color(0x08FFFFFF) else Color(0x80F6F6F6)
    hovered -> cardFill
    else -> Color.Transparent
}

/** A shallow edge highlight, reversed for dark neutral buttons. It flattens on press. */
@Composable
internal fun Modifier.fluentButtonStroke(
    pressed: Boolean,
    enabled: Boolean,
    primary: Boolean = false,
    shape: Shape = ControlShape,
): Modifier {
    val c = LocalCirrusColors.current
    if (c.highContrast) return if (primary) this else border(1.dp, if (enabled) c.controlStroke else c.textDisabled, shape)
    if (!enabled || pressed) return if (primary) this else border(1.dp, c.controlStroke, shape)
    val brush = remember(c, primary) {
        val base = if (primary) Color(0x14FFFFFF) else c.controlStroke
        val edge = if (!primary) c.controlStrokeSecondary
            else if (c.isDark) Color(0x23000000) else Color(0x66000000)
        if (c.isDark && !primary) Brush.verticalGradient(0f to edge, .09f to base, 1f to base)
        else Brush.verticalGradient(0f to base, .91f to base, 1f to edge)
    }
    return border(1.dp, brush, shape)
}
