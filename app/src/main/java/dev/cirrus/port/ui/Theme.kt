package dev.cirrus.port.ui

import android.graphics.Typeface
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class CirrusColors(
    val isDark: Boolean,
    val mica: Color,
    val card: Color,
    val cardFill: Color,
    val cardStroke: Color,
    val cardSecondary: Color,
    val cardTertiary: Color,
    val stroke: Color,
    val strokeStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textDisabled: Color,
    val accent: Color,
    val onAccent: Color,
    val controlFill: Color,
    val controlFillSecondary: Color,
    val controlFillTertiary: Color,
    val controlStroke: Color,
    val badge: Color,
    val badgeText: Color,
    val error: Color,
    val success: Color,
    val flyout: Color,
    val selectedRail: Color,
    val highContrast: Boolean = false,
)

private val LightColors = CirrusColors(
    isDark = false,
    mica = Color(0xFFF3F3F3),
    card = Color(0xFFFAFAFA),
    cardFill = Color(0xB3FFFFFF),
    cardStroke = Color(0x0F000000),
    cardSecondary = Color(0xFFF1F1F1),
    cardTertiary = Color(0xFFE8E8E8),
    stroke = Color(0x12000000),
    strokeStrong = Color(0x24000000),
    textPrimary = Color(0xE4000000),
    textSecondary = Color(0x9E000000),
    textTertiary = Color(0x72000000),
    textDisabled = Color(0x5C000000),
    accent = Color(0xFF005FB8),
    onAccent = Color(0xFFFFFFFF),
    controlFill = Color(0xB3FFFFFF),
    controlFillSecondary = Color(0x80F9F9F9),
    controlFillTertiary = Color(0x4DF9F9F9),
    controlStroke = Color(0x0F000000),
    badge = Color(0xA6000000),
    badgeText = Color(0xFFFFFFFF),
    error = Color(0xFFC42B1C),
    success = Color(0xFF0F7B0F),
    flyout = Color(0xFFF9F9F9),
    selectedRail = Color(0xCCFFFFFF),
)

private val DarkColors = CirrusColors(
    isDark = true,
    mica = Color(0xFF202020),
    card = Color(0xFF2B2B2B),
    cardFill = Color(0x0DFFFFFF),
    cardStroke = Color(0x19000000),
    cardSecondary = Color(0xFF323232),
    cardTertiary = Color(0xFF3A3A3A),
    stroke = Color(0x17FFFFFF),
    strokeStrong = Color(0x2EFFFFFF),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xC5FFFFFF),
    textTertiary = Color(0x87FFFFFF),
    textDisabled = Color(0x5DFFFFFF),
    accent = Color(0xFF60CDFF),
    onAccent = Color(0xFF000000),
    controlFill = Color(0x0FFFFFFF),
    controlFillSecondary = Color(0x15FFFFFF),
    controlFillTertiary = Color(0x08FFFFFF),
    controlStroke = Color(0x12FFFFFF),
    badge = Color(0x99000000),
    badgeText = Color(0xFFFFFFFF),
    error = Color(0xFFFF99A4),
    success = Color(0xFF6CCB5F),
    flyout = Color(0xFF2C2C2C),
    selectedRail = Color(0xFF343434),
)

// Contrast themes pair opaque surfaces with semantic foregrounds. Keep the
// Cirrus blue accent, darkening it on white and lightening it on black.
private val ContrastLight = LightColors.copy(
    highContrast = true,
    mica = Color.White, card = Color.White, cardFill = Color.White,
    cardSecondary = Color(0xFFF5F5F5), cardTertiary = Color(0xFFE8E8E8),
    cardStroke = Color(0xFF737373), stroke = Color(0xFF737373), strokeStrong = Color.Black,
    textPrimary = Color.Black, textSecondary = Color(0xFF1E1E1E),
    textTertiary = Color(0xFF383838), textDisabled = Color(0xFF606060),
    accent = Color(0xFF003E87), onAccent = Color.White,
    controlFill = Color.White, controlFillSecondary = Color(0xFFE9F3FF),
    controlFillTertiary = Color(0xFFDBE8F7), controlStroke = Color(0xFF333333),
    badge = Color.Black, badgeText = Color.White,
    error = Color(0xFF8B001C), success = Color(0xFF005112),
    flyout = Color.White, selectedRail = Color(0xFFDFEEFF),
)

