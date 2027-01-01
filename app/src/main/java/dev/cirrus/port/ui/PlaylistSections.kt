package dev.cirrus.port.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.CirrusViewModel
import dev.cirrus.port.PlaylistLibrary
import dev.cirrus.port.R
import dev.cirrus.port.data.PlaylistRef
import kotlin.math.ceil
import kotlin.math.roundToInt

private val OpenSection = PopupFrame(1f, 1f)
private val ClosedSection = PopupFrame(0f, 0f)

/** A single moving edge below the heading. Limit the animated span to one
 * viewport so a 1,000-row library doesn't finish opening in the first frame.
 * The settled list retains all its keys and normal lazy loading. */
@Stable
internal class PlaylistReveal(expanded: Boolean) {
    var frame by mutableStateOf(if (expanded) OpenSection else ClosedSection)
        private set
    private var pageRows = 1

    suspend fun move(expanded: Boolean, animate: Boolean, visibleRows: Int) {
        val target = if (expanded) OpenSection else ClosedSection
        if (frame == target) return
        if (!animate) {
            frame = target
            return
        }
        pageRows = visibleRows.coerceAtLeast(1)
        // Cancelling the effect on another click leaves the last drawn
        // height and opacity in place for the opposite direction.
        animatePopupFrames(PopupMotionKind.ComboBox, expanded, frame) { frame = it }
        frame = target
    }

    fun extent(total: Int): Float = if (frame.reveal >= 1f) total.toFloat()
        else frame.reveal * minOf(pageRows, total)
}

@Composable
internal fun rememberPlaylistReveal(
    owner: Long, expanded: Boolean, list: LazyListState, minRowHeight: Dp,
): PlaylistReveal {
    val reveal = remember(owner, list) { PlaylistReveal(expanded) }
    val effects = LocalAdvancedEffects.current
    val stride = with(LocalDensity.current) { minRowHeight.roundToPx().coerceAtLeast(1) }
    LaunchedEffect(reveal, expanded, effects, stride) {
        reveal.move(expanded, effects, 1 + list.layoutInfo.viewportSize.height / stride)
    }
    return reveal
}

internal fun LazyListScope.playlistRows(
    reveal: PlaylistReveal, count: Int, gap: Dp, key: (Int) -> Any,
    content: @Composable (Int) -> Unit,
) {
    val extent = reveal.extent(count)
    // Never compose an unbounded tail of zero-height rows while opening.
    items(ceil(extent).toInt(), key = key) { index ->
        val visible = (extent - index).coerceIn(0f, 1f)
        val mask = if (visible == 1f && reveal.frame.opacity == 1f) Modifier else Modifier
            .graphicsLayer {
                clip = true
                alpha = reveal.frame.opacity
            }
            .layout { child, constraints ->
                val row = child.measure(constraints)
                layout(row.width, (row.height * visible).roundToInt()) { row.place(0, 0) }
            }
        // Include the gap in the clipped area. The following section moves
        // continuously all the way to rest without a final spacing jump.
        Box(mask.fillMaxWidth().padding(top = gap)) { content(index) }
    }
}

/** The entire heading toggles its section, including the count and chevron. */
@Composable
internal fun PlaylistHeading(
    title: String,
    count: Int,
    expanded: Boolean,
    toggle: () -> Unit,
    small: Boolean,
    topGap: Dp = 0.dp,
) {
    val c = LocalCirrusColors.current
    val input = remember { MutableInteractionSource() }
    val pressed by input.collectIsPressedAsState()
    val hover by input.collectIsHoveredAsState()
    val focus by input.collectIsFocusedAsState()
    val keyboard = LocalFluentInput.current
    val shade by animateFloatAsState(
        if (pressed) 0.065f else if (hover || (focus && keyboard.keyboardActive)) 0.035f else 0f,
        tween(CONTROL_STATE_MS), label = "playlistHeading",
    )
    Row(
        Modifier.padding(top = topGap).listElementMotion().fillMaxWidth().heightIn(min = if (small) 38.dp else 44.dp)
            .clip(ControlShape).background(c.textPrimary.copy(alpha = shade))
            .fluentFocusRing(input)
            .fluentSpaceKey(input, onClick = toggle)
            .clickable(input, indication = null, role = Role.Button, onClick = toggle)
            .semantics { stateDescription = if (expanded) "已展开" else "已折叠" }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title, Modifier.weight(1f, fill = false),
                fontSize = if (small) 12.sp else if (LocalCompactLayout.current) 18.sp else 24.sp,
                fontWeight = if (small) FontWeight.Medium else FontWeight.SemiBold,
                color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(count.toString(), fontSize = 12.sp, color = c.textSecondary)
        }
        FluentChevron(expanded = expanded, pressed = pressed)
    }
}

