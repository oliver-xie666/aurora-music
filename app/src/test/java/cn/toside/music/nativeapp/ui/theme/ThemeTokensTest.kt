package cn.toside.music.nativeapp.ui.theme

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ThemeTokensTest {

    @Test
    fun testCoreColorTokensMatchSpec() {
        // Assert Aurora Green spec
        assertThat(AuroraColors.NeonGreen).isEqualTo(Color(0xFF00E676))
        // Assert Deep Space Dark spec
        assertThat(AuroraColors.BgBase).isEqualTo(Color(0xFF07090E))
        // Assert Surface Glass spec
        assertThat(AuroraColors.SurfaceGlass).isEqualTo(Color(0xBF101522))
        // Assert Mint subtext
        assertThat(AuroraColors.MintSubtext).isEqualTo(Color(0xFFB9F6CA))
        // Assert Card background
        assertThat(AuroraColors.CardBackground).isEqualTo(Color(0xFF131826))
    }

    @Test
    fun testAccentPaletteOptionsAvailable() {
        assertThat(AuroraColors.AccentBlue).isEqualTo(Color(0xFF2979FF))
        assertThat(AuroraColors.AmberGold).isEqualTo(Color(0xFFFFAB00))
        assertThat(AuroraColors.AccentPurple).isEqualTo(Color(0xFFD500F9))
        assertThat(AuroraColors.AccentPink).isEqualTo(Color(0xFFFF4081))
        assertThat(AuroraColors.AccentRed).isEqualTo(Color(0xFFFF1744))
    }

    @Test
    fun testDarkColorSchemeMapping() {
        val scheme = buildDarkColorScheme(AuroraColors.NeonGreen)
        assertThat(scheme.primary).isEqualTo(AuroraColors.NeonGreen)
        assertThat(scheme.background).isEqualTo(AuroraColors.BgBase)
        assertThat(scheme.surface).isEqualTo(AuroraColors.BgSurface)
    }

    @Test
    fun testTypographyTokensConfigured() {
        assertThat(AuroraTypography.headlineSmall.fontSize.value).isEqualTo(20f)
        assertThat(AuroraTypography.titleLarge.fontSize.value).isEqualTo(18f)
        assertThat(AuroraTypography.bodyMedium.fontSize.value).isEqualTo(13f)
        assertThat(AuroraTypography.labelSmall.fontSize.value).isEqualTo(11f)
    }
}

