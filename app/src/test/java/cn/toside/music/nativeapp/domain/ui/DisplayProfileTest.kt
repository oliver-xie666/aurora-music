package cn.toside.music.nativeapp.domain.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 响应式布局判定单测。
 *
 * 尺寸除注明 px 外，均按 dp 传入（Compose 的 maxWidth.value 即 dp）。
 * 真实设备映射见 docs/features/08-tvcar-widescreen-ui.md 的断点表。
 */
class DisplayProfileTest {

    private fun resolve(width: Float, height: Float) = ResponsiveLayoutResolver.resolve(width, height)

    // ---------- 宽度档位 ----------

    @Test
    fun `宽度 599 归 COMPACT`() {
        assertEquals(WindowWidthClass.COMPACT, ResponsiveLayoutResolver.widthClass(599f))
    }

    @Test
    fun `宽度 600 归 MEDIUM`() {
        assertEquals(WindowWidthClass.MEDIUM, ResponsiveLayoutResolver.widthClass(600f))
    }

    @Test
    fun `宽度 839 归 MEDIUM`() {
        assertEquals(WindowWidthClass.MEDIUM, ResponsiveLayoutResolver.widthClass(839f))
    }

    @Test
    fun `宽度 840 归 EXPANDED`() {
        assertEquals(WindowWidthClass.EXPANDED, ResponsiveLayoutResolver.widthClass(840f))
    }

    @Test
    fun `宽度 1439 归 EXPANDED`() {
        assertEquals(WindowWidthClass.EXPANDED, ResponsiveLayoutResolver.widthClass(1439f))
    }

    @Test
    fun `宽度 1440 归 LARGE`() {
        assertEquals(WindowWidthClass.LARGE, ResponsiveLayoutResolver.widthClass(1440f))
    }

    // ---------- 屏幕形状 ----------

    @Test
    fun `竖屏手机 393x851 判 PORTRAIT`() {
        val spec = resolve(393f, 851f)
        assertEquals(ScreenAspect.PORTRAIT, spec.aspect)
        assertEquals(WindowWidthClass.COMPACT, spec.widthClass)
        assertEquals(NavigationStyle.BOTTOM_BAR, spec.navigation)
        assertEquals(PlayerLayout.STACKED, spec.playerLayout)
        assertEquals(DetailLayout.SINGLE_COLUMN, spec.detailLayout)
        assertEquals(0f, spec.contentMaxWidthDp, 0.01f)
    }

    @Test
    fun `宽高比 1_15 边界归 LANDSCAPE`() {
        assertEquals(ScreenAspect.LANDSCAPE, ResponsiveLayoutResolver.aspect(115f, 100f))
    }

    @Test
    fun `宽高比 1_14 归 PORTRAIT`() {
        assertEquals(ScreenAspect.PORTRAIT, ResponsiveLayoutResolver.aspect(114f, 100f))
    }

    @Test
    fun `宽高比 2_30 边界归 ULTRA_WIDE`() {
        assertEquals(ScreenAspect.ULTRA_WIDE, ResponsiveLayoutResolver.aspect(230f, 100f))
    }

    @Test
    fun `宽高比 2_29 归 LANDSCAPE`() {
        assertEquals(ScreenAspect.LANDSCAPE, ResponsiveLayoutResolver.aspect(229f, 100f))
    }

    // ---------- 电视：本次改造的核心修复点 ----------

    @Test
    fun `电视 1080p 在 1_5 倍密度下 1280x720 走侧栏而非底部栏`() {
        val spec = resolve(1280f, 720f)
        assertEquals(WindowWidthClass.EXPANDED, spec.widthClass)
        assertEquals(ScreenAspect.LANDSCAPE, spec.aspect)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
        assertEquals(PlayerLayout.SPLIT, spec.playerLayout)
        assertEquals(DetailLayout.TWO_PANE, spec.detailLayout)
        assertTrue(spec.contentMaxWidthDp > 0f)
    }

    @Test
    fun `电视 1080p 在 2 倍密度下 960x540 走侧栏`() {
        val spec = resolve(960f, 540f)
        assertEquals(WindowWidthClass.EXPANDED, spec.widthClass)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
        assertEquals(PlayerLayout.SPLIT, spec.playerLayout)
    }

    @Test
    fun `4K 电视 1280x720dp 与 1080p 同档`() {
        val spec = resolve(1280f, 720f)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
    }

