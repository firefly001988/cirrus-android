package dev.cirrus.port.ui

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.DEFAULT_PLAYBACK_FRAME_RATE
import dev.cirrus.port.R
import dev.cirrus.port.ThemeMode
import dev.cirrus.port.playbackFrameRates
import dev.cirrus.port.data.LyricStyle
import dev.cirrus.port.qualityOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ported section-for-section from `Views/SettingsView.xaml`:
 * 外观 / 交互 / 播放 / 网络 / 关于, single-column MaxWidth=1000, 32 dp section spacing,
 * 16 sp Medium section headers and CommunityToolkit SettingsCard / SettingsExpander metrics:
 * - SettingsCard: MinHeight 68, Padding 16, CornerRadius 4, HeaderIcon 20 (Margin 2,0,20,0);
 * - SettingsExpander: header Padding "16,16,4,16" + 32 dp chevron with an 8 dp end margin; items MinHeight 52,
 *   Padding "58,8,44,8", 1 dp top divider, content aligned with the header title.
 */
private val SettingsCardShape = ControlShape
private val SettingsCardMinHeight = 68.dp
private val SettingsCardPadding = 16.dp
private val ExpanderItemMinHeight = 52.dp
// Windows Community Toolkit SettingsCard.xaml: Right, RightWrapped and RightWrappedNoIcon.
internal fun settingsWrap(width: Dp): Boolean = width < 476.dp
internal fun settingsShowIcon(width: Dp): Boolean = width >= 286.dp
internal val LocalSettingsWidth = staticCompositionLocalOf { 1000.dp }
private val ExpanderItemStart: Dp
    @Composable get() = if (settingsShowIcon(LocalSettingsWidth.current)) 58.dp else 16.dp
private val ExpanderItemEnd: Dp
    @Composable get() = if (settingsWrap(LocalSettingsWidth.current)) 16.dp else 44.dp
private val ExpanderItemVertical = 8.dp

@Composable
fun SettingsScreen(vm: CirrusViewModel) {
    // Configuration changes restore LazyColumn's position but cannot replay nested-scroll deltas.
    // Read the real first row so a restored font list cannot leave the title over the controls.
    val listState = rememberLazyListState()
    val threshold = with(LocalDensity.current) { PAGE_HEADER_HEIGHT.toPx() }
    val parallax = remember(listState, threshold) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex == 0) -listState.firstVisibleItemScrollOffset.toFloat()
            else -threshold
        }
    }
    var infoDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var shortcutsDialog by remember { mutableStateOf(false) }
    val showInfo: (String, String) -> Unit = { title, message -> infoDialog = title to message }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Let longer text at larger system font scales wrap before the controls
        // compete for space. Keep the nominal WinUI breakpoints at normal size.
        val textScale = with(LocalDensity.current) { (14.sp.toDp().value / 14f).coerceAtLeast(1f) }
        val cardWidth = (minOf(maxWidth, 1032.dp) - 32.dp).coerceAtLeast(0.dp) / textScale
        // SettingsView.xaml: <StackPanel Margin="16 116 16 92" Spacing="32" MaxWidth="1000">,
        // ViewHeader Height=76 Padding=16 (Compact 152 / "24 92 24 16"), Translation.Y clamp -76.
        CompositionLocalProvider(LocalSettingsWidth provides cardWidth) {
            MotionColumn(
                state = listState,
                scrollAnchor = pageScrollAnchor(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxHeight()
                    .widthIn(max = 1032.dp)
                    .fillMaxWidth()
                    .recordBackdrop(LocalPageBackdrop.current),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 116.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                item(key = "appearance") { AppearanceSettingsSection(vm) }
                item(key = "interaction") { InteractionSettingsSection(vm, onEditShortcuts = { shortcutsDialog = true }) }
                item(key = "playback") { PlaybackSettingsSection(vm, showInfo) }
                item(key = "network") { NetworkSettingsSection(vm) }
                item(key = "about") { AboutSettingsSection(vm) }
            }
        }
        PageHeaderBar(
            title = "设置",
            parallaxY = parallax,
            listState = listState,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
    infoDialog?.let { (title, message) ->
        SettingsInfoDialog(title = title, message = message) { infoDialog = null }
    }
    if (shortcutsDialog) {
        KeyboardShortcutsDialog(vm) { shortcutsDialog = false }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    val colors = LocalCirrusColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 16.sp,
            lineHeight = 22.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(4.dp).semantics { heading() },
        )
        content()
    }
}

