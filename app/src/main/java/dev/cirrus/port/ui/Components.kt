package dev.cirrus.port.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.annotation.DrawableRes
import androidx.compose.animation.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.cirrus.port.data.COPYRIGHT_NOTICE
import dev.cirrus.port.data.Track
import dev.cirrus.port.data.UserPlaybackRecord
import dev.cirrus.port.data.formatPlayCount
import dev.cirrus.port.player.PlayMode
import dev.cirrus.port.R
import dev.cirrus.port.Route
import kotlinx.coroutines.delay

val LocalCompactLayout = staticCompositionLocalOf { true }
val PageHeaderHeight = 56.dp
val PageContentTop = 70.dp
val PlayerBarReserve = 96.dp
val RailWidthCompact = 76.dp
val RailWidthExpanded = 76.dp

/** Private-use glyph codes in the original CirrusIconSet.ttf bundled with the upstream app. */
object Glyphs {
    const val Info = "\uE90A"
    const val Search = "\uE902"
    const val ArrowLeft = "\uE903"
    const val Performance = "\uE904"
    /** CirrusIconSet.ttf `FontIconGlyphAudioCrossfade` / `FontIconGlyphCode` / `FontIconGlyphGitHub`. */
    const val Crossfade = "\uE906"
    const val Code = "\uE909"
    const val Github = "\uE91A"
    const val Shuffle = "\uE90C"
    const val RepeatAll = "\uE90D"
    const val RepeatOne = "\uE90E"
    const val Sequential = "\uE90F"
    const val SpeakerMute = "\uE910"
    const val Speaker0 = "\uE911"
    const val Speaker1 = "\uE912"
    const val Speaker2 = "\uE913"
    const val Play = "\uE914"
    const val Pause = "\uE915"
    const val Rewind = "\uE916"
    const val FastForward = "\uE917"
    const val MoreHorizontal = "\uE918"
    const val MoreVertical = "\uE919"
    const val Artist = "\uE91B"
    const val CollectionAdd = "\uE91C"
    const val HeartPulse = "\uE91D"
    const val Disc = "\uE91E"
    const val CollectionsFilled = "\uE91F"
    const val Checkmark = "\uE920"
    const val ArrowSync = "\uE921"
    const val Dismiss = "\uE923"
    const val Collections = "\uE924"
    const val SlideText = "\uE925"
    const val AppsList = "\uE926"
    const val Explicit = "\uE927"
    const val Cloud = "\uE928"
}

@Composable
fun CirrusIcon(
    glyph: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalCirrusColors.current.textSecondary,
    size: Dp = 18.dp,
) {
    val family = remember { FontFamily(Font(R.font.cirrus_icons)) }
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Text(
        text = glyph,
        // The labelled parent describes the operation. Never announce font code points.
        modifier = modifier.clearAndSetSemantics {},
        color = tint,
        maxLines = 1,
        softWrap = false,
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = family,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.Normal,
        ),
    )
}

@Composable
fun MenuSvgIcon(@DrawableRes res: Int, size: Dp, modifier: Modifier = Modifier, description: String? = null) {
    Image(
        painter = painterResource(res),
        contentDescription = description,
        modifier = modifier.size(size),
        contentScale = ContentScale.Fit,
    )
}

@Composable
fun CirrusImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    @DrawableRes placeholderRes: Int = R.drawable.default_album_artwork,
    showPlaceholder: Boolean = true,
    onArtwork: ((Bitmap) -> Unit)? = null,
) {
    val context = LocalContext.current
    val placeholder = painterResource(placeholderRes)
    val request = remember(url, context, onArtwork != null) {
        ImageRequest.Builder(context)
            .data(url.ifBlank { null })
            .apply { if (onArtwork != null) allowHardware(false) }
            .crossfade(180)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        modifier = modifier,
        placeholder = placeholder.takeIf { showPlaceholder },
        error = placeholder,
        fallback = placeholder,
        onSuccess = if (onArtwork != null) { state ->
            (state.result.drawable as? BitmapDrawable)?.bitmap?.let(onArtwork)
        } else null,
        contentScale = contentScale,
    )
}

/** `Themes/ButtonStyles.xaml` PointerDownThemeAnimation / PointerUpThemeAnimation (0.1 s). */
@Composable
private fun pointerPressScale(pressed: Boolean): Float =
    animateFloatAsState(
        targetValue = if (pressed) PRESS_SCALE else 1f,
        animationSpec = tween(PRESS_MS, easing = FLYOUT_EASING),
        label = "pointerPressScale",
    ).value

