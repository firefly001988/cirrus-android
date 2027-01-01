package dev.cirrus.port.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.player.PlaybackAudio
import dev.cirrus.port.player.TonePanel
import dev.cirrus.port.player.bandLevel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

internal fun volumeGlyph(value: Int): String = when {
    value <= 0 -> Glyphs.SpeakerMute
    value < 34 -> Glyphs.Speaker0
    value < 67 -> Glyphs.Speaker1
    else -> Glyphs.Speaker2
}

/** Anchor the mute button over the invoking speaker, clamping at all window edges. */
internal class AudioPanelPosition(
    private val edge: Int,
    private val inset: IntOffset,
    private val top: Int,
    private val bottom: Int,
    private val left: Int = 0,
    private val right: Int = 0,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize,
    ): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.center.x - popupContentSize.width + inset.x
        } else anchorBounds.center.x - inset.x
        val y = anchorBounds.center.y - popupContentSize.height + inset.y
        return IntOffset(
            x.coerceIn(left + edge, (windowSize.width - right - edge - popupContentSize.width).coerceAtLeast(left + edge)),
            y.coerceIn(top + edge, (windowSize.height - bottom - edge - popupContentSize.height).coerceAtLeast(top + edge)),
        )
    }
}

@Composable
internal fun AudioPanelButton(
    vm: CirrusViewModel,
    inPlayer: Boolean,
    color: Color,
    size: Dp,
) {
    val audio = vm.audio
    var open by remember { mutableStateOf(false) }
    val motion = rememberPopupMotion(open, waitForLayout = true)
    val compact = LocalCompactLayout.current
    val dark = inPlayer || LocalCirrusColors.current.isDark
    val ambient = if (inPlayer) MenuAmbient(true, vm.playerAmbientColors) else LocalMenuAmbient.current
    val trigger = Modifier.semantics { stateDescription = "应用音量 ${audio.volume}%" }
    Box {
        if (inPlayer) {
            Box(
                trigger.size(size).playerButton("音量", { open = true }, tooltip = "音量和音频设置"),
                contentAlignment = Alignment.Center,
            ) { CirrusIcon(volumeGlyph(audio.volume), size = 20.dp, tint = color) }
        } else {
            FluentIconButton(
                volumeGlyph(audio.volume), { open = true }, modifier = trigger,
                buttonSize = size, glyphSize = 17.dp, tint = color, description = "音量", tooltip = "音量和音频设置",
            )
        }
        if (!open && !motion.mounted) return@Box
        DisposableEffect(audio) {
            audio.showPanel()
            onDispose { audio.hidePanel() }
        }
        val insets = WindowInsets.safeDrawing
        val density = LocalDensity.current
        val top = insets.getTop(density)
        val bottom = insets.getBottom(density)
        val edge = with(density) { 8.dp.roundToPx() }
        val inset = with(density) { IntOffset((12.dp + size / 2).roundToPx(), (10.dp + size / 2).roundToPx()) }
        val direction = LocalLayoutDirection.current
        val left = insets.getLeft(density, direction)
        val right = insets.getRight(density, direction)
        val position = remember(edge, inset, top, bottom, left, right) {
            AudioPanelPosition(edge, inset, top, bottom, left, right)
        }
        val config = LocalConfiguration.current
        val root = LocalView.current.rootView
        // The configuration can already exclude system bars. Apply insets
        // exactly once using the edge-to-edge window when it has been laid out.
        val safeWidth = with(density) {
            if (root.width > 0) (root.width - left - right).toDp() else config.screenWidthDp.dp
        }
        val safeHeight = with(density) {
            if (root.height > 0) (root.height - top - bottom).toDp() else config.screenHeightDp.dp
        }
        val width = (safeWidth - 16.dp).coerceIn(128.dp, 396.dp)
        val height = (safeHeight - 16.dp).coerceAtLeast(96.dp)
        val short = height < 350.dp
        val gap = if (short) 6.dp else 12.dp
        // Both selectors must use the safe area of the window that owns this
        // panel, not the height or origin of the floating speaker controls.
        val safeBounds = IntRect(left, top, root.width - right, root.height - bottom)
        val comboWindow = remember(root, safeBounds) { ComboWindow(root, safeBounds) }
        Popup(
            popupPositionProvider = position, onDismissRequest = { open = false },
            properties = PopupProperties(focusable = true),
        ) {
            CirrusTheme(dark, vm.displayFont) {
                CompositionLocalProvider(
                    LocalDensity provides density,
                    LocalMenuAmbient provides ambient,
                    LocalComboWindow provides comboWindow,
                    LocalCompactLayout provides compact,
                ) {
                    val scale = remember { Animatable(.14f) }
                    val opacity = remember { Animatable(0f) }
                    val upper = remember { Animatable(0f) }
                    val lift = remember { Animatable(0f) }
                    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                    val effects = LocalAdvancedEffects.current
                    LaunchedEffect(motion.positioned) {
                        if (!motion.positioned) return@LaunchedEffect
                        if (effects) coroutineScope {
                            // AudioControlPanel.xaml.cs uses a 46 ms period and 0.84 damping.
                            launch { scale.animateTo(1f, spring(.84f, 18_657f)) }
                            launch { opacity.animateTo(1f, tween(140, easing = FLYOUT_EASING)) }
                            launch { upper.animateTo(1f, tween(190, 50, FLYOUT_EASING)) }
                            launch { lift.animateTo(1f, tween(220, 35, FLYOUT_EASING)) }
                        } else {
                            scale.snapTo(1f)
                            opacity.snapTo(1f)
                            upper.snapTo(1f)
                            lift.snapTo(1f)
                        }
                    }
                    val closing = if (open) Modifier else Modifier
                        .clearAndSetSemantics { }
                        .onPreviewKeyEvent { true }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    MenuSurface(
                        Modifier.width(width).heightIn(max = height).observeFluentInput().then(closing)
                            .onGloballyPositioned { motion.positioned = true }
                            .graphicsLayer {
                                val anchorX = inset.x / this.size.width.coerceAtLeast(1f)
                                transformOrigin = TransformOrigin(
                                    (if (rtl) anchorX else 1f - anchorX).coerceIn(0f, 1f),
                                    (1f - inset.y / this.size.height.coerceAtLeast(1f)).coerceIn(0f, 1f),
                                )
                                scaleX = scale.value
                                scaleY = scale.value
                                alpha = minOf(opacity.value, motion.opacity)
                            }
                            .shadow(16.dp, CardShape)
                            .semantics { paneTitle = "音频控制" }
                            .onKeyEvent {
                                if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) {
                                    open = false
                                    true
                                } else false
                            },
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            Column(
                                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                                    .graphicsLayer {
                                        alpha = upper.value
                                        translationY = (1f - lift.value) * 12.dp.toPx()
                                    },
                                verticalArrangement = Arrangement.spacedBy(gap),
                            ) {
                                ToneControls(audio, if (short) (height - 200.dp).coerceIn(64.dp, 100.dp) else 110.dp)
                                ThinDivider()
                                val outputs = audio.devices.map { it.id.toString() to it.name }
                                AudioChoice("首选输出设备", SettingsIcons.SpeakerBox, audio.outputId.toString(), outputs) { id ->
                                    if (!audio.chooseOutput(id.toInt())) vm.showToast("此输出设备已不可用")
                                }
                            }
                            ThinDivider()
                            VolumeRow(audio, size)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioChoice(
    title: String, icon: ImageVector, selected: String, options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
) {
    val c = LocalCirrusColors.current
    val text = options.firstOrNull { it.first == selected }?.second ?: options.first().second
    val label: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = c.textPrimary)
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.textPrimary)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wrap = maxWidth < 333.dp || LocalDensity.current.fontScale > 1.25f
        val selector: @Composable () -> Unit = {
            Box(Modifier.widthIn(max = if (wrap) maxWidth else 200.dp)) {
                SettingsDropdown(text, selected, options, onSelect, enabled = options.size > 1, label = title)
            }
        }
        if (wrap) Column(verticalArrangement = Arrangement.spacedBy(5.dp)) { label(); selector() }
        else Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.weight(1f).padding(end = 8.dp)) { label() }
            selector()
        }
    }
}