@Composable
private fun SettingsCard(
    title: String,
    glyph: String? = null,
    icon: (@Composable () -> Unit)? = null,
    iconTint: Color = LocalCirrusColors.current.textSecondary,
    description: String? = null,
    descriptionContent: (@Composable () -> Unit)? = null,
    titleAction: (@Composable () -> Unit)? = null,
    control: (@Composable (title: String) -> Unit)? = null,
) {
    val colors = LocalCirrusColors.current
    val width = LocalSettingsWidth.current
    val wrapped = control != null && settingsWrap(width)
    Row(
        modifier = Modifier.listElementMotion()
            .fillMaxWidth()
            .heightIn(min = SettingsCardMinHeight)
            .clip(SettingsCardShape)
            .background(colors.cardFill)
            .border(1.dp, colors.cardStroke, SettingsCardShape)
            .padding(SettingsCardPadding),
        verticalAlignment = if (wrapped) Alignment.Top else Alignment.CenterVertically,
    ) {
        if (settingsShowIcon(width)) {
            Box(Modifier.padding(start = 2.dp).size(20.dp), contentAlignment = Alignment.Center) {
                if (icon != null) icon() else CirrusIcon(glyph ?: Glyphs.Info, size = 20.dp, tint = iconTint)
            }
            Spacer(Modifier.width(20.dp))
        }
        Column(Modifier.weight(1f).padding(end = if (wrapped || control == null) 0.dp else 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                titleAction?.invoke()
            }
            if (description != null) {
                Text(description, color = colors.textSecondary, fontSize = 12.sp, lineHeight = 16.sp)
            }
            descriptionContent?.invoke()
            if (wrapped) {
                Spacer(Modifier.height(8.dp))
                control?.invoke(title)
            }
        }
        if (!wrapped) control?.invoke(title)
    }
}

/** Standard WinUI Button used in settings cards: MinHeight 32, FontSize 14, Padding 12. */
@Composable
private fun SettingsButton(
    text: String,
    onClick: () -> Unit,
    glyph: String? = null,
    leadingIcon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    FluentButton(
        text = text, onClick = onClick, primary = primary, enabled = enabled,
        leadingGlyph = glyph, leadingIcon = leadingIcon, minHeight = 32.dp, fontSize = 14.sp,
        maxLines = if (settingsWrap(LocalSettingsWidth.current)) 2 else 1,
    )
}

/**
 * CommunityToolkit SettingsExpander: one rounded card whose header toggles the item list.
 * Header = SettingsCard with a 32 dp slot for the ComboBox chevron;
 * items are flat SettingsCards (MinHeight 52, Padding "58,8,44,8", 1 dp top divider).
 */
