package dev.cirrus.port.ui

import android.view.KeyEvent as AndroidKey
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand as expandSelection
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

/** A nested Popup reports its anchor in the immediate popup's coordinates,
 * but Android positions the child relative to the application window. */
internal class ComboWindow(private val host: View, val safeBounds: IntRect) {
    fun originOf(parent: View): IntOffset {
        if (parent === host) return IntOffset.Zero
        val location = IntArray(2)
        parent.getLocationOnScreen(location)
        val origin = IntOffset(location[0], location[1])
        host.getLocationOnScreen(location)
        return origin - IntOffset(location[0], location[1])
    }
}

internal val LocalComboWindow = staticCompositionLocalOf<ComboWindow?> { null }

/** WinUI ComboBox_Partial.cpp places the selected item on the faceplate, clamped at the window. */
internal class ComboPosition(
    private val center: Int,
    private val margin: Int,
    private val safeBounds: IntRect? = null,
    private val parentOrigin: () -> IntOffset = { IntOffset.Zero },
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val anchor = anchorBounds.translate(parentOrigin())
        val area = safeBounds ?: IntRect(IntOffset.Zero, windowSize)
        val x = if (layoutDirection == LayoutDirection.Ltr) anchor.left else anchor.right - popupContentSize.width
        val space = (area.height - popupContentSize.height).coerceAtLeast(0)
        val edge = margin.coerceAtMost(space / 2)
        return IntOffset(
            x.coerceIn(area.left, (area.right - popupContentSize.width).coerceAtLeast(area.left)),
            (anchor.center.y - center).coerceIn(area.top + edge, area.top + space - edge),
        )
    }
}

internal data class ComboViewport(val height: Int, val center: Int, val scroll: Int)

/** Match GetNonPannablePopupLayout: include complete rows around the selection, at most 15. */
internal fun comboViewport(
    rows: List<Int>, selection: Int, limit: Int, padding: Int, anchorCenter: Int? = null,
): ComboViewport {
    val available = (limit - 2 * padding).coerceAtLeast(1)
    val selectedHeight = rows[selection]
    // A long preset list should scroll instead of pulling the selected row
    // away from the field. Count complete rows above and below independently.
    val above = anchorCenter?.let { it - padding - selectedHeight / 2 } ?: available
    val below = anchorCenter?.let { limit - it - padding - (selectedHeight + 1) / 2 } ?: available
    var first = selection
    var last = selection
    var before = 0
    var after = 0
    while (last - first + 1 < 15) {
        val free = available - selectedHeight - before - after
        val prev = rows.getOrNull(first - 1)
        val next = rows.getOrNull(last + 1)
        val fitsBefore = prev != null && prev <= free && before + prev <= above
        val fitsAfter = next != null && next <= free && after + next <= below
        when {
            fitsAfter && (!fitsBefore || last - selection <= selection - first) -> after += rows[++last]
            fitsBefore -> before += rows[--first]
            // At the very edge, keep one alternative visible if possible.
            first == last && next != null && next <= free -> after += rows[++last]
            first == last && prev != null && prev <= free -> before += rows[--first]
            else -> break
        }
    }
    val height = before + selectedHeight + after
    val center = padding + before + selectedHeight / 2
    return ComboViewport(
        height = (height + padding * 2).coerceAtMost(limit),
        center = center.coerceAtMost(limit),
        scroll = rows.take(first).sum(),
    )
}

/** A printable key starts a prefix search. Repeated letters cycle matching
 * options. A miss leaves the current selection untouched. */
internal class ComboPrefix {
    private var query = ""
    private var previousTime = 0L

    fun find(labels: List<String>, from: Int, char: Char, time: Long): Int? {
        if (labels.isEmpty() || !char.isLetterOrDigit()) return null
        val previous = if (time - previousTime in 0L..1000L) query else ""
        previousTime = time
        val key = char.toString()
        fun match(prefix: String, first: Int): Int? = labels.indices.asSequence()
            .map { (first + it) % labels.size }
            .firstOrNull { labels[it].startsWith(prefix, ignoreCase = true) }
        if (previous.isNotEmpty()) {
            val combined = previous + key
            match(combined, from)?.let { query = combined; return it }
        }
        query = key
        return match(key, from + 1)
    }
}

