package dev.cirrus.port.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.TrackMenuRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Upstream `PlaybackControlView.xaml` sets `RequestedTheme="Dark"`, so flyouts opened from the
 * player inherit the dark WinUI MenuFlyoutPresenter acrylic that samples the Isolation backdrop.
 */
internal data class MenuAmbient(val playerDark: Boolean, val colors: List<Color> = emptyList())

internal val LocalMenuAmbient = staticCompositionLocalOf { MenuAmbient(false) }

internal data class MenuPalette(
    val background: Color,
    val border: Color,
    val divider: Color,
    val pill: Color,
    val pillPressed: Color,
    val text: Color,
    val headerText: Color,
    val chevron: Color,
    val disabledText: Color,
)

internal fun averageAmbientColor(colors: List<Color>): Color? {
    if (colors.isEmpty()) return null
    var r = 0f
    var g = 0f
    var b = 0f
    for (c in colors) {
        r += c.red
        g += c.green
        b += c.blue
    }
    val n = colors.size.toFloat()
    return Color(r / n, g / n, b / n, 1f)
}

@Composable
internal fun menuPalette(): MenuPalette {
    val c = LocalCirrusColors.current
    val ambient = LocalMenuAmbient.current
    if (c.highContrast) {
        val palette = cirrusColors(ambient.playerDark || c.isDark, highContrast = true)
        return MenuPalette(
            background = palette.flyout, border = palette.controlStroke, divider = palette.stroke,
            pill = palette.controlFillSecondary, pillPressed = palette.controlFillTertiary,
            text = palette.textPrimary, headerText = palette.textTertiary,
            chevron = palette.textSecondary, disabledText = palette.textDisabled,
        )
    }
    if (ambient.playerDark) {
        // Dark MenuFlyoutPresenter acrylic blended with the current Isolation field.
        val base = averageAmbientColor(ambient.colors) ?: Color(0xFF2C2C2C)
        val darkTint = lerp(base, Color(0xFF1B1B1B), 0.68f)
        return MenuPalette(
            background = darkTint.copy(alpha = 0.86f),
            border = Color(0x2EFFFFFF),
            divider = Color(0x22FFFFFF),
            pill = Color(0x0FFFFFFF),
            pillPressed = Color(0x0AFFFFFF),
            text = Color.White,
            headerText = Color(0x99FFFFFF),
            chevron = Color(0xB3FFFFFF),
            disabledText = Color(0x5DFFFFFF),
        )
    }
    return MenuPalette(
        background = c.flyout,
        border = c.stroke,
        divider = c.stroke,
        pill = if (c.isDark) Color(0x0FFFFFFF) else Color(0x09000000),
        pillPressed = if (c.isDark) Color(0x0AFFFFFF) else Color(0x06000000),
        text = c.textPrimary,
        headerText = c.textTertiary,
        chevron = c.textSecondary,
        disabledText = c.textDisabled,
    )
}

@Composable
internal fun menuAcrylicTint(p: MenuPalette): AcrylicTint {
    val ambient = LocalMenuAmbient.current
    val field = ambient.colors.ifEmpty { LocalAcrylicBackdrop.current.colors }
    val backdropColor = averageAmbientColor(field)
    val base = if (LocalHighTextContrast.current) {
        p.background
    } else if (ambient.playerDark && backdropColor != null) {
        lerp(backdropColor, Color(0xFF1B1B1B), 0.68f)
    } else if (backdropColor != null) {
        lerp(p.background.copy(alpha = 1f), backdropColor, 0.18f)
    } else {
        p.background.copy(alpha = 1f)
    }
    return AcrylicTint(
        tint = base,
        tintOpacity = 0.88f,
        tintLuminosityOpacity = -1f,
        fallbackColor = base,
    )
}

/** Shared WinUI MenuFlyoutPresenter acrylic surface for every menu / dropdown / flyout. */
@Composable
internal fun MenuSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val ambient = LocalMenuAmbient.current
    val p = menuPalette()
    val field = ambient.colors.ifEmpty { LocalAcrylicBackdrop.current.colors }
    ProvideAcrylicBackdrop(field) {
        AcrylicSurface(
            modifier = modifier,
            shape = shape,
            tintOverride = menuAcrylicTint(p),
            source = LocalOverlayBackdrop.current,
            content = content,
        )
    }
}

