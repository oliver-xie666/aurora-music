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
 * 需要把角度提到父级（全屏唱片跨「歌词 ↔ 封面」切换保角度）时，直接用这个状态在绘制阶段读取；
 * 只需要读当前值时用 [rememberRecordRotation]。
 *
 * @param periodMs 转一圈的时长，底栏（小圆盘）比唱片转得快一点。
 */
@Composable
fun rememberRecordRotationState(isPlaying: Boolean, periodMs: Int): Animatable<Float, AnimationVector1D> {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(isPlaying, periodMs) {
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            angle.animateTo(
                targetValue = angle.value + 360f,
                animationSpec = tween(durationMillis = periodMs, easing = LinearEasing)
            )
        }
    }
    return angle
}

/**
 * 唱片 / 圆盘当前旋转角度（组合阶段可读的取值）。
 *
 * 只是 [rememberRecordRotationState] 的薄包装；每帧都会触发重组调用方，
 * 所以盘面这类大子树请改用状态 + `graphicsLayer { rotationZ = ... }` 在绘制阶段读。
 */
@Composable
fun rememberRecordRotation(isPlaying: Boolean, periodMs: Int): Float =
    rememberRecordRotationState(isPlaying = isPlaying, periodMs = periodMs).value