private val ContrastDark = DarkColors.copy(
    highContrast = true,
    mica = Color.Black, card = Color.Black, cardFill = Color.Black,
    cardSecondary = Color(0xFF101010), cardTertiary = Color(0xFF191919),
    cardStroke = Color(0xFF909090), stroke = Color(0xFF909090), strokeStrong = Color.White,
    textPrimary = Color.White, textSecondary = Color(0xFFF0F0F0),
    textTertiary = Color(0xFFD5D5D5), textDisabled = Color(0xFFA5A5A5),
    accent = Color(0xFF73D8FF), onAccent = Color.Black,
    controlFill = Color.Black, controlFillSecondary = Color(0xFF142434),
    controlFillTertiary = Color(0xFF203548), controlStroke = Color(0xFFD6D6D6),
    badge = Color.White, badgeText = Color.Black,
    error = Color(0xFFFFB6B6), success = Color(0xFF9DFFAE),
    flyout = Color.Black, selectedRail = Color(0xFF1A3546),
)

internal fun cirrusColors(dark: Boolean, highContrast: Boolean): CirrusColors = when {
    highContrast -> if (dark) ContrastDark else ContrastLight
    dark -> DarkColors
    else -> LightColors
}

val LocalCirrusColors = staticCompositionLocalOf { LightColors }

// Common_themeresources_any.xaml. Keep control states separate from card and page surfaces.
internal val CirrusColors.controlStrokeSecondary: Color
    get() = if (highContrast) controlStroke else if (isDark) Color(0x18FFFFFF) else Color(0x29000000)
internal val CirrusColors.controlFillDisabled: Color
    get() = if (highContrast) cardSecondary else if (isDark) Color(0x0BFFFFFF) else Color(0x4DF9F9F9)
internal val CirrusColors.accentDisabled: Color
    get() = if (highContrast) textDisabled else if (isDark) Color(0x28FFFFFF) else Color(0x37000000)
internal val CirrusColors.onAccentDisabled: Color
    get() = if (highContrast) onAccent else if (isDark) Color(0x87FFFFFF) else Color.White
internal val CirrusColors.onAccentPressed: Color
    get() = if (highContrast) onAccent else if (isDark) Color(0x80000000) else Color(0xB3FFFFFF)
internal val CirrusColors.strongStroke: Color
    get() = if (highContrast) strokeStrong else if (isDark) Color(0x8BFFFFFF) else Color(0x72000000)
internal val CirrusColors.strongStrokeDisabled: Color
    get() = if (highContrast) textDisabled else if (isDark) Color(0x28FFFFFF) else Color(0x37000000)

// SettingsView's ComboBox.ItemTemplate renders each family in its own typeface. Use Android's
// public family aliases rather than bundling desktop fonts or reading vendor font directories.
internal val displayFontFamilies: Map<String, FontFamily> by lazy {
    val defaults = linkedMapOf<String, FontFamily>("默认字体" to FontFamily.SansSerif)
    val native = listOf(
        "Casual" to "casual", "Cursive" to "cursive",
        "HarmonyOS Sans SC" to "HarmonyOS Sans SC",
        "Monospace" to "monospace", "Roboto Flex" to "roboto-flex",
        "Sans Serif Condensed" to "sans-serif-condensed",
        "Sans Serif Light" to "sans-serif-light", "Sans Serif Small Caps" to "sans-serif-smallcaps",
        "Serif" to "serif", "Serif Monospace" to "serif-monospace",
        "Source Sans Pro" to "source-sans-pro",
    )
    for ((name, alias) in native) {
        val face = Typeface.create(alias, Typeface.NORMAL)
        if (face != Typeface.DEFAULT) defaults[name] = FontFamily(face)
        // Keep the legacy preference usable on devices without this OEM family.
        else if (name == "HarmonyOS Sans SC") defaults[name] = FontFamily.SansSerif
    }
    defaults
}

// Windows type ramp, respecting the Android user's font scale and preferred family.
private fun cirrusTypography(family: FontFamily) = Typography(
    bodyLarge = TextStyle(fontFamily = family, fontSize = 14.sp, lineHeight = 20.sp),
    bodyMedium = TextStyle(fontFamily = family, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = family, fontSize = 12.sp, lineHeight = 16.sp),
    titleLarge = TextStyle(fontFamily = family, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = family, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontFamily = family, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    labelLarge = TextStyle(fontFamily = family, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    labelMedium = TextStyle(fontFamily = family, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = family, fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
fun CirrusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    displayFont: String = "默认字体",
    content: @Composable () -> Unit,
) {
    val typography = remember(displayFont) {
        cirrusTypography(displayFontFamilies[displayFont] ?: FontFamily.SansSerif)
    }
    val colors = cirrusColors(darkTheme, LocalHighTextContrast.current)
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.mica,
            onBackground = colors.textPrimary,
            surface = colors.card,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.cardSecondary,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.strokeStrong,
            error = colors.error,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.mica,
            onBackground = colors.textPrimary,
            surface = colors.card,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.cardSecondary,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.strokeStrong,
            error = colors.error,
        )
    }
    CompositionLocalProvider(LocalCirrusColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = typography) {
            FluentInputHost(content)
        }
    }
}

val CardShape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
val ControlShape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)
val PillShape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
