package dev.cirrus.port.ui

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cirrus.port.Route
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track
import kotlinx.coroutines.launch

/** Only the name is actionable. Separators and missing IDs never resolve to another performer. */
private val nameLinkStyle = TextLinkStyles(
    style = SpanStyle(textDecoration = TextDecoration.None),
    hoveredStyle = SpanStyle(background = Color(0x18888888)),
    focusedStyle = SpanStyle(background = Color(0x28888888)),
    pressedStyle = SpanStyle(background = Color(0x40888888)),
)

/** A single name occupies its own column. A lazy indication avoids building
 * a separate inline text layout, hit box and hover state for every link in
 * every passing row. Multiple artists still need their individual text ranges. */
private data object CreditIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): Modifier.Node = object : Modifier.Node(), DrawModifierNode {
        private var fill = Color.Transparent

        override fun onAttach() {
            fill = Color.Transparent
            coroutineScope.launch {
                var pressed = false
                var focused = false
                var hovered = false
                interactionSource.interactions.collect { change ->
                    when (change) {
                        is PressInteraction.Press -> pressed = true
                        is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                        is HoverInteraction.Enter -> hovered = true
                        is HoverInteraction.Exit -> hovered = false
                    }
                    val style = when {
                        pressed -> nameLinkStyle.pressedStyle
                        focused -> nameLinkStyle.focusedStyle
                        hovered -> nameLinkStyle.hoveredStyle
                        else -> null
                    }
                    fill = style?.background ?: Color.Transparent
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            if (fill.alpha > 0f) drawRect(fill)
            drawContent()
        }
    }
}

@Composable
internal fun Track.creditColumn(
    kind: TrackMetadata,
    navigate: (Route) -> Unit,
    color: Color,
    modifier: Modifier,
) {
    val artist = if (kind == TrackMetadata.Artists) artists.singleOrNull() else null
    val record = if (kind == TrackMetadata.Album) album else null
    val name = artist?.name ?: record?.name
    if (name.isNullOrBlank() || (artist?.id ?: record?.id ?: 0L) <= 0L) {
        Text(
            links(kind, navigate), modifier, color, fontSize = 14.sp, lineHeight = 20.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        return
    }
    Text(
        name, color = color, fontSize = 14.sp, lineHeight = 20.sp,
        maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = modifier.wrapContentWidth(Alignment.Start).pointerHoverIcon(PointerIcon.Hand)
            .clickable(
                interactionSource = null, indication = CreditIndication,
                onClickLabel = if (artist != null) "查看歌手" else "查看专辑",
            ) {
                if (artist != null) navigate(Route.Artist(artist.id, artist))
                else if (record != null) navigate(Route.Album(record.id, record))
            },
    )
}

private fun AnnotatedString.Builder.appendLink(
    name: String, tag: String, route: Route?, navigate: (Route) -> Unit,
) {
    val start = length
    append(name)
    if (name.isNotBlank() && route != null) {
        addLink(LinkAnnotation.Clickable(tag, nameLinkStyle) { navigate(route) }, start, length)
    }
}

enum class TrackMetadata { Artists, Album, Credits, Releases }

@Composable
internal fun Track.links(kind: TrackMetadata, navigate: (Route) -> Unit): AnnotatedString =
    remember(artists, album, kind, navigate) { creditLinks(artists, album, kind, navigate) }

internal fun creditLinks(
    artists: List<ArtistRef>, album: AlbumRef?, kind: TrackMetadata, navigate: (Route) -> Unit,
): AnnotatedString = buildAnnotatedString {
    if (kind != TrackMetadata.Album) {
        val names = artists.filter { it.name.isNotBlank() }
        if (names.isEmpty()) append("未知表演者")
        names.forEachIndexed { index, artist ->
            if (index > 0) append(when {
                kind != TrackMetadata.Releases -> " / "
                index == names.lastIndex -> " & "
                else -> ", "
            })
            appendLink(
                artist.name, "artist/${artist.id}",
                if (artist.id > 0) Route.Artist(artist.id, artist) else null, navigate,
            )
        }
    }
    if (kind != TrackMetadata.Artists) {
        if (album != null && album.name.isNotBlank()) {
            if (length > 0) append(" · ")
            appendLink(album.name, "album/${album.id}", if (album.id > 0) Route.Album(album.id, album) else null, navigate)
        } else if (kind == TrackMetadata.Releases) append(" · 未知专辑")
    }
}

/** Android normally extends an embedded link to 48 dp in both directions.
 * In a stacked song row that reaches the title above it. Keep the horizontal
 * assistance but give the title and the credits distinct vertical targets. */
@Composable
internal fun InlineTrackCredits(content: @Composable () -> Unit) {
    val platform = LocalViewConfiguration.current
    val configuration = remember(platform) {
        object : ViewConfiguration by platform {
            override val minimumTouchTargetSize =
                DpSize(platform.minimumTouchTargetSize.width, minOf(20.dp, platform.minimumTouchTargetSize.height))
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides configuration, content = content)
}
