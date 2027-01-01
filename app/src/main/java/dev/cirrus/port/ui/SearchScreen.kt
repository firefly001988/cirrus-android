package dev.cirrus.port.ui

import android.graphics.Rect
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaybackSource
import dev.cirrus.port.Route
import dev.cirrus.port.SourceKind
import dev.cirrus.port.TextInputState
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.HotSearch
import dev.cirrus.port.data.PlaylistRef
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.attempt
import dev.cirrus.port.data.formatPlayCount
import dev.cirrus.port.data.objects
import dev.cirrus.port.data.parseAlbum
import dev.cirrus.port.data.parseArtist
import dev.cirrus.port.data.parsePlaylist
import dev.cirrus.port.data.tracksWithPrivileges
import kotlinx.coroutines.delay
import org.json.JSONObject

internal enum class SearchCategory(val label: String, val type: Int) {
    General("综合", 1018), Songs("歌曲", 1), Playlists("歌单", 1000),
    Albums("专辑", 10), Artists("表演者", 100),
}

internal data class SearchData(
    val songs: List<Track> = emptyList(),
    val playlists: List<PlaylistRef> = emptyList(),
    val albums: List<AlbumRef> = emptyList(),
    val artists: List<ArtistRef> = emptyList(),
) {
    val isEmpty: Boolean get() = songs.isEmpty() && playlists.isEmpty() && albums.isEmpty() && artists.isEmpty()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchScreen(
    vm: CirrusViewModel,
    suggest: suspend (String) -> List<String> = vm.api::getSearchSuggestions,
    loadHot: suspend () -> List<HotSearch> = { vm.api.getHotSearch() },
) {
    val colors = LocalCirrusColors.current
    val compact = LocalCompactLayout.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var history by remember {
        mutableStateOf(
            vm.prefs.getString("search_history", "").orEmpty()
                .split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        )
    }
    val hotLoader = rememberLoader(Unit, load = loadHot)
    val hot = (hotLoader.state as? LoadState.Success)?.value?.take(20).orEmpty()

    fun saveHistory(items: List<String>) {
        history = items
        vm.prefs.edit().putString("search_history", items.joinToString("\n")).apply()
    }

    fun openResults(raw: String) {
        val keyword = raw.trim()
        if (keyword.isEmpty()) return
        query = TextFieldValue(keyword, TextRange(keyword.length))
        saveHistory((listOf(keyword) + history.filterNot { it.equals(keyword, ignoreCase = true) }).take(12))
        focusManager.clearFocus()
        keyboard?.hide()
        vm.push(Route.SearchResults(keyword))
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight)
                    .padding(horizontal = if (compact) 20.dp else 32.dp, vertical = 28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.widthIn(max = 800.dp).fillMaxWidth().padding(bottom = if (compact) 56.dp else 90.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 20.dp),
                ) {
                    Text(
                        text = "Cirrus",
                        color = colors.textPrimary,
                        fontSize = 40.sp,
                        lineHeight = 48.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp,
                    )
                    SearchField(
                        query, local = remember(query.text, history, hot) { searchSuggestions(query.text, history, hot) },
                        suggest = suggest,
                        onChange = { query = it }, onSubmit = ::openResults,
                    )

                    if (hot.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "热门搜索",
                                color = colors.textSecondary,
                                fontSize = if (compact) 17.sp else 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                hot.forEach { item ->
                                    FluentChip(item.keyword) { openResults(item.keyword) }
                                }
                            }
                        }
                    }

                    if (history.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "搜索历史",
                                    color = colors.textSecondary,
                                    fontSize = if (compact) 17.sp else 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                LinkButton("清空", { saveHistory(emptyList()) })
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                history.forEach { keyword ->
                                    FluentChip(keyword) { openResults(keyword) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Immediate, offline matches while the keyword request is pending. */
internal fun searchSuggestions(query: String, history: List<String>, hot: List<HotSearch>): List<String> {
    val key = query.trim()
    if (key.isEmpty()) return emptyList()
    return (history + hot.map { it.keyword })
        .filter { it.contains(key, ignoreCase = true) && !it.equals(key, ignoreCase = true) }
        .distinctBy { it.lowercase() }
        .sortedByDescending { it.startsWith(key, ignoreCase = true) }
        .take(5)
}

internal fun mergeSearchSuggestions(local: List<String>, online: List<String>): List<String> =
    (online + local).asSequence().map { it.trim() }.filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }.take(8).toList()

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchField(
    query: TextFieldValue,
    local: List<String>,
    suggest: suspend (String) -> List<String>,
    onChange: (TextFieldValue) -> Unit,
    onSubmit: (String) -> Unit,
) {
    val colors = LocalCirrusColors.current
    val focusRequester = remember { FocusRequester() }
    val input = remember { MutableInteractionSource() }
    val hovered by input.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val keyword = query.text.trim()
    var dismissed by remember(query.text) { mutableStateOf(false) }
    var online by remember(keyword) { mutableStateOf<List<String>?>(null) }
    // Previewing a row must neither issue another search nor replace the
    // original selection. Freeze the choices while using the arrow keys.
    var preview by remember(query.text) { mutableStateOf<List<String>?>(null) }
    var choice by remember(query.text) { mutableIntStateOf(-1) }
    val suggestions = preview ?: remember(local, online) { mergeSearchSuggestions(local, online.orEmpty()) }
    val activeQuery = focused && !dismissed && keyword.isNotEmpty()
    LaunchedEffect(keyword, activeQuery) {
        if (!activeQuery || online != null) return@LaunchedEffect
        delay(500)
        online = attempt { suggest(keyword) }
    }
    val view = LocalView.current
    val density = LocalDensity.current
    val visibleFrame = remember { Rect() }
    val rowHeight = maxOf(40.dp, with(density) { 20.sp.toDp() + 12.dp })
    var visibleRows by remember { mutableIntStateOf(6) }
    val suggestionHeight = (rowHeight + 2.dp) * visibleRows + 6.dp
    val open = activeQuery && (suggestions.isNotEmpty() || online != null)
    fun dismiss() {
        choice = -1
        preview = null
        dismissed = true
    }
    fun submit() {
        val selected = if (open) suggestions.getOrNull(choice) else null
        dismiss()
        onSubmit(selected ?: query.text)
    }
    BackHandler(enabled = open, onBack = ::dismiss)
    val fill by animateColorAsState(
        targetValue = when {
            focused -> if (colors.isDark) Color(0xFF1F1F1F) else Color.White
            hovered -> colors.controlFillSecondary
            else -> colors.controlFill
        },
        animationSpec = tween(CONTROL_STATE_MS, easing = FLYOUT_EASING),
        label = "searchFieldFill",
    )
    val underline by animateColorAsState(
        if (focused) colors.accent else colors.textSecondary,
        tween(CONTROL_STATE_MS, easing = FLYOUT_EASING),
        label = "searchFieldStroke",
    )
    DisposableEffect(Unit) {
        onDispose { if (focused) TextInputState.focused = false }
    }
    val placeholder = "搜索歌曲、歌单、专辑、表演者"
    val type = MaterialTheme.typography.bodyLarge.copy(color = colors.textPrimary, fontSize = 16.sp, lineHeight = 22.sp)
    // Use a decoration box so the leading icon and the full control height can focus
    // the editor. Clearing keeps the caret in place and the IME ready for input.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val anchorWidth = maxWidth
        val chosen = preview?.getOrNull(choice)
        BasicTextField(
            value = chosen?.let { TextFieldValue(it, TextRange(it.length)) } ?: query,
            onValueChange = {
                // Some IMEs echo the preview with a new composing/selection
                // range. Only a real edit should replace the typed prefix.
                if (chosen == null || it.text != chosen) {
                    choice = -1
                    preview = null
                    onChange(it)
                }
            },
            interactionSource = input,
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
                .onFocusChanged {
                    if (it.isFocused && !focused) dismissed = false
                    if (!it.isFocused) {
                        choice = -1
                        preview = null
                    }
                    focused = it.isFocused
                    TextInputState.focused = it.isFocused
                }
                .onGloballyPositioned { coordinates ->
                    // The Android IME can leave less than a full list above or
                    // below the field. Reserve its bounds when positioning the popup.
                    view.getWindowVisibleDisplayFrame(visibleFrame)
                    val screenY = coordinates.localToScreen(Offset.Zero).y
                    val windowY = coordinates.localToWindow(Offset.Zero).y
                    val above = screenY - visibleFrame.top
                    // Popup uses the visible frame's height and a window-relative
                    // anchor. With edge-to-edge bars these differ from screen bounds.
                    val below = minOf(visibleFrame.bottom - screenY, visibleFrame.height() - windowY) -
                        coordinates.size.height
                    if (screenY.isFinite() && windowY.isFinite()) visibleRows = with(density) {
                        val space = if (below >= (rowHeight * 2 + 16.dp).toPx()) below else maxOf(above, below)
                        ((space.toDp() - 14.dp) / (rowHeight + 2.dp)).toInt().coerceIn(1, 6)
                    }
                }
                .semantics {
                    contentDescription = placeholder
                    if (open && choice in suggestions.indices) {
                        stateDescription = "建议 ${choice + 1}/${suggestions.size}，${suggestions[choice]}"
                    }
                }
                .onPreviewKeyEvent { key ->
                    // Dispatch the full hardware Enter gesture here. Navigating on key-down
                    // would let key-up activate the avatar on the incoming page.
                    val event = key.nativeKeyEvent
                    when (event.keyCode) {
                        AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (event.action == AndroidKeyEvent.ACTION_UP && !event.isCanceled) submit()
                            true
                        }
                        AndroidKeyEvent.KEYCODE_ESCAPE -> {
                            if (event.action == AndroidKeyEvent.ACTION_UP && !event.isCanceled) {
                                if (open) dismiss() else {
                                    focus.clearFocus()
                                    keyboard?.hide()
                                }
                            }
                            true
                        }
                        AndroidKeyEvent.KEYCODE_DPAD_DOWN, AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                            val down = event.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
                            val navigate = suggestions.isNotEmpty() && (open || down && dismissed)
                            if (navigate && event.action == AndroidKeyEvent.ACTION_DOWN) {
                                dismissed = false
                                choice = if (event.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN) {
                                    (choice + 1).coerceAtMost(suggestions.lastIndex)
                                } else (choice - 1).coerceAtLeast(-1)
                                preview = if (choice >= 0) suggestions else null
                            }
                            navigate
                        }
                        else -> false
                    }
                },
            singleLine = true,
            textStyle = type,
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            decorationBox = { editor ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(ControlShape)
                        .background(fill).border(1.dp, colors.controlStroke, ControlShape)
                        .drawWithContent {
                            drawContent()
                            val h = if (focused) 2.dp.toPx() else 1.dp.toPx()
                            drawRect(underline, Offset(0f, size.height - h), Size(size.width, h))
                        }
                        .padding(start = 12.dp, end = if (query.text.isEmpty()) 12.dp else 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CirrusIcon(Glyphs.Search, size = 16.dp, tint = colors.textSecondary)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.text.isEmpty()) Text(
                            placeholder, color = colors.textTertiary,
                            style = type, fontSize = if (LocalCompactLayout.current) 13.sp else 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        editor()
                    }
                    if (query.text.isNotEmpty()) {
                        Spacer(Modifier.width(4.dp))
                        FluentIconButton(
                            glyph = Glyphs.Dismiss, buttonSize = 32.dp, glyphSize = 14.dp,
                            description = "清除搜索内容",
                            onClick = {
                                onChange(TextFieldValue())
                                focusRequester.requestFocus()
                                keyboard?.show()
                            },
                        )
                    }
                }
            },
        )
        AnchoredFlyout(open, ::dismiss, alignEnd = false, focusable = false) {
            MenuSurface(Modifier.width(anchorWidth)) {
                val scroll = rememberScrollState()
                LaunchedEffect(suggestions) { scroll.scrollTo(0) }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = suggestionHeight)
                        .verticalScroll(scroll).padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (suggestions.isEmpty() && online != null) {
                        Text(
                            "暂无搜索建议", color = colors.textSecondary, fontSize = 14.sp, lineHeight = 20.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                    suggestions.forEachIndexed { index, value ->
                        val interaction = remember(value) { MutableInteractionSource() }
                        val active = index == choice
                        val visibility = remember(value) { BringIntoViewRequester() }
                        LaunchedEffect(active, suggestionHeight) {
                            if (active) visibility.bringIntoView()
                        }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = rowHeight).clip(ControlShape)
                                .bringIntoViewRequester(visibility)
                                .background(if (active) colors.accent.copy(alpha = .12f) else Color.Transparent)
                                .then(if (active) Modifier.fluentFocusOutline(ControlShape, colors.isDark) else Modifier)
                                .fluentSubtleFill(interaction)
                                .semantics { selected = active }
                                .clickable(interaction, indication = null, enabled = open, role = Role.Button) {
                                    dismiss()
                                    onSubmit(value)
                                }.padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CirrusIcon(Glyphs.Search, size = 16.dp, tint = if (active) colors.accent else colors.textSecondary)
                            Text(
                                remember(value, keyword) {
                                    buildAnnotatedString {
                                        append(value)
                                        val start = value.indexOf(keyword, ignoreCase = true)
                                        if (start >= 0 && keyword.isNotEmpty()) {
                                            addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, start + keyword.length)
                                        }
                                    }
                                },
                                color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchResultsScreen(
    vm: CirrusViewModel,
    keyword: String,
    search: suspend (SearchCategory) -> SearchData = { loadSearch(vm, keyword, it) },
) {
    val searchSource = remember(keyword) { PlaybackSource(SourceKind.Search, title = keyword) }
    var category by rememberSaveable(keyword) { mutableStateOf(SearchCategory.General) }
    val loader = rememberLoader(keyword, category) { search(category) }
    val list = key(keyword, category) { rememberLazyListState() }
    val compact = LocalCompactLayout.current
    val dataPadding = Modifier.padding(horizontal = SEARCH_DATA_INSET)
    var tokenHeight by remember { mutableIntStateOf(0) }
    val headerHeight = with(LocalDensity.current) {
        maxOf(120.dp, maxOf(86.dp, 32.sp.toDp() + 48.dp) + tokenHeight.toDp())
    }
    val parallax = rememberPageOffset(list, headerHeight)
    val top = headerHeight + 36.dp

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val contentWidth = maxWidth - (SEARCH_TITLE_INSET + SEARCH_DATA_INSET) * 2
        val columns = galleryColumns(contentWidth, circular = false)
        val artistColumns = galleryColumns(contentWidth, circular = true)
        val general = category == SearchCategory.General
        when (val state = loader.state) {
            LoadState.Loading -> Unit // PageHeaderBar owns the progress indicator.
            is LoadState.Error -> CollectionState(top, vm.currentTrack != null) { ErrorView(state.message, loader.retry) }
            is LoadState.Success -> {
                val data = state.value
                if (data.isEmpty) {
                    CollectionState(top, vm.currentTrack != null) {
                        StateView(
                            title = "没有找到结果",
                            description = "换个关键词，或者看看其他分类。",
                            glyph = Glyphs.Search,
                        )
                    }
                } else {
                    val spacing = when (category) {
                        SearchCategory.Songs -> 0.dp
                        SearchCategory.General -> if (compact) 12.dp else 16.dp
                        else -> 16.dp
                    }
                    MotionColumn(
                        state = list,
                        trackCovers = if (category == SearchCategory.Songs) data.songs else emptyList(),
                        scrollAnchor = pageScrollAnchor(headerHeight),
                        modifier = Modifier.fillMaxSize().recordBackdrop(LocalPageBackdrop.current),
                        contentPadding = PaddingValues(
                            start = SEARCH_TITLE_INSET, end = SEARCH_TITLE_INSET, top = top, bottom = PlayerBarReserve,
                        ),
                        verticalArrangement = Arrangement.spacedBy(spacing),
                    ) {
                        if (general && data.songs.isNotEmpty()) {
                            item(key = "general-songs") {
                                Column {
                                    SectionHeader(
                                        title = "热门歌曲",
                                        actionText = if (data.songs.size > 3) "查看更多" else null,
                                        onAction = { category = SearchCategory.Songs },
                                    )
                                    data.songs.take(3).forEachIndexed { index, track ->
                                        SearchTrack(vm, track, index, data.songs, searchSource, showIndex = false)
                                    }
                                }
                            }
                        } else if (category == SearchCategory.Songs) {
                            items(data.songs.size, key = { index -> "song-$index-${data.songs[index].id}" }) { index ->
                                SearchTrack(vm, data.songs[index], index, data.songs, searchSource, showIndex = true)
                            }
                        }
                        fun <T> section(
                            type: SearchCategory, title: String, entries: List<T>, count: Int,
                            card: @Composable (T) -> Unit,
                        ) {
                            if (entries.isEmpty()) return
                            if (general) {
                                item(key = "general-$type") {
                                    Column {
                                        SectionHeader(
                                            title,
                                            actionText = if (entries.size > count) "查看更多" else null,
                                            onAction = { category = type },
                                        )
                                        Spacer(Modifier.height(12.dp))
                                        CardGrid(entries.take(count), count, modifier = dataPadding, horizontalGap = 16.dp, card = card)
                                    }
                                }
                            } else if (category == type) {
                                galleryRows(type.name, entries, count, modifier = dataPadding, card = card)
                            }
                        }
                        section(SearchCategory.Playlists, "热门歌单", data.playlists, columns) { playlist ->
                            MediaCard(
                                title = playlist.name,
                                subtitle = "${playlist.trackCount}首歌曲",
                                imageUrl = playlist.coverUrl,
                                badge = playlist.playCount.takeIf { it > 0 }?.let(::formatPlayCount),
                                onClick = { vm.push(Route.Playlist(playlist.id, playlist)) },
                            )
                        }
                        section(SearchCategory.Albums, "热门专辑", data.albums, columns) { album ->
                            MediaCard(
                                title = album.name,
                                subtitle = album.artist,
                                imageUrl = album.coverUrl,
                                explicit = album.explicit,
                                onClick = { vm.push(Route.Album(album.id, album)) },
                            )
                        }
                        section(SearchCategory.Artists, "热门表演者", data.artists, artistColumns) { artist ->
                            MediaCard(
                                title = artist.name,
                                subtitle = "",
                                imageUrl = artist.avatarUrl,
                                circular = true,
                                titleAlignment = TextAlign.Center,
                                onClick = { vm.push(Route.Artist(artist.id, artist)) },
                            )
                        }
                    }
                }
            }
        }
        // Reserve any second token row in the folding header and in the list below it.
        PageHeaderBar(
            title = "“$keyword”的搜索结果",
            parallaxY = parallax,
            listState = list,
            loading = loader.state is LoadState.Loading,
            height = headerHeight,
            belowTitle = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().wrapContentHeight(unbounded = true)
                        .onSizeChanged { tokenHeight = it.height },
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SearchCategory.entries.forEach { candidate ->
                        FluentChip(
                            text = candidate.label,
                            horizontalPadding = if (compact) 9.dp else 13.dp,
                            selected = candidate == category,
                            onClick = { category = candidate },
                        )
                    }
                }
            },
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

@Composable
private fun SearchTrack(
    vm: CirrusViewModel,
    track: Track,
    index: Int,
    songs: List<Track>,
    source: PlaybackSource,
    showIndex: Boolean,
) {
    TrackRow(
        onNavigate = vm::push,
        contentInset = SEARCH_DATA_INSET,
        track = track,
        index = if (showIndex) index + 1 else null,
        listIndex = if (showIndex) index else 0,
        onClick = { vm.playTracks(songs, index, source) },
        onMore = { anchor -> vm.openTrackMenu(track, anchor) },
        isCurrent = vm.playback.currentTrackId == track.id,
        isPlaying = vm.playback.isPlaying,
    )
}

private suspend fun loadSearch(vm: CirrusViewModel, keyword: String, category: SearchCategory): SearchData {
    if (category == SearchCategory.General) {
        val json = vm.api.searchGeneral(keyword)
        val result = json.optJSONObject("result") ?: JSONObject()
        val song = result.optJSONObject("song")
        return SearchData(
            songs = song?.optJSONArray("songs").tracksWithPrivileges(
                song?.optJSONArray("privileges") ?: result.optJSONArray("privileges") ?: json.optJSONArray("privileges"),
            ),
            playlists = result.optJSONObject("playList")?.optJSONArray("playLists").objects().map { parsePlaylist(it) },
            albums = result.optJSONObject("album")?.optJSONArray("albums").objects().mapNotNull { parseAlbum(it) },
            artists = result.optJSONObject("artist")?.optJSONArray("artists").objects().mapNotNull { parseArtist(it) },
        )
    }
    val limit = when (category) {
        SearchCategory.Songs -> 30
        SearchCategory.Playlists -> 20
        SearchCategory.Albums -> 20
        SearchCategory.Artists -> 20
        SearchCategory.General -> 20
    }
    val json = vm.api.search(keyword, category.type, limit = limit)
    val result = json.optJSONObject("result") ?: JSONObject()
    return when (category) {
        SearchCategory.Songs -> SearchData(songs = result.optJSONArray("songs").tracksWithPrivileges(
            result.optJSONArray("privileges") ?: json.optJSONArray("privileges"),
        ))
        SearchCategory.Playlists -> SearchData(playlists = result.optJSONArray("playlists").objects().map { parsePlaylist(it) })
        SearchCategory.Albums -> SearchData(albums = result.optJSONArray("albums").objects().mapNotNull { parseAlbum(it) })
        SearchCategory.Artists -> SearchData(artists = result.optJSONArray("artists").objects().mapNotNull { parseArtist(it) })
        SearchCategory.General -> SearchData()
    }
}
