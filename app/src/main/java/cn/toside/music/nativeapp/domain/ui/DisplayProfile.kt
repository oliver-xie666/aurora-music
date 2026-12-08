package cn.toside.music.nativeapp.domain.ui

/** 窗口宽度档位。断点取 Material 3 WindowSizeClass 惯例值，单位 dp。 */
enum class WindowWidthClass {
    /** < 600dp：手机竖屏、小尺寸手机横屏。 */
    COMPACT,

    /** 600dp ~ 840dp：折叠屏展开、小平板、窄车机。 */
    MEDIUM,

    /** 840dp ~ 1440dp：平板、电视、主流车机中控。 */
    EXPANDED,

    /** >= 1440dp：大屏电视、超宽车机。 */
    LARGE
}

/** 屏幕形状，仅由宽高比决定，与绝对尺寸解耦。 */
enum class ScreenAspect {
    /** 宽高比 < 1.15：竖屏。 */
    PORTRAIT,

    /** 宽高比 1.15 ~ 2.30：常规横屏（16:9 电视、平板横放、手机横屏）。 */
    LANDSCAPE,

    /** 宽高比 >= 2.30：超宽横向（星越L 中控 1920×720 ≈ 2.67）。 */
    ULTRA_WIDE
}

/** 主导航形态。 */
enum class NavigationStyle {
    /** 底部横向导航栏，适合手机竖屏。 */
    BOTTOM_BAR,

    /** 窄侧边导航（仅图标），适合平板与车机。 */
    RAIL,

    /** 宽侧边导航（图标 + 文字），适合大屏电视。 */
    RAIL_EXPANDED
}

/** 全屏播放器布局。 */
enum class PlayerLayout {
    /** 单列纵向堆叠，手机竖屏。 */
    STACKED,

    /** 左右分栏：封面 / 歌词在左，标题、进度、控制在右。 */
    SPLIT
}

/** 歌单详情页布局。 */
enum class DetailLayout {
    /** 单列：封面在上、歌曲列表在下。 */
    SINGLE_COLUMN,

    /** 双栏：左侧歌单信息常驻，右侧歌曲列表独立滚动。 */
    TWO_PANE
}

/**
 * 一次布局决策的完整结果。
 *
 * 宽度值统一用 dp 数值（Float）而非 Compose 的 Dp，保持 domain 层零 UI 依赖，
 * 可在 JVM 单测直接断言；UI 层读取后自行转 `.dp`。
 *
 * @property contentMaxWidthDp 内容区最大宽度，0 表示不限制（随窗口铺满）。
 * @property miniPlayerMaxWidthDp 迷你播放器最大宽度，0 表示不限制。
 * @property isCompactHeight 可用高度是否偏低（<= 480dp），用于压缩垂直间距。
 */
data class LayoutSpec(
    val widthClass: WindowWidthClass,
    val aspect: ScreenAspect,
    val navigation: NavigationStyle,
    val playerLayout: PlayerLayout,
    val detailLayout: DetailLayout,
    val contentMaxWidthDp: Float,
    val miniPlayerMaxWidthDp: Float,
    val isCompactHeight: Boolean
)

/**
 * 响应式布局判定：窗口宽度档位 × 屏幕形状 → 具体布局形态。
 *
 * 两轴同时参与判定，避免单一宽高比在电视（16:9）与大屏平板上失效：
 * - **宽高比**决定"是否横向空间充裕"，超宽屏强制侧栏，不受宽度档位限制；
 * - **宽度档位**决定"能容纳几栏"，平板 / 电视 / 大屏即使 16:9 也能进入侧栏布局。
 *
 * 桩实现（TDD Red 阶段）：[resolve] 恒返回 [FALLBACK]，使测试以断言之差失败。
 */
object ResponsiveLayoutResolver {

    /** MEDIUM 起始宽度。 */
    const val MEDIUM_MIN_WIDTH_DP = 600f

    /** EXPANDED 起始宽度。 */
    const val EXPANDED_MIN_WIDTH_DP = 840f

    /** LARGE 起始宽度。 */
    const val LARGE_MIN_WIDTH_DP = 1440f

    /** 横屏起始宽高比。 */
    const val LANDSCAPE_MIN_RATIO = 1.15f

    /** 超宽屏起始宽高比。 */
    const val ULTRA_WIDE_MIN_RATIO = 2.30f

    /** 高度低于该值视为垂直空间紧张。 */
    const val COMPACT_HEIGHT_MAX_DP = 480f

    /** 非法尺寸的兜底：等同手机竖屏。 */
    val FALLBACK = LayoutSpec(
        widthClass = WindowWidthClass.COMPACT,
        aspect = ScreenAspect.PORTRAIT,
        navigation = NavigationStyle.BOTTOM_BAR,
        playerLayout = PlayerLayout.STACKED,
        detailLayout = DetailLayout.SINGLE_COLUMN,
        contentMaxWidthDp = 0f,
        miniPlayerMaxWidthDp = 0f,
        isCompactHeight = false
    )

