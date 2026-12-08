package cn.toside.music.nativeapp.domain.player

/** 歌词列表滚动定位策略。纯逻辑、无 Android 依赖，可直接 JVM 单测。 */
object LyricScrollPlanner {

    /** 当前行上方保留的行数，目的是让当前行停在视觉中间而不是贴顶。 */
    const val LEADING_LINES = 2

    /** 允许动画滚动的最大行距；超过则瞬时定位，避免长距离滚动又慢又飘。 */
    const val MAX_ANIMATED_DISTANCE = 12

    /** 无有效目标行时的返回值：调用方应保持当前位置不动。 */
    const val NO_TARGET = -1

    /**
     * 计算应滚动到的行下标。
     *
     * @return 合法下标落在 `0 until lineCount`；歌词为空或 [activeIndex] 不在列表内时返回 [NO_TARGET]。
     */
    fun targetIndex(activeIndex: Int, lineCount: Int, leadingLines: Int = LEADING_LINES): Int {
        if (lineCount <= 0) return NO_TARGET
        if (activeIndex !in 0 until lineCount) return NO_TARGET
        return (activeIndex - leadingLines).coerceIn(0, lineCount - 1)
    }

    /**
     * 判断从 [fromIndex] 滚到 [toIndex] 是否该用动画。
     *
     * 首次定位（[fromIndex] 为 null，通常是刚进入歌词页）与远距离跳转（点远处歌词、拖进度条跨段）
     * 都改为瞬时定位：前者避免打开瞬间就播一段长滚动，后者避免慢且发飘的动画。
     */
    fun shouldAnimate(fromIndex: Int?, toIndex: Int): Boolean {
        if (toIndex < 0) return false
        if (fromIndex == null || fromIndex < 0) return false
        val distance = kotlin.math.abs(toIndex - fromIndex)
        return distance in 1..MAX_ANIMATED_DISTANCE
    }
}
