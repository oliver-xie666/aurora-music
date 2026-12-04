package cn.toside.music.nativeapp.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Aurora Music Mobile Design System - Color Tokens
 * Aligned with docs/design/LX_MUSIC_MOBILE_UI_SPEC.md (Dark Glassmorphism)
 */
object AuroraColors {
    // Backgrounds & Surfaces
    val BgBase = Color(0xFF07090E)
    val BgSurface = Color(0xFF0D111A)
    val SurfaceGlass = Color(0xBF101522)       // 75% frosted glass
    val CardBackground = Color(0xFF131826)
    val PlayerBackground = Color(0xFF0C0F17)
    val BorderGlass = Color(0x26FFFFFF)         // 15% white border
    val DividerGlass = Color(0x1AFFFFFF)        // 10% white divider
    val OverlayMask = Color(0x80000000)         // 50% black backdrop

    // Core Accent: Neon Aurora Green
    val NeonGreen = Color(0xFF00E676)
    val MintSubtext = Color(0xFFB9F6CA)
    val NeonGreenGlow = Color(0x3300E676)

    // Palette Options (User customizable accent)
    val AccentBlue = Color(0xFF2979FF)
    val AmberGold = Color(0xFFFFAB00)
    val AccentPurple = Color(0xFFD500F9)
    val AccentPink = Color(0xFFFF4081)
    val AccentRed = Color(0xFFFF1744)

    // Typography & Content
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xFF8E95A5)
    val TextTertiary = Color(0xFF5A6275)
    val TextDisabled = Color(0xFF3E4455)

    // Badges & Status
    val BadgeHiRes = Color(0xFFFFD700)
    val BadgeFlac = Color(0xFF00E676)
    val BadgeLossy = Color(0xFF888899)
    val ErrorRed = Color(0xFFFF5252)
}