@Composable
internal fun SettingsExpanderCard(
    title: String,
    glyph: String? = null,
    icon: (@Composable () -> Unit)? = null,
    expanded: Boolean,
    onToggle: () -> Unit,
    showSwitch: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalCirrusColors.current
    val width = LocalSettingsWidth.current
    val wrapControl = showSwitch && width < 336.dp
    val interaction = remember { MutableInteractionSource() }
    val headerAction = if (showSwitch) {
        Modifier.toggleable(expanded, interaction, indication = null, role = Role.Switch) { onToggle() }
    } else {
        Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = onToggle)
            .semantics {
                stateDescription = if (expanded) "已展开" else "已折叠"
                if (expanded) collapse { onToggle(); true } else expand { onToggle(); true }
            }
    }
    val switch: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (expanded) "启用" else "禁用", color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
            WinToggleSwitch(expanded, true, interaction)
        }
    }
    Column(
        modifier = Modifier.listElementMotion()
            .fillMaxWidth()
            .clip(SettingsCardShape)
            .background(colors.cardFill)
            .border(1.dp, colors.cardStroke, SettingsCardShape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = SettingsCardMinHeight)
                .fluentSubtleFill(interaction)
                .fluentFocusRing(interaction)
                .fluentSpaceKey(interaction, onClick = onToggle)
                .then(headerAction)
                .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = if (showSwitch) 16.dp else 8.dp),
            verticalAlignment = if (wrapControl) Alignment.Top else Alignment.CenterVertically,
        ) {
            if (settingsShowIcon(width)) {
                Box(Modifier.padding(start = 2.dp).size(20.dp), contentAlignment = Alignment.Center) {
                    if (icon != null) icon() else CirrusIcon(glyph ?: Glyphs.Info, size = 20.dp, tint = colors.textSecondary)
                }
                Spacer(Modifier.width(20.dp))
            }
            val titleEnd = when {
                !showSwitch -> 4.dp
                wrapControl -> 0.dp
                else -> 24.dp
            }
            Column(Modifier.weight(1f).padding(end = titleEnd)) {
                Text(title, color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
                if (wrapControl) {
                    Spacer(Modifier.height(8.dp))
                    switch()
                }
            }
            if (showSwitch) {
                if (!wrapControl) switch()
            } else {
                val pressed by interaction.collectIsPressedAsState()
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    FluentChevron(expanded, pressed = pressed)
                }
            }
        }
        // SettingsExpander.xaml ExpandDown / CollapseUp translate the entire body
        // from -ContentHeight to 0. Bottom alignment moves the content with the
        // lower clipped edge while the header remains fixed.
        val effects = LocalAdvancedEffects.current
        AnimatedVisibility(
            visible = expanded,
            enter = if (effects) expandVertically(
                animationSpec = tween(333, easing = COMBO_EASING),
                expandFrom = Alignment.Bottom,
            ) else EnterTransition.None,
            exit = if (effects) shrinkVertically(
                animationSpec = tween(167, easing = EXPANDER_COLLAPSE),
                shrinkTowards = Alignment.Bottom,
            ) else ExitTransition.None,
        ) {
            Column { content() }
        }
    }
}

private val EXPANDER_COLLAPSE = CubicBezierEasing(1f, 1f, 0f, 1f)

/** WinUI ToggleSwitch with OnContent=启用 / OffContent=禁用 (or a custom pair of labels). */
@Composable
private fun SettingsToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    onLabel: String = "启用",
    offLabel: String = "禁用",
) {
    val colors = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier.heightIn(min = 36.dp)
            .semantics { contentDescription = label }
            .fluentFocusRing(interaction, enabled = enabled)
            .fluentSpaceKey(interaction, enabled) { onCheckedChange(!checked) }
            .toggleable(checked, interaction, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (checked) onLabel else offLabel,
            color = if (enabled) colors.textPrimary else colors.textDisabled,
            fontSize = 14.sp, lineHeight = 20.sp,
        )
        Spacer(Modifier.width(8.dp))
        WinToggleSwitch(checked, enabled, interaction)
    }
}

/** SettingsCard ContentAlignment=Left containing only a CheckBox (Expander item padding). */
@Composable
private fun SettingsCheckRow(
    text: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ExpanderItemMinHeight)
            .fluentFocusRing(interaction, enabled = enabled)
            .fluentSpaceKey(interaction, enabled) { onCheckedChange(!checked) }
            .toggleable(checked, interaction, indication = null, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(
                start = ExpanderItemStart,
                end = ExpanderItemEnd,
                top = ExpanderItemVertical,
                bottom = ExpanderItemVertical,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FluentCheckMark(checked, enabled, interaction)
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            // Balance compact CJK labels so one glyph is not stranded below a full line.
            style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading),
            color = if (enabled) colors.textPrimary else colors.textDisabled,
            fontSize = 14.sp, lineHeight = 20.sp,
        )
    }
}

@Composable
internal fun SettingsInfoDialog(title: String, message: String, onDismiss: () -> Unit) {
    val c = LocalCirrusColors.current
    val primary = remember { FocusRequester() }
    CirrusContentDialog(
        title = title, width = 420.dp, onDismiss = onDismiss,
        actions = { dialog ->
            LaunchedEffect(Unit) { primary.requestFocus() }
            Spacer(Modifier.weight(1f))
            FluentButton(
                "确定", { dialog.finish(onDismiss) },
                Modifier.weight(1f).focusRequester(primary).focusProperties { canFocus = true },
                primary = true, compact = true, minHeight = 32.dp, fontSize = 14.sp,
            )
        },
    ) {
        DialogTitle(title)
        Spacer(Modifier.height(12.dp))
        Text(message, color = c.textPrimary, style = dialogBodyStyle)
    }
}