@Composable
private fun ToneControls(audio: PlaybackAudio, railHeight: Dp) {
    val tones = audio.tones
    if (tones == null) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(SettingsIcons.DeviceEq, null, Modifier.size(18.dp), LocalCirrusColors.current.textPrimary)
            Text("均衡器", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = LocalCirrusColors.current.textPrimary)
            Text(
                if (audio.loading) "正在读取…" else "当前音频会话不可用",
                Modifier.weight(1f), fontSize = 12.sp, color = LocalCirrusColors.current.textSecondary,
                textAlign = TextAlign.End,
            )
        }
        return
    }
    val options = buildList {
        add("${TonePanel.OFF}" to "关闭")
        add("${TonePanel.CUSTOM}" to "自定义")
        tones.presets.forEachIndexed { i, name -> add(i.toString() to name) }
    }
    AudioChoice("均衡器", SettingsIcons.DeviceEq, tones.selection.toString(), options) { audio.selectPreset(it.toInt()) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val band = (maxWidth / tones.gains.size).coerceAtLeast(42.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            tones.gains.forEachIndexed { index, value ->
                EqualizerBand(
                    tones.frequenciesHz[index], value, tones.minimum, tones.maximum, band, railHeight,
                    preview = { audio.previewBand(index, it) },
                    commit = { audio.changeBand(index, it) },
                )
            }
        }
    }
}

