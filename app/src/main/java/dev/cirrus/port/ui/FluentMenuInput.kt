package dev.cirrus.port.ui

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

internal class ContextAnchor {
    var position: LayoutCoordinates? = null
    fun bounds(): Rect = position?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
}

/** Android mouse/trackpad and hardware keyboard equivalents of a long press. */
@Composable
internal fun Modifier.contextMenuInput(open: ((Rect) -> Unit)?, row: ContextAnchor? = null): Modifier {
    if (open == null) return this
    val anchor = row ?: remember { ContextAnchor() }
    val latest = rememberUpdatedState(open)
    return onPlaced { anchor.position = it }
        .onPreviewKeyEvent { event ->
            if (event.key != Key.Menu && !(event.key == Key.F10 && event.isShiftPressed)) {
                return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyUp) {
                anchor.position?.takeIf { it.isAttached }?.let { latest.value(it.boundsInWindow()) }
            }
            true
        }
        .pointerInput(anchor) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        val pointer = event.changes.firstOrNull() ?: continue
                        val coords = anchor.position?.takeIf { it.isAttached } ?: continue
                        pointer.consume()
                        val location = coords.localToWindow(pointer.position)
                        latest.value(Rect(location, location))
                    }
                }
            }
        }
}

/** Keep keyboard traversal in the active menu and return to the originating row
 * after leaving a submenu. Rows with no navigation target are skipped. */
internal class MenuNavigation(private val enabled: List<Boolean>, initialIndex: Int = 0) {
    private val root = FocusRequester()
    private val rows = enabled.map { FocusRequester() }
    private val stops = enabled.indices.filter { enabled[it] }
    private var current = stops.firstOrNull { it >= initialIndex } ?: stops.firstOrNull() ?: -1
    private var cursor by mutableIntStateOf(-1)
    private var pressed: Key? = null

    @Composable
    fun cursorAt(index: Int): Boolean = index == cursor && LocalFluentInput.current.keyboardActive &&
        LocalWindowInfo.current.isWindowFocused

    fun Modifier.menuRow(index: Int): Modifier = focusRequester(rows[index])
        // A presenter opened by touch can receive hardware keys before the
        // Android input mode changes. Move real focus too, so it scrolls into view.
        .focusProperties { canFocus = enabled[index] }
        .onFocusChanged {
            if (it.isFocused && current != index) {
                pressed = null
                current = index
            }
        }

    private fun select(index: Int) {
        if (index !in stops) return
        if (current != index) pressed = null
        current = index
        cursor = index
        rows[index].requestFocus()
    }

    private fun advance(step: Int) {
        if (stops.isEmpty()) return
        if (cursor == -1) {
            select(if (step < 0) stops.last() else current)
            return
        }
        val next = (stops.indexOf(current) + step + stops.size) % stops.size
        select(stops[next])
    }

    @Composable
    fun Modifier.menuContainer(
        active: Boolean,
        onClose: () -> Unit,
        hasParent: Boolean = false,
        enteredByKeyboard: Boolean = false,
        onSubmenu: ((Int) -> Unit)? = null,
        onActivate: (Int) -> Unit,
    ): Modifier {
        val input = LocalFluentInput.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        LaunchedEffect(this@MenuNavigation, active, enteredByKeyboard) {
            pressed = null
            if (active) {
                // The container can receive the first key after a touchscreen opening.
                root.requestFocus()
                if (input.keyboardActive || enteredByKeyboard) select(current)
            }
        }
        // A hardware arrow can arrive while Android still reports touch mode,
        // so track the explicit keyboard cursor separately from inputMode.
        val target = focusRequester(root).onFocusChanged { if (!it.hasFocus) pressed = null }
        return target.pointerInput(this@MenuNavigation, active) {
            awaitPointerEventScope {
                while (true) {
                    if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) {
                        cursor = -1
                        pressed = null
                    }
                }
            }
        }.onPreviewKeyEvent { event ->
            if (!active) return@onPreviewKeyEvent false
            val down = event.type == KeyEventType.KeyDown
            when (event.key) {
                Key.DirectionDown -> if (down) advance(1)
                Key.DirectionUp -> if (down) advance(-1)
                Key.Tab -> if (down) advance(if (event.isShiftPressed) -1 else 1)
                Key.MoveHome -> if (down) stops.firstOrNull()?.let(::select)
                Key.MoveEnd -> if (down) stops.lastOrNull()?.let(::select)
                Key.Escape -> if (!down) onClose()
                Key.DirectionLeft, Key.DirectionRight -> if (down) {
                    if ((event.key == Key.DirectionRight) != rtl) {
                        select(current)
                        onSubmenu?.invoke(current)
                    } else if (hasParent) onClose()
                }
                Key.Spacebar, Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> {
                    if (down) {
                        if (event.nativeKeyEvent.repeatCount == 0) pressed = event.key
                    } else {
                        val commit = pressed == event.key && !event.nativeKeyEvent.isCanceled
                        pressed = null
                        if (commit && current >= 0) onActivate(current)
                    }
                }
                else -> return@onPreviewKeyEvent false
            }
            true
        }.focusable(enabled = active)
    }
}

internal data class MenuSides(val left: Int, val childLeft: Int, val inline: Boolean)

/** Coordinates are physical screen pixels. Prefer the trailing side, then the
 * leading side. On narrow screens use a single card with a back row. */
internal fun menuSides(
    anchor: Rect,
    minX: Int,
    maxX: Int,
    width: Int,
    childWidth: Int,
    gap: Int,
    shift: Int,
    rtl: Boolean,
): MenuSides {
    val start = anchor.left.toInt() - shift
    val end = anchor.right.toInt() - width + shift
    val candidate = when {
        start + width > maxX && end < minX -> (anchor.center.x - width / 2f).toInt()
        rtl -> if (end < minX) start else end
        else -> if (start + width > maxX) end else start
    }
    val left = candidate.coerceIn(minX, (maxX - width).coerceAtLeast(minX))
    val after = left + width + gap
    val before = left - gap - childWidth
    val fitsRight = after + childWidth <= maxX
    val fitsLeft = before >= minX
    val child = when {
        childWidth == 0 -> left
        fitsRight && (!rtl || !fitsLeft) -> after
        fitsLeft -> before
        else -> left.coerceIn(minX, (maxX - childWidth).coerceAtLeast(minX))
    }
    return MenuSides(left, child, inline = childWidth > 0 && !fitsLeft && !fitsRight)
}
