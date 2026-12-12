package cn.toside.music.nativeapp.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * 唱片旋转的启停契约。
 *
 * 背景：旋转是「一圈接一圈」的无限动画，只要它在跑，无障碍框架就永远等不到 idle，
 * `uiautomator dump`、Espresso `waitForIdle` 都会 10 秒超时（真机上表现为
 * `ERROR: could not get idle state`）。所以「什么时候不该转」是必须显式定义的行为，
 * 不能交给 `isPlaying` 一个布尔值决定。
 */
class RecordRotationPolicyTest {

    @Test
    fun rotatesWhenPlayingWithMotionAndNoAccessibility() {
        assertThat(
            shouldRotateRecord(
                isPlaying = true,
                motionScale = 1f,
                accessibilityEnabled = false
            )
        ).isTrue()
    }

    @Test
    fun rotatesWhenMotionScaleIsFractional() {
        assertThat(
            shouldRotateRecord(isPlaying = true, motionScale = 0.5f, accessibilityEnabled = false)
        ).isTrue()
    }

    @Test
    fun staysStillWhenSystemAnimationIsDisabled() {
        assertThat(
            shouldRotateRecord(isPlaying = true, motionScale = 0f, accessibilityEnabled = false)
        ).isFalse()
    }

    @Test
    fun staysStillWhenAccessibilityServiceIsActive() {
        // 无障碍服务（读屏、UiAutomator）在跑时，装饰性无限动画既干扰使用，也会让层级永不 idle。
        assertThat(
            shouldRotateRecord(isPlaying = true, motionScale = 1f, accessibilityEnabled = true)
        ).isFalse()
    }

    @Test
    fun staysStillWhenPaused() {
        assertThat(
            shouldRotateRecord(isPlaying = false, motionScale = 1f, accessibilityEnabled = false)
        ).isFalse()
        assertThat(
            shouldRotateRecord(isPlaying = false, motionScale = 0f, accessibilityEnabled = true)
        ).isFalse()
    }

    @Test
    fun negativeMotionScaleCountsAsDisabled() {
        // 部分 ROM 会把该值置为 -1 或异常值，不能当作「正常动画」放行。
        assertThat(
            shouldRotateRecord(isPlaying = true, motionScale = -1f, accessibilityEnabled = false)
        ).isFalse()
    }
}
