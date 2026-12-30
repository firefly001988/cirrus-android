package dev.cirrus.port.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel

internal fun shareLink(context: Context, link: String, notify: (String) -> Unit) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
    runCatching { context.startActivity(Intent.createChooser(send, null)) }
        .onFailure { notify("暂时无法共享链接") }
}

@Composable
internal fun DetailMoreButton(
    vm: CirrusViewModel,
    link: String,
    description: String = "更多",
    menuWidth: Dp = 200.dp,
) {
    var open by remember(link) { mutableStateOf(false) }
    Box {
        FluentIconButton(
            Glyphs.MoreHorizontal, { open = true }, buttonSize = 32.dp, glyphSize = 16.dp, chrome = true,
            tint = LocalCirrusColors.current.textPrimary, description = description,
        )
        ShareLinkMenu(vm, link, open, { open = false }, menuWidth)
    }
}

@Composable
internal fun ShareLinkMenu(vm: CirrusViewModel, link: String, open: Boolean, onDismiss: () -> Unit, width: Dp) {
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    // Finish the flyout exit before a chooser or browser pauses this activity.
    var pending by remember(link) { mutableStateOf<(() -> Unit)?>(null) }
    AnchoredFlyout(open, onDismiss, onClosed = {
        val action = pending
        pending = null
        action?.invoke()
    }) {
        val p = menuPalette()
        val dark = LocalMenuAmbient.current.playerDark || LocalCirrusColors.current.isDark
        // Keep the standard flyout width at normal sizes. With scaled text
        // the longest command may need more space than the 200 dp template.
        MenuSurface(modifier = Modifier.widthIn(min = width).width(IntrinsicSize.Max)) {
            val items = listOf<Pair<String, () -> Unit>>(
                "共享" to { shareLink(context, link, vm::showToast) },
                "复制链接" to {
                    clipboard.setText(AnnotatedString(link))
                    vm.showToast("链接已复制。")
                },
                "在浏览器中打开" to {
                    runCatching { uriHandler.openUri(link) }.onFailure { vm.showToast("无法打开链接") }
                },
            )
            fun choose(index: Int) {
                if (open && pending == null) {
                    pending = items[index].second
                    onDismiss()
                }
            }
            val keys = remember { MenuNavigation(List(items.size) { true }) }
            Column(
                with(keys) { Modifier.fillMaxWidth().menuContainer(open, onDismiss, onActivate = ::choose) }
                    .verticalScroll(rememberScrollState()).padding(vertical = 2.dp),
            ) {
                items.forEachIndexed { index, (label, _) ->
                    val interaction = remember { MutableInteractionSource() }
                    Text(
                        text = label, color = p.text, fontSize = 14.sp, lineHeight = 20.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)
                            .then(with(keys) { Modifier.menuRow(index) }).clip(ControlShape)
                            .fluentSubtleFill(interaction, dark = dark)
                            .then(if (keys.cursorAt(index)) Modifier.fluentFocusOutline(ControlShape, dark) else Modifier)
                            .clickable(interaction, indication = null, role = Role.Button) { choose(index) }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}