// A header occupies one slot per section. The first row of the created
// section is a button and has no artwork. Read live extents only on lookup.
internal fun PlaylistLibrary.quickCover(slot: Int, createdRows: Int, collectedRows: Int): String {
    val collectedStart = createdRows + 2
    return when {
        slot in 2..createdRows -> created.getOrNull(slot - 2)?.coverUrl
        slot in collectedStart until collectedStart + collectedRows -> collected.getOrNull(slot - collectedStart)?.coverUrl
        else -> null
    }.orEmpty()
}

@Composable
internal fun QuickPlaylistSections(
    vm: CirrusViewModel,
    owner: Long,
    library: PlaylistLibrary,
    onCreate: () -> Unit,
    onOpen: (PlaylistRef) -> Unit,
) {
    val createdKey = "quick_created_open_$owner"
    val collectedKey = "quick_collected_open_$owner"
    var createdOpen by remember(owner) { mutableStateOf(vm.prefs.getBoolean(createdKey, true)) }
    var collectedOpen by remember(owner) { mutableStateOf(vm.prefs.getBoolean(collectedKey, true)) }
    val state = rememberLazyListState()
    val created = rememberPlaylistReveal(owner, createdOpen, state, 37.dp)
    val collected = rememberPlaylistReveal(owner, collectedOpen, state, 37.dp)
    val pixels = with(LocalDensity.current) { 32.dp.roundToPx() }
    val covers = remember(library, pixels, created, collected) {
        ArtworkFeed(library.created.size + library.collected.size + 3, pixels, crop = true) { slot ->
            library.quickCover(
                slot, ceil(created.extent(library.created.size + 1)).toInt(),
                ceil(collected.extent(library.collected.size)).toInt(),
            )
        }
    }
    MotionColumn(
        Modifier.fillMaxSize(), state = state, refreshKey = vm.playlistRevision, artwork = covers,
        contentPadding = PaddingValues(start = 6.dp, end = 10.dp, bottom = 16.dp),
    ) {
        item("created-heading") {
            PlaylistHeading("创建的歌单", library.created.size, createdOpen, {
                createdOpen = !createdOpen
                vm.prefs.edit().putBoolean(createdKey, createdOpen).apply()
            }, small = true)
        }
        playlistRows(created, library.created.size + 1, 1.dp, key = { index ->
            if (index == 0) "create-playlist" else library.created[index - 1].id
        }) { index ->
            if (index == 0) {
                Column {
                    QuickPlaylistRow("创建歌单", onCreate) { artwork ->
                        Icon(
                            Icons.Rounded.Add, contentDescription = null,
                            modifier = artwork.padding(7.dp), tint = LocalCirrusColors.current.textSecondary,
                        )
                    }
                    ThinDivider(Modifier.padding(horizontal = 2.dp, vertical = 5.dp))
                }
            } else QuickPlaylistRow(library.created[index - 1], onOpen)
        }
        item("collected-heading") {
            PlaylistHeading("收藏的歌单", library.collected.size, collectedOpen, {
                collectedOpen = !collectedOpen
                vm.prefs.edit().putBoolean(collectedKey, collectedOpen).apply()
            }, small = true, topGap = 1.dp)
        }
        playlistRows(collected, library.collected.size, 1.dp, key = { library.collected[it].id }) { index ->
            QuickPlaylistRow(library.collected[index], onOpen)
        }
        if (vm.playlistLoadError) item("reload") {
            Box(Modifier.padding(top = 1.dp)) {
                LinkButton("重新加载歌单", vm::refreshPlaylists, leadingGlyph = Glyphs.ArrowSync)
            }
        }
    }
}

@Composable
private fun QuickPlaylistRow(playlist: PlaylistRef, onOpen: (PlaylistRef) -> Unit) {
    QuickPlaylistRow(playlist.name, { onOpen(playlist) }) { artwork ->
        ListArtwork(
            playlist.coverUrl, null,
            artwork,
            ContentScale.Crop,
            placeholderRes = if (playlist.specialType == 300) R.drawable.menu_shared_playlist else R.drawable.menu_playlist,
            side = 32.dp, itemKey = playlist.id,
        )
    }
}

@Composable
private fun QuickPlaylistRow(
    title: String,
    onClick: () -> Unit,
    cover: @Composable (Modifier) -> Unit,
) {
    val c = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shade = if (pressed) 0.07f else if (hovered) 0.04f else 0f
    Row(
        Modifier.listElementMotion().fillMaxWidth().clip(ControlShape).background(c.textPrimary.copy(alpha = shade))
            .fluentFocusRing(interaction)
            .fluentSpaceKey(interaction, onClick = onClick)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        cover(Modifier.size(32.dp).clip(ControlShape).background(c.cardSecondary).border(1.dp, c.stroke, ControlShape))
        Text(
            title, Modifier.weight(1f), color = c.textSecondary, fontSize = 12.sp,
            lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