private val TrackMenuRowHeight: Dp
    @Composable get() = with(LocalDensity.current) { maxOf(34.dp, 20.sp.toDp() + 8.dp) }
private val TrackMenuDividerHeight = 1.dp
private val TrackMenuMinWidth = 250.dp
private val TrackMenuMaxWidth = 420.dp
private val TrackMenuSubMinWidth = 250.dp
private val TrackMenuSubMaxWidth = 320.dp

internal enum class MenuGlyph {
    None, PlaylistAdd, Artist, Album, Source, Share, Link, ChevronRight, Play, PlayNext, PlayLast, Plus, Back,
}

private sealed interface MenuNode
private data object MenuDivider : MenuNode

private data class MenuAction(
    val glyph: MenuGlyph,
    val text: String,
    val enabled: Boolean = true,
    val chevron: Boolean = false,
    val onClick: () -> Unit,
) : MenuNode

private data class MenuSub(
    val key: String,
    val glyph: MenuGlyph,
    val text: String,
    val children: List<MenuNode>,
) : MenuNode

private fun buildMenuNodes(
    vm: CirrusViewModel,
    request: TrackMenuRequest,
    playlists: List<PlaylistRef>?,
    source: PlaybackSource?,
    dismiss: (() -> Unit) -> Unit,
    onNewPlaylist: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: () -> Unit,
): List<MenuNode> {
    val track = request.track
    return buildList {
        if (!request.fromPlayer && track.playable) {
            add(
                MenuAction(MenuGlyph.Play, "播放", onClick = {
                    dismiss { vm.playTracks(listOf(track)) }
                })
            )
            if (vm.playback.queue.isNotEmpty()) {
                add(
                    MenuAction(MenuGlyph.PlayNext, "下一首播放", onClick = {
                        dismiss {
                            val added = vm.playback.addNext(track)
                            vm.showToast(if (added) "下一首播放队列已更新" else "这首歌已在播放队列中")
                        }
                    })
                )
                add(
                    MenuAction(MenuGlyph.PlayLast, "最后播放", onClick = {
                        dismiss {
                            val added = vm.playback.addLast(track)
                            vm.showToast(if (added) "歌曲已添加到播放队列" else "这首歌已在播放队列中")
                        }
                    })
                )
            }
        }

        // Upstream shows "Add to playlist" only while the signed-in user's library is available.
        if (playlists != null && track.id > 0) {
            if (isNotEmpty()) add(MenuDivider)
            val children = buildList {
                add(MenuAction(MenuGlyph.Plus, "新建歌单…", onClick = onNewPlaylist))
                if (playlists.isNotEmpty()) {
                    add(MenuDivider)
                    playlists.forEach { playlist ->
                        add(
                            MenuAction(MenuGlyph.None, playlist.name, onClick = {
                                dismiss { vm.addTrackToPlaylist(playlist, track) }
                            })
                        )
                    }
                }
            }
            add(MenuSub("add_playlist", MenuGlyph.PlaylistAdd, "添加到歌单", children))
        }

        // Artist, album and playback source are one navigation group.
        val navigationStart = size
        val artists = track.artists.filter { it.id > 0 || it.name.isNotBlank() }
        if (artists.isNotEmpty()) {
            if (artists.size == 1) {
                val only = artists.first()
                add(
                    MenuAction(MenuGlyph.Artist, only.name, enabled = only.id > 0, onClick = {
                        dismiss { if (only.id > 0) vm.push(Route.Artist(only.id, only)) }
                    })
                )
            } else {
                add(
                    MenuSub("artists", MenuGlyph.Artist, "表演者", artists.map { artist ->
                        MenuAction(MenuGlyph.None, artist.name, enabled = artist.id > 0, onClick = {
                            dismiss { if (artist.id > 0) vm.push(Route.Artist(artist.id, artist)) }
                        })
                    })
                )
            }
        }

        val album = track.album
        if (album != null && album.name.isNotBlank()) {
            add(
                MenuAction(MenuGlyph.Album, album.name, enabled = album.id > 0, onClick = {
                    dismiss { if (album.id > 0) vm.push(Route.Album(album.id, album)) }
                })
            )
        }

        if (request.fromPlayer) {
            source?.takeIf { it.canNavigate }?.let { origin ->
                add(MenuAction(MenuGlyph.Source, origin.menuText, onClick = { dismiss { vm.openPlaybackSource(origin) } }))
            }
        }

        if (navigationStart > 0 && size > navigationStart) add(navigationStart, MenuDivider)
        if (isNotEmpty()) add(MenuDivider)
        add(MenuAction(MenuGlyph.Share, "共享", onClick = onShare))
        add(MenuAction(MenuGlyph.Link, "复制链接", onClick = onCopyLink))
    }
}

