package cn.toside.music.nativeapp.ui.player

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * 系统动画时长缩放，供热区 [shouldRotateRecord] 判定。
 *
 * `uiautomator dump` / Espresso 需要一个能停下来的界面，而唱片旋转是不会自己停的无限动画。
 * 测试与「移除动画」场景都应该让盘面静止，所以这里跟着设置项的变更实时更新，而不是只在
 * 组合时读一次——同一进程内改设置也必须立刻生效。
 */
@Composable
internal fun rememberMotionScale(): State<Float> {
    val context = LocalContext.current
    val scale = remember { mutableStateOf(readMotionScale(context)) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scale.value = readMotionScale(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return scale
}

/** 读取动画时长缩放；设置项缺失或读取失败时按「动画正常」处理。 */
private fun readMotionScale(context: Context): Float =
    runCatching {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
    }.getOrDefault(1f)

/**
 * 是否有无障碍服务（读屏、UiAutomator 等）在运行。
 *
 * 这个状态会在应用运行中被外部改变：`uiautomator dump` 自己就是一个无障碍服务，
 * 它连上来的那一刻本进程必须立刻停转，否则它等到超时也拿不到 idle。所以走监听而不是快照。
 */
@Composable
internal fun rememberAccessibilityEnabled(): State<Boolean> {
    val context = LocalContext.current
    val manager = remember(context) {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    val enabled = remember(manager) { mutableStateOf(manager?.isEnabled == true) }
    DisposableEffect(manager) {
        if (manager == null) return@DisposableEffect onDispose { }
        val listener = AccessibilityManager.AccessibilityStateChangeListener { enabled.value = it }
        @Suppress("DEPRECATION")
        manager.addAccessibilityStateChangeListener(listener)
        onDispose {
            @Suppress("DEPRECATION")
            manager.removeAccessibilityStateChangeListener(listener)
        }
    }
    return enabled
}
