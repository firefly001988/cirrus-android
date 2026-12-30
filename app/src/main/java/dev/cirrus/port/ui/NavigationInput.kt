package dev.cirrus.port.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** SidebarView.xaml.cs pointer snap. A pressed pointer or swipe from
 * Android's back-gesture edge never opens the temporary playlist pane. */
@Composable
internal fun Modifier.revealOnEdgeHover(enabled: Boolean, show: () -> Unit): Modifier {
    if (!enabled) return this
    val reveal by rememberUpdatedState(show)
    return pointerInput(Unit) {
        coroutineScope {
            var pending: Job? = null
            try {
                awaitPointerEventScope {
                    val edge = 8.dp.toPx()
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val hovering = (event.type == PointerEventType.Enter || event.type == PointerEventType.Move) &&
                            event.changes.any {
                                !it.pressed && (it.type == PointerType.Mouse || it.type == PointerType.Stylus) &&
                                    it.position.x in 0f..edge && it.position.y in 0f..size.height.toFloat()
                            }
                        if (!hovering) {
                            pending?.cancel()
                            pending = null
                        } else if (pending == null) {
                            pending = launch { delay(300L); reveal() }
                        }
                    }
                }
            } finally { pending?.cancel() }
        }
    }
}

/** Moving the caret between navigation items must not start a page load.
 * Enter and Space still invoke the actual button. */
internal fun Modifier.railNavigation(stops: List<FocusRequester>, index: Int): Modifier =
    focusRequester(stops[index]).onPreviewKeyEvent { event ->
        if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return@onPreviewKeyEvent false
        val next = when (event.key) {
            Key.DirectionUp -> index - 1
            Key.DirectionDown -> index + 1
            Key.MoveHome -> 0
            Key.MoveEnd -> stops.lastIndex
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown && next in stops.indices && next != index) {
            stops[next].requestFocus()
        }
        true
    }

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.temporaryPane(dismissPane: () -> Unit): Modifier =
    semantics {
        paneTitle = "快捷访问"
        dismiss { dismissPane(); true }
    }.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()
