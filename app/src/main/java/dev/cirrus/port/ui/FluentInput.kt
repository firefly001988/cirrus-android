package dev.cirrus.port.ui

import android.app.Activity
import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewTreeObserver
import android.view.Window
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView

/**
 * Focus and focus visuals are separate. Android can assign initial focus on a
 * mouse-equipped device and keep Keyboard inputMode throughout a touch drag.
 * Only actual keyboard navigation or activation should reveal the focus cue.
 */
@Stable
internal class FluentInputState {
    var keyboardActive by mutableStateOf(false)
        private set

    private var tabPressed = false

    fun key(event: KeyEvent) {
        // The first Tab down may be handled by Android before a descendant
        // has focus. Its release then arrives at the newly focused control.
        if (event.key == Key.Tab) {
            if (event.type == KeyEventType.KeyUp) {
                if (!tabPressed && !event.nativeKeyEvent.isCanceled) keyboard()
                tabPressed = false
            } else if (event.type == KeyEventType.KeyDown && !event.nativeKeyEvent.isCanceled) {
                tabPressed = true
                keyboard()
            }
            return
        }
        if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.isCanceled) return
        when (event.key) {
            Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
            Key.MoveHome, Key.MoveEnd, Key.PageUp, Key.PageDown, Key.DirectionCenter,
            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.Menu, Key.F4, Key.F10, Key.Escape -> keyboard()
        }
    }

    /** A control accepted a keyboard gesture such as typing a ComboBox prefix. */
    fun keyboard() {
        keyboardActive = true
    }

    fun pointer() {
        if (keyboardActive) keyboardActive = false
    }
}

private val unbound = FluentInputState()
internal val LocalFluentInput = staticCompositionLocalOf { unbound }

/** A programmatic mode change can also leave Android touch mode. It does
 * not imply keyboard navigation, even when followed by requestFocus(). */
private class WindowInputMode(private val system: InputModeManager) : InputModeManager by system {
    var requesting = false
        private set

    @OptIn(ExperimentalComposeUiApi::class)
    override fun requestInputMode(inputMode: InputMode): Boolean {
        requesting = true
        return try {
            system.requestInputMode(inputMode)
        } finally {
            requesting = false
        }
    }
}

/** Nested color themes (notably the player) inherit one input state. */
@Composable
internal fun FluentInputHost(content: @Composable () -> Unit) {
    if (LocalFluentInput.current !== unbound) {
        content()
        return
    }
    val state = remember { FluentInputState() }
    val view = LocalView.current
    val system = LocalInputModeManager.current
    val mode = remember(system) { WindowInputMode(system) }
    DisposableEffect(view, state, mode) {
        // ViewRootImpl can consume the first Tab to leave touch mode. Compose
        // then drops its unmatched key-up. Observe the transition, never infer
        // a navigation intent from the mode at launch or on window activation.
        var wasTouch = view.isInTouchMode
        val listener = ViewTreeObserver.OnTouchModeChangeListener { touch ->
            if (touch) state.pointer()
            else if (wasTouch && view.hasWindowFocus() && !mode.requesting) state.keyboard()
            wasTouch = touch
        }
        val observer = view.viewTreeObserver
        observer.addOnTouchModeChangeListener(listener)
        // When a keyboard is already attached the first Tab may go directly
        // to Android's focus search before any Compose descendant has focus.
        val window = (view.context as? Activity)?.window
        val previous = window?.callback
        val observerCallback = previous?.let { delegate ->
            object : Window.Callback by delegate {
                override fun dispatchKeyEvent(event: AndroidKeyEvent): Boolean {
                    if (event.keyCode == AndroidKeyEvent.KEYCODE_TAB && event.action == AndroidKeyEvent.ACTION_DOWN &&
                        !event.isCanceled && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
                    ) state.keyboard()
                    return delegate.dispatchKeyEvent(event)
                }
            }
        }
        if (observerCallback != null) window.callback = observerCallback
        onDispose {
            if (window != null && window.callback === observerCallback) window.callback = previous
            val live = if (observer.isAlive) observer else view.viewTreeObserver
            live.removeOnTouchModeChangeListener(listener)
        }
    }
    CompositionLocalProvider(LocalFluentInput provides state, LocalInputModeManager provides mode) {
        Box(Modifier.observeFluentInput(), propagateMinConstraints = true) { content() }
    }
}

/**
 * Attach once per input window, including independent Popup and Dialog roots.
 * Observe before descendants consume a key or gesture. Never consume the event
 * or move focus, so the next key resumes from the same control.
 */
@Composable
internal fun Modifier.observeFluentInput(): Modifier {
    val state = LocalFluentInput.current
    return onPreviewKeyEvent { event ->
        state.key(event)
        false
    }.pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                when (event.type) {
                    PointerEventType.Press, PointerEventType.Scroll, PointerEventType.Enter -> state.pointer()
                    PointerEventType.Move -> {
                        if (event.changes.any { it.position != it.previousPosition }) state.pointer()
                    }
                }
            }
        }
    }
}
