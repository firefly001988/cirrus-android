package dev.cirrus.port.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.data.AmllLyrics
import dev.cirrus.port.data.AmllMirror
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun AmllMirrorDialog(
    vm: CirrusViewModel,
    measure: suspend (AmllMirror) -> Long? = AmllLyrics::latency,
    onDismiss: () -> Unit,
) {
    val colors = LocalCirrusColors.current
    val scope = rememberCoroutineScope()
    val status by vm.amll.status.collectAsState()
    LaunchedEffect(vm) { vm.amll.inspect() }

    var custom by rememberSaveable { mutableStateOf<List<String>>(vm.amllMirrors.filter { it.custom }.map { it.key }) }
    val mirrors = remember(custom) { AmllMirror.mirrors + custom.mapNotNull(AmllMirror::custom) }
    var selected by rememberSaveable { mutableStateOf(vm.amllMirror?.key ?: AmllMirror.AUTO) }
    var input by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val results = remember { mutableStateMapOf<String, String>() }
    var testing by remember { mutableStateOf(false) }
    var fastest by remember { mutableStateOf(vm.fastestAmllMirror) }

    fun add(): Boolean {
        val extra = AmllMirror.custom(input)
        error = when {
            extra == null -> "请输入有效的 HTTPS 镜像地址。"
            mirrors.any { it.trackUrl(AmllMirror.TEST_ID) == extra.trackUrl(AmllMirror.TEST_ID) } -> "该镜像已在列表中。"
            else -> null
        }
        if (extra == null || error != null) return false
        custom = custom + extra.key
        selected = extra.key
        input = ""
        return true
    }

    fun test() {
        if (testing) return
        val targets = mirrors
        testing = true
        scope.launch {
            try {
                val measured = mutableMapOf<AmllMirror, Long>()
                coroutineScope {
                    for (mirror in targets) launch {
                        results[mirror.key] = "测速中…"
                        val time = measure(mirror)
                        results[mirror.key] = time?.let { "$it ms" } ?: "不可用"
                        if (time != null && !mirror.custom) measured[mirror] = time
                    }
                }
                fastest = measured.minByOrNull { it.value }?.key
            } finally {
                testing = false
            }
        }
    }

    CirrusContentDialog(
        title = "AMLL 词库与镜像", width = 448.dp, onDismiss = onDismiss,
        actions = { state ->
            DialogActions(
                primaryText = "保存",
                onPrimary = {
                    if (input.isBlank() || add()) {
                        vm.updateAmllMirrors(AmllMirror.mirrors + custom.mapNotNull(AmllMirror::custom), selected, fastest)
                        state.finish(onDismiss)
                    }
                },
                onClose = { state.finish(onDismiss) },
            )
        },
    ) { availableHeight ->
        DialogTitle("AMLL 词库与镜像")
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                val info = status.info
                val summary = if (info.entries > 0) "已索引 ${info.entries} 首" else "尚未下载索引"
                Text(summary, color = colors.textPrimary, style = dialogBodyStyle)
                Text(
                    if (status.failed) "索引更新失败，请稍后重试。" else "已缓存 ${info.songs} 首歌词",
                    fontSize = 12.sp, lineHeight = 16.sp, color = if (status.failed) colors.error else colors.textSecondary,
                )
            }
            FluentButton(
                if (status.updating) "更新中…" else "更新索引",
                onClick = { vm.amll.update(mirrors.find { it.key == selected } ?: fastest, force = true) },
                enabled = !status.updating, leadingGlyph = Glyphs.ArrowSync, minHeight = 32.dp,
            )
        }
        Spacer(Modifier.fillMaxWidth().padding(vertical = 14.dp).height(1.dp).background(colors.stroke))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("下载镜像", Modifier.weight(1f), color = colors.textPrimary,
                style = dialogBodyStyle, fontWeight = FontWeight.Medium)
            FluentButton(if (testing) "测速中…" else "测试延迟", onClick = ::test, enabled = !testing, minHeight = 32.dp)
        }
        Spacer(Modifier.height(6.dp))
        Column(Modifier.selectableGroup()) {
            MirrorRow("自动选择", selected == AmllMirror.AUTO, fastest?.name, { selected = AmllMirror.AUTO })
            for (mirror in mirrors) key(mirror.key) {
                MirrorRow(
                    mirror.name, selected == mirror.key, results[mirror.key], { selected = mirror.key },
                    custom = mirror.key.takeIf { mirror.custom },
                    remove = {
                        custom = custom - mirror.key
                        if (selected == mirror.key) selected = AmllMirror.AUTO
                    },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        val focus = LocalFocusManager.current
        MirrorInput(input, error, availableHeight, { input = it; error = null }) { if (add()) focus.clearFocus() }
        if (status.info.songs > 0 || status.info.entries > 0) {
            Spacer(Modifier.height(12.dp))
            FluentButton("清除 AMLL 缓存", onClick = vm::clearAmllCache, enabled = !status.updating, minHeight = 32.dp)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MirrorInput(
    input: String, error: String?, height: Dp,
    change: (String) -> Unit, add: () -> Unit,
) {
    val colors = LocalCirrusColors.current
    val target = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    // Some Android 8 windows resize without dispatching new IME insets.
    LaunchedEffect(focused, keyboard, height, error) {
        if (focused) {
            withFrameNanos { }
            target.bringIntoView()
        }
    }
    Column(Modifier.bringIntoViewRequester(target)) {
        Text("自定义 GitHub 镜像", style = dialogBodyStyle, color = colors.textPrimary)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DialogTextBox(
                input, change, "镜像地址", add, Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                placeholder = "https://…", keyboardType = KeyboardType.Uri, error = error,
            )
            FluentButton("添加", onClick = add, enabled = input.isNotBlank(), minHeight = 32.dp)
        }
        Text(
            error ?: "输入代理前缀，或用 {url} 代表 GitHub 原始链接、{id} 代表歌曲 ID。",
            Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 17.sp,
            color = if (error == null) colors.textSecondary else colors.error,
        )
    }
}

@Composable
private fun MirrorRow(
    name: String,
    selected: Boolean,
    latency: String?,
    select: () -> Unit,
    custom: String? = null,
    remove: () -> Unit = {},
) {
    val c = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    val amount by animateFloatAsState(if (selected) 1f else 0f, tween(CONTROL_STATE_MS), label = "mirrorSelection")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 38.dp).clip(ControlShape)
                .fluentSubtleFill(interaction).fluentFocusRing(interaction)
                .fluentSpaceKey(interaction, onClick = select)
                .selectable(selected, interaction, indication = null, role = Role.RadioButton, onClick = select)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(18.dp).border(1.dp, if (selected) c.accent else c.strokeStrong, CircleShape),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(18.dp).graphicsLayer { scaleX = amount; scaleY = amount }
                    .background(c.accent, CircleShape).padding(5.dp).background(c.onAccent, CircleShape))
            }
            Column(Modifier.weight(1f)) {
                Text(name, color = c.textPrimary, style = dialogBodyStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (custom != null) Text(custom, color = c.textSecondary, fontSize = 12.sp,
                    lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (latency != null) Text(latency, fontSize = 12.sp, lineHeight = 16.sp, color = c.textSecondary)
        }
        if (custom != null) FluentIconButton(Glyphs.Dismiss, remove, buttonSize = 32.dp, description = "移除 $name")
    }
}
