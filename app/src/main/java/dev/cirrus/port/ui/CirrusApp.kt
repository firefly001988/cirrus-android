package dev.cirrus.port.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.cirrus.port.AppTab
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.KeyboardShortcuts
import dev.cirrus.port.data.UserProfile
import dev.cirrus.port.PlaylistLibrary
import dev.cirrus.port.R
import dev.cirrus.port.Route
import dev.cirrus.port.ThemeMode
import kotlinx.coroutines.launch

/** The page stays mounted so the user's scroll position survives the drawer. */
internal val LocalPageVisible = compositionLocalOf { true }

// Upstream Drawer.xaml.cs: open cubic-bezier(0.4,0,0.4,1), close (0.6,0,0.4,1),
// see UpstreamMotion.kt.

@Composable
fun CirrusApp(vm: CirrusViewModel, onSystemBars: (Boolean, Boolean) -> Unit = { _, _ -> }) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (vm.themeMode) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val policy = rememberWindowEffects(vm.batterySaver)
    val view = LocalView.current
    val tooltip = remember(view) { FluentTooltipState(view) }
    val focus = LocalFocusManager.current
    LaunchedEffect(vm.showPlayer) {
        if (vm.showPlayer) {
            tooltip.dismiss()
            focus.clearFocus(force = true)
        }
    }
    CompositionLocalProvider(
        LocalAdvancedEffects provides policy.advanced,
        LocalHighTextContrast provides policy.highTextContrast,
        LocalFluentTooltip provides tooltip,
        LocalTrackNotice provides vm::showToast,
    ) {
        CirrusTheme(darkTheme = dark, displayFont = vm.displayFont) {
            NoticeWindow(vm) {
                var creatingPlaylist by remember { mutableStateOf(false) }
                BackHandler(enabled = vm.showPlayer) { vm.showPlayer = false }
                BackHandler(enabled = !vm.showPlayer && vm.backStack.isNotEmpty()) { vm.back() }

                BoxWithConstraints(Modifier.fillMaxSize().dismissTooltipOnInput(tooltip)) {
                    val density = LocalDensity.current
                    val direction = LocalLayoutDirection.current
                    val insets = WindowInsets.safeDrawing
                    val windowHeightPx = constraints.maxHeight
                    val windowWidthPx = constraints.maxWidth
                    val availableWidth = maxWidth - with(density) {
                        (insets.getLeft(this, direction) + insets.getRight(this, direction)).toDp()
                    }
                    val availableHeight = maxHeight - with(density) {
                        (insets.getTop(this) + insets.getBottom(this)).toDp()
                    }
                    val layout = adaptiveLayoutFor(availableWidth, availableHeight)
                    val titleControls = controlsInTitleBar(availableHeight - 48.dp)
                    val endControls = controlsAtTitleEnd(availableHeight - 48.dp)
                    val playerTransition = remember { PlayerTransition() }
                    val cover = rememberPlayerCover(vm.currentTrack, policy.advanced && vm.dynamicBackground)
                    val windowLayer = rememberBackdropLayer(vm.accountMenuOpen || vm.trackMenu != null)
                    // Record the shell without any part of the player. Its one
                    // acrylic surface samples the same page at every size.
                    val pageVisible by remember(playerTransition) {
                        derivedStateOf { playerTransition.progress.value < 1f }
                    }
                    val pageUnderPlayer = rememberBackdropLayer(vm.currentTrack != null && pageVisible)
                    CompositionLocalProvider(
                        LocalCompactLayout provides layout.isCompact,
                        LocalAdaptiveLayout provides layout,
                        LocalPlayerCover provides cover,
                        LocalPlayerTransition provides playerTransition,
                        LocalDirectionalListMotion provides vm.directionalListMotion,
                    ) {
                        Box(Modifier.fillMaxSize().recordBackdrop(windowLayer)) {
                            val covered = vm.showPlayer || vm.trackMenu != null || vm.accountMenuOpen
                            val blocked = if (covered) Modifier.clearAndSetSemantics { }
                                .focusProperties { canFocus = false } else Modifier
                            Box(Modifier.fillMaxSize().then(blocked)
                                .drawWithContent { if (pageVisible) drawContent() }
                                .recordBackdrop(pageUnderPlayer).windowInsetsPadding(insets)) {
                                CompositionLocalProvider(LocalPageVisible provides pageVisible) {
                                    NavigationShell(
                                        vm = vm,
                                        inline = supportsInlinePane(availableWidth),
                                        titleControls = titleControls,
                                        endControls = endControls,
                                        onCreatePlaylist = { creatingPlaylist = true },
                                    )
                                }
                            }
                            PlaybackFrames(vm) {
                                PlayerDrawer(vm, windowWidthPx, windowHeightPx, pageUnderPlayer, onSystemBars)
                            }
                        }

                        val ambient = if (vm.showPlayer && vm.trackMenu != null) {
                            MenuAmbient(true, vm.playerAmbientColors)
                        } else {
                            MenuAmbient(false, LocalAcrylicBackdrop.current.colors)
                        }
                        CompositionLocalProvider(
                            LocalOverlayBackdrop provides windowLayer,
                            LocalMenuAmbient provides ambient,
                        ) {
                            FluentTooltipLayer(tooltip)
                            if (vm.accountMenuOpen) AccountMenu(vm, titleControls, atEnd = endControls)
                            if (creatingPlaylist) {
                                NewPlaylistDialog(
                                    onCreate = { name, isPrivate ->
                                        vm.createPlaylist(name, isPrivate)
                                    },
                                    onDismiss = { creatingPlaylist = false },
                                )
                            }
                            vm.trackMenu?.let { request -> TrackContextMenu(vm, request) }
                            if (vm.showLogin) LoginDialog(vm)
                            if (vm.showLogoutConfirm) LogoutConfirmDialog(vm)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NavigationShell(
    vm: CirrusViewModel,
    inline: Boolean,
    titleControls: Boolean,
    onCreatePlaylist: () -> Unit,
    endControls: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var pinned by rememberSaveable { mutableStateOf(vm.prefs.getBoolean("sidebar_open", true)) }
    var overlay by remember(inline) { mutableStateOf(false) }
    // IME height can move the controls, but it must never change the selected pane state.
    val dock = animateFloatAsState(
        if (titleControls) 1f else 0f,
        tween(LAYOUT_IMPLICIT_MS, easing = FLYOUT_EASING), label = "navigationDock",
    )
    val endDock = animateFloatAsState(
        if (titleControls && endControls) 1f else 0f,
        tween(LAYOUT_IMPLICIT_MS, easing = FLYOUT_EASING), label = "navigationEndDock",
    )
    val toggleFocus = remember { FocusRequester() }
    val firstEntry = remember { FocusRequester() }
    val input = LocalFluentInput.current
    val expanded = inline && pinned || overlay
    var returnToToggle by remember { mutableStateOf(false) }
    fun closePane() {
        overlay = false
        returnToToggle = input.keyboardActive
    }
    val toggle: () -> Unit = {
        if (overlay) closePane()
        else if (inline) {
            pinned = !pinned
            vm.prefs.edit().putBoolean("sidebar_open", pinned).apply()
        } else {
            overlay = !overlay
        }
    }
    val station: () -> Unit = {
        if (!vm.isLoggedIn) {
            vm.showToast("请先登录网易云音乐账号")
        } else {
            scope.launch {
                vm.showToast("正在为你开启私人 FM…")
                try {
                    val songs = vm.api.getDailySongs().shuffled()
                    if (songs.isNotEmpty()) {
                        vm.playTracks(songs.take(20))
                        vm.showToast("私人 FM")
                    } else {
                        vm.showToast("暂时无法获取私人 FM 歌曲")
                    }
                } catch (e: Exception) {
                    vm.showToast(e.message ?: "无法启动私人 FM")
                }
            }
        }
    }
    BackHandler(enabled = overlay && !vm.showPlayer && vm.trackMenu == null && !vm.accountMenuOpen) { closePane() }
    val paneTransition = remember(inline) { MutableTransitionState(false) }
    paneTransition.targetState = overlay
    val showingPane = overlay || !paneTransition.isIdle
    val player = LocalPlayerTransition.current
    SideEffect { player?.paneVisible = showingPane }
    val underPane = rememberBackdropLayer(showingPane)
    val canReveal = !expanded && paneTransition.isIdle && !vm.showPlayer &&
        !vm.accountMenuOpen && vm.trackMenu == null && LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(vm.backStack.lastOrNull() ?: vm.currentTab, vm.showPlayer) { overlay = false }
    LaunchedEffect(overlay, paneTransition.isIdle, returnToToggle) {
        if (!paneTransition.isIdle) return@LaunchedEffect
        if (overlay && input.keyboardActive) firstEntry.requestFocus()
        if (!overlay && returnToToggle && input.keyboardActive) toggleFocus.requestFocus()
        returnToToggle = false
    }
    Box(Modifier.fillMaxSize()
        .revealOnEdgeHover(canReveal) { overlay = true }
        .onPreviewKeyEvent {
            if (overlay && (it.key == Key.Escape || it.isAltPressed && it.key == Key.DirectionLeft)) {
                if (it.type == KeyEventType.KeyDown) closePane()
                true
            } else false
        },
    ) {
        Box(Modifier.fillMaxSize().recordBackdrop(underPane)) {
            NavigationControls(vm, dock, endDock, expanded, toggle, toggleFocus)
            Row(Modifier.fillMaxSize().padding(top = 48.dp)) {
                LeftRail(vm, dock, station)
                // Reveal a fixed-width pane. Letting the children reflow on every frame caused
                // playlist names and the heart card to jump as the clip moved across them.
                if (inline) {
                    AnimatedVisibility(visible = pinned, enter = paneEnter(), exit = paneExit()) {
                        QuickAccessView(vm, onCreatePlaylist, Modifier.width(QuickAccessWidth).fillMaxHeight())
                    }
                }
                val content = if (overlay) Modifier.clearAndSetSemantics { } else Modifier
                ContentCard(vm, Modifier.weight(1f).fillMaxHeight().then(content))
            }
        }
        if (showingPane) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { closePane() } })
            Box(Modifier.fillMaxSize().padding(start = RailWidthCompact, top = 48.dp).padding(8.dp)) {
                AnimatedVisibility(visibleState = paneTransition, enter = paneEnter(), exit = paneExit()) {
                    AcrylicSurface(
                        modifier = Modifier.width(QuickAccessWidth)
                            .temporaryPane(::closePane)
                            .shadow(12.dp, CardShape)
                            .pointerInput(Unit) { detectTapGestures { } },
                        source = underPane,
                    ) {
                        QuickAccessView(
                            vm, { overlay = false; onCreatePlaylist() },
                            Modifier.fillMaxWidth().focusRequester(firstEntry),
                        )
                    }
                }
            }
        }
    }
}

private fun paneEnter() = expandHorizontally(
    animationSpec = tween(SPLITVIEW_PANE_MS, easing = SPLITVIEW_PANE_EASING), expandFrom = Alignment.Start,
)
private fun paneExit() = shrinkHorizontally(
    animationSpec = tween(SPLITVIEW_PANE_MS, easing = SPLITVIEW_PANE_EASING), shrinkTowards = Alignment.Start,
)

@Composable
private fun NavigationControls(
    vm: CirrusViewModel,
    dock: State<Float>,
    endDock: State<Float>,
    expanded: Boolean,
    onToggle: () -> Unit,
    toggleFocus: FocusRequester,
) {
    val colors = LocalCirrusColors.current
    val compact = LocalCompactLayout.current
    val hasBack = vm.backStack.isNotEmpty()
    val back by animateFloatAsState(
        if (hasBack) 1f else 0f, tween(SIDEBAR_STATE_MS, easing = FLYOUT_EASING), label = "backSlot",
    )
    BoxWithConstraints(Modifier.fillMaxSize().zIndex(1f)) {
        val width = maxWidth
        val positions by remember(width, dock, endDock) {
            derivedStateOf { navigationPositions(width, dock.value, endDock.value, back) }
        }
        fun Modifier.controlOffset(select: (NavigationPositions) -> androidx.compose.ui.unit.DpOffset) =
            offset {
                val point = select(positions)
                IntOffset(point.x.roundToPx(), point.y.roundToPx())
            }.graphicsLayer { alpha = positions.opacity }
        val endReserve = if (endDock.value < .5f) 8.dp else if (hasBack) 142.dp else 102.dp
        Row(
            Modifier.offset { IntOffset(positions.brand.roundToPx(), 0) }.height(48.dp)
                .widthIn(max = (width - positions.brand - endReserve).coerceAtLeast(26.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_art),
                contentDescription = "Cirrus",
                modifier = Modifier.size(if (compact) 26.dp else 30.dp).clip(ControlShape),
            )
            Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
            Text(
                "Cirrus", modifier = Modifier.clearAndSetSemantics { }, color = colors.textPrimary, fontSize = if (compact) 17.sp else 19.sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.controlOffset { it.toggle }.focusRequester(toggleFocus)) { PaneToggle(expanded, onToggle) }
        AnimatedVisibility(
            visible = hasBack,
            modifier = Modifier.controlOffset { it.back },
            enter = fadeIn(tween(SIDEBAR_STATE_MS)),
            exit = fadeOut(tween(SIDEBAR_STATE_MS)),
        ) { BackButton(vm) }
        Box(Modifier.controlOffset { it.avatar }) { AccountButton(vm, 48.dp) }
    }
}

@Composable
private fun AccountButton(vm: CirrusViewModel, size: Dp) {
    val colors = LocalCirrusColors.current
    val input = remember { MutableInteractionSource() }
    val keyboard = LocalFluentInput.current
    val focus = remember { FocusRequester() }
    var originalPage by remember { mutableStateOf<Any?>(null) }
    LaunchedEffect(vm.accountMenuOpen, vm.showLogin, vm.showLogoutConfirm) {
        if (vm.accountMenuOpen) {
            originalPage = vm.backStack.lastOrNull() ?: vm.currentTab
        } else if (!vm.showLogin && !vm.showLogoutConfirm && originalPage != null) {
            // Wait for any follow-up dialog to close. Navigation to the user
            // page or settings should keep focus on that new destination.
            withFrameNanos { }
            if (keyboard.keyboardActive && !vm.showPlayer && originalPage == (vm.backStack.lastOrNull() ?: vm.currentTab)) {
                focus.requestFocus()
            }
            originalPage = null
        }
    }
    Box(
        modifier = Modifier.size(size).focusRequester(focus)
            .fluentTooltip(vm.profile?.nickname ?: "账号", input, enabled = !vm.accountMenuOpen)
            .fluentFocusRing(input)
            .fluentSubtleFill(input)
            .clip(ControlShape)
            .fluentSpaceKey(input) { vm.accountMenuOpen = !vm.accountMenuOpen }
            .clickable(input, indication = null, role = Role.Button) { vm.accountMenuOpen = !vm.accountMenuOpen }
            .semantics { contentDescription = "账号" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.controlFill)
                .border(1.dp, colors.controlStroke, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (vm.isLoggedIn && vm.profile != null) {
                CirrusImage(vm.profile?.avatarUrl.orEmpty(), vm.profile?.nickname, Modifier.fillMaxSize(), ContentScale.Crop)
            } else {
                MenuSvgIcon(R.drawable.menu_account, 20.dp)
            }
        }
    }
}

@Composable
private fun PaneToggle(expanded: Boolean, onToggle: () -> Unit) {
    val input = remember { MutableInteractionSource() }
    val description = if (expanded) "收起侧栏" else "展开侧栏"
    Icon(
        Icons.Rounded.Menu,
        contentDescription = description,
        tint = LocalCirrusColors.current.textPrimary,
        modifier = Modifier.size(40.dp).fluentTooltip(description, input)
            .fluentFocusRing(input).fluentSubtleFill(input).clip(ControlShape)
            .fluentSpaceKey(input, onClick = onToggle)
            .clickable(input, indication = null, role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .padding(11.dp),
    )
}

@Composable
private fun BackButton(vm: CirrusViewModel) {
    val input = remember { MutableInteractionSource() }
    Icon(
        Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = "返回上一页",
        tint = LocalCirrusColors.current.textPrimary,
        modifier = Modifier.size(40.dp).fluentTooltip("返回上一页", input)
            .fluentFocusRing(input).fluentSubtleFill(input).clip(ControlShape)
            .fluentSpaceKey(input) { vm.back() }
            .clickable(input, indication = null, role = Role.Button) { vm.back() }
            .padding(11.dp),
    )
}

@Composable
private fun LeftRail(
    vm: CirrusViewModel,
    dock: State<Float>,
    onStation: () -> Unit,
) {
    val compact = LocalCompactLayout.current
    val atRoot = vm.backStack.isEmpty()
    val stops = remember { List(AppTab.entries.size) { FocusRequester() } }
    BoxWithConstraints(Modifier.width(RailWidthExpanded).fillMaxHeight()) {
        val dense = controlsAtTitleEnd(maxHeight)
        val gap = if (dense) 2.dp else 4.dp
        val buttonHeight = when {
            dense -> ((maxHeight - 16.dp - gap * 4) / 6).coerceIn(40.dp, SIDEBAR_BUTTON_SIZE)
            compact -> 52.dp
            else -> SIDEBAR_BUTTON_SIZE
        }
        val iconSize = SIDEBAR_ICON_SIZE
        val reserved = 154.dp * (1f - dock.value)
        val start = maxOf(reserved, (maxHeight - buttonHeight * 6 - gap * 4) / 2, 8.dp)
        val stationGap = (maxHeight - start - buttonHeight * 6 - gap * 4 - 8.dp).coerceAtLeast(0.dp)
        Column(
            modifier = Modifier.fillMaxSize().padding(top = start, bottom = 8.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Only the five destinations share fixed gaps. The station uses the remaining
            // height, so a zero-height spacer must not introduce two more gaps.
            Column(Modifier.selectableGroup().focusGroup(), verticalArrangement = Arrangement.spacedBy(gap)) {
                AppTab.entries.forEachIndexed { index, tab ->
                    val icon = when (tab) {
                        AppTab.Search -> R.drawable.menu_search
                        AppTab.ForYou -> R.drawable.menu_for_you
                        AppTab.Browse -> R.drawable.menu_browse
                        AppTab.Library -> R.drawable.menu_library
                        AppTab.CloudDrive -> R.drawable.menu_cloud_drive
                    }
                    RailButton(
                        icon, tab.label, atRoot && vm.currentTab == tab, SIDEBAR_BUTTON_SIZE, buttonHeight, iconSize,
                        modifier = Modifier.railNavigation(stops, index),
                    ) { vm.selectTab(tab) }
                }
            }
            Spacer(Modifier.height(stationGap))
            RailButton(R.drawable.menu_station, "私人FM", null, SIDEBAR_BUTTON_SIZE, buttonHeight, iconSize, onClick = onStation)
        }
    }
}

/** Translation of `Controls/QuickAccessView.xaml`: FavList card, playlists header, playlist rows. */
@Composable
internal fun QuickAccessView(
    vm: CirrusViewModel,
    onCreatePlaylist: () -> Unit,
    modifier: Modifier = Modifier,
    owner: UserProfile? = vm.profile.takeIf { vm.isLoggedIn },
    library: PlaylistLibrary = vm.playlistLibrary,
) {
    val colors = LocalCirrusColors.current
    val favoriteInput = remember { MutableInteractionSource() }
    val openLiked: () -> Unit = { if (vm.isLoggedIn) vm.openLikedPlaylist() else vm.showLogin = true }
    Column(modifier) {
        // FavList button: Margin 8, 48×48 gradient #33E0FF -> #0070CC with 36 dp avatar.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .clip(ControlShape)
                .background(colors.cardFill)
                .border(1.dp, colors.cardStroke, ControlShape)
                .fluentFocusRing(favoriteInput).fluentSubtleFill(favoriteInput)
                .fluentSpaceKey(favoriteInput, onClick = openLiked)
                .clickable(favoriteInput, indication = null, role = Role.Button, onClick = openLiked)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        Brush.linearGradient(listOf(Color(0xCC33E0FF), Color(0xCC0070CC)))
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.card),
                    contentAlignment = Alignment.Center,
                ) {
                    if (owner != null) {
                        CirrusImage(owner.avatarUrl, owner.nickname, Modifier.fillMaxSize(), ContentScale.Crop)
                    } else {
                        MenuSvgIcon(R.drawable.menu_account, 22.dp)
                    }
                }
            }
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Text("我喜欢的音乐", color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = owner?.nickname ?: if (vm.isLoggedIn) "" else "登录后同步歌单",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (owner != null) {
            QuickPlaylistSections(vm, owner.userId, library, onCreatePlaylist) { playlist ->
                vm.push(Route.Playlist(playlist.id, playlist))
            }
        }
    }
}

@Composable
private fun RailButton(
    iconRes: Int,
    label: String,
    selected: Boolean?,
    width: Dp,
    height: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalCirrusColors.current
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    // SidebarMenuButton.xaml has separate pointer and selection brushes. Interpolating an
    // opaque swatch to transparent black in Oklab darkens the intermediate frames.
    val highlight by animateFloatAsState(
        targetValue = if (selected == true) 1f else 0f,
        animationSpec = tween(SIDEBAR_STATE_MS, easing = LinearEasing),
        label = "railSelectionOpacity",
    )
    val pointerAlpha by animateFloatAsState(
        if (pressed) .07f else if (hovered) .04f else 0f,
        tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "railPointer",
    )
    val scale = LocalDensity.current.fontScale
    val iconOnly = height < 44.dp && scale > 1.25f || scale > 1.55f
    val caption = if (height < 44.dp || scale > 1.2f) 10.sp else 11.sp
    Column(
        modifier = modifier
            .size(width = width, height = height)
            .clip(shape)
            .drawBehind {
                drawRect(colors.selectedRail, alpha = highlight)
                if (pointerAlpha > 0f) drawRect(colors.textPrimary.copy(alpha = pointerAlpha))
            }
            .border(
                if (colors.highContrast && selected == true) 2.dp else 1.dp,
                when {
                    colors.highContrast && selected == true -> colors.accent
                    hovered || pressed -> colors.cardStroke
                    else -> Color.Transparent
                },
                shape,
            )
            .fluentTooltip(if (iconOnly) label else null, interaction)
            .fluentFocusRing(interaction, shape)
            .fluentSpaceKey(interaction, onClick = onClick)
            .clickable(
                interactionSource = interaction, indication = null,
                role = if (selected == null) Role.Button else Role.Tab, onClick = onClick,
            )
            .semantics {
                if (selected != null) this.selected = selected
                if (iconOnly) contentDescription = label
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MenuSvgIcon(iconRes, iconSize)
        if (!iconOnly) {
            Spacer(Modifier.height(if (height < 44.dp) 1.dp else 4.dp))
            Text(
                text = label,
                color = colors.textPrimary.copy(alpha = .8f),
                fontSize = caption, lineHeight = if (height < 44.dp) 12.sp else 14.sp,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class NavigationPage(val key: Any, val depth: Int)

@Composable
private fun ContentCard(vm: CirrusViewModel, modifier: Modifier = Modifier) {
    val colors = LocalCirrusColors.current
    val compact = LocalCompactLayout.current
    val shape = RoundedCornerShape(topStart = 8.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.cardFill)
            .border(1.dp, colors.cardStroke, shape),
    ) {
        val player = LocalPlayerTransition.current
        val navDensity = LocalDensity.current.density
        val current = vm.backStack.lastOrNull() ?: vm.currentTab
        // Keep depth with each transition state. Updating a remembered stack size in an effect
        // used to change the direction while an outgoing page was still moving.
        AnimatedContent(
            targetState = NavigationPage(current, vm.backStack.size),
            transitionSpec = {
                val from = initialState.key
                val to = targetState.key
                val forward = if (from is AppTab && to is AppTab) {
                    to.ordinal >= from.ordinal
                } else {
                    targetState.depth >= initialState.depth
                }
                slideNavigationEnter(forward, navDensity) togetherWith slideNavigationExit(forward, navDensity)
            },
            label = "pageTransition",
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val key = page.key
            val listBackdrop = rememberBackdropLayer()
            CompositionLocalProvider(
                LocalPageBackdrop provides listBackdrop,
                LocalScrollBarPlayer provides if (vm.currentTrack != null) LocalPlayerTransition.current else null,
            ) {
                when (key) {
                    is AppTab -> when (key) {
                        AppTab.Search -> SearchScreen(vm)
                        AppTab.ForYou -> ForYouScreen(vm)
                        AppTab.Browse -> BrowseScreen(vm)
                        AppTab.Library -> LibraryScreen(vm)
                        AppTab.CloudDrive -> CloudDriveScreen(vm)
                    }
                    is Route -> when (key) {
                        is Route.SearchResults -> SearchResultsScreen(vm, key.keyword)
                        is Route.Playlist -> PlaylistDetailScreen(vm, key)
                        is Route.Album -> AlbumDetailScreen(vm, key)
                        is Route.Artist -> ArtistDetailScreen(vm, key)
                        is Route.User -> ProfileScreen(vm, key)
                        is Route.Chart -> ChartScreen(vm, key)
                        is Route.UserChart -> UserChartScreen(vm, key)
                        Route.Settings -> SettingsScreen(vm)
                    }
                }
            }
        }

        if (player != null && vm.currentTrack != null) {
            // The page reserves only an anchor. The actual controls and the
            // cover belong to the player and never change parents on close.
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .padding(horizontal = if (compact) 8.dp else 32.dp, vertical = 0.dp)
                    .padding(bottom = if (compact) 10.dp else 16.dp)
                    .widthIn(max = 936.dp).fillMaxWidth().height(60.dp)
                    .onGloballyPositioned { player.dock = it.coverBounds() },
            )
        }
    }
}

/** One live acrylic card. During expansion its bounds, not its child icons,
 * stretch. Width breakpoints always refer to the destination dock size. */
@Composable
internal fun PlayerDock(
    vm: CirrusViewModel,
    source: BackdropLayer?,
    transition: PlayerTransition,
    viewportWidth: Int,
    blocked: Boolean,
) {
    val track = vm.currentTrack ?: return
    val dock = transition.dock
    if (dock.isEmpty) return
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val colors = LocalCirrusColors.current
    val playback = vm.playback
    // PlaybackControlBar.xaml.cs pointer hover: artwork 48->68 (500ms enter / 400ms exit),
    // track info Offset.X 60->80. The timeline stays mounted and shares this reversible clock.
    // The expanded timeline is a sibling of the clickable row. A row exit
    // must never cancel or pin the surface's own hover while crossing it.
    val surface = remember { MutableInteractionSource() }
    val pointer = remember { MutableInteractionSource() }
    val over by surface.collectIsHoveredAsState()
    var scrubbing by remember(track.id) { mutableStateOf(false) }
    val length = playback.durationMs.takeIf { it > 0 } ?: track.durationMs
    var held by remember(track.id, length) { mutableStateOf<Long?>(null) }
    val hovered = (over || scrubbing || held != null) && !blocked
    val hoverMs = if (hovered) MINI_HOVER_ENTER_MS else MINI_HOVER_EXIT_MS
    val hoverSpec = tween<Float>(hoverMs, easing = FLYOUT_EASING)
    val hoverProgress by animateFloatAsState(if (hovered) 1f else 0f, hoverSpec, label = "miniHover")
    val artOffsetY = MINI_HOVER_ART_OFFSET_Y * hoverProgress

    val width = with(density) { dock.width.toDp() }
    val compact = width <= 400.dp
    val extended = width > 600.dp
    val spaceForLike = width >= 260.dp
    val coverSize = if (compact) 42.dp else 48.dp
    val geometry = miniTimelineGeometry(coverSize, hoverProgress)
    val bar = dock.copy(top = dock.top - with(density) { geometry.surfaceLift.roundToPx() })
    val artwork = with(density) {
        val side = coverSize.roundToPx()
        val lift = artOffsetY.toPx()
        val left = if (direction == LayoutDirection.Ltr) dock.left + 6.dp.roundToPx()
            else dock.right - 6.dp.roundToPx() - side
        val top = dock.top + kotlin.math.round((dock.height - side) / 2f) + lift
        Rect(left, top, left + side - lift, top + side - lift)
    }
    SideEffect {
        transition.bar = bar
        transition.source = artwork
    }
    val interaction = if (blocked) Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false }
        else Modifier.hoverable(surface).holdToSeek(
            track.id, length, { playback.positionMs }, { held = it }, playback::seekTo,
        )
    AcrylicSurface(
        source = source,
        tintOverride = playerBarTint(colors.isDark),
        modifier = Modifier.playerFrame(transition, bar).then(interaction),
        shape = CardShape,
    ) {
        Box(Modifier.fillMaxSize()) {
            PlayerTimeline(
                vm, track,
                modifier = Modifier.align(Alignment.TopStart).zIndex(1f)
                    .dockControls(transition, timeline = true)
                    .padding(start = geometry.start, end = geometry.end, top = geometry.top),
                trackColor = androidx.compose.ui.graphics.lerp(colors.stroke, colors.strokeStrong, hoverProgress),
                progressColor = colors.accent,
                mini = geometry,
                interactive = hovered,
                heldPosition = held,
                onPreview = { scrubbing = it != null },
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .width(width)
                    .height(60.dp)
                    .dockControls(transition)
                    .playerSwipe(opening = true) { vm.showPlayer = true }
                    .playerFocusTarget(mini = true)
                    .fluentFocusRing(pointer, CardShape)
                    .fluentSpaceKey(pointer) { vm.showPlayer = true }
                    .clickable(interactionSource = pointer, indication = null, role = Role.Button) {
                        vm.showPlayer = true
                    }
                    .semantics { contentDescription = "打开播放页" }
                    .padding(start = 6.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.size(coverSize))
                // PlaybackControlBar.xaml: AlbumArtworkBorder Margin 6, TrackInfoPanel Margin 60.
                Spacer(Modifier.width(geometry.textStart - coverSize - 6.dp))
                Column(
                    Modifier.weight(1f).dockCaption(transition, viewportWidth).padding(end = 4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = track.name,
                            color = colors.textPrimary,
                            fontSize = if (compact) 13.sp else 14.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (track.vip) VipBadge()
                    }
                    Spacer(Modifier.height(1.dp))
                    Text(
                        text = held?.let { "${mediaTime(it)} / ${mediaTime(length)}" } ?: track.artistsText,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // PlaybackControlBar.xaml Full state: like(36) prev(36) play(48) next(36)
                // + mode(36) volume(36) more(36), spacing 4.
                if (spaceForLike) LikeButton(
                    liked = vm.isLiked(track.id),
                    onClick = { vm.toggleLike(track) },
                    buttonSize = if (compact) 32.dp else 36.dp,
                )
                FluentIconButton(
                    glyph = Glyphs.Rewind,
                    onClick = { playback.previous() },
                    buttonSize = if (compact) 32.dp else 36.dp,
                    glyphSize = if (compact) 17.dp else 20.dp,
                    tint = colors.textPrimary,
                    description = "上一曲", tooltip = KeyboardShortcuts.hint("上一曲", KeyboardShortcuts.ACTION_PREVIOUS),
                )
                FluentIconButton(
                    glyph = if (playback.isPlaying) Glyphs.Pause else Glyphs.Play,
                    onClick = { playback.togglePlayPause() },
                    buttonSize = if (compact) 40.dp else 48.dp,
                    glyphSize = if (compact) 23.dp else 28.dp,
                    tint = colors.textPrimary,
                    description = if (playback.isPlaying) "暂停" else "播放",
                    tooltip = KeyboardShortcuts.hint(if (playback.isPlaying) "暂停" else "播放", KeyboardShortcuts.ACTION_PLAY_PAUSE),
                )
                FluentIconButton(
                    glyph = Glyphs.FastForward,
                    onClick = { playback.next() },
                    buttonSize = if (compact) 32.dp else 36.dp,
                    glyphSize = if (compact) 17.dp else 20.dp,
                    tint = colors.textPrimary,
                    description = "下一曲", tooltip = KeyboardShortcuts.hint("下一曲", KeyboardShortcuts.ACTION_NEXT),
                )
                if (extended) {
                    Spacer(Modifier.width(4.dp))
                    FluentIconButton(
                        glyph = playModeIcon(playback.mode),
                        onClick = {
                            playback.cycleMode()
                            vm.showToast(playModeLabel(playback.mode))
                        },
                        buttonSize = 36.dp,
                        glyphSize = 17.dp,
                        tint = colors.textSecondary,
                        description = "切换播放模式",
                    )
                    AudioPanelButton(vm, inPlayer = false, color = colors.textSecondary, size = 36.dp)
                    var moreAnchor by remember { mutableStateOf(Rect.Zero) }
                    FluentIconButton(
                        glyph = Glyphs.MoreHorizontal,
                        onClick = { vm.openTrackMenu(track, moreAnchor, fromPlayer = true) },
                        buttonSize = 36.dp,
                        glyphSize = 17.dp,
                        tint = colors.textSecondary,
                        description = "更多操作",
                        modifier = Modifier.onGloballyPositioned { moreAnchor = it.boundsInWindow() },
                    )
                }
            }
        }
    }
}