@Composable
fun FluentButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    /** Upstream `RedButtonStyle` used by the playlist "心动模式" button. */
    red: Boolean = false,
    enabled: Boolean = true,
    leadingGlyph: String? = null,
    @DrawableRes leadingRes: Int? = null,
    compact: Boolean = false,
    minHeight: Dp? = null,
    fontSize: TextUnit? = null,
    leadingIcon: ImageVector? = null,
    maxLines: Int = 1,
) {
    val colors = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    // Themes/ButtonStyles.xaml: 0.1 s visual-state transition for background and foreground.
    val background by animateColorAsState(
        targetValue = colors.buttonFill(enabled, pressed, hovered, primary, red),
        animationSpec = tween(CONTROL_STATE_MS, easing = FLYOUT_EASING),
        label = "buttonBackground",
    )
    val foreground by animateColorAsState(
        targetValue = when {
            !enabled && (primary || red) -> colors.onAccentDisabled
            !enabled -> colors.textDisabled
            red -> if (colors.highContrast) colors.onAccent else Color.White
            primary && pressed -> colors.onAccentPressed
            primary -> colors.onAccent
            pressed -> colors.textSecondary
            else -> colors.textPrimary
        },
        animationSpec = tween(CONTROL_STATE_MS, easing = FLYOUT_EASING),
        label = "buttonForeground",
    )
    val scale = pointerPressScale(pressed)
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight ?: 32.dp)
            .clip(ControlShape)
            .background(background)
            .fluentButtonStroke(pressed, enabled, primary || red)
            .fluentFocusRing(interaction, enabled = enabled)
            .fluentSpaceKey(interaction, enabled, onClick)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Row(
            modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (leadingGlyph != null) {
                CirrusIcon(leadingGlyph, size = 13.dp, tint = foreground)
                Spacer(Modifier.width(6.dp))
            }
            if (leadingRes != null) {
                MenuSvgIcon(leadingRes, 16.dp)
                Spacer(Modifier.width(6.dp))
            }
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(16.dp), tint = foreground)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                color = foreground,
                fontSize = fontSize ?: 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Normal,
                maxLines = maxLines,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun LinkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingGlyph: String? = null,
    enabled: Boolean = true,
) {
    val colors = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val tint by animateColorAsState(
        if (!enabled) colors.textDisabled else if (pressed) colors.textSecondary else colors.accent,
        tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "linkTint",
    )
    Row(
        modifier = modifier
            .clip(ControlShape)
            .fluentSubtleFill(interaction, enabled)
            .fluentFocusRing(interaction, enabled = enabled)
            .fluentSpaceKey(interaction, enabled, onClick)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leadingGlyph != null) CirrusIcon(leadingGlyph, size = 12.dp, tint = tint)
        Text(
            text = text,
            fontSize = 14.sp, lineHeight = 20.sp, color = tint,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun FluentIconButton(
    glyph: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 36.dp,
    glyphSize: Dp = 18.dp,
    tint: Color = LocalCirrusColors.current.textSecondary,
    enabled: Boolean = true,
    description: String? = null,
    /** Standard WinUI Button chrome (control fill + stroke) for square header buttons. */
    chrome: Boolean = false,
    /** Optional shortcut text belongs in the hint, never in the accessible name. */
    tooltip: String? = description,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val colors = LocalCirrusColors.current
    val face = if (chrome) {
        val hovered by interaction.collectIsHoveredAsState()
        val fill by animateColorAsState(
            colors.buttonFill(enabled, pressed, hovered),
            tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "iconButtonFill",
        )
        Modifier.background(fill).fluentButtonStroke(pressed, enabled)
    } else {
        Modifier.fluentSubtleFill(interaction, enabled)
    }
    Box(
        modifier = modifier
            .size(buttonSize)
            .fluentTooltip(tooltip, interaction, enabled)
            .clip(ControlShape)
            .then(face)
            .fluentFocusRing(interaction, enabled = enabled)
            .fluentSpaceKey(interaction, enabled, onClick)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val scale = pointerPressScale(pressed)
        CirrusIcon(
            glyph,
            tint = when {
                !enabled -> colors.textDisabled
                pressed && !colors.highContrast -> tint.copy(alpha = tint.alpha * .72f)
                else -> tint
            },
            size = glyphSize,
            modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        )
    }
}

@Composable
internal fun FluentCheckMark(checked: Boolean, enabled: Boolean, interaction: InteractionSource? = null) {
    val colors = LocalCirrusColors.current
    val hovered = interaction?.collectIsHoveredAsState()?.value == true
    val pressed = interaction?.collectIsPressedAsState()?.value == true
    val fill by animateColorAsState(
        colors.selectionFill(checked, enabled, pressed, hovered),
        tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "checkFill",
    )
    val border = when {
        checked -> Color.Transparent
        !enabled || pressed -> colors.strongStrokeDisabled
        else -> colors.strongStroke
    }
    Box(
        Modifier.size(20.dp).clip(ControlShape)
            .background(fill)
            .border(1.dp, border, ControlShape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            val tint = when {
                !enabled -> colors.onAccentDisabled
                pressed -> colors.onAccentPressed
                else -> colors.onAccent
            }
            CirrusIcon(Glyphs.Checkmark, size = 12.dp, tint = tint)
        }
    }
}

/** WinUI ToggleSwitch: 40 × 20 track, 12/14/17 dp knob width in Normal/PointerOver/Pressed. */
@Composable
internal fun WinToggleSwitch(checked: Boolean, enabled: Boolean, interaction: MutableInteractionSource) {
    val colors = LocalCirrusColors.current
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val diameter = if (enabled && (pressed || hovered)) 14.dp else 12.dp
    val thumbHeight by animateDpAsState(
        diameter, tween(COMBO_OPACITY_MS, easing = COMBO_EASING), label = "toggleHeight",
    )
    val thumbWidth by animateDpAsState(
        if (enabled && pressed) 17.dp else diameter, tween(COMBO_OPACITY_MS, easing = COMBO_EASING), label = "toggleWidth",
    )
    val thumbCenter by animateDpAsState(
        if (checked) 30.dp else 10.dp,
        tween(COMBO_PILL_MS, easing = COMBO_EASING), label = "toggleCenter",
    )
    val trackColor by animateColorAsState(
        colors.selectionFill(checked, enabled, pressed, hovered),
        tween(COMBO_OPACITY_MS), label = "toggleTrack",
    )
    val thumbColor by animateColorAsState(
        when {
            checked && enabled -> colors.onAccent
            checked -> colors.onAccentDisabled
            enabled -> colors.textSecondary
            else -> colors.textDisabled
        },
        tween(COMBO_OPACITY_MS), label = "toggleKnob",
    )
    Box(
        modifier = Modifier.size(40.dp, 20.dp).clip(CircleShape)
            .background(trackColor)
            .border(
                1.dp,
                if (checked) Color.Transparent else if (enabled) colors.strongStroke else colors.strongStrokeDisabled,
                CircleShape,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier.offset { IntOffset((thumbCenter - thumbWidth / 2).roundToPx(), 0) }
                .size(thumbWidth, thumbHeight).clip(CircleShape).background(thumbColor),
        )
    }
}

@Composable
fun FluentSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.heightIn(min = 36.dp)
            .fluentFocusRing(interaction, enabled = enabled)
            .fluentSpaceKey(interaction, enabled) { onCheckedChange(!checked) }
            .toggleable(checked, interaction, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        contentAlignment = Alignment.Center,
    ) {
        WinToggleSwitch(checked, enabled, interaction)
    }
}

@Composable
fun LikeButton(
    liked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 34.dp,
    likedTint: Color = Color(0xFFE8114B),
    unlikedTint: Color = LocalCirrusColors.current.textPrimary,
) {
    val tint by animateColorAsState(
        targetValue = if (liked) likedTint else unlikedTint,
        animationSpec = tween(CONTROL_STATE_MS, easing = FLYOUT_EASING),
        label = "likeTint",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = pointerPressScale(pressed)
    val label = if (liked) "取消喜欢" else "喜欢"
    Box(
        modifier = modifier
            .size(buttonSize)
            .fluentTooltip(label, interaction)
            .clip(ControlShape)
            .fluentSubtleFill(interaction)
            .fluentFocusRing(interaction)
            .fluentSpaceKey(interaction, onClick = onClick)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                stateDescription = if (liked) "已喜欢" else "未喜欢"
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(buttonSize * 0.54f).graphicsLayer { scaleX = scale; scaleY = scale },
        )
    }
}

@Composable
fun FluentCard(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
    background: Color = LocalCirrusColors.current.card,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = LocalCirrusColors.current
    Box(
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(1.dp, colors.stroke, shape),
        content = content,
    )
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    actionGlyph: String? = null,
) {
    val colors = LocalCirrusColors.current
    val compact = LocalCompactLayout.current
    Row(
        modifier = modifier.listElementMotion().fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = colors.textSecondary,
            fontSize = if (compact) 17.sp else 20.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 24.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (actionText != null && onAction != null) {
            LinkButton(actionText, onAction, leadingGlyph = actionGlyph)
        }
    }
}

/**
 * `App.xaml` AltColorAcrylicControlBackgroundBrush (TintOpacity 0.6) used by ForYou/Browse/UserDetail
 * play-count badges, and `BrowseView.xaml` banner type-title acrylic badge (Accent, TintOpacity 0.8).
 */
@Composable
internal fun PlaylistBadge(text: String, modifier: Modifier = Modifier, accent: Boolean = false, artworkTone: Color? = null) {
    val colors = LocalCirrusColors.current
    val tint = if (accent) {
        AcrylicTint(
            tint = colors.accent,
            tintOpacity = 0.8f,
            tintLuminosityOpacity = -1f,
            fallbackColor = colors.accent,
        )
    } else {
        AcrylicTint(
            tint = if (colors.isDark) Color.Black else Color.White,
            tintOpacity = 0.6f,
            tintLuminosityOpacity = -1f,
            fallbackColor = colors.flyout,
        )
    }
    AcrylicSurface(
        modifier = modifier,
        shape = RoundedCornerShape(4.dp),
        tintOverride = tint,
        staticBackdrop = artworkTone,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            color = if (accent) colors.onAccent else colors.textPrimary,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaCard(
    title: String,
    subtitle: String,
    imageUrl: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    badgeAlignment: Alignment = Alignment.TopEnd,
    explicit: Boolean = false,
    circular: Boolean = false,
    titleAlignment: TextAlign = TextAlign.Start,
    onLongClick: (() -> Unit)? = null,
    // Circle tiles in a carousel include breathing room. Grids own their own
    // gutters so search covers keep their common leading edge.
    circularInset: Dp = 0.dp,
    artworkOverlay: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? = null,
) {
    val colors = LocalCirrusColors.current
    val compact = LocalCompactLayout.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered = interaction.contentHovered()
    val artworkShape = if (circular) CircleShape else CardShape
    // A full-tile outline needs a gutter. For edge-aligned captions, keep
    // the ring on the artwork so it cannot cover a first letter or descender.
    val outlineTile = circular && circularInset >= 4.dp
    // The focus target is the parent, and may already be focused by the
    // time the nested image starts collecting its interaction source.
    var focused by remember(interaction) { mutableStateOf(false) }
    val showOutline = focused && LocalFluentInput.current.keyboardActive && LocalWindowInfo.current.isWindowFocused
    val face = if (circular) {
        // The artist style highlights the whole tile without dimming the portrait.
        val fill by animateColorAsState(
            colors.cardInteractionFill(pressed, hovered),
            tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "artistTileFill",
        )
        Modifier.clip(CardShape).background(fill)
            .then(if (hovered || pressed) Modifier.border(1.dp, colors.cardStroke, CardShape) else Modifier)
    } else Modifier
    Column(
        modifier = modifier.listElementMotion()
            .then(face)
            .then(if (showOutline && outlineTile) Modifier.fluentFocusOutline(CardShape, colors.isDark) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .fluentSpaceKey(interaction, onClick = onClick)
            .contextMenuInput(if (onLongClick == null) null else { _ -> onLongClick() })
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .then(if (circular && circularInset > 0.dp) Modifier.padding(circularInset) else Modifier),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(artworkShape)
                .then(if (showOutline && !outlineTile) Modifier.fluentFocusOutline(artworkShape, colors.isDark) else Modifier)
                .background(colors.cardSecondary)
                .border(1.dp, colors.stroke, artworkShape),
        ) {
            var tone by remember(imageUrl, badgeAlignment) { mutableStateOf<Color?>(null) }
            ListArtwork(
                imageUrl, title, Modifier.fillMaxSize(), ContentScale.Crop,
                onArtwork = if (badge != null && LocalAdvancedEffects.current) {
                    { bitmap -> tone = badgeTone(bitmap, left = badgeAlignment == Alignment.TopStart) }
                } else null,
            )
            if (!circular) {
                // NavigatiableDisplayCard.xaml: bottom-weighted FocusMaskRectangle.
                val opacity by animateFloatAsState(
                    targetValue = if (pressed) .5f else if (hovered) 1f else 0f,
                    animationSpec = tween(CONTROL_STATE_MS, easing = FLYOUT_EASING),
                    label = "cardFocusMask",
                )
                val mask = remember { Brush.verticalGradient(listOf(Color.Transparent, Color(0x7F000000))) }
                Box(Modifier.fillMaxSize().background(mask, alpha = opacity))
            }
            if (badge != null) PlaylistBadge(badge, Modifier.align(badgeAlignment).padding(4.dp), artworkTone = tone)
            artworkOverlay?.invoke(this)
        }
        Spacer(Modifier.height(if (circular) 8.dp else 4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (titleAlignment == TextAlign.Center) Arrangement.Center else Arrangement.Start,
        ) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = if (compact || circular) 12.sp else 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = if (compact || circular) 16.sp else 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = titleAlignment,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (explicit) {
                Spacer(Modifier.width(4.dp))
                CirrusIcon(Glyphs.Explicit, size = 13.dp, tint = colors.textTertiary)
            }
        }
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(if (circular) 4.dp else 2.dp))
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = if (circular) 10.sp else if (compact) 11.sp else 12.sp,
                lineHeight = if (circular) 14.sp else if (compact) 15.sp else 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = titleAlignment,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

internal val LocalTrackNotice = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** Keep the badge beside the title even when the title is ellipsized. */
@Composable
internal fun VipBadge(onArtwork: Boolean = false, muted: Boolean = false) {
    val colors = LocalCirrusColors.current
    val ink = when {
        onArtwork -> Color.White
        muted -> colors.textSecondary
        else -> colors.accent
    }
    val shape = RoundedCornerShape(3.dp)
    Spacer(Modifier.width(5.dp))
    Text(
        "VIP", fontSize = 9.sp, lineHeight = 12.sp, fontWeight = FontWeight.SemiBold, color = ink,
        maxLines = 1, softWrap = false, letterSpacing = 0.3.sp,
        modifier = Modifier.background(ink.copy(alpha = .09f), shape)
            .border(1.dp, ink.copy(alpha = if (colors.highContrast) 1f else .55f), shape)
            .padding(horizontal = 3.dp),
    )
}

@Composable
private fun unavailableAction(): () -> Unit {
    val notify = LocalTrackNotice.current
    val context = LocalContext.current
    return {
        if (notify != null) notify(COPYRIGHT_NOTICE)
        else android.widget.Toast.makeText(context, COPYRIGHT_NOTICE, android.widget.Toast.LENGTH_SHORT).show()
    }
}

/** Most rows pass through the viewport untouched. Allocate a colour clock
 * only on the first hover/press, then keep it for the reverse transition. */
@Composable
private fun Modifier.trackFill(target: Color): Modifier {
    val fill = remember { lazy(LazyThreadSafetyMode.NONE) { Animatable(Color.Transparent) } }
    if (target == Color.Transparent && !fill.isInitialized()) return this
    val color = fill.value
    LaunchedEffect(target) {
        color.animateTo(target, tween(CONTROL_STATE_MS, easing = FLYOUT_EASING))
    }
    return drawBehind {
        if (color.value.alpha > 0f) {
            val radius = 4.dp.toPx()
            drawRoundRect(color.value, cornerRadius = CornerRadius(radius))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    onNavigate: (Route) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int? = null,
    onMore: ((Rect) -> Unit)? = null,
    showCover: Boolean = true,
    showAlbum: Boolean = true,
    /** Upstream TrackListItem adds a separate Artists column (2*) on wide layouts. */
    showArtists: Boolean = false,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    /** Overrides the secondary line (the playback queue shows "Artist · Album" like upstream). */
    metadata: TrackMetadata? = null,
    /** Optional foreground overrides for the playback queue, whose contrast follows the dynamic background. */
    primaryTint: Color? = null,
    secondaryTint: Color? = null,
    /** Upstream TrackListItem has no trailing "…" button; right-tap opens the context menu. */
    showMoreButton: Boolean = true,
    // Search rows start at the same visible edge as cover cards, including the 2 dp row margin.
    contentInset: Dp = if (LocalCompactLayout.current) 6.dp else 10.dp,
    record: UserPlaybackRecord? = null,
    // Position in the lazy container, including leading headers and dividers.
    listIndex: Int? = null,
) {
    // LayoutCoordinates already follows a moving lazy item. Resolve the
    // window rectangle only when the user actually opens its menu.
    val unavailable = track.copyrightUnavailable
    val activate = if (unavailable) unavailableAction() else onClick
    val navigate: (Route) -> Unit = if (unavailable) ({ activate() }) else onNavigate
    val rowAnchor = remember { ContextAnchor() }
    val menuAnchor = if (showMoreButton && onMore != null) remember { ContextAnchor() } else rowAnchor
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered = interaction.contentHovered()
    val colors = LocalCirrusColors.current
    val compact = LocalCompactLayout.current
    val inPlayer = primaryTint != null || secondaryTint != null
    val rowColor = when {
        unavailable -> Color.Transparent
        inPlayer && pressed -> Color(0x13FFFFFF)
        inPlayer && hovered -> Color(0x20FFFFFF)
        else -> colors.cardInteractionFill(pressed, hovered)
    }
    val rowStroke = if (inPlayer) Color(0x1FFFFFFF) else colors.cardStroke
    val titleColor = primaryTint ?: when {
        unavailable -> colors.textSecondary
        isCurrent -> colors.accent
        else -> colors.textPrimary
    }
    val secondaryColor = secondaryTint ?: colors.textSecondary
    val tertiaryColor = secondaryTint ?: colors.textTertiary
    // TrackListItem.xaml: Grid Height="56" Margin="2" Padding="8 2" ColumnSpacing="8" CornerRadius="4";
    // columns 40 | 48 | 3* | 2* | 3* | 40.
    val subtitleText = when {
        metadata != null -> track.links(metadata, navigate)
        compact && (showArtists || showAlbum) && (track.artists.isNotEmpty() || track.albumName.isNotBlank()) ->
            track.links(if (showAlbum) TrackMetadata.Credits else TrackMetadata.Artists, navigate)
        else -> AnnotatedString(track.subtitle)
    }
    Row(
        modifier = modifier.listElementMotion()
            .fillMaxWidth()
            .padding(2.dp)
            .heightIn(min = if (compact) 48.dp else 56.dp)
            .then(if (unavailable && !colors.highContrast) Modifier.graphicsLayer { alpha = .55f } else Modifier)
            .trackFill(rowColor)
            .then(if (!unavailable && (hovered || pressed)) Modifier.border(1.dp, rowStroke, ControlShape) else Modifier)
            .fluentFocusRing(interaction, dark = inPlayer || colors.isDark)
            .semantics {
                if (unavailable) stateDescription = COPYRIGHT_NOTICE
                else if (isCurrent) {
                    selected = true
                    stateDescription = if (isPlaying) "正在播放" else "已暂停"
                }
            }
            .fluentSpaceKey(interaction, onClick = activate)
            .contextMenuInput(onMore, rowAnchor)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = if (unavailable) "查看不可播放原因" else "播放歌曲",
                onLongClickLabel = if (onMore != null) "更多操作" else null,
                onClick = activate,
                onLongClick = if (onMore != null) ({ onMore(menuAnchor.bounds()) }) else null,
            )
            .padding(horizontal = (contentInset - 2.dp).coerceAtLeast(0.dp), vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
    ) {
        if (index != null) {
            Text(
                text = index.toString(),
                color = if (isCurrent) colors.accent else secondaryColor,
                fontSize = if (compact) 11.sp else 14.sp,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = TextAlign.Center,
                // Keep triple-digit indices on one baseline, including the last visible row.
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.widthIn(min = if (compact) 24.dp else 40.dp),
            )
        }
        if (showCover) {
            val side = if (compact) 40.dp else 48.dp
            Box(
                modifier = Modifier
                    .size(side)
                    .clip(ControlShape)
                    .background(colors.cardSecondary),
            ) {
                ListArtwork(track.cover, track.name, side = side, listIndex = listIndex)
                if (!unavailable && compact && (hovered || pressed)) {
                    Box(Modifier.fillMaxSize().background(Color(0x64000000)), contentAlignment = Alignment.Center) {
                        CirrusIcon(Glyphs.Play, size = 17.dp, tint = Color.White)
                    }
                }
            }
        }
        val credits: @Composable RowScope.() -> Unit = {
            Row(
                modifier = Modifier.weight(if (!compact && showArtists) 3f else 1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = track.name,
                            color = if (isCurrent && primaryTint == null) colors.accent else titleColor,
                            fontSize = if (compact) 12.5.sp else 14.sp,
                            lineHeight = if (compact) 17.sp else 20.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (track.vip) VipBadge(onArtwork = inPlayer, muted = unavailable)
                        if (track.explicit) {
                            Spacer(Modifier.width(2.dp))
                            CirrusIcon(Glyphs.Explicit, size = if (compact) 13.dp else 16.dp, tint = tertiaryColor)
                        }
                    }
                    if (subtitleText.isNotBlank()) {
                        InlineTrackCredits {
                            Text(
                                text = subtitleText,
                                color = if (isCurrent && secondaryTint == null) {
                                    if (colors.highContrast) colors.accent else colors.accent.copy(alpha = 0.8f)
                                } else tertiaryColor,
                                fontSize = if (compact) 11.sp else 12.sp,
                                lineHeight = if (compact) 15.sp else 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (!unavailable && !compact && (hovered || pressed)) {
                    // Visual affordance only. The row owns the single play command.
                    Box(
                        Modifier.size(32.dp).clip(ControlShape)
                            .background(if (inPlayer) Color(0x19FFFFFF) else colors.controlFill)
                            .fluentButtonStroke(pressed, enabled = true),
                        contentAlignment = Alignment.Center,
                    ) { CirrusIcon(Glyphs.Play, size = 18.dp, tint = titleColor) }
                }
            }
            if (!compact && showArtists) {
                track.creditColumn(TrackMetadata.Artists, navigate, secondaryColor, Modifier.weight(2f))
            }
            if (!compact && showAlbum) {
                track.creditColumn(
                    TrackMetadata.Album, navigate, secondaryColor, Modifier.weight(if (showArtists) 3f else 0.7f),
                )
            }
        }
        if (record == null) {
            credits()
        } else {
            // TopChartTrackListItemStyle reserves the final column for plays.
            // The score line sits below the title, artist and album columns.
            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically, content = credits,
                )
                Box(Modifier.fillMaxWidth().height(8.dp), contentAlignment = Alignment.CenterStart) {
                    Spacer(Modifier.fillMaxWidth(record.score.coerceIn(0, 100) / 100f).height(2.dp)
                        .background(colors.accent, RoundedCornerShape(1.dp)))
                }
            }
            if (record.plays > 0) {
                Row(
                    Modifier.widthIn(min = if (compact) 32.dp else 60.dp)
                        .clearAndSetSemantics { contentDescription = "播放 ${record.plays} 次" },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                ) {
                    CirrusIcon(Glyphs.Play, size = if (compact) 10.dp else 12.dp, tint = tertiaryColor)
                    Text(
                        if (compact) formatPlayCount(record.plays) else "%,d".format(record.plays),
                        color = secondaryColor, fontSize = if (compact) 11.sp else 14.sp,
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
        if (record == null && track.durationMs > 0) {
            Text(
                text = remember(track.durationMs) { dev.cirrus.port.data.formatDuration(track.durationMs) },
                color = secondaryColor,
                fontSize = if (compact) 10.sp else 14.sp,
                maxLines = 1,
                modifier = Modifier.widthIn(min = if (compact) 30.dp else 40.dp),
                textAlign = TextAlign.Center,
            )
        }
        if (onMore != null && showMoreButton) {
            FluentIconButton(
                glyph = Glyphs.MoreHorizontal,
                onClick = { onMore(menuAnchor.bounds()) },
                modifier = Modifier.onPlaced { menuAnchor.position = it },
                buttonSize = if (compact) 26.dp else 32.dp,
                glyphSize = 16.dp,
                tint = secondaryColor,
                description = "更多操作",
            )
        }
    }
}

@Composable
fun PageHeader(
    title: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    parallaxY: androidx.compose.runtime.State<Float>,
) {
    val colors = LocalCirrusColors.current
    val density = LocalDensity.current
    // Each view's UpdateHeaders: collapseHeader = VerticalOffset >= 76; ToggleCompact(collapseHeader)
    // crossfades the header bar to the theme-aware acrylic brush over 200 ms while animating
    // dimensions over 400 ms (DualStateBorderComposition). `parallaxY` is the raw scroll offset;
    // translation is Clamp(Translation.Y, -76, 0) while the state uses the unclamped offset.
    val collapsePx = with(density) { ACRYLIC_HEADER_COLLAPSE_THRESHOLD.toPx() }
    val collapsed by remember(parallaxY, collapsePx) {
        androidx.compose.runtime.derivedStateOf { parallaxY.value <= -collapsePx }
    }
    val acrylicAlpha by animateFloatAsState(
        targetValue = if (collapsed) 1f else 0f,
        animationSpec = tween(ACRYLIC_HEADER_COLLAPSE_MS, easing = FLYOUT_EASING),
        label = "headerAcrylic",
    )
    val horizontalInset by animateDpAsState(
        targetValue = if (collapsed) 24.dp else 8.dp,
        animationSpec = tween(ACRYLIC_DIMENSION_MS, easing = FLYOUT_EASING),
        label = "headerCompactInset",
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(2f)
            .graphicsLayer { translationY = parallaxY.value.coerceIn(-collapsePx, 0f) + collapsePx * acrylicAlpha },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(PageHeaderHeight)
                .headerInput()
                .background(colors.card),
        ) {
            AcrylicSurface(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = acrylicAlpha },
                shape = androidx.compose.ui.graphics.RectangleShape,
                source = LocalPageBackdrop.current,
            ) {}
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(2.dp))
            } else {
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = if (LocalCompactLayout.current) 23.sp else 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) trailing()
            if (onRefresh != null) {
                LinkButton("刷新", onRefresh, leadingGlyph = Glyphs.ArrowSync)
            }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (loading) FluentProgressBar()
        }
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(10.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(colors.card, colors.card.copy(alpha = 0f))
                    )
                )
        )
    }
}

@Composable
fun TopOverlayBox(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize(), content = content)
}

@Composable
fun LoadingView(modifier: Modifier = Modifier) {
    val colors = LocalCirrusColors.current
    // Reserve the line before revealing it, so a fast cache hit never flashes
    // a spinner and a slower request cannot shift the rows around it.
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(150L)
        visible = true
    }
    val lineHeight = with(LocalDensity.current) { 20.sp.toDp() }
    Box(modifier.fillMaxSize().heightIn(min = lineHeight), contentAlignment = Alignment.Center) {
        if (visible) {
            // CloudDriveView.xaml uses a 16 dp ring with an 8 dp gap beside the caption.
            Row(
                modifier = Modifier.semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                    progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FluentProgressRing(Modifier.size(16.dp).clearAndSetSemantics {})
                Text("正在加载…", color = colors.textSecondary, fontSize = 14.sp, lineHeight = 20.sp)
            }
        }
    }
}

@Composable
fun StateView(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    glyph: String? = null,
    @DrawableRes svg: Int? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = LocalCirrusColors.current
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (svg != null) {
            MenuSvgIcon(svg, 56.dp, Modifier.padding(bottom = 2.dp))
        } else if (glyph != null) {
            CirrusIcon(glyph, size = 40.dp, tint = colors.textTertiary, modifier = Modifier.padding(bottom = 2.dp))
        }
        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            lineHeight = 24.sp,
        )
        Text(
            text = description,
            color = colors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
        )
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(4.dp))
            FluentButton(actionText, onAction, primary = true)
        }
    }
}

