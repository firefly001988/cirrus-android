package dev.cirrus.port.ui

import android.app.Activity
import android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Keep the surface in the window until the close animation has finished.
 * A second tap, back or Escape cannot run a competing action. */
@Stable
internal class ContentDialogState {
    private var completion: (() -> Unit)? = null
    var closing by mutableStateOf(false)
        private set

    var busy by mutableStateOf(false)
        private set

    val acceptingInput: Boolean get() = !busy && !closing

    // Check the live state inside the action as well as the button's enabled flag.
    // A second keyboard or accessibility action can arrive before recomposition.
    fun startSubmission(): Boolean {
        if (!acceptingInput) return false
        busy = true
        return true
    }

    fun endSubmission(onSuccess: (() -> Unit)? = null) {
        if (!busy) return
        busy = false
        if (onSuccess != null) finish(onSuccess)
    }

    fun finish(after: () -> Unit) {
        if (!acceptingInput) return
        completion = after
        closing = true
    }

    fun dispatchClose() {
        val action = completion ?: return
        completion = null
        action()
    }
}

/** Short dialog instructions have little room at large text scales. Balance
 * wrapped lines without changing the user's font, point size or wording. */
internal val dialogBodyStyle: TextStyle
    @Composable get() = LocalTextStyle.current.copy(
        fontSize = 14.sp, lineHeight = 20.sp, lineBreak = LineBreak.Heading,
    )

@Composable
internal fun DialogTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        title, modifier.semantics { heading() }, color = LocalCirrusColors.current.textPrimary,
        style = dialogBodyStyle, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold,
    )
}

/** Preserve equal WinUI command columns while both labels fit. On a narrow
 * window remove a decorative glyph before reallocating space, then stack only
 * when even two text-only actions would truncate at the user's font scale. */
internal data class DialogActionLayout(val primaryWidth: Dp, val showIcon: Boolean, val stacked: Boolean)

internal fun dialogActionLayout(
    width: Dp,
    primaryText: Dp,
    secondaryText: Dp,
    hasIcon: Boolean,
): DialogActionLayout {
    val available = (width - 8.dp).coerceAtLeast(0.dp)
    val first = primaryText + 22.dp
    val last = secondaryText + 22.dp
    if (first + last > available) {
        return DialogActionLayout(width, hasIcon && first + 19.dp <= width, true)
    }
    val firstWidth = (available / 2).coerceIn(first, maxOf(first, available - last))
    return DialogActionLayout(firstWidth, hasIcon && first + 19.dp <= firstWidth, false)
}

@Composable
internal fun DialogActions(
    primaryText: String,
    onPrimary: () -> Unit,
    onClose: () -> Unit,
    closeText: String = "取消",
    primaryEnabled: Boolean = true,
    closeEnabled: Boolean = true,
    accent: Boolean = true,
    glyph: String? = null,
    focusClose: Boolean = false,
) {
    val density = LocalDensity.current
    val style = LocalTextStyle.current.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val layout = remember(maxWidth, primaryText, closeText, glyph, density, measurer, style) {
            fun labelWidth(text: String): Dp = with(density) {
                measurer.measure(text, style, maxLines = 1, softWrap = false).size.width.toDp()
            }
            dialogActionLayout(maxWidth, labelWidth(primaryText), labelWidth(closeText), glyph != null)
        }
        val primaryTarget = remember { FocusRequester() }
        val closeTarget = remember { FocusRequester() }
        // Account dialogs have exactly two commands. Keep Tab in visual order,
        // including when the actions wrap. Other dialogs have editable content.
        fun Modifier.commandFocus(target: FocusRequester, peer: FocusRequester, enabled: Boolean): Modifier {
            if (!focusClose) return this
            return focusRequester(target).focusProperties {
                canFocus = enabled
                if (primaryEnabled && closeEnabled) {
                    next = peer
                    previous = peer
                }
            }
        }
        val first: @Composable (Modifier) -> Unit = {
            FluentButton(
                primaryText, onPrimary, it.commandFocus(primaryTarget, closeTarget, primaryEnabled),
                primary = accent, enabled = primaryEnabled,
                compact = true, minHeight = 32.dp, fontSize = 14.sp,
                leadingGlyph = if (layout.showIcon) glyph else null,
            )
        }
        // Keyboard activation must not sign out or replace a fresh code on open.
        if (focusClose && closeEnabled) LaunchedEffect(layout.stacked) { closeTarget.requestFocus() }
        val close: @Composable (Modifier) -> Unit = {
            FluentButton(
                closeText, onClose, it.commandFocus(closeTarget, primaryTarget, closeEnabled),
                enabled = closeEnabled, compact = true, minHeight = 32.dp, fontSize = 14.sp,
            )
        }
        if (layout.stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.fillMaxWidth())
                close(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.width(layout.primaryWidth))
                close(Modifier.weight(1f))
            }
        }
    }
}

/** A focused footer button is a sibling of the scrollable content. Forward
 * only unmodified page keys from that row, leaving text editing to the field. */
