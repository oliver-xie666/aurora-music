package cn.toside.music.nativeapp.domain.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 播放页歌词滚动定位策略的纯逻辑用例。
 * 关注用户可观察的行为：当前行是否停在视觉中间、非法输入是否会把列表滚到不存在的行、
 * 首次进入与远距离跳转是否应该瞬时定位（而不是播一段长滚动）。
 */
class LyricScrollPlannerTest {

    @Test
    fun targetIndex_keepsActiveLineNearVisualCenter() {
        // 当前第 5 行，上方留 2 行 → 目标第 3 行，让当前行停在中间
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = 5, lineCount = 40)).isEqualTo(3)
    }

    @Test
    fun targetIndex_clampsToFirstLineWhenActiveLineAtTop() {
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = 0, lineCount = 40)).isEqualTo(0)
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = 1, lineCount = 40)).isEqualTo(0)
    }

    @Test
    fun targetIndex_neverExceedsListBounds() {
        // 末尾附近不能让目标行越过上界，否则会滚到不存在的行
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = 39, lineCount = 40)).isEqualTo(37)
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = 3, lineCount = 4)).isEqualTo(1)
    }

    @Test
    fun targetIndex_returnsNoScrollWhenLyricsEmpty() {
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = 0, lineCount = 0)).isEqualTo(-1)
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = -1, lineCount = 0)).isEqualTo(-1)
    }

    @Test
    fun targetIndex_returnsNoScrollWhenActiveLineOutOfRange() {
        // 歌词加载中 / 纯音乐场景下 activeLyricIndex 可能为 -1 或已越过列表长度
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = -1, lineCount = 20)).isEqualTo(-1)
        assertThat(LyricScrollPlanner.targetIndex(activeIndex = 20, lineCount = 20)).isEqualTo(-1)
    }

    @Test
    fun shouldAnimate_falseOnFirstEntry() {
        // 首次进入歌词页要瞬时定位，否则会看到一段长距离滚动，观感像卡顿
        assertThat(LyricScrollPlanner.shouldAnimate(fromIndex = null, toIndex = 12)).isFalse()
    }

    @Test
    fun shouldAnimate_trueForSingleLineAdvance() {
        assertThat(LyricScrollPlanner.shouldAnimate(fromIndex = 11, toIndex = 12)).isTrue()
        assertThat(LyricScrollPlanner.shouldAnimate(fromIndex = 12, toIndex = 11)).isTrue()
    }

    @Test
    fun shouldAnimate_falseWhenTargetUnchanged() {
        assertThat(LyricScrollPlanner.shouldAnimate(fromIndex = 12, toIndex = 12)).isFalse()
    }

    @Test
    fun shouldAnimate_falseForLongJump() {
        // 点远处歌词 / 拖进度条跨段：长距离滚动又慢又飘，改为瞬时定位
        assertThat(LyricScrollPlanner.shouldAnimate(fromIndex = 5, toIndex = 200)).isFalse()
        assertThat(
            LyricScrollPlanner.shouldAnimate(fromIndex = 5, toIndex = 5 + LyricScrollPlanner.MAX_ANIMATED_DISTANCE)
        ).isTrue()
        assertThat(
            LyricScrollPlanner.shouldAnimate(fromIndex = 5, toIndex = 6 + LyricScrollPlanner.MAX_ANIMATED_DISTANCE)
        ).isFalse()
    }

    @Test
    fun shouldAnimate_falseWhenTargetInvalid() {
        assertThat(LyricScrollPlanner.shouldAnimate(fromIndex = 3, toIndex = -1)).isFalse()
    }
}