    /** 计算宽高比；任一边非正数或非有限值时返回 0。 */
    fun aspectRatio(widthDp: Float, heightDp: Float): Float {
        if (!widthDp.isFinite() || !heightDp.isFinite()) return 0f
        if (widthDp <= 0f || heightDp <= 0f) return 0f
        val ratio = widthDp / heightDp
        return if (ratio.isFinite()) ratio else 0f
    }

    /** 按宽度归入档位。非法值一律归 COMPACT。 */
    fun widthClass(widthDp: Float): WindowWidthClass = when {
        !widthDp.isFinite() || widthDp <= 0f -> WindowWidthClass.COMPACT
        widthDp < MEDIUM_MIN_WIDTH_DP -> WindowWidthClass.COMPACT
        widthDp < EXPANDED_MIN_WIDTH_DP -> WindowWidthClass.MEDIUM
        widthDp < LARGE_MIN_WIDTH_DP -> WindowWidthClass.EXPANDED
        else -> WindowWidthClass.LARGE
    }

    /** 按宽高比归入形状。非法值一律归 PORTRAIT。 */
    fun aspect(widthDp: Float, heightDp: Float): ScreenAspect {
        val ratio = aspectRatio(widthDp, heightDp)
        return when {
            ratio <= 0f -> ScreenAspect.PORTRAIT
            ratio >= ULTRA_WIDE_MIN_RATIO -> ScreenAspect.ULTRA_WIDE
            ratio >= LANDSCAPE_MIN_RATIO -> ScreenAspect.LANDSCAPE
            else -> ScreenAspect.PORTRAIT
        }
    }

    /** 判定垂直空间是否紧张。非法值视为不紧张。 */
    fun isCompactHeight(heightDp: Float): Boolean =
        heightDp.isFinite() && heightDp > 0f && heightDp <= COMPACT_HEIGHT_MAX_DP

    /**
     * 综合判定。
     *
     * 决策顺序体现"宽高比优先"：超宽屏无论宽度档位如何都走侧栏——这是车机的核心场景，
     * 1920×720 在低密度下可能只算出 640dp 宽，纯宽度断点会误判成手机布局。
     */
    fun resolve(widthDp: Float, heightDp: Float): LayoutSpec {
        val ratio = aspectRatio(widthDp, heightDp)
        if (ratio <= 0f) return FALLBACK

        val widthClass = widthClass(widthDp)
        val aspect = aspect(widthDp, heightDp)

        val navigation = when {
            aspect == ScreenAspect.ULTRA_WIDE ->
                if (widthClass == WindowWidthClass.LARGE) NavigationStyle.RAIL_EXPANDED else NavigationStyle.RAIL
            widthClass == WindowWidthClass.COMPACT -> NavigationStyle.BOTTOM_BAR
            widthClass == WindowWidthClass.LARGE -> NavigationStyle.RAIL_EXPANDED
            else -> NavigationStyle.RAIL
        }

        val contentMaxWidthDp = when (navigation) {
            NavigationStyle.BOTTOM_BAR -> 0f
            NavigationStyle.RAIL_EXPANDED -> 1440f
            NavigationStyle.RAIL ->
                if (widthClass == WindowWidthClass.MEDIUM) 720f else 1120f
        }

        val miniPlayerMaxWidthDp = when (navigation) {
            NavigationStyle.BOTTOM_BAR -> 0f
            NavigationStyle.RAIL_EXPANDED -> 840f
            NavigationStyle.RAIL ->
                if (aspect == ScreenAspect.ULTRA_WIDE || widthClass != WindowWidthClass.MEDIUM) 720f else 560f
        }

        val playerLayout = when {
            aspect == ScreenAspect.ULTRA_WIDE -> PlayerLayout.SPLIT
            aspect == ScreenAspect.LANDSCAPE && widthClass != WindowWidthClass.COMPACT -> PlayerLayout.SPLIT
            else -> PlayerLayout.STACKED
        }

        val detailLayout = when {
            aspect == ScreenAspect.ULTRA_WIDE -> DetailLayout.TWO_PANE
            widthClass == WindowWidthClass.COMPACT -> DetailLayout.SINGLE_COLUMN
            widthClass == WindowWidthClass.MEDIUM ->
                if (aspect == ScreenAspect.LANDSCAPE) DetailLayout.TWO_PANE else DetailLayout.SINGLE_COLUMN
            else -> DetailLayout.TWO_PANE
        }

        return LayoutSpec(
            widthClass = widthClass,
            aspect = aspect,
            navigation = navigation,
            playerLayout = playerLayout,
            detailLayout = detailLayout,
            contentMaxWidthDp = contentMaxWidthDp,
            miniPlayerMaxWidthDp = miniPlayerMaxWidthDp,
            isCompactHeight = isCompactHeight(heightDp)
        )
    }
}
