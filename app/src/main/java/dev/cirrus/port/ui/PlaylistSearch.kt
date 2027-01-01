package dev.cirrus.port.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.TextInputState
import dev.cirrus.port.data.PlaylistDetail
import dev.cirrus.port.data.Track
import java.text.Normalizer
import java.util.RandomAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val spaces = Regex("[\\s\\p{Z}]+")
private fun String.searchKey() = Normalizer.normalize(this, Normalizer.Form.NFKC).lowercase()

/** One reusable local index per playlist. All terms must match, but they may
 * belong to different fields. Keep the original objects and occurrence order. */
internal class PlaylistTrackIndex(private val tracks: List<Track>, checkActive: () -> Unit = {}) {
    private val keys = Array(tracks.size) { index ->
        if (index % 128 == 0) checkActive()
        val track = tracks[index]
        buildString {
            append(track.name).append('\n').append(track.alias).append('\n').append(track.subtitle)
            for (artist in track.artists) {
                append('\n').append(artist.name)
            }
            if (track.artists.isEmpty()) {
                append('\n').append(track.album?.artist.orEmpty())
                for (artist in track.album?.artists.orEmpty()) {
                    append('\n').append(artist.name)
                }
            }
            append('\n').append(track.albumName)
        }.searchKey()
    }

    private class Selection(private val source: List<Track>, val positions: IntArray) :
        AbstractList<Track>(), RandomAccess {
        override val size get() = positions.size
        override fun get(index: Int) = source[positions[index]]
    }

    // Restrict longer prefixes to earlier hits. Four compact position arrays
    // also cover backspacing without retaining a full track copy per edit.
    private val recent = linkedMapOf<String, Selection>()

    @Synchronized
    fun filter(query: String, checkActive: () -> Unit = {}): List<Track> {
        if (query.isBlank()) return tracks
        val normalized = query.trim().searchKey()
        recent[normalized]?.let { return it }
        val terms = normalized.split(spaces).toTypedArray()
        val previous = recent.entries.filter { normalized.startsWith(it.key) }
            .minByOrNull { it.value.size }?.value?.positions
        val found = IntArray(previous?.size ?: keys.size)
        var count = 0
        scan@ for (i in found.indices) {
            if (i % 256 == 0) checkActive()
            val position = previous?.get(i) ?: i
            val key = keys[position]
            for (term in terms) if (!key.contains(term)) continue@scan
            found[count++] = position
        }
        val matches = Selection(tracks, if (count == found.size) found else found.copyOf(count))
        if (recent.size == 4) recent.remove(recent.keys.first())
        recent[normalized] = matches
        return matches
    }
}

/** Publish the rows and their footer together. The queue is valid only for
 * the edit that produced this snapshot, including during rapid IME edits. */
internal class PlaylistMatches(
    val query: String,
    val tracks: List<Track>,
    val duration: Long = tracks.sumOf { it.durationMs },
)

@Composable
internal fun rememberPlaylistMatches(detail: PlaylistDetail, search: PlaylistSearch): PlaylistMatches? {
    val tracks = detail.tracks
    val all = remember(tracks) { PlaylistMatches("", tracks, detail.durationMs) }
    var index by remember(tracks) { mutableStateOf<PlaylistTrackIndex?>(null) }
    if (!search.expanded) return all

    var matches by remember(tracks) { mutableStateOf<PlaylistMatches?>(all) }
    LaunchedEffect(tracks, search) {
        val ready = async {
            index ?: withContext(Dispatchers.Default) {
                PlaylistTrackIndex(tracks) { ensureActive() }
            }.also { index = it }
        }
        // Start work on each edit without first recomposing the detail page.
        // Keep the previous rows in place while the new scan runs.
        search.query.map { it.trim() }.distinctUntilChanged().collectLatest { query ->
            if (query.isEmpty()) {
                matches = all
            } else {
                if (!ready.isCompleted) matches = null
                val catalog = ready.await()
                matches = withContext(Dispatchers.Default) {
                    PlaylistMatches(query, catalog.filter(query) { ensureActive() })
                }
            }
        }
    }
    return matches
}

@Stable
internal class PlaylistSearch(expanded: Boolean = false, query: String = "") {
    var expanded by mutableStateOf(expanded)
    val query = MutableStateFlow(query)

    fun close() {
        query.value = ""
        expanded = false
    }

    companion object {
        val Saver = listSaver<PlaylistSearch, Any>(
            save = { listOf(it.expanded, it.query.value) },
            restore = { PlaylistSearch(it[0] as Boolean, it[1] as String) },
        )
    }
}