// ---------------------------------------------------------------------------
// Preference helpers (shared with other screens through cirrus_session prefs)
// ---------------------------------------------------------------------------

@Composable
private fun rememberBoolPref(vm: CirrusViewModel, key: String, default: Boolean): Pair<Boolean, (Boolean) -> Unit> {
    var value by remember { mutableStateOf(vm.prefs.getBoolean(key, default)) }
    return value to { next: Boolean ->
        value = next
        vm.prefs.edit().putBoolean(key, next).apply()
    }
}

@Composable
private fun rememberStringPref(vm: CirrusViewModel, key: String, default: String): Pair<String, (String) -> Unit> {
    var value by remember { mutableStateOf(vm.prefs.getString(key, default) ?: default) }
    return value to { next: String ->
        value = next
        vm.prefs.edit().putString(key, next).apply()
    }
}

// ---------------------------------------------------------------------------
// 外观
// ---------------------------------------------------------------------------

@Composable
private fun AppearanceIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = LocalCirrusColors.current.textSecondary, modifier = Modifier.size(20.dp))
}

@Composable
private fun AppearanceIcon(@DrawableRes icon: Int) {
    Icon(painterResource(icon), contentDescription = null, tint = LocalCirrusColors.current.textSecondary, modifier = Modifier.size(20.dp))
}

@Composable
private fun AppearanceSettingsSection(vm: CirrusViewModel) {
    val (language, setLanguage) = rememberStringPref(vm, "display_language", "匹配系统设置（默认）")
    val displayFont = vm.displayFont
    val batterySaver = vm.batterySaver
    var perfExpanded by rememberSaveable { mutableStateOf(true) }

    SettingsSection("外观") {
        SettingsCard(
            title = "主题",
            icon = { AppearanceIcon(R.drawable.ic_fluent_color_20_regular) },
            control = { label ->
                SettingsDropdown(
                    label = label,
                    selected = when (vm.themeMode) {
                        ThemeMode.System -> "使用系统设置（默认）"
                        ThemeMode.Light -> "浅色模式"
                        ThemeMode.Dark -> "深色模式"
                    },
                    selectedKey = vm.themeMode.name,
                    options = listOf(
                        ThemeMode.System.name to "使用系统设置（默认）",
                        ThemeMode.Light.name to "浅色模式",
                        ThemeMode.Dark.name to "深色模式",
                    ),
                    onSelect = { vm.updateThemeMode(ThemeMode.valueOf(it)) },
                )
            },
        )
        SettingsCard(
            title = "语言",
            icon = { AppearanceIcon(R.drawable.ic_fluent_translate_20_regular) },
            control = { label ->
                SettingsDropdown(
                    label = label,
                    selected = language,
                    selectedKey = language,
                    options = listOf(
                        "匹配系统设置（默认）" to "匹配系统设置（默认）",
                        "简体中文" to "简体中文",
                        "繁體中文" to "繁體中文",
                        "English (United States)" to "English (United States)",
                    ),
                    onSelect = {
                        setLanguage(it)
                        vm.showToast("已保存语言偏好")
                    },
                )
            },
        )
        SettingsCard(
            title = "显示字体",
            icon = { AppearanceIcon(R.drawable.ic_fluent_text_font_20_regular) },
            control = { label ->
                SettingsDropdown(
                    label = label,
                    selected = displayFont,
                    selectedKey = displayFont,
                    options = displayFontFamilies.keys.map { it to it },
                    previews = displayFontFamilies,
                    onSelect = vm::updateDisplayFont,
                )
            },
        )
        SettingsExpanderCard(
            title = "性能与体验",
            glyph = Glyphs.Performance,
            expanded = perfExpanded,
            onToggle = { perfExpanded = !perfExpanded },
        ) {
            ThinDivider()
            SettingsCheckRow(
                text = "启用节电模式",
                checked = batterySaver,
                onCheckedChange = vm::updateBatterySaver,
            )
            ThinDivider()
            SettingsCheckRow(
                text = "在受支持的歌曲中启用逐字歌词",
                checked = vm.wordHighlighting,
                enabled = !batterySaver,
                onCheckedChange = vm::updateWordHighlighting,
            )
            ThinDivider()
            SettingsCheckRow(
                text = "在播放控制页中启用动态背景效果",
                checked = vm.dynamicBackground,
                enabled = !batterySaver,
                onCheckedChange = vm::updateDynamicBackground,
            )
            ThinDivider()
            PlaybackRateRow(vm, enabled = !batterySaver)
        }
    }
}