internal fun frequencyLabel(hz: Int): String = when {
    hz < 1000 -> hz.toString()
    hz % 1000 == 0 -> "${hz / 1000}k"
    else -> String.format(Locale.ROOT, "%.1fk", hz / 1000f)
}

internal fun gainLabel(mb: Int): String {
    if (mb == 0) return "0"
    return if (mb % 100 == 0) String.format(Locale.ROOT, "%+d", mb / 100)
    else String.format(Locale.ROOT, "%+.1f", mb / 100f)
}

@Composable
private fun EqualizerBand(
    hz: Int, level: Int, minimum: Int, maximum: Int, width: Dp, height: Dp,
    preview: (Int?) -> Unit, commit: (Float) -> Unit,
) {
    val c = LocalCirrusColors.current
    var editing by remember(hz) { mutableStateOf<Int?>(null) }
    val shown = editing ?: level
    val input = remember { MutableInteractionSource() }
    val hovered by input.collectIsHoveredAsState()
    val thumb by androidx.compose.animation.core.animateFloatAsState(
        if (editing != null) 5f else if (hovered) 7f else 6f, tween(CONTROL_STATE_MS), label = "bandThumb",
    )
    val change by rememberUpdatedState(commit)
    val audition by rememberUpdatedState(preview)
    Column(
        Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(gainLabel(shown), fontSize = 11.sp, lineHeight = 16.sp, color = c.textSecondary)
        Canvas(
            Modifier.fillMaxWidth().height(height)
                .fluentRangeInput(
                    "$hz 赫兹", "${gainLabel(shown)} 分贝", shown.toFloat(),
                    minimum.toFloat()..maximum.toFloat(), 50f, 200f,
                    enabled = true, dark = c.isDark, interaction = input,
                ) { change(bandLevel(it, minimum, maximum).toFloat()) }
                .pointerInput(hz, minimum, maximum) {
                    detectTapGestures { point ->
                        val t = 1f - ((point.y - 10.dp.toPx()) / (size.height - 20.dp.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        change(bandLevel(minimum + t * (maximum - minimum), minimum, maximum).toFloat())
                    }
                }
                .pointerInput(hz, minimum, maximum) {
                    detectVerticalDragGestures(
                        onDragCancel = { audition(null); editing = null },
                        onDragEnd = { editing?.let { change(it.toFloat()) }; editing = null },
                    ) { pointer, _ ->
                        pointer.consume()
                        val t = 1f - ((pointer.position.y - 10.dp.toPx()) / (size.height - 20.dp.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val next = bandLevel(minimum + t * (maximum - minimum), minimum, maximum)
                        if (editing != next) {
                            editing = next
                            audition(next)
                        }
                    }
                },
        ) {
            val run = size.height - 20.dp.toPx()
            val t = (shown - minimum).toFloat() / (maximum - minimum)
            val x = size.width / 2
            val y = 10.dp.toPx() + (1f - t) * run
            val r = 2.dp.toPx()
            drawRoundRect(c.textTertiary, Offset(x - r, 10.dp.toPx()), Size(r * 2f, run), CornerRadius(r))
            drawRoundRect(c.accent, Offset(x - r, y), Size(r * 2f, run * t), CornerRadius(r))
            if (0 in minimum..maximum) {
                val zero = 10.dp.toPx() + maximum.toFloat() / (maximum - minimum) * run
                drawLine(c.strokeStrong, Offset(0f, zero), Offset(size.width, zero), 1.dp.toPx())
            }
            drawCircle(c.stroke, 10.dp.toPx(), Offset(x, y))
            drawCircle(if (c.isDark) Color(0xFF454545) else Color.White, 9.dp.toPx(), Offset(x, y))
            drawCircle(c.accent, thumb.dp.toPx(), Offset(x, y))
        }
        Text(frequencyLabel(hz), fontSize = 11.sp, lineHeight = 16.sp, color = c.textSecondary)
    }
}

@Composable
private fun VolumeRow(audio: PlaybackAudio, buttonSize: Dp) {
    val input = remember { MutableInteractionSource() }
    val requester = remember { FocusRequester() }
    val keyboard = LocalFluentInput.current.keyboardActive
    val hover by input.collectIsHoveredAsState()
    val focused by input.collectIsFocusedAsState()
    var dragging by remember { mutableStateOf(false) }
    val c = LocalCirrusColors.current
    val value = audio.volume
    val ink by androidx.compose.animation.core.animateFloatAsState(
        if (c.highContrast || hover || (keyboard && focused) || dragging) 1f else .76f,
        tween(CONTROL_STATE_MS), label = "volumeInk",
    )
    LaunchedEffect(Unit) { if (keyboard) requester.requestFocus() }
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("$value%", Modifier.widthIn(min = 36.dp), color = c.textSecondary, fontSize = 12.sp, textAlign = TextAlign.End)
        Canvas(
            Modifier.weight(1f).height(36.dp).focusRequester(requester)
                .fluentRangeInput("应用音量", "$value%", value.toFloat(), 0f..100f, 1f, 10f, true, c.isDark, input) {
                    audio.changeVolume(it.roundToInt())
                }
                .pointerInput(audio) {
                    detectTapGestures { audio.changeVolume((it.x / size.width * 100f).roundToInt()) }
                }
                .pointerInput(audio) {
                    var original = audio.volume
                    detectHorizontalDragGestures(
                        onDragStart = { original = audio.volume; dragging = true },
                        onDragCancel = { audio.changeVolume(original, save = false); dragging = false },
                        onDragEnd = { audio.changeVolume(audio.volume); dragging = false },
                    ) { pointer, _ ->
                        pointer.consume()
                        audio.changeVolume((pointer.position.x / size.width * 100f).roundToInt(), save = false)
                    }
                },
        ) {
            // The volume GlidySlider has a fixed 14 dp diameter, independent
            // of the wider invisible gesture target around it.
            val h = 14.dp.toPx()
            val top = Offset(0f, (size.height - h) / 2)
            drawPlaybackRail(c.strokeStrong, c.accent.copy(alpha = ink), top, Size(size.width, h), value / 100f)
        }
        FluentIconButton(
            volumeGlyph(value), audio::toggleMute, buttonSize = buttonSize, glyphSize = 18.dp,
            description = if (value > 0) "静音" else "取消静音",
        )
    }
}