@Composable
private fun Modifier.pageDialogBody(scroll: ScrollState): Modifier {
    val scope = rememberCoroutineScope()
    return onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || !event.nativeKeyEvent.hasNoModifiers()) {
            return@onKeyEvent false
        }
        val delta = when (event.key) {
            Key.PageDown -> scroll.viewportSize
            Key.PageUp -> -scroll.viewportSize
            else -> return@onKeyEvent false
        }
        if (delta == 0 || scroll.maxValue == 0) return@onKeyEvent false
        scope.launch { scroll.scrollBy(delta.toFloat()) }
        true
    }
}

/** WinUI ContentDialog: one scrollable body, one fixed command area. The
 * short-window login can use two columns when the keyboard or orientation
 * reduces available height. Insets are applied outside the bounded surface. */
@Composable
internal fun CirrusContentDialog(
    title: String,
    onDismiss: () -> Unit,
    width: Dp = 368.dp,
    shortWindowWidth: Dp = width,
    state: ContentDialogState = remember { ContentDialogState() },
    actions: @Composable RowScope.(ContentDialogState) -> Unit,
    content: @Composable ColumnScope.(availableHeight: Dp) -> Unit,
) {
    val c = LocalCirrusColors.current
    val animated = LocalAdvancedEffects.current
    // ContentDialog_themeresources.xaml uses the window color at 80% in contrast themes.
    val smoke = if (c.highContrast) c.mica.copy(alpha = .8f) else Color(0x4D000000)
    val frame = if (c.highContrast) c.textPrimary else c.stroke
    val hostDensity = LocalDensity.current
    val host = LocalView.current
    val bars = remember(host) {
        (host.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, host) }
    }
    val fallbackLightBars = !c.isDark && !LocalMenuAmbient.current.playerDark
    val closing = state.closing
    val dismiss = { state.finish(onDismiss) }
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
            dismissOnClickOutside = false, dismissOnBackPress = state.acceptingInput,
        ),
    ) {
        // The animated WinUI smoke owns the dimming. On Android a floating
        // window with FLAG_DIM_BEHIND forces white status icons even at alpha 0.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window, bars, fallbackLightBars) {
            val previous = window?.attributes?.flags?.and(FLAG_DIM_BEHIND) ?: 0
            // Avoid a second Android window fade over the WinUI entrance,
            // particularly when the user disabled animations.
            window?.setWindowAnimations(0)
            window?.clearFlags(FLAG_DIM_BEHIND)
            // Dialog uses a separate Android window. Keep the contrast of the
            // hosting page (including the dark player above a light shell).
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = bars?.isAppearanceLightStatusBars ?: fallbackLightBars
                    isAppearanceLightNavigationBars = bars?.isAppearanceLightNavigationBars ?: fallbackLightBars
                }
            }
            onDispose { if (previous != 0) window?.addFlags(previous) }
        }
        val opacity = remember { Animatable(if (animated) 0f else 1f) }
        val scale = remember { Animatable(if (animated) 1.05f else 1f) }
        LaunchedEffect(closing, animated) {
            val target = if (closing) 0f else 1f
            val size = if (closing) 1.05f else 1f
            if (animated) {
                coroutineScope {
                    launch { opacity.animateTo(target, tween(83, easing = LinearEasing)) }
                    scale.animateTo(size, tween(if (closing) 167 else 250, easing = COMBO_EASING))
                }
            } else {
                opacity.snapTo(target)
                scale.snapTo(size)
            }
            if (closing) state.dispatchClose()
        }
        // Compose's separate Dialog window installs a new density. Keep the
        // host's type scale for measurement, content and pinned commands.
        CompositionLocalProvider(LocalDensity provides hostDensity) {
            BoxWithConstraints(
                Modifier.fillMaxSize()
                    .drawBehind { drawRect(smoke, alpha = opacity.value) }
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)
                    .observeFluentInput()
                    .onKeyEvent { event ->
                        if (event.key != Key.Escape) false
                        else {
                            if (event.type == KeyEventType.KeyUp) dismiss()
                            true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val bodyScroll = rememberScrollState()
                val available = maxHeight
                val compact = maxWidth < 300.dp || available < 360.dp
                val inset = if (compact) 16.dp else 24.dp
                val surfaceWidth = if (available < 440.dp) shortWindowWidth else width
                Column(
                    Modifier.widthIn(max = minOf(surfaceWidth, 548.dp)).fillMaxWidth()
                        .heightIn(min = 184.dp, max = 756.dp)
                        .semantics { paneTitle = title }
                        .graphicsLayer {
                            alpha = opacity.value
                            scaleX = scale.value
                            scaleY = scale.value
                        }
                        .shadow(if (c.highContrast) 0.dp else 24.dp, CardShape).clip(CardShape)
                        .background(if (c.isDark) c.card else Color.White)
                        .border(if (c.highContrast) 2.dp else 1.dp, frame, CardShape),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        Modifier.weight(1f, fill = false).fillMaxWidth()
                            .verticalScroll(bodyScroll).padding(inset),
                    ) { content(available) }
                    Column(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.fillMaxWidth().height(1.dp).background(frame))
                        Row(
                            Modifier.fillMaxWidth().background(c.mica).pageDialogBody(bodyScroll)
                                .padding(horizontal = inset, vertical = if (available < 320.dp) 10.dp else inset),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) { actions(state) }
                    }
                }
            }
        }
    }
}