@Composable
private fun PlaybackRateRow(vm: CirrusViewModel, enabled: Boolean) {
    val options = remember {
        playbackFrameRates.map { fps ->
            fps.toString() to when (fps) {
                0 -> "跟随屏幕"
                DEFAULT_PLAYBACK_FRAME_RATE -> "$fps 帧/秒（默认）"
                else -> "$fps 帧/秒"
            }
        }
    }
    val selected = vm.playbackFrameRate.toString()
    val label = "播放页动画帧率上限"
    val wrap = settingsWrap(LocalSettingsWidth.current)
    val body = Modifier.fillMaxWidth().heightIn(min = ExpanderItemMinHeight)
        .padding(
            start = ExpanderItemStart, end = ExpanderItemEnd,
            top = ExpanderItemVertical, bottom = ExpanderItemVertical,
        )
    val color = LocalCirrusColors.current
    val title: @Composable (Modifier) -> Unit = {
        Column(it) {
            Text(label, color = if (enabled) color.textPrimary else color.textDisabled, fontSize = 14.sp, lineHeight = 20.sp)
            Text(
                if (enabled) "调低动态背景和歌词的帧率可省电。" else "节电模式已停用动态背景和歌词动画。",
                style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading),
                color = color.textSecondary, fontSize = 12.sp, lineHeight = 16.sp,
            )
        }
    }
    val selector: @Composable () -> Unit = {
        SettingsDropdown(
            label = label,
            selected = options.first { it.first == selected }.second,
            selectedKey = selected, options = options, enabled = enabled,
            onSelect = { vm.updatePlaybackFrameRate(it.toInt()) },
        )
    }
    if (wrap) {
        Column(body, verticalArrangement = Arrangement.spacedBy(8.dp)) { title(Modifier); selector() }
    } else {
        Row(body, verticalAlignment = Alignment.CenterVertically) {
            title(Modifier.weight(1f).padding(end = 16.dp))
            selector()
        }
    }
}

// ---------------------------------------------------------------------------
// 交互
// ---------------------------------------------------------------------------

@Composable
private fun InteractionSettingsSection(vm: CirrusViewModel, onEditShortcuts: () -> Unit) {
    SettingsSection("交互") {
        SettingsCard(
            title = "键盘快捷键",
            icon = { AppearanceIcon(SettingsIcons.Keyboard) },
            control = {
                SettingsButton(
                    text = "自定义",
                    onClick = onEditShortcuts,
                    leadingIcon = SettingsIcons.PaintBrush,
                )
            },
        )
        MotionSetting(
            "播放页切换动画", Glyphs.Disc, "封面展开（默认）", "上下滑动",
            vm.connectedPlayerMotion, vm::updateConnectedPlayerMotion,
        )
        MotionSetting(
            "列表入场动画", Glyphs.SlideText, "WinUI 3（默认）", "经典淡入",
            vm.directionalListMotion, vm::updateDirectionalListMotion,
        )
    }
}

@Composable
private fun MotionSetting(
    title: String,
    glyph: String,
    defaultLabel: String,
    legacyLabel: String,
    useDefault: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    SettingsCard(
        title = title, glyph = glyph,
        control = { label ->
            SettingsDropdown(
                label = label,
                selected = if (useDefault) defaultLabel else legacyLabel,
                selectedKey = if (useDefault) "default" else "legacy",
                options = listOf("default" to defaultLabel, "legacy" to legacyLabel),
                onSelect = { onSelect(it == "default") },
            )
        },
    )
}

// ---------------------------------------------------------------------------
// 播放
// ---------------------------------------------------------------------------

private const val LYRIC_STYLE_HINT =
    "英语、法语、俄语、阿拉伯语等自动适配。\n" +
        "辉光模式下，文字与光晕同步上浮。\n" +
        "英文唱到哪个词，哪个词才上浮。\n" +
        "分词模式下，同一句内保留渐弱的余光。\n" +
        "中日韩文字沿用原设置，混排分段识别。\n" +
        "经典模式原位扫亮，普通歌词按行显示。"

