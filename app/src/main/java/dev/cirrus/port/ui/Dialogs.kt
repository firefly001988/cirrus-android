package dev.cirrus.port.ui

import android.graphics.Bitmap
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.data.QrLogin
import dev.cirrus.port.data.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** The notice is a sibling of its sample source. Include the actual window
 * material and the player, but never the previous notice or its shadow. */
@Composable
internal fun NoticeWindow(vm: CirrusViewModel, content: @Composable BoxScope.() -> Unit) {
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = vm.toastMessage != null
    val showing = visible.targetState || visible.currentState || !visible.isIdle
    val source = rememberBackdropLayer(showing && !LocalCirrusColors.current.highContrast, needsBlur = false)
    Box(Modifier.fillMaxSize()) {
        MicaBackground(Modifier.recordBackdrop(source), content)
        ToastHost(vm, visible, source)
    }
}

@Composable
private fun ToastHost(vm: CirrusViewModel, visible: MutableTransitionState<Boolean>, source: BackdropLayer?) {
    val message = vm.toastMessage
    var displayed by remember { mutableStateOf(message.orEmpty()) }
    LaunchedEffect(vm.toastSerial) {
        if (message != null) {
            displayed = message
            delay(2_800)
            if (vm.toastMessage == message) vm.toastMessage = null
        }
    }
    Box(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 16.dp, end = 16.dp, top = 6.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(tween(MENU_OPACITY_MS)) + slideInVertically(tween(MENU_OPEN_MS, easing = COMBO_EASING)) { -it / 2 },
            exit = fadeOut(tween(MENU_CLOSE_MS)),
        ) {
            val theme = LocalCirrusColors.current
            val player = vm.showPlayer
            val colors = if (player) cirrusColors(dark = true, highContrast = theme.highContrast) else theme
            val mica = source != null && !colors.highContrast
            Box(
                Modifier.widthIn(max = 548.dp)
                    .shadow(if (mica) 8.dp else 0.dp, ControlShape)
                    .clip(ControlShape).background(colors.flyout)
                    .border(1.dp, colors.stroke, ControlShape),
            ) {
                if (mica) {
                    Box(
                        Modifier.matchParentSize()
                            .noticeMaterial(source, colors.flyout.copy(alpha = .68f), vm.toastSerial)
                    )
                }
                Row(
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CirrusIcon(Glyphs.Info, size = 15.dp, tint = colors.accent)
                    Text(
                        text = message ?: displayed,
                        color = colors.textPrimary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun LoginDialog(vm: CirrusViewModel) {
    var refresh by remember { mutableIntStateOf(0) }
    var session by remember { mutableStateOf<QrLogin?>(null) }
    var stateText by remember { mutableStateOf("正在生成二维码…") }
    var statusCode by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refresh) {
        try {
            session = vm.api.createQrLogin()
            stateText = "等待扫码…"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "无法生成登录二维码，请检查网络连接"
        }
    }

    LaunchedEffect(session?.key) {
        val current = session ?: return@LaunchedEffect
        while (isActive) {
            delay(2_000)
            try {
                val result = vm.api.checkQrLogin(current.key)
                statusCode = result.code
                when (result.code) {
                    800 -> {
                        stateText = "二维码已过期，请刷新"
                        break
                    }
                    801 -> stateText = "等待扫码…"
                    802 -> stateText = "已扫码，请在手机上确认"
                    803 -> {
                        stateText = "登录成功"
                        vm.onLoggedIn()
                        return@LaunchedEffect
                    }
                    else -> {
                        error = result.message.ifBlank { "登录状态异常，请刷新二维码重试" }
                        break
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stateText = "网络波动，正在重试…"
            }
        }
    }

    val bitmap = remember(session?.key) {
        session?.let { qr -> runCatching { makeQrBitmap(qr.url, 560) }.getOrNull() }
    }

    LoginContentDialog(
        bitmap = bitmap,
        stateText = stateText,
        statusCode = statusCode,
        error = error ?: if (session != null && bitmap == null) "二维码生成失败，请重试" else null,
        onRefresh = {
            // Clear the old result immediately, including for a second input
            // arriving before the new request has started on the next frame.
            if (session != null || error != null) {
                session = null
                error = null
                statusCode = 0
                stateText = "正在生成二维码…"
                refresh++
            }
        },
        onDismiss = { vm.showLogin = false },
    )
}

@Composable
internal fun LoginContentDialog(
    bitmap: Bitmap?,
    stateText: String,
    statusCode: Int,
    error: String?,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalCirrusColors.current
    val retry = statusCode == 800 || error != null
    val canRefresh = retry || bitmap != null
    CirrusContentDialog(
        title = "登录", onDismiss = onDismiss, shortWindowWidth = if (retry) 368.dp else 480.dp,
        actions = { dialog ->
            DialogActions(
                primaryText = if (retry) "重新获取" else "刷新二维码",
                onPrimary = { if (canRefresh && dialog.acceptingInput) onRefresh() },
                primaryEnabled = canRefresh && dialog.acceptingInput,
                onClose = { dialog.finish(onDismiss) }, closeText = "关闭", focusClose = true,
                accent = false, glyph = Glyphs.ArrowSync,
            )
        },
    ) { height ->
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val landscape = maxWidth >= 388.dp
            val side = if (landscape) (height - 116.dp).coerceIn(128.dp, 192.dp)
            else (height - 240.dp).coerceIn(148.dp, 224.dp)
            val heading: @Composable () -> Unit = {
                DialogTitle("登录", Modifier.fillMaxWidth())
                val prompt = "使用网易云音乐 App 扫码登录"
                val style = dialogBodyStyle
                val width = if (landscape) maxWidth - side - 20.dp else maxWidth
                val natural = rememberTextMeasurer().measure(prompt, style, softWrap = false).size.width
                // Keep the service name together when this instruction wraps.
                val fits = natural <= with(LocalDensity.current) { width.roundToPx() }
                Text(
                    text = if (fits) prompt else prompt.replaceFirst(' ', '\n'),
                    color = colors.textSecondary,
                    style = style,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
            val code: @Composable () -> Unit = {
                Box(
                    modifier = Modifier.size(side).clip(CardShape).background(Color.White).padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        bitmap != null -> Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "网易云音乐登录二维码",
                            modifier = Modifier.fillMaxSize(),
                            filterQuality = FilterQuality.None,
                        )
                        else -> FluentProgressRing(Modifier.size(28.dp), cirrusColors(false, colors.highContrast).accent)
                    }
                }
            }
            val status: @Composable () -> Unit = {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stateText,
                    color = when (statusCode) {
                        802, 803 -> colors.accent
                        else -> colors.textSecondary
                    },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = dialogBodyStyle,
                    fontWeight = if (statusCode == 802) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = if (landscape) TextAlign.Start else TextAlign.Center,
                )
                if (statusCode != 802 && statusCode != 803) {
                    Text(
                        text = "打开“扫一扫”，扫码后在手机上确认。",
                        color = colors.textTertiary,
                        fontSize = 12.sp, lineHeight = 16.sp,
                        textAlign = if (landscape) TextAlign.Start else TextAlign.Center,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                }
            }
            if (retry) {
                // Long errors belong in the scrolling body, outside the fixed QR square.
                Column(Modifier.fillMaxWidth()) {
                    heading()
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val style = dialogBodyStyle
                        Box(
                            Modifier.height(with(LocalDensity.current) { style.lineHeight.toDp() }),
                            contentAlignment = Alignment.Center,
                        ) {
                            CirrusIcon(Glyphs.Info, size = 16.dp, tint = colors.error)
                        }
                        Text(
                            error?.ifBlank { "二维码生成失败，请重试" } ?: stateText,
                            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                            color = colors.error, style = style,
                        )
                    }
                }
            } else if (landscape) {
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    code()
                    Column(Modifier.weight(1f)) {
                        heading()
                        status()
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    heading()
                    Spacer(Modifier.height(14.dp))
                    code()
                    status()
                }
            }
        }
    }
}

internal fun makeQrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(
        text,
        BarcodeFormat.QR_CODE,
        size,
        size,
        mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8"),
    )
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        for (x in 0 until size) {
            pixels[y * size + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, size, 0, 0, size, size)
    }
}

@Composable
internal fun AccountMenu(
    vm: CirrusViewModel,
    inTitleBar: Boolean = false,
    profile: UserProfile? = vm.profile.takeIf { vm.isLoggedIn },
    atEnd: Boolean = false,
) {
    val density = LocalDensity.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val motion = rememberPopupMotion(open = pending == null) {
        vm.accountMenuOpen = false
        pending?.invoke()
    }
    val revealPx = with(density) { FLYOUT_REVEAL.toPx() }
    fun dismiss(after: () -> Unit = {}) {
        if (pending == null) pending = after
    }
    BackHandler { dismiss() }
    // Focus starts on the neutral presenter. Opening by touch must not preselect
    // the signed-in profile. Arrow keys and Tab stay within this transient menu.
    val colors = LocalCirrusColors.current
    val dark = colors.isDark
    val keyboard = LocalFluentInput.current.keyboardActive
    val presenter = remember { FocusRequester() }
    val count = if (profile == null) 2 else 3
    val items = remember(count) { List(count) { FocusRequester() } }
    var cursor by remember(count) { mutableIntStateOf(-1) }
    LaunchedEffect(count) { presenter.requestFocus() }
    fun entry(index: Int) = Modifier.focusRequester(items[index])
        .focusProperties { canFocus = true }
        .then(if (cursor == index && keyboard) Modifier.fluentFocusOutline(ControlShape, dark) else Modifier)
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { dismiss() }
                .clearAndSetSemantics { }
        )
        MenuSurface(
            modifier = Modifier
                // Anchored below the account avatar in the left navigation rail:
                // TitleBar 48 + rail top padding 8 + 60 dp slot + 4 dp gap.
                .align(if (atEnd) Alignment.TopEnd else Alignment.TopStart)
                .padding(horizontal = 8.dp)
                .padding(top = if (inTitleBar) 52.dp else 120.dp)
                .width(if (profile != null) 272.dp else 240.dp)
                .graphicsLayer {
                    alpha = motion.opacity
                    translationY = (motion.reveal - 1f) * revealPx
                }
                .shadow(if (colors.highContrast) 0.dp else 12.dp, CardShape),
            shape = CardShape,
        ) {
            // AccountButton.xaml uses a custom profile item and two ordinary MenuFlyoutItems.
            // The 4 dp presenter inset also keeps hover and press fills off the outer border.
            Column(
                Modifier.fillMaxWidth().focusRequester(presenter)
                    .onPreviewKeyEvent { event ->
                        val key = event.nativeKeyEvent
                        val target = when (key.keyCode) {
                            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> (cursor + 1) % count
                            AndroidKeyEvent.KEYCODE_DPAD_UP -> if (cursor <= 0) count - 1 else cursor - 1
                            AndroidKeyEvent.KEYCODE_MOVE_HOME -> 0
                            AndroidKeyEvent.KEYCODE_MOVE_END -> count - 1
                            AndroidKeyEvent.KEYCODE_TAB -> if (key.isShiftPressed) {
                                if (cursor <= 0) count - 1 else cursor - 1
                            } else (cursor + 1) % count
                            AndroidKeyEvent.KEYCODE_ESCAPE -> {
                                if (event.type == KeyEventType.KeyUp) dismiss()
                                return@onPreviewKeyEvent true
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        if (event.type == KeyEventType.KeyDown) {
                            cursor = target
                            items[target].requestFocus()
                        }
                        true
                    }.focusable()
                    .verticalScroll(rememberScrollState()).padding(4.dp),
            ) {
                if (profile != null) {
                    AccountMenuRow(profile.nickname, profile = profile, modifier = entry(0)) {
                        dismiss { vm.push(Route.User(profile.userId)) }
                    }
                    AccountMenuRow("退出当前账户", R.drawable.menu_logout_unpadded, modifier = entry(1)) {
                        dismiss { vm.showLogoutConfirm = true }
                    }
                } else {
                    AccountMenuRow("登录", R.drawable.menu_account_unpadded, modifier = entry(0)) {
                        dismiss { vm.showLogin = true }
                    }
                }
                AccountMenuRow("设置", R.drawable.menu_settings_unpadded, modifier = entry(count - 1)) {
                    dismiss { vm.push(Route.Settings) }
                }
            }
        }
    }
}

@Composable
private fun AccountMenuRow(
    text: String,
    @DrawableRes iconRes: Int? = null,
    profile: UserProfile? = null,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier.fillMaxWidth()
            .clip(ControlShape)
            .fluentSubtleFill(interaction)
            .fluentFocusRing(interaction)
            .fluentSpaceKey(interaction, onClick = onClick)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .heightIn(min = if (profile != null) 56.dp else 32.dp)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (profile != null) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (profile != null) {
            CirrusImage(
                profile.avatarUrl, null,
                Modifier.size(40.dp).clip(CircleShape).background(colors.cardSecondary)
                    .border(1.dp, colors.cardStroke, CircleShape),
                ContentScale.Crop, placeholderRes = R.drawable.menu_account,
            )
        } else if (iconRes != null) MenuSvgIcon(iconRes, 16.dp)
        Text(
            text, Modifier.weight(1f), color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp,
            fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun LogoutConfirmDialog(vm: CirrusViewModel) {
    val colors = LocalCirrusColors.current
    val cancel = { vm.showLogoutConfirm = false }
    CirrusContentDialog(
        title = "退出当前账户", onDismiss = cancel,
        actions = { dialog ->
            DialogActions(
                primaryText = "确认退出", focusClose = true,
                onPrimary = {
                    dialog.finish {
                        vm.showLogoutConfirm = false
                        vm.logout()
                    }
                },
                onClose = { dialog.finish(cancel) },
            )
        },
    ) {
        DialogTitle("退出当前账户")
        Text(
            "确认退出当前账号吗？后续如需使用该账号，需要重新进行身份验证。",
            color = colors.textSecondary, style = dialogBodyStyle,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}