/** Width, icon and button visibility use a single reversible control clock. */
@Composable
internal fun playlistSearchProgress(search: PlaylistSearch): State<Float> {
    val open = search.expanded
    return animateFloatAsState(
        if (open) 1f else 0f,
        if (!LocalAdvancedEffects.current) snap()
        else tween(if (open) COMBO_OPEN_MS else COMBO_CLOSE_MS, easing = COMBO_EASING),
        label = "playlistSearch",
    )
}

/** The shell stays pinned to the right. The same magnifier travels with its
 * left edge for the full transition, even if the header folds underneath. */
@Composable
internal fun PlaylistSearchField(
    state: PlaylistSearch,
    progress: Float,
    width: Dp,
    targetWidth: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCirrusColors.current
    val input = remember { FocusRequester() }
    val trigger = remember { FocusRequester() }
    val inputMode = LocalFluentInput.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    fun close() {
        if (inputMode.keyboardActive) trigger.requestFocus() else if (focused) focus.clearFocus()
        keyboard?.hide()
        state.close()
    }
    val fill = when {
        focused && !colors.highContrast -> if (colors.isDark) Color(0xFF1F1F1F) else Color.White
        else -> colors.controlFill
    }
    Box(
        modifier.width(width).height(height).clip(ControlShape)
            .background(fill).fluentButtonStroke(pressed = false, enabled = true)
            .drawWithContent {
                drawContent()
                val h = (if (focused) 2.dp else 1.dp).toPx() * progress
                if (h > 0f) drawRect(
                    if (focused) colors.accent else colors.strokeStrong,
                    Offset(0f, size.height - h), Size(size.width, h),
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (state.expanded) {
            val query by state.query.collectAsState()
            val glyph = with(LocalDensity.current) { 14.sp.toDp() }
            val prompt = when {
                targetWidth >= 64.dp + glyph * 10 -> "搜索歌曲、歌手或专辑"
                targetWidth >= 64.dp + glyph * 8 -> "歌曲、歌手、专辑"
                targetWidth >= 64.dp + glyph * 5 -> "歌单内搜索"
                else -> "搜索"
            }
            DisposableEffect(Unit) {
                onDispose {
                    if (focused) {
                        focused = false
                        TextInputState.focused = false
                    }
                }
            }
            BasicTextField(
                value = query,
                onValueChange = { state.query.value = it },
                singleLine = true,
                // Measure text at its destination width while the shell reveals
                // it. The prompt and editor no longer reflow on each pixel.
                modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp).clipToBounds()
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .width((targetWidth - 64.dp).coerceAtLeast(1.dp))
                    .graphicsLayer { alpha = progress }
                    .focusRequester(input)
                    .onFocusChanged {
                        focused = it.isFocused
                        TextInputState.focused = it.isFocused
                    }
                    .semantics { contentDescription = "搜索歌曲、歌手或专辑" }
                    .onPreviewKeyEvent { event ->
                        when (event.key) {
                            Key.Enter, Key.NumPadEnter, Key.Escape -> {
                                if (event.type == KeyEventType.KeyUp && !event.nativeKeyEvent.isCanceled) {
                                    if (event.key == Key.Escape) close() else keyboard?.hide()
                                }
                                true
                            }
                            else -> false
                        }
                    },
                textStyle = LocalTextStyle.current.copy(color = colors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                decorationBox = { editor ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                prompt, Modifier.clearAndSetSemantics { }, color = colors.textSecondary,
                                fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        editor()
                    }
                },
            )
            LaunchedEffect(Unit) {
                input.requestFocus()
                keyboard?.show()
            }
            if (width >= 80.dp) {
                val clear = query.isNotEmpty()
                FluentIconButton(
                    Glyphs.Dismiss, onClick = {
                        if (clear) {
                            state.query.value = ""
                            input.requestFocus()
                            keyboard?.show()
                        } else close()
                    },
                    modifier = Modifier.align(Alignment.CenterEnd).graphicsLayer { alpha = progress },
                    buttonSize = 32.dp, glyphSize = 12.dp,
                    description = if (clear) "清除歌单搜索" else "收起搜索框",
                )
            }
        }
        FluentIconButton(
            Glyphs.Search,
            onClick = { if (state.expanded) close() else state.expanded = true },
            modifier = Modifier.focusRequester(trigger),
            description = if (state.expanded) "关闭歌单搜索" else "在歌单内搜索",
            buttonSize = 32.dp, glyphSize = 16.dp,
            tint = if (state.expanded) colors.textSecondary else colors.textPrimary,
        )
    }
}