private const val LYRIC_STYLE_ABOUT =
    "英语、法语、德语、西班牙语等使用拉丁字母的语言，以及俄语、希腊语、阿拉伯语、希伯来语、印地语等会自动适配。\n\n" +
        "两种辉光模式下，英文都在唱到时逐词上浮，词内跟随进度扫亮。唱过的词保持在高处，未唱到的词留在原位。\n\n" +
        "单字模式只突出当前词。分词模式以整句为单位保留渐弱的余光，唱到下一句时结束。\n\n" +
        "中文、日文和韩文沿用所选模式。混排时按原文分段识别，翻译和罗马音不影响判断。\n\n" +
        "经典模式只在原位扫亮。关闭逐字歌词或缺少逐字时间时，歌词按行显示。"

private const val DIRECT_SWITCH_ABOUT =
    "启用后，暂停时按“上一曲”或“下一曲”会自动播放。\n\n" +
        "关闭后，切歌会保留原来的播放或暂停状态。"

@Composable
private fun PlaybackSettingsSection(vm: CirrusViewModel, showInfo: (String, String) -> Unit) {
    val colors = LocalCirrusColors.current
    val current = qualityOptions.firstOrNull { it.value == vm.audioQuality }
    val (crossfadeEnabled, setCrossfadeEnabled) = rememberBoolPref(vm, "audio_crossfade_enabled", false)
    var crossfadeDuration by remember {
        mutableFloatStateOf(vm.prefs.getFloat("audio_crossfade_duration", 6f).coerceIn(3f, 12f))
    }
    var manageAmll by rememberSaveable { mutableStateOf(false) }
    if (manageAmll) AmllMirrorDialog(vm) { manageAmll = false }
    SettingsSection("播放") {
        SettingsCard(
            title = "音频质量",
            icon = { AppearanceIcon(SettingsIcons.MusicNote2) },
            control = { label ->
                SettingsDropdown(
                    label = label,
                    selected = current?.label ?: "无损（最高48 kHz / 16 bit）",
                    selectedKey = vm.audioQuality,
                    options = qualityOptions.map { it.value to it.label },
                    onSelect = vm::updateAudioQuality,
                )
            },
        )
        SettingsCard(
            title = "逐字歌词样式",
            titleAction = {
                FluentIconButton(
                    Glyphs.Info, onClick = { showInfo("逐字歌词样式说明", LYRIC_STYLE_ABOUT) },
                    buttonSize = 32.dp, glyphSize = 16.dp,
                    description = "逐字歌词样式说明", tooltip = LYRIC_STYLE_HINT,
                )
            },
            icon = { AppearanceIcon(R.drawable.ic_fluent_text_font_20_regular) },
            control = { label ->
                SettingsDropdown(
                    label = label,
                    selected = vm.lyricStyle.label,
                    selectedKey = vm.lyricStyle.name,
                    options = LyricStyle.entries.map { it.name to it.label },
                    enabled = vm.wordHighlighting && !vm.batterySaver,
                    onSelect = { vm.updateLyricStyle(LyricStyle.valueOf(it)) },
                )
            },
        )
        SettingsCard(
            title = "逐字歌词不同步时",
            glyph = Glyphs.ArrowSync,
            description = "开启时自动校正时间，关闭时整首使用普通歌词。",
            control = { label ->
                SettingsToggle(
                    label = label,
                    checked = vm.autoAdaptLyricTiming,
                    onCheckedChange = vm::updateAutoAdaptLyricTiming,
                    onLabel = "自动适配",
                    offLabel = "整首回退",
                )
            },
        )
        SettingsCard(
            title = "优先使用 AMLL 歌词",
            glyph = Glyphs.SlideText,
            description = "按歌曲 ID 查询，未收录时使用网易云歌词。",
            control = { label ->
                SettingsToggle(label = label, checked = vm.preferAmll, onCheckedChange = vm::updatePreferAmll)
            },
        )
        SettingsCard(
            title = "AMLL 词库与镜像",
            glyph = Glyphs.Cloud,
            description = vm.amllMirror?.name ?: vm.fastestAmllMirror?.let { "自动选择 · ${it.name}" } ?: "自动选择",
            control = { SettingsButton("管理镜像", onClick = { manageAmll = true }) },
        )
        SettingsCard(
            title = "保留上次启动的歌单",
            glyph = Glyphs.AppsList,
            description = "恢复队列、当前歌曲和进度，不自动播放。",
            control = { label ->
                SettingsToggle(
                    label = label,
                    checked = vm.playbackResume.enabled,
                    onCheckedChange = vm.playbackResume::setRememberQueue,
                )
            },
        )
        SettingsCard(
            title = "传统播放控制",
            icon = { AppearanceIcon(SettingsIcons.ArrowSwap) },
            descriptionContent = {
                SettingsLink("关于此选项", caption = true) { showInfo("关于此选项", DIRECT_SWITCH_ABOUT) }
            },
            control = { label ->
                SettingsToggle(
                    label = label,
                    checked = vm.directSwitch,
                    onCheckedChange = vm::updateDirectSwitch,
                )
            },
        )
        // SettingsExpander x:Uid=AudioCrossfade IsExpanded bound two-way to IsAudioCrossfadeEnabled:
        // collapsed when disabled, header switch shows 禁用/启用 and the expanded row holds the
        // 3–12 s crossfade-length GlidySlider.
        SettingsExpanderCard(
            title = "音频交叉淡化",
            glyph = Glyphs.Crossfade,
            expanded = crossfadeEnabled,
            onToggle = { setCrossfadeEnabled(!crossfadeEnabled) },
            showSwitch = true,
        ) {
            ThinDivider()
            val wrapped = settingsWrap(LocalSettingsWidth.current)
            val contentModifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ExpanderItemMinHeight)
                .padding(
                    start = ExpanderItemStart, end = ExpanderItemEnd,
                    top = ExpanderItemVertical, bottom = ExpanderItemVertical,
                )
            val slider: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("3秒", color = colors.textPrimary, fontSize = 14.sp)
                    Spacer(Modifier.width(8.dp))
                    CompactSlider(
                        value = crossfadeDuration,
                        onValueChange = { crossfadeDuration = it },
                        onValueChangeFinished = {
                            vm.prefs.edit().putFloat("audio_crossfade_duration", crossfadeDuration).apply()
                        },
                        valueRange = 3f..12f,
                        modifier = if (wrapped) Modifier.weight(1f) else Modifier.width(200.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("12秒", color = colors.textPrimary, fontSize = 14.sp)
                }
            }
            if (wrapped) {
                Column(contentModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("交叉淡化时长", color = colors.textPrimary, fontSize = 14.sp)
                    slider()
                }
            } else {
                Row(contentModifier, verticalAlignment = Alignment.CenterVertically) {
                    Text("交叉淡化时长", color = colors.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    slider()
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 网络
// ---------------------------------------------------------------------------

@Composable
private fun NetworkSettingsSection(vm: CirrusViewModel) {
    val (roaming, setRoaming) = rememberBoolPref(vm, "network_ip_fix", false)
    val (httpFallback, setHttpFallback) = rememberBoolPref(vm, "network_http_fallback", false)
    SettingsSection("网络") {
        SettingsCard(
            title = "漫游",
            icon = { AppearanceIcon(SettingsIcons.Airplane) },
            description = "启用此选项以在中国大陆以外的地区收听音乐。",
            control = { label ->
                SettingsToggle(label = label, checked = roaming, onCheckedChange = setRoaming)
            },
        )
        SettingsCard(
            title = "网络请求降级至 HTTP 协议",
            icon = { AppearanceIcon(R.drawable.ic_fluent_arrow_clockwise_20_regular) },
            control = { label ->
                SettingsToggle(label = label, checked = httpFallback, onCheckedChange = setHttpFallback)
            },
        )
    }
}

// ---------------------------------------------------------------------------
// 关于
// ---------------------------------------------------------------------------

private const val ANDROID_REPOSITORY = "firefly001988/cirrus-android"
private const val ORIGINAL_REPOSITORY = "brandonw3612/Cirrus"

private val OPEN_SOURCE_PROJECTS = listOf(
    "JetBrains/kotlin",
    "Kotlin/kotlinx.coroutines",
    "androidx/androidx",
    "androidx/media",
    "xiph/flac",
    "coil-kt/coil",
    "square/okhttp",
    "zxing/zxing",
    "microsoft/fluentui-system-icons",
    "amll-dev/amll-ttml-db",
    "HyPlayer/HyPlayer",
    "HyPlayer/HyPlayer.NeteaseProvider",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutSettingsSection(vm: CirrusViewModel) {
    val colors = LocalCirrusColors.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: dev.cirrus.port.BuildConfig.VERSION_NAME
    }
    val installedDate = remember {
        runCatching {
            val millis = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(millis))
        }.getOrDefault("")
    }
    var projectExpanded by rememberSaveable { mutableStateOf(true) }
    var openSourceExpanded by rememberSaveable { mutableStateOf(true) }
    fun openGitHub(path: String) {
        runCatching { uriHandler.openUri("https://github.com/$path") }
            .onFailure { vm.showToast("无法打开 GitHub 链接") }
    }

    SettingsSection("关于") {
        SettingsExpanderCard(
            title = "项目信息",
            glyph = Glyphs.Info,
            expanded = projectExpanded,
            onToggle = { projectExpanded = !projectExpanded },
        ) {
            ThinDivider()
            ProjectRows {
                ProjectRow("项目主页", ANDROID_REPOSITORY, ::openGitHub)
                ProjectRow("原项目", ORIGINAL_REPOSITORY, ::openGitHub)
                ProjectRow("运行环境", "Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
                ProjectRow("应用版本", versionName)
                ProjectRow("安装于", installedDate)
            }
            ThinDivider()
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ExpanderItemMinHeight)
                    .padding(
                        start = ExpanderItemStart,
                        end = ExpanderItemEnd,
                        top = ExpanderItemVertical,
                        bottom = ExpanderItemVertical,
                    ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsButton(
                    text = "更新与预览体验",
                    onClick = { openGitHub("$ANDROID_REPOSITORY/releases") },
                    glyph = Glyphs.ArrowSync,
                )
                SettingsButton(
                    text = "在 GitHub 上查看",
                    onClick = { openGitHub(ANDROID_REPOSITORY) },
                    glyph = Glyphs.Github,
                )
            }
        }
        SettingsExpanderCard(
            title = "开源项目引用",
            icon = { CirrusIcon(Glyphs.Code, size = 20.dp, tint = colors.textSecondary) },
            expanded = openSourceExpanded,
            onToggle = { openSourceExpanded = !openSourceExpanded },
        ) {
            ThinDivider()
            Column(
                Modifier.fillMaxWidth().padding(
                    start = ExpanderItemStart, end = ExpanderItemEnd,
                    top = ExpanderItemVertical, bottom = ExpanderItemVertical,
                ),
            ) {
                OPEN_SOURCE_PROJECTS.forEach { repository ->
                    SettingsLink(repository, Modifier.fillMaxWidth()) { openGitHub(repository) }
                }
            }
        }
    }
}

@Composable
private fun SettingsLink(
    title: String,
    modifier: Modifier = Modifier,
    caption: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val inset = if (caption) 4.dp else 0.dp
    Box(
        modifier.offset(x = -inset)
            .heightIn(min = if (caption) 24.dp else 32.dp)
            .focusProperties { canFocus = true }
            .clip(ControlShape).fluentSubtleFill(interaction).fluentFocusRing(interaction)
            .fluentSpaceKey(interaction, onClick = onClick)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = inset),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            title, color = LocalCirrusColors.current.accent,
            fontSize = if (caption) 12.sp else 14.sp, lineHeight = if (caption) 16.sp else 20.sp,
        )
    }
}

@Composable
private fun ProjectRows(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(
            start = ExpanderItemStart, end = ExpanderItemEnd, top = 12.dp, bottom = 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (settingsWrap(LocalSettingsWidth.current)) 12.dp else 4.dp),
        content = content,
    )
}

@Composable
private fun ProjectRow(label: String, value: String, openRepository: ((String) -> Unit)? = null) {
    val heading: @Composable () -> Unit = {
        Text(
            label, color = LocalCirrusColors.current.textPrimary,
            fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
        )
    }
    val content: @Composable () -> Unit = {
        if (openRepository != null) {
            SettingsLink(value) { openRepository(value) }
        } else {
            Text(
                value, color = LocalCirrusColors.current.textPrimary,
                style = LocalTextStyle.current.copy(lineBreak = LineBreak.Heading),
                fontSize = 14.sp, lineHeight = 20.sp,
            )
        }
    }
    if (settingsWrap(LocalSettingsWidth.current)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            heading()
            content()
        }
    } else {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(with(LocalDensity.current) { 62.sp.toDp() })) { heading() }
            Box(Modifier.weight(1f)) { content() }
        }
    }
}