/**
 * Windows-style track context menu (MenuFlyout): anchored to the "…" button that opened it, with
 * an acrylic card, 34 dp rows, header, separators and a side submenu (添加到歌单 / 表演者).
 */
@Composable
internal fun TrackContextMenu(
    vm: CirrusViewModel,
    request: TrackMenuRequest,
    playlists: List<PlaylistRef>? = if (vm.isLoggedIn) vm.editablePlaylists else null,
    source: PlaybackSource? = vm.playbackSource,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val measurer = rememberTextMeasurer()
    val layoutDirection = LocalLayoutDirection.current
    val fontResolver = LocalFontFamilyResolver.current
    val track = request.track
    val link = remember(track.id) { "https://music.163.com/song?id=${track.id}" }

    var openSubKey by remember(request) { mutableStateOf<String?>(null) }
    var keyboardSubmenu by remember(request) { mutableStateOf(false) }
    var creatingPlaylist by remember(request) { mutableStateOf(false) }
    // Keep the anchor and page alive until the last frame. Multiple taps/back signals can
    // request dismissal, but only the first accepted action may run.
    var pendingAction by remember(request) { mutableStateOf<(() -> Unit)?>(null) }
    fun dismiss(after: () -> Unit = {}) {
        if (pendingAction == null) pendingAction = after
    }
    val motion = rememberPopupMotion(pendingAction == null, key = request) {
        vm.closeTrackMenu()
        pendingAction?.invoke()
    }
    var renderedSubKey by remember(request) { mutableStateOf<String?>(null) }
    val subMotion = rememberPopupMotion(openSubKey != null, key = request) { renderedSubKey = null }
    val revealPx = with(density) { FLYOUT_REVEAL.toPx() }

    val share: () -> Unit = { shareLink(context, link, vm::showToast) }
    val copyLink: () -> Unit = {
        clipboard.setText(AnnotatedString(link))
        vm.showToast("链接已复制。")
    }

    val nodes = buildMenuNodes(
        vm = vm,
        request = request,
        playlists = playlists,
        source = source,
        dismiss = { after -> dismiss(after) },
        onNewPlaylist = {
            if (pendingAction == null && openSubKey == "add_playlist" && !creatingPlaylist) {
                openSubKey = null
                creatingPlaylist = true
            }
        },
        onShare = { dismiss(share) },
        onCopyLink = { dismiss(copyLink) },
    )
    val openSub = nodes.filterIsInstance<MenuSub>().firstOrNull { it.key == renderedSubKey }

    val ready = pendingAction == null && !creatingPlaylist
    val closingSub = renderedSubKey != null && openSubKey == null
    BackHandler(enabled = !creatingPlaylist) {
        // Check the live keys. Two back events can arrive before recomposition.
        if (pendingAction == null) {
            if (openSubKey != null) openSubKey = null
            else if (renderedSubKey == null) dismiss()
        }
    }

    val safeTop = WindowInsets.safeDrawing.getTop(density)
    val safeBottom = WindowInsets.safeDrawing.getBottom(density)
    val safeLeft = WindowInsets.safeDrawing.getLeft(density, layoutDirection)
    val safeRight = WindowInsets.safeDrawing.getRight(density, layoutDirection)
    val menuColors = menuPalette()
    val bodyStyle = menuTextStyle(14f, 20f, FontWeight.Normal, menuColors.text)
    val headerStyle = menuTextStyle(13f, 18f, FontWeight.Normal, menuColors.headerText)

    fun textWidthPx(text: String, style: TextStyle): Int {
        val layout = measurer.measure(
            text = text,
            style = style,
            softWrap = false,
            maxLines = 1,
            layoutDirection = layoutDirection,
            density = density,
            fontFamilyResolver = fontResolver,
        )
        return layout.size.width
    }

    // Keep the dismissal scrim stationary. Only the actual cards need compositing layers.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenW = constraints.maxWidth
        val marginPx = with(density) { 8.dp.roundToPx() }
        val minX = safeLeft + marginPx
        val maxX = (screenW - safeRight - marginPx).coerceAtLeast(minX + 1)
        val availableWidth = maxX - minX
        val rowPadStart = with(density) { 12.dp.toPx() }
        val iconSizePx = with(density) { 16.dp.toPx() }
        val iconGapPx = with(density) { 12.dp.toPx() }
        val chevronSpacePx = with(density) { 20.dp.toPx() }
        val padEndPx = with(density) { 12.dp.toPx() }

        fun cardWidthPx(list: List<MenuNode>, minWidth: Dp, maxWidth: Dp): Int {
            val maxPx = minOf(with(density) { maxWidth.toPx() }, availableWidth.toFloat())
            var widest = 0f
            for (node in list) {
                if (widest >= maxPx) break
                when (node) {
                    is MenuDivider -> Unit
                    is MenuAction -> {
                        val textW = textWidthPx(node.text, bodyStyle).toFloat()
                        widest = max(widest, rowPadStart + iconSizePx + iconGapPx + textW +
                            (if (node.chevron) chevronSpacePx else 0f) + padEndPx)
                    }
                    is MenuSub -> {
                        val textW = textWidthPx(node.text, bodyStyle).toFloat()
                        widest = max(widest, rowPadStart + iconSizePx + iconGapPx + textW + chevronSpacePx + padEndPx)
                    }
                }
            }
            val minPx = with(density) { minWidth.toPx() }
            return max(minPx, widest).coerceAtMost(maxPx.coerceAtLeast(1f)).roundToInt()
        }

        val badgeWidth = if (track.vip) {
            textWidthPx("VIP", headerStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .3.sp)) +
                with(density) { 11.dp.toPx() }
        } else 0f
        val headerW = rowPadStart + iconSizePx + iconGapPx + textWidthPx(track.name, headerStyle) + badgeWidth + padEndPx
        val mainWidthPx = max(
            cardWidthPx(nodes, TrackMenuMinWidth, TrackMenuMaxWidth),
            headerW.roundToInt().coerceAtMost(with(density) { TrackMenuMaxWidth.toPx() }.roundToInt())
        ).coerceAtMost(availableWidth)
        val mainWidth = with(density) { mainWidthPx.toDp() }
        val subWidthPx = openSub?.let { cardWidthPx(it.children, TrackMenuSubMinWidth, TrackMenuSubMaxWidth) } ?: 0
        val sides = menuSides(
            request.anchor, minX, maxX, mainWidthPx, subWidthPx,
            with(density) { 4.dp.roundToPx() }, marginPx, layoutDirection == LayoutDirection.Rtl,
        )
        // If there isn't room for two cards, keep the same origin and replace
        // the panel. A back command is available even without a hardware key.
        val subWidth = if (sides.inline) mainWidth else with(density) { subWidthPx.toDp() }

        // Scrim: any tap outside dismisses (Windows MenuFlyout light-dismiss).
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(request) {
                    detectTapGestures { dismiss() }
                }
        )

        val anchor = request.anchor
        val rowHeight = TrackMenuRowHeight
        val rowHeightPx = with(density) { rowHeight.roundToPx() }
        val mainScroll = rememberScrollState()

        Layout(
            modifier = Modifier.fillMaxSize(),
            content = {
                TrackMenuCard(
                    width = mainWidth,
                    scrollState = mainScroll,
                    header = track,
                    nodes = nodes,
                    openSubKey = renderedSubKey,
                    active = ready && !closingSub && openSubKey == null,
                    interactive = ready && !closingSub && !sides.inline,
                    canHoverSubmenu = max(sides.left - minX, maxX - sides.left - mainWidthPx) >=
                        with(density) { (TrackMenuSubMaxWidth + 4.dp).roundToPx() },
                    onClose = { dismiss() },
                    onToggleSub = { key, keyboard ->
                        if (pendingAction == null && !creatingPlaylist && !closingSub) {
                            keyboardSubmenu = keyboard
                            openSubKey = if (openSubKey == key) null else key
                            if (openSubKey != null) renderedSubKey = key
                        }
                    },
                )
                if (openSub != null) key(openSub.key) {
                    val children = if (sides.inline) {
                        listOf(MenuAction(MenuGlyph.Back, "返回", onClick = { openSubKey = null }), MenuDivider) +
                            openSub.children
                    } else openSub.children
                    TrackMenuCard(
                        modifier = Modifier.semantics { paneTitle = openSub.text },
                        width = subWidth,
                        header = null,
                        nodes = children,
                        openSubKey = null,
                        active = ready && openSubKey == openSub.key,
                        enteredByKeyboard = keyboardSubmenu,
                        onClose = { openSubKey = null },
                        onToggleSub = { _, _ -> },
                    )
                }
            },
        ) { measurables, constraints ->
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val verticalGap = with(density) { 6.dp.roundToPx() }

            val minY = safeTop + marginPx
            val maxY = h - safeBottom - marginPx
            val menuConstraints = Constraints(maxWidth = w, maxHeight = (maxY - minY).coerceAtLeast(1))
            val main = measurables[0].measure(menuConstraints)

            val x = sides.left
            var y = anchor.bottom.toInt() + verticalGap
            if (y + main.height > maxY) {
                y = anchor.top.toInt() - verticalGap - main.height
            }
            y = y.coerceIn(minY, max(minY, maxY - main.height))

            var subPlaceable: androidx.compose.ui.layout.Placeable? = null
            val subX = sides.childLeft
            var subY = 0
            if (measurables.size > 1 && openSub != null) {
                val sub = measurables[1].measure(menuConstraints)
                subPlaceable = sub
                // A separator is drawn inside its row. Only the header and real actions occupy
                // vertical space. Keep the submenu level with its parent even after scrolling.
                val rowIndex = nodes.filterNot { it is MenuDivider }.indexOf(openSub)
                val rowTop = y + (1 + rowIndex) * rowHeightPx - mainScroll.value
                subY = (if (sides.inline) y else rowTop).coerceIn(minY, max(minY, maxY - sub.height))
            }
            val verticalDirection = if (y < anchor.top) 1f else -1f
            val horizontalDirection = if (subX < x) 1f else -1f
            layout(w, h) {
                if (!sides.inline || openSubKey == null) main.placeWithLayer(x, y) {
                    alpha = motion.opacity
                    translationY = (1f - motion.reveal) * verticalDirection * revealPx
                }
                subPlaceable?.placeWithLayer(subX, subY) {
                    alpha = subMotion.opacity * motion.opacity
                    translationX = (1f - subMotion.reveal) * horizontalDirection * revealPx
                }
            }
        }

        if (creatingPlaylist) {
            NewPlaylistDialog(
                onCreate = { name, privateList -> vm.createPlaylist(name, privateList, track) },
                onCreated = { creatingPlaylist = false; dismiss() },
                onDismiss = { creatingPlaylist = false },
            )
        }
    }
}

