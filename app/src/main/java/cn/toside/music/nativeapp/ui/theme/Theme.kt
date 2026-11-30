package cn.toside.music.nativeapp.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class AuroraThemeColors(
    val bgBase: Color = AuroraColors.BgBase,
    val bgSurface: Color = AuroraColors.BgSurface,
    val surfaceGlass: Color = AuroraColors.SurfaceGlass,
    val cardBackground: Color = AuroraColors.CardBackground,
    val playerBackground: Color = AuroraColors.PlayerBackground,
    val borderGlass: Color = AuroraColors.BorderGlass,
    val dividerGlass: Color = AuroraColors.DividerGlass,
    val overlayMask: Color = AuroraColors.OverlayMask,
    val accentPrimary: Color = AuroraColors.NeonGreen,
    val accentSubtext: Color = AuroraColors.MintSubtext,
    val textPrimary: Color = AuroraColors.TextPrimary,
    val textSecondary: Color = AuroraColors.TextSecondary,
    val textTertiary: Color = AuroraColors.TextTertiary,
    val badgeHiRes: Color = AuroraColors.BadgeHiRes,
    val badgeFlac: Color = AuroraColors.BadgeFlac
) {
    val accent: Color get() = accentPrimary
}

val LocalAuroraColors = staticCompositionLocalOf { AuroraThemeColors() }

object AuroraTheme {
    val colors: AuroraThemeColors
        @Composable
        get() = LocalAuroraColors.current
}

fun buildDarkColorScheme(accent: Color = AuroraColors.NeonGreen): ColorScheme {
    return darkColorScheme(
        primary = accent,
        onPrimary = Color.Black,
        primaryContainer = accent.copy(alpha = 0.2f),
        onPrimaryContainer = accent,
        secondary = AuroraColors.MintSubtext,
        onSecondary = Color.Black,
        background = AuroraColors.BgBase,
        onBackground = AuroraColors.TextPrimary,
        surface = AuroraColors.BgSurface,
        onSurface = AuroraColors.TextPrimary,
        surfaceVariant = AuroraColors.CardBackground,
        onSurfaceVariant = AuroraColors.TextSecondary,
        outline = AuroraColors.BorderGlass,
        error = AuroraColors.ErrorRed,
        onError = Color.White
    )
}

fun buildLightColorScheme(accent: Color = AuroraColors.NeonGreen): ColorScheme {
    return lightColorScheme(
        primary = accent,
        onPrimary = Color.White,
        primaryContainer = accent.copy(alpha = 0.15f),
        onPrimaryContainer = accent,
        secondary = Color(0xFF00897B),
        onSecondary = Color.White,
        background = Color(0xFFF7F8FA),
        onBackground = Color(0xFF11141A),
        surface = Color.White,
        onSurface = Color(0xFF11141A),
        surfaceVariant = Color(0xFFECEFF4),
        onSurfaceVariant = Color(0xFF5A6275),
        outline = Color(0x1F000000),
        error = AuroraColors.ErrorRed,
        onError = Color.White
    )
}

private data class ThemePalette(
    val bgBase: Color,
    val bgSurface: Color,
    val surfaceGlass: Color,
    val cardBg: Color,
    val playerBg: Color,
    val borderGlass: Color,
    val dividerGlass: Color,
    val overlayMask: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color
)

@Composable
fun AuroraMusicTheme(
    accentColor: Color = AuroraColors.NeonGreen,
    isPureBlack: Boolean = false,
    isLight: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = when {
        isLight -> ThemePalette(
            bgBase = Color(0xFFF7F8FA),
            bgSurface = Color(0xFFFFFFFF),
            surfaceGlass = Color(0xF2FFFFFF),
            cardBg = Color(0xFFFFFFFF),
            playerBg = Color(0xFFFFFFFF),
            borderGlass = Color(0x18000000),
            dividerGlass = Color(0x10000000),
            overlayMask = Color(0x66000000),
            textPrimary = Color(0xFF11141A),
            textSecondary = Color(0xFF5A6275),
            textTertiary = Color(0xFF8E95A5)
        )
        isPureBlack -> ThemePalette(
            bgBase = Color.Black,
            bgSurface = Color(0xFF070709),
            surfaceGlass = Color(0xE60A0A0C),
            cardBg = Color(0xFF0F1014),
            playerBg = Color.Black,
            borderGlass = Color(0x1AFFFFFF),
            dividerGlass = Color(0x1AFFFFFF),
            overlayMask = Color(0x99000000),
            textPrimary = Color.White,
            textSecondary = Color(0xFF8E95A5),
            textTertiary = Color(0xFF565E70)
        )
        else -> ThemePalette(
            bgBase = AuroraColors.BgBase,
            bgSurface = AuroraColors.BgSurface,
            surfaceGlass = AuroraColors.SurfaceGlass,
            cardBg = AuroraColors.CardBackground,
            playerBg = AuroraColors.PlayerBackground,
            borderGlass = AuroraColors.BorderGlass,
            dividerGlass = AuroraColors.DividerGlass,
            overlayMask = AuroraColors.OverlayMask,
            textPrimary = AuroraColors.TextPrimary,
            textSecondary = AuroraColors.TextSecondary,
            textTertiary = AuroraColors.TextTertiary
        )
    }

    val extendedColors = AuroraThemeColors(
        bgBase = palette.bgBase,
        bgSurface = palette.bgSurface,
        surfaceGlass = palette.surfaceGlass,
        cardBackground = palette.cardBg,
        playerBackground = palette.playerBg,
        borderGlass = palette.borderGlass,
        dividerGlass = palette.dividerGlass,
        overlayMask = palette.overlayMask,
        textPrimary = palette.textPrimary,
        textSecondary = palette.textSecondary,
        textTertiary = palette.textTertiary,
        accentPrimary = accentColor,
        accentSubtext = if (accentColor == AuroraColors.NeonGreen) AuroraColors.MintSubtext else accentColor.copy(alpha = 0.8f)
    )

    val colorScheme = (if (isLight) {
        buildLightColorScheme(accent = accentColor)
    } else {
        buildDarkColorScheme(accent = accentColor)
    }).copy(
        background = palette.bgBase,
        onBackground = palette.textPrimary,
        surface = palette.bgSurface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.cardBg,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.borderGlass
    )

    CompositionLocalProvider(
        LocalAuroraColors provides extendedColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AuroraTypography,
            content = content
        )
    }
}