    @Test
    fun `大屏电视 2560x1440 用展开式侧栏`() {
        val spec = resolve(2560f, 1440f)
        assertEquals(WindowWidthClass.LARGE, spec.widthClass)
        assertEquals(NavigationStyle.RAIL_EXPANDED, spec.navigation)
        assertEquals(PlayerLayout.SPLIT, spec.playerLayout)
        assertEquals(1440f, spec.contentMaxWidthDp, 0.01f)
    }

    // ---------- 车机 ----------

    @Test
    fun `星越L 中控 1920x720px 在 2 倍密度下 960x360 判超宽屏`() {
        val spec = resolve(960f, 360f)
        assertEquals(ScreenAspect.ULTRA_WIDE, spec.aspect)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
        assertEquals(PlayerLayout.SPLIT, spec.playerLayout)
        assertTrue(spec.isCompactHeight)
    }

    @Test
    fun `超宽屏即使宽度落在 MEDIUM 也强制侧栏`() {
        val spec = resolve(640f, 240f)
        assertEquals(WindowWidthClass.MEDIUM, spec.widthClass)
        assertEquals(ScreenAspect.ULTRA_WIDE, spec.aspect)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
        assertEquals(PlayerLayout.SPLIT, spec.playerLayout)
    }

    @Test
    fun `超宽屏即使宽度落在 COMPACT 也强制侧栏`() {
        val spec = resolve(560f, 210f)
        assertEquals(WindowWidthClass.COMPACT, spec.widthClass)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
    }

    @Test
    fun `小尺寸车机 1024x600 不再被漏判为手机布局`() {
        val spec = resolve(1024f, 600f)
        assertEquals(WindowWidthClass.EXPANDED, spec.widthClass)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
        assertEquals(DetailLayout.TWO_PANE, spec.detailLayout)
        assertFalse(spec.isCompactHeight)
    }

    @Test
    fun `矮车机 1024x480 高度算紧凑`() {
        assertTrue(resolve(1024f, 480f).isCompactHeight)
    }

    @Test
    fun `车机迷你播放器限宽防止拉成长条`() {
        val spec = resolve(960f, 360f)
        assertTrue(spec.miniPlayerMaxWidthDp in 1f..959f)
    }

    // ---------- 折叠屏 / 平板 ----------

    @Test
    fun `折叠屏展开 673x841 竖屏用侧栏`() {
        val spec = resolve(673f, 841f)
        assertEquals(WindowWidthClass.MEDIUM, spec.widthClass)
        assertEquals(ScreenAspect.PORTRAIT, spec.aspect)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
        assertEquals(PlayerLayout.STACKED, spec.playerLayout)
        assertEquals(DetailLayout.SINGLE_COLUMN, spec.detailLayout)
    }

    @Test
    fun `平板横放 1280x800 双栏`() {
        val spec = resolve(1280f, 800f)
        assertEquals(NavigationStyle.RAIL, spec.navigation)
        assertEquals(DetailLayout.TWO_PANE, spec.detailLayout)
    }

    @Test
    fun `手机横屏 891x411 走分栏`() {
        val spec = resolve(891f, 411f)
        assertEquals(WindowWidthClass.EXPANDED, spec.widthClass)
        assertEquals(ScreenAspect.LANDSCAPE, spec.aspect)
        assertEquals(PlayerLayout.SPLIT, spec.playerLayout)
    }

    // ---------- 非法输入 ----------

    @Test
    fun `零尺寸兜底为手机竖屏`() {
        val spec = resolve(0f, 0f)
        assertEquals(ResponsiveLayoutResolver.FALLBACK, spec)
    }

    @Test
    fun `负尺寸兜底为手机竖屏`() {
        assertEquals(ResponsiveLayoutResolver.FALLBACK, resolve(-100f, 500f))
        assertEquals(ResponsiveLayoutResolver.FALLBACK, resolve(500f, -1f))
    }

    @Test
    fun `NaN 与非有限值兜底为手机竖屏`() {
        assertEquals(ResponsiveLayoutResolver.FALLBACK, resolve(Float.NaN, 800f))
        assertEquals(ResponsiveLayoutResolver.FALLBACK, resolve(800f, Float.NaN))
        assertEquals(ResponsiveLayoutResolver.FALLBACK, resolve(Float.POSITIVE_INFINITY, 800f))
    }

    @Test
    fun `非法输入时宽高比返回 0`() {
        assertEquals(0f, ResponsiveLayoutResolver.aspectRatio(0f, 100f), 0.001f)
        assertEquals(0f, ResponsiveLayoutResolver.aspectRatio(Float.NaN, 100f), 0.001f)
    }
}