@Composable
private fun TrackMenuCard(
    modifier: Modifier = Modifier,
    width: Dp,
    scrollState: ScrollState = rememberScrollState(),
    header: Track?,
    nodes: List<MenuNode>,
    openSubKey: String?,
    active: Boolean,
    interactive: Boolean = active,
    enteredByKeyboard: Boolean = false,
    canHoverSubmenu: Boolean = false,
    onClose: () -> Unit,
    onToggleSub: (String, Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val ambient = LocalMenuAmbient.current
    val dark = ambient.playerDark || LocalCirrusColors.current.isDark
    val flags = nodes.map { it is MenuSub || it is MenuAction && it.enabled }
    val hasBack = (nodes.firstOrNull() as? MenuAction)?.glyph == MenuGlyph.Back
    val keys = remember(flags, hasBack) { MenuNavigation(flags, initialIndex = if (hasBack) 1 else 0) }
    fun activate(index: Int) {
        if (!active) return
        when (val item = nodes.getOrNull(index)) {
            is MenuAction -> if (item.enabled) item.onClick()
            is MenuSub -> onToggleSub(item.key, true)
            else -> Unit
        }
    }
    val input = with(keys) {
        Modifier.menuContainer(
            active, onClose, hasParent = header == null, enteredByKeyboard = enteredByKeyboard,
            onSubmenu = { if (nodes.getOrNull(it) is MenuSub) activate(it) },
            onActivate = ::activate,
        )
    }
    MenuSurface(
        modifier = modifier
            .width(width)
            .shadow(
                elevation = 18.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.30f else 0.12f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.18f),
            ),
        shape = shape,
    ) {
        Column(Modifier.fillMaxWidth().then(input).verticalScroll(scrollState).padding(vertical = 2.dp)) {
            if (header != null) {
                TrackMenuHeaderRow(header)
            }
            nodes.forEachIndexed { index, node ->
                val divider = if (index == 0) header != null else nodes[index - 1] is MenuDivider
                when (node) {
                    is MenuDivider -> Unit
                    is MenuAction -> TrackMenuItemRow(
                        modifier = with(keys) { Modifier.menuRow(index) },
                        keyboardFocus = active && keys.cursorAt(index),
                        glyph = node.glyph,
                        text = node.text,
                        enabled = node.enabled,
                        chevron = node.chevron,
                        dividerAbove = divider,
                        highlighted = false,
                        onClick = { if (interactive) node.onClick() },
                    )
                    is MenuSub -> TrackMenuItemRow(
                        modifier = with(keys) { Modifier.menuRow(index) },
                        keyboardFocus = active && keys.cursorAt(index),
                        glyph = node.glyph,
                        text = node.text,
                        enabled = true,
                        chevron = true,
                        dividerAbove = divider,
                        highlighted = openSubKey == node.key,
                        onHover = if (interactive && canHoverSubmenu && openSubKey != node.key) {
                            { onToggleSub(node.key, false) }
                        } else null,
                        onClick = { if (interactive) onToggleSub(node.key, false) },
                    )
                }
            }
        }
    }
}

