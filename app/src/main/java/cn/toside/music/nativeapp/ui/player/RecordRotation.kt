package cn.toside.music.nativeapp.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.isActive

/**
 * 唱片 / 底栏圆盘的旋转角度**状态**，是这类动画的唯一实现。
 *
 * 用 [Animatable] 逐圈递进而不是 `rememberInfiniteTransition`：暂停时协程被取消，
 * 角度就停在当前值，恢复播放从该角度继续。`rememberInfiniteTransition` 在暂停时归零，
 * 盘心换成真实封面后这个回弹会非常刺眼。
 *
 * 只在**绘制阶段**读取（`graphicsLayer { rotationZ = angle.value }` 或 `drawBehind`）：
 * 若在组合阶段把 `angle.value` 读成 `Float` 再传下去，旋转会让调用方每帧重组一次，
 * 底栏那种「圆盘 + 歌名 + 三枚控件」的子树会跟着 60fps 反复 measure/layout。
 *
 * 是否转动由 [shouldRotateRecord] 判定：暂停、系统关掉动画、或有无障碍服务在运行时一律静止，
 * 否则这个永远转的动画会让 `uiautomator dump` / Espresso 永远等不到 idle。
 *
 * @param periodMs 转一圈的时长，底栏（小圆盘）比唱片转得快一点。
 */
@Composable
fun rememberRecordRotationState(isPlaying: Boolean, periodMs: Int): Animatable<Float, AnimationVector1D> {
    val angle = remember { Animatable(0f) }
    val motionScale = rememberMotionScale().value
    val accessibilityEnabled = rememberAccessibilityEnabled().value
    val shouldRotate = shouldRotateRecord(
        isPlaying = isPlaying,
        motionScale = motionScale,
        accessibilityEnabled = accessibilityEnabled
    )
    LaunchedEffect(shouldRotate, periodMs) {
        if (!shouldRotate) return@LaunchedEffect
        while (isActive) {
            angle.animateTo(
                targetValue = angle.value + 360f,
                animationSpec = tween(durationMillis = periodMs, easing = LinearEasing)
            )
        }
    }
    return angle
}