private fun KeyEvent.matchOption(search: ComboPrefix, labels: List<String>, index: Int): Int? {
    val native = nativeKeyEvent
    if (type != KeyEventType.KeyDown || native.isCtrlPressed || native.isAltPressed || native.isMetaPressed) return null
    return search.find(labels, index, native.unicodeChar.toChar(), native.eventTime)
}

/** The menu is measured once. Only its rounded clip expands, leaving text and the anchor stationary. */
private class SplitClip(val center: Float, val closedHeight: Float, val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val h = minOf(size.height, closedHeight)
        val start = (center - h / 2).coerceIn(0f, size.height - h)
        val top = start * (1f - progress)
        val bottom = size.height - (size.height - start - h) * (1f - progress)
        return Outline.Rounded(
            RoundRect(0f, top, size.width, bottom, CornerRadius(with(density) { 8.dp.toPx() })),
        )
    }
}

@Composable
internal fun SettingsDropdown(
    selected: String,
    selectedKey: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    enabled: Boolean = true,
    previews: Map<String, FontFamily> = emptyMap(),
    label: String? = null,
) {
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current
    val cardWidth = LocalSettingsWidth.current
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current.copy(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    val styles = remember(base, options, previews) {
        options.map { (key, _) -> base.copy(fontFamily = previews[key] ?: base.fontFamily) }
    }
    // Keep the trigger's text measurements for the popup. Opening the list should only
    // lay out labels that wrap, including when the device uses a larger text scale.
    val sizes = remember(options, styles, measurer) {
        options.indices.map { i ->
            measurer.measure(options[i].second, styles[i], softWrap = false, maxLines = 1).size
        }
    }
    val widest = sizes.maxOfOrNull { it.width } ?: 0
    val desiredWidth = maxOf(200.dp, (with(density) { widest.toDp() } + 50.dp).coerceAtMost(cardWidth - 200.dp))
    var anchor by remember { mutableStateOf(IntSize.Zero) }
    val inputState = LocalFluentInput.current
    val focusManager = LocalFocusManager.current
    val search = remember(options) { ComboPrefix() }
    val labels = remember(options) { options.map { it.second } }
    val selectedIndex = options.indexOfFirst { it.first == selectedKey }.coerceAtLeast(0)
    val canOpen = enabled && options.isNotEmpty()
    var touch by remember { mutableStateOf(false) }
    var cursor by remember { mutableStateOf<Int?>(null) }
    var tab by remember { mutableStateOf<FocusDirection?>(null) }
    val heights = remember(anchor.width, sizes, options, styles, density, measurer, touch) {
        with(density) {
            val textWidth = anchor.width - 2 * (5.dp.roundToPx() + 11.dp.roundToPx())
            sizes.mapIndexed { i, size ->
                val height = if (textWidth <= 0 || size.width <= textWidth) size.height else {
                    measurer.measure(
                        options[i].second, styles[i], constraints = Constraints(maxWidth = textWidth),
                    ).size.height
                }
                val padding = if (touch) 24.dp else 12.dp
                maxOf(32.dp.roundToPx(), height + padding.roundToPx()) + 2 * 2.dp.roundToPx()
            }
        }
    }
    var open by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    val motion = rememberPopupMotion(open, PopupMotionKind.ComboBox, waitForLayout = true) {
        // Applying a font, theme or wider label earlier can move the popup while it is closing.
        val next = pending
        pending = null
        if (next != null && next != selectedKey && canOpen) onSelect(next)
        tab?.let { focusManager.moveFocus(it) }
        tab = null
        cursor = null
    }
    val input = remember { MutableInteractionSource() }
    val hovered by input.collectIsHoveredAsState()
    val pressed by input.collectIsPressedAsState()
    val fill by animateColorAsState(
        colors.buttonFill(canOpen, pressed, hovered),
        tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "comboFill",
    )
    LaunchedEffect(canOpen) { if (!canOpen) { pending = null; open = false } }
    fun expand(keyboard: Boolean) {
        if (canOpen && !motion.mounted && !open) {
            touch = !keyboard && !hovered
            cursor = if (keyboard) selectedIndex else null
            open = true
        }
    }
    fun commit(index: Int) {
        if (!open || !canOpen) return
        pending = options.getOrNull(index)?.first
        open = false
    }
    fun faceKey(event: KeyEvent): Boolean {
        val key = event.nativeKeyEvent
        if (!canOpen || open || key.isCtrlPressed || key.isMetaPressed) return false
        val next = when (key.keyCode) {
            AndroidKey.KEYCODE_F4, AndroidKey.KEYCODE_DPAD_CENTER, AndroidKey.KEYCODE_ENTER,
            AndroidKey.KEYCODE_NUMPAD_ENTER, AndroidKey.KEYCODE_SPACE -> {
                if (event.type == KeyEventType.KeyUp) expand(true)
                return true
            }
            AndroidKey.KEYCODE_DPAD_DOWN, AndroidKey.KEYCODE_DPAD_UP -> {
                if (key.isAltPressed) {
                    if (event.type == KeyEventType.KeyUp) expand(true)
                    return true
                }
                selectedIndex + if (key.keyCode == AndroidKey.KEYCODE_DPAD_DOWN) 1 else -1
            }
            AndroidKey.KEYCODE_MOVE_HOME -> 0
            AndroidKey.KEYCODE_MOVE_END -> options.lastIndex
            else -> event.matchOption(search, labels, selectedIndex)?.also { inputState.keyboard() } ?: return false
        }
        if (event.type == KeyEventType.KeyDown && next in options.indices && next != selectedIndex) {
            onSelect(options[next].first)
        }
        return true
    }
    val window = LocalComboWindow.current
    var fieldCenter by remember(window) { mutableIntStateOf(0) }
    val placement = if (window == null) Modifier else Modifier.onGloballyPositioned {
        fieldCenter = it.positionInWindow().y.roundToInt() + it.size.height / 2
    }
    Box(placement) {
        Row(
            modifier = Modifier
                .then(if (settingsWrap(cardWidth)) Modifier.fillMaxWidth() else Modifier.width(desiredWidth))
                .heightIn(min = 32.dp)
                .onSizeChanged { anchor = it }
                .clip(ControlShape)
                .background(fill)
                .fluentButtonStroke(pressed, canOpen)
                .fluentFocusRing(input, enabled = canOpen)
                .onPreviewKeyEvent(::faceKey)
                .semantics {
                    val status = if (open) "已展开" else "已折叠"
                    if (label != null) contentDescription = label
                    stateDescription = if (label == null) status else "$selected，$status"
                    if (open) collapse { open = false; true }
                    else if (canOpen && !motion.mounted) expandSelection { expand(false); true }
                }
                .clickable(input, indication = null, enabled = canOpen, role = Role.DropdownList) {
                    expand(inputState.keyboardActive)
                }
                .padding(start = 12.dp, end = 14.dp, top = 5.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                selected, modifier = Modifier.weight(1f),
                maxLines = if (settingsWrap(cardWidth)) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                style = base.copy(fontFamily = previews[selectedKey] ?: base.fontFamily),
                color = if (canOpen) colors.textPrimary else colors.textDisabled,
            )
            Spacer(Modifier.width(12.dp))
            val ink = if (canOpen) colors.textSecondary else colors.textDisabled
            FluentChevron(expanded = false, tint = ink, pressed = pressed, modifier = Modifier.offset(y = 1.dp))
        }
        if ((open || motion.mounted) && anchor.width > 0 && options.isNotEmpty()) {
            val rowPadding = with(density) { 4.dp.roundToPx() }
            val safe = WindowInsets.safeDrawing
            val parent = LocalView.current.rootView
            val edge = with(density) { 8.dp.roundToPx() }
            val height = window?.safeBounds?.height ?: with(density) {
                minOf(LocalConfiguration.current.screenHeightDp.dp.roundToPx(),
                    parent.height - safe.getTop(this) - safe.getBottom(this))
            }
            val windowLimit = (height - 2 * edge).coerceAtLeast(anchor.height)
            val selectedY = window?.let { fieldCenter + it.originOf(parent).y - it.safeBounds.top - edge }
            val popupFocus = remember { FocusRequester() }
            val rowFocus = remember(options) { List(options.size) { FocusRequester() } }
            // Navigation previews a candidate without applying the preference.
            // Enter commits on key-up, Escape and Back leave the old value intact.
            fun menuKey(event: KeyEvent): Boolean {
                if (!open) return true
                val key = event.nativeKeyEvent
                val index = cursor ?: selectedIndex
                val next = when (key.keyCode) {
                    AndroidKey.KEYCODE_DPAD_CENTER, AndroidKey.KEYCODE_ENTER,
                    AndroidKey.KEYCODE_NUMPAD_ENTER, AndroidKey.KEYCODE_SPACE -> {
                        if (event.type == KeyEventType.KeyUp) commit(index)
                        return true
                    }
                    AndroidKey.KEYCODE_F4, AndroidKey.KEYCODE_ESCAPE, AndroidKey.KEYCODE_TAB -> {
                        if (event.type == KeyEventType.KeyUp) {
                            if (key.keyCode == AndroidKey.KEYCODE_TAB) {
                                tab = if (key.isShiftPressed) FocusDirection.Previous else FocusDirection.Next
                            }
                            open = false
                        }
                        return true
                    }
                    AndroidKey.KEYCODE_DPAD_UP, AndroidKey.KEYCODE_DPAD_DOWN -> {
                        if (key.isAltPressed) {
                            if (event.type == KeyEventType.KeyUp) open = false
                            return true
                        }
                        index + if (key.keyCode == AndroidKey.KEYCODE_DPAD_DOWN) 1 else -1
                    }
                    AndroidKey.KEYCODE_MOVE_HOME -> 0
                    AndroidKey.KEYCODE_MOVE_END -> options.lastIndex
                    else -> event.matchOption(search, labels, index)?.also { inputState.keyboard() } ?: return false
                }
                if (event.type == KeyEventType.KeyDown) cursor = next.coerceIn(options.indices)
                return true
            }
            val (viewport, center, initial) = remember(heights, selectedIndex, windowLimit, rowPadding, selectedY) {
                comboViewport(heights, selectedIndex, windowLimit, rowPadding, selectedY)
            }
            val provider = remember(center, edge, window, parent) {
                ComboPosition(center, edge, window?.safeBounds) {
                    window?.originOf(parent) ?: IntOffset.Zero
                }
            }
            val scroll = key(heights, viewport, selectedIndex) { rememberScrollState(initial) }
            Popup(
                popupPositionProvider = provider,
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                // Match the text metrics used to size each row before opening.
                CompositionLocalProvider(LocalDensity provides density) {
                    LaunchedEffect(cursor, open) {
                        if (open) (cursor?.let { rowFocus.getOrNull(it) } ?: popupFocus).requestFocus()
                    }
                    // The revealed surface stays opaque: fading its background as well as its text
                    // would double-print the selected label over the closed control beneath it.
                    Box(
                        Modifier.width(with(density) { anchor.width.toDp() })
                            .height(with(density) { viewport.toDp() })
                            .onGloballyPositioned { motion.positioned = true }
                            .observeFluentInput()
                            .onPreviewKeyEvent(::menuKey)
                            .focusRequester(popupFocus).focusable()
                            .graphicsLayer {
                                alpha = if (motion.opacity > 0f) 1f else 0f
                                shape = SplitClip(center.toFloat(), anchor.height.toFloat(), motion.reveal)
                                clip = true
                                shadowElevation = if (colors.highContrast) 0f else 10.dp.toPx() * motion.opacity
                            }
                            .background(colors.flyout)
                            .border(1.dp, colors.stroke, CardShape)
                            .drawWithContent {
                                drawContent()
                                val range = scroll.maxValue
                                if (range in 1 until Int.MAX_VALUE) {
                                    val space = (size.height - 12.dp.toPx()).coerceAtLeast(0f)
                                    val thumb = (space * size.height / (size.height + range))
                                        .coerceAtLeast(16.dp.toPx()).coerceAtMost(space)
                                    val y = 6.dp.toPx() + (space - thumb) * scroll.value / range
                                    val x = if (layoutDirection == LayoutDirection.Ltr) size.width - 4.dp.toPx() else 2.dp.toPx()
                                    drawRoundRect(
                                        colors.textSecondary.copy(alpha = (if (colors.highContrast) 1f else .45f) * motion.opacity),
                                        Offset(x, y), Size(2.dp.toPx(), thumb), CornerRadius(1.dp.toPx()),
                                    )
                                }
                            },
                    ) {
                        Column(
                            Modifier.fillMaxWidth().selectableGroup()
                                .graphicsLayer { alpha = motion.opacity }
                                .verticalScroll(scroll)
                                .padding(vertical = 4.dp),
                        ) {
                            options.forEachIndexed { i, (key, label) ->
                                ComboOptionRow(
                                    label, styles[i], with(density) { heights[i].toDp() },
                                    selected = key == (pending ?: selectedKey),
                                    requester = rowFocus[i], keyboardCandidate = cursor == i && open && inputState.keyboardActive,
                                ) { commit(i) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComboOptionRow(
    label: String,
    style: TextStyle,
    height: Dp,
    selected: Boolean,
    requester: FocusRequester,
    keyboardCandidate: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    val hover by interaction.collectIsHoveredAsState()
    val press by interaction.collectIsPressedAsState()
    val focus by interaction.collectIsFocusedAsState()
    val keyboardFocus = focus && LocalFluentInput.current.keyboardActive
    // ComboBoxItem's LayoutRoot has 5/2 dp margins and a 3 dp radius. Its pill overlays the
    // leading edge, so every text baseline and left inset matches even when the selection changes.
    val secondary = if (colors.isDark) Color(0x0FFFFFFF) else Color(0x09000000)
    val tertiary = if (colors.isDark) Color(0x0AFFFFFF) else Color(0x06000000)
    val itemShape = RoundedCornerShape(3.dp)
    // WinUI contrast resources use Highlight and HighlightText as a pair.
    val highlight = colors.highContrast && (selected || hover || press)
    val fill = when {
        highlight -> colors.buttonFill(true, press, hover, primary = true)
        colors.highContrast && (keyboardFocus || keyboardCandidate) -> colors.controlFillSecondary
        selected && press -> secondary
        press || (selected && hover) -> tertiary
        selected || hover || keyboardFocus || keyboardCandidate -> secondary
        else -> Color.Transparent
    }
    val scale by animateFloatAsState(
        if (selected && !press) 1f else COMBO_PILL_MIN_SCALE,
        tween(COMBO_PILL_MS, easing = COMBO_EASING), label = "comboIndicator",
    )
    Box(
        Modifier.fillMaxWidth().height(height)
            .focusRequester(requester)
            .focusProperties { canFocus = true }
            .selectable(selected, interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 2.dp)
            .clip(itemShape).background(fill)
            .then(
                if (keyboardCandidate) Modifier.fluentFocusOutline(itemShape, colors.isDark)
                else Modifier.fluentFocusRing(interaction, shape = itemShape),
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (selected) {
            Box(
                Modifier.offset(x = if (highlight) 4.dp else 1.dp).size(3.dp, 16.dp)
                    .graphicsLayer { scaleY = scale }
                    .background(if (highlight) colors.onAccent else colors.accent, RoundedCornerShape(1.5.dp)),
            )
        }
        Text(
            label, style = style, color = if (highlight) colors.onAccent else colors.textPrimary,
            modifier = Modifier.padding(horizontal = 11.dp).offset(y = (-1).dp),
        )
    }
}