@Composable
private fun menuTextStyle(sizeDp: Float, lineHeightDp: Float, weight: FontWeight, color: Color): TextStyle {
    val family = androidx.compose.material3.LocalTextStyle.current.fontFamily
    return remember(sizeDp, lineHeightDp, weight, color, family) {
        TextStyle(
            fontFamily = family,
            fontSize = sizeDp.sp,
            lineHeight = lineHeightDp.sp,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            fontWeight = weight,
            color = color,
        )
    }
}

@Composable
private fun TrackMenuHeaderRow(track: Track) {
    val p = menuPalette()
    val style = menuTextStyle(13f, 18f, FontWeight.Normal, p.headerText)
    Row(
        modifier = Modifier.fillMaxWidth().height(TrackMenuRowHeight).padding(start = 40.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = track.name, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (track.vip) VipBadge(onArtwork = LocalMenuAmbient.current.playerDark, muted = track.copyrightUnavailable)
    }
}

@Composable
private fun TrackMenuItemRow(
    modifier: Modifier,
    keyboardFocus: Boolean,
    glyph: MenuGlyph,
    text: String,
    enabled: Boolean,
    chevron: Boolean,
    dividerAbove: Boolean,
    highlighted: Boolean,
    onHover: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    if (chevron) {
        val open by rememberUpdatedState(onHover)
        LaunchedEffect(interaction) {
            interaction.interactions.collectLatest { event ->
                if (event is HoverInteraction.Enter) {
                    delay(400)
                    open?.invoke()
                }
            }
        }
    }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val p = menuPalette()
    val dark = LocalMenuAmbient.current.playerDark || LocalCirrusColors.current.isDark
    val tint = if (enabled) p.text else p.disabledText
    val style = menuTextStyle(14f, 20f, FontWeight.Normal, tint)
    val fill by animateColorAsState(
        when {
            !enabled -> Color.Transparent
            pressed -> p.pillPressed
            hovered || highlighted -> p.pill
            else -> Color.Transparent
        },
        tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "menuItemFill",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(TrackMenuRowHeight)
            .semantics { if (chevron) stateDescription = if (highlighted) "已展开" else "已折叠" }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        if (dividerAbove) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(TrackMenuDividerHeight)
                    .background(p.divider)
            )
        }
        Box(
            Modifier.matchParentSize().padding(horizontal = 4.dp, vertical = 2.dp)
                .then(if (keyboardFocus) Modifier.fluentFocusOutline(ControlShape, dark) else Modifier)
                .background(fill, ControlShape),
        )
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (glyph != MenuGlyph.None) {
                MenuGlyphIcon(glyph, tint, Modifier.size(16.dp))
                Spacer(Modifier.width(12.dp))
            } else {
                Spacer(Modifier.width(28.dp))
            }
            Text(
                text = text,
                style = style,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (chevron) {
                Spacer(Modifier.width(8.dp))
                val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
                MenuGlyphIcon(MenuGlyph.ChevronRight, p.chevron, Modifier.size(10.dp).scale(direction, 1f))
            }
        }
    }
}

