package dev.cirrus.port.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.cirrus.port.Route
import dev.cirrus.port.data.AlbumRef
import dev.cirrus.port.data.ArtistRef
import dev.cirrus.port.data.Track

/** Only the name is actionable. Separators and missing IDs never resolve to another performer. */
private val nameLinkStyle = TextLinkStyles(
    style = SpanStyle(textDecoration = TextDecoration.None),
    hoveredStyle = SpanStyle(background = Color(0x18888888)),
    focusedStyle = SpanStyle(background = Color(0x28888888)),
    pressedStyle = SpanStyle(background = Color(0x40888888)),
)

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
