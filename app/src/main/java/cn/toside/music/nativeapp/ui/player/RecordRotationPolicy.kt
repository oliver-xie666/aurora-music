package cn.toside.music.nativeapp.ui.player

/**
 * 唱片 / 圆盘是否应该旋转。
 *
 * 旋转是一圈接一圈的无限动画：它在跑的时候，无障碍框架永远等不到 idle，
 * `uiautomator dump` 会报 `ERROR: could not get idle state`，Espresso 的 `waitForIdle` 会超时；
 * 对读屏用户来说，装饰性永动画面本身也是干扰。因此「不转」需要三个明确条件：
 * 没在播放、系统关掉了动画、或有无障碍服务在运行。
 *
 * @param motionScale 系统动画时长缩放（`Settings.Global.ANIMATOR_DURATION_SCALE`），0 表示动画被关闭；
 *   部分 ROM 会给出 -1 之类的异常值，一律按「关闭」处理。
 * @param accessibilityEnabled 是否有无障碍服务在运行（读屏、UiAutomator 等）。
 */
internal fun shouldRotateRecord(
    isPlaying: Boolean,
    motionScale: Float,
    accessibilityEnabled: Boolean
): Boolean = isPlaying && motionScale > 0f && !accessibilityEnabled