@Composable
internal fun MenuGlyphIcon(glyph: MenuGlyph, tint: Color, modifier: Modifier = Modifier) {
    when (glyph) {
        MenuGlyph.PlaylistAdd -> CirrusIcon(Glyphs.CollectionAdd, modifier = modifier, size = 16.dp, tint = tint)
        MenuGlyph.Artist -> CirrusIcon(Glyphs.Artist, modifier = modifier, size = 16.dp, tint = tint)
        MenuGlyph.Play -> CirrusIcon(Glyphs.Play, modifier = modifier, size = 15.dp, tint = tint)
        MenuGlyph.None -> Unit
        MenuGlyph.Back -> {
            val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
            CirrusIcon(Glyphs.ArrowLeft, modifier.scale(direction, 1f), size = 16.dp, tint = tint)
        }
        else -> Canvas(modifier) {
            val w = size.width
            val h = size.height
            val sw = 1.15.dp.toPx().coerceAtMost(w * 0.11f)
            fun pt(x: Float, y: Float) = Offset(x * w, y * h)
            when (glyph) {
                MenuGlyph.Album -> {
                    // Segoe Fluent "Album" (E93C): rounded square with a disc circle.
                    val stroke = Stroke(sw)
                    drawRoundRect(
                        color = tint,
                        topLeft = pt(0.12f, 0.12f),
                        size = Size(w * 0.76f, h * 0.76f),
                        cornerRadius = CornerRadius(w * 0.17f, w * 0.17f),
                        style = stroke,
                    )
                    drawCircle(color = tint, radius = w * 0.165f, center = pt(0.5f, 0.5f), style = stroke)
                }
                MenuGlyph.Source -> {
                    // Broadcast/antenna glyph used for "前往来源".
                    drawCircle(color = tint, radius = w * 0.075f, center = pt(0.5f, 0.40f))
                    drawLine(tint, pt(0.5f, 0.48f), pt(0.5f, 0.86f), sw, StrokeCap.Round)
                    val stroke = Stroke(sw, cap = StrokeCap.Round)
                    // plus thin rounded ends: drawLine uses 0 width; approximate with Stroke
                    for (r in floatArrayOf(0.19f, 0.35f)) {
                        val arcSize = Size(w * r * 2f, h * r * 2f)
                        val topLeft = Offset(w * (0.5f - r), h * (0.40f - r))
                        drawArc(tint, -48f, 96f, false, topLeft, arcSize, style = stroke)
                        drawArc(tint, 132f, 96f, false, topLeft, arcSize, style = stroke)
                    }
                }
                MenuGlyph.Share -> {
                    val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val share = Path().apply {
                        moveTo(.40f * w, .24f * h)
                        lineTo(.22f * w, .24f * h)
                        quadraticTo(.08f * w, .24f * h, .08f * w, .38f * h)
                        lineTo(.08f * w, .78f * h)
                        quadraticTo(.08f * w, .91f * h, .21f * w, .91f * h)
                        lineTo(.76f * w, .91f * h)
                        quadraticTo(.89f * w, .91f * h, .89f * w, .78f * h)
                        lineTo(.89f * w, .64f * h)
                        moveTo(.32f * w, .67f * h)
                        quadraticTo(.32f * w, .32f * h, .61f * w, .28f * h)
                        lineTo(.61f * w, .10f * h)
                        lineTo(.93f * w, .35f * h)
                        lineTo(.61f * w, .57f * h)
                        lineTo(.61f * w, .45f * h)
                        quadraticTo(.41f * w, .45f * h, .32f * w, .67f * h)
                        close()
                    }
                    drawPath(share, tint, style = stroke)
                }
                MenuGlyph.Link -> {
                    val stroke = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val left = Path().apply {
                        moveTo(0.46f * w, 0.30f * h)
                        lineTo(0.30f * w, 0.30f * h)
                        cubicTo(0.07f * w, 0.30f * h, 0.07f * w, 0.70f * h, 0.30f * w, 0.70f * h)
                        lineTo(0.46f * w, 0.70f * h)
                    }
                    val right = Path().apply {
                        moveTo(0.54f * w, 0.30f * h)
                        lineTo(0.70f * w, 0.30f * h)
                        cubicTo(0.93f * w, 0.30f * h, 0.93f * w, 0.70f * h, 0.70f * w, 0.70f * h)
                        lineTo(0.54f * w, 0.70f * h)
                    }
                    drawPath(left, tint, style = stroke)
                    drawPath(right, tint, style = stroke)
                }
                MenuGlyph.ChevronRight -> {
                    val path = Path().apply {
                        moveTo(0.34f * w, 0.20f * h)
                        lineTo(0.66f * w, 0.5f * h)
                        lineTo(0.34f * w, 0.80f * h)
                    }
                    drawPath(path, tint, style = Stroke(sw * 1.05f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                MenuGlyph.Plus -> {
                    val stroke = Stroke(sw * 1.1f, cap = StrokeCap.Round)
                    drawLine(tint, pt(0.5f, 0.16f), pt(0.5f, 0.84f), stroke.width, StrokeCap.Round)
                    drawLine(tint, pt(0.16f, 0.5f), pt(0.84f, 0.5f), stroke.width, StrokeCap.Round)
                }
                MenuGlyph.PlayNext, MenuGlyph.PlayLast -> {
                    val dim = tint.copy(alpha = 0.4f)
                    val bars = listOf(0.20f, 0.40f, 0.60f, 0.80f)
                    val solidIndex = if (glyph == MenuGlyph.PlayNext) 0 else 3
                    val left = 0.22f
                    for ((i, cy) in bars.withIndex()) {
                        drawLine(
                            color = if (i == solidIndex) tint else dim,
                            start = Offset(left * w, cy * h),
                            end = Offset(0.92f * w, cy * h),
                            strokeWidth = h * 0.10f,
                            cap = StrokeCap.Round,
                        )
                    }
                    val cy = if (glyph == MenuGlyph.PlayNext) 0.20f else 0.80f
                    val chev = Path().apply {
                        moveTo(0.08f * w, (cy - 0.09f) * h)
                        lineTo(0.20f * w, cy * h)
                        lineTo(0.08f * w, (cy + 0.09f) * h)
                    }
                    drawPath(chev, tint, style = Stroke(sw * 1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                else -> Unit
            }
        }
    }
}