@Composable
fun ErrorView(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    StateView(
        title = "加载失败",
        description = message.ifBlank { "请检查网络连接后重试。" },
        modifier = modifier,
        glyph = Glyphs.ArrowSync,
        actionText = "重试",
        onAction = onRetry,
    )
}

@Composable
fun FluentChip(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    horizontalPadding: Dp = 13.dp,
    onClick: () -> Unit,
) {
    val colors = LocalCirrusColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val background by animateColorAsState(
        colors.buttonFill(true, pressed, hovered, primary = selected),
        tween(CONTROL_STATE_MS, easing = FLYOUT_EASING), label = "chipBackground",
    )
    val tint = when {
        selected && pressed -> colors.onAccentPressed
        selected -> colors.onAccent
        pressed -> colors.textSecondary
        else -> colors.textPrimary
    }
    Text(
        text = text,
        color = tint,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(PillShape)
            .background(background)
            .fluentButtonStroke(pressed, enabled = true, primary = selected, shape = PillShape)
            .fluentFocusRing(interaction, PillShape)
            .fluentSpaceKey(interaction, onClick = onClick)
            .semantics { if (selected) this.selected = true }
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 7.dp),
    )
}

fun playModeIcon(mode: PlayMode): String = when (mode) {
    PlayMode.Sequential -> Glyphs.Sequential
    PlayMode.RepeatAll -> Glyphs.RepeatAll
    PlayMode.RepeatOne -> Glyphs.RepeatOne
    PlayMode.Shuffle -> Glyphs.Shuffle
}

fun playModeLabel(mode: PlayMode): String = when (mode) {
    PlayMode.Sequential -> "顺序播放"
    PlayMode.RepeatAll -> "列表循环"
    PlayMode.RepeatOne -> "单曲循环"
    PlayMode.Shuffle -> "随机播放"
}

@Composable
fun ThinDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(LocalCirrusColors.current.stroke))
}

/** Lightweight fixed-column grid used inside regular scrolling page sections. */
@Composable
fun <T> CardGrid(
    items: List<T>,
    columns: Int,
    modifier: Modifier = Modifier,
    horizontalGap: Dp = 10.dp,
    verticalGap: Dp = 14.dp,
    card: @Composable (T) -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(verticalGap)) {
        for (rowItems in items.chunked(columns.coerceAtLeast(1))) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(horizontalGap),
            ) {
                for (item in rowItems) {
                    Box(Modifier.weight(1f)) { card(item) }
                }
                repeat(columns - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
