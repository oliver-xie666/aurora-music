package cn.toside.music.nativeapp.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.theme.AuroraTheme
import kotlinx.coroutines.isActive

/** 唱片默认外框直径，也是内部等比缩放的基准值。 */
private val DefaultVinylDiscSize = 310.dp

/**
 * 唱片转一整圈的时间。盘面大、纹路多，比底栏小圆盘慢一半，否则旋起来晃眼。
 */
private const val VINYL_SPIN_PERIOD_MS = 20000

/**
 * 持有唱片的自转角度，交由父级（封面 / 歌词切换区）保管。
 *
 * 把旋转状态提到切换容器之外，是为了让「歌词 → 封面」重新进场时唱片接着当前角度转，
 * 而不是从 0° 重新开始，否则切回封面的瞬间会看到唱片闪一下。
 *
 * 内部用 [Animatable] 逐圈递进而不是 `rememberInfiniteTransition`：暂停时协程被取消，
 * 角度停在当前值，恢复播放从该角度继续；`rememberInfiniteTransition` 会归零，
 * 盘心换成真实封面后这个回弹非常刺眼。
 *
 * 返回的 lambda 需要在绘制阶段读取（例如 `graphicsLayer { rotationZ = spinDegrees() }`），
 * 这样每帧只重绘、不重组整个唱片子树。
 */
@Composable
fun rememberVinylSpinDegrees(isPlaying: Boolean): () -> Float {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (isActive) {
            angle.animateTo(
                targetValue = angle.value + 360f,
                animationSpec = tween(durationMillis = VINYL_SPIN_PERIOD_MS, easing = LinearEasing)
            )
        }
    }
    return remember(angle) { { angle.value } }
}

/**
 * Realistic Micro-grooved Vinyl Record with Spring-Damped Mechanical Tonearm.
 * Aligned with Screen 03 (Vinyl Hero View) in UI Spec with reactive accent theming.
 *
 * @param isPlaying 是否处于播放态；只影响唱臂起落，唱片角度由 [spinDegrees] 冻结 / 恢复。
 * @param coverSong 当前曲目，盘心显示它的专辑封面；无封面或传 null 时回退到渐变盘心，
 * 保证「有封面 / 没封面」两态都不出现空白。
 * @param discSize 唱片外框直径。车机矮屏（<= 480dp 高）需传小值，否则 310dp 定尺会溢出被裁切。
 * 内部所有子元素按 310dp 基准等比缩放，视觉比例不变。
 * @param spinDegrees 唱片自转角度来源，通常用 [rememberVinylSpinDegrees] 提供，在绘制阶段读取。
 */
@Composable
fun VinylHeroView(
    isPlaying: Boolean,
    coverSong: SongItem?,
    onVinylClick: () -> Unit,
    spinDegrees: () -> Float,
    modifier: Modifier = Modifier,
    discSize: Dp = DefaultVinylDiscSize
) {
    val scale = discSize.value / DefaultVinylDiscSize.value
    fun scaled(base: Float): Dp = (base * scale).dp


    // Spring Mechanical Tonearm Rotation: 0° on vinyl, -28° lifted up
    val tonearmAngle by animateFloatAsState(
        targetValue = if (isPlaying) 0f else -28f,
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "tonearmAngle"
    )

    Box(
        modifier = modifier
            .size(discSize)
            .clickable(onClick = onVinylClick),
        contentAlignment = Alignment.Center
    ) {
        // Outer Vinyl Disc (260dp)
        Box(
            modifier = Modifier
                .size(scaled(260f))
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF2C3242),
                            Color(0xFF131722),
                            Color(0xFF07090E)
                        )
                    )
                )
                .border(2.dp, Color(0x33FFFFFF), CircleShape)
                .graphicsLayer { rotationZ = spinDegrees() },
            contentAlignment = Alignment.Center
        ) {
            // Grooves Canvas
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radii = listOf(50f, 70f, 90f, 105f, 118f)
                radii.forEach { r ->
                    drawCircle(
                        color = Color(0x18FFFFFF),
                        radius = r.dp.toPx() * scale,
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
            }

            // Center Label (90dp)：有封面就贴封面，没有就保留原来的渐变盘心。
            Box(
                modifier = Modifier
                    .size(scaled(90f))
                    .border(2.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (coverSong != null) {
                    AlbumCoverArt(
                        song = coverSong,
                        size = scaled(90f),
                        shape = CircleShape,
                        fallback = { VinylLabelFallback() }
                    )
                } else {
                    VinylLabelFallback()
                }

                // Spindle Hole：真实唱片盘心的小孔，按 90dp 盘心比例收敛，别盖住封面主体
                Box(
                    modifier = Modifier
                        .size(scaled(10f))
                        .clip(CircleShape)
                        .background(Color(0x9907090E))
                )
            }
        }

        // Mechanical Tonearm (Top-Right Pivot)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = scaled(-10f), y = scaled(10f))
                .rotate(tonearmAngle)
        ) {
            // Pivot Base (24dp)
            Box(
                modifier = Modifier
                    .size(scaled(24f))
                    .clip(CircleShape)
                    .background(Color(0xFF5A6275))
                    .border(2.dp, Color(0xFFA0AABF), CircleShape)
            )

            // Metallic Arm
            Box(
                modifier = Modifier
                    .offset(x = scaled(10f), y = scaled(12f))
                    .size(width = scaled(4f), height = scaled(90f))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFFC0C7D5), Color(0xFF707A8D))
                        ),
                        RoundedCornerShape(2.dp)
                    )
            )

            // Cartridge Head with reactive accent color
            Box(
                modifier = Modifier
                    .offset(x = scaled(6f), y = scaled(100f))
                    .size(width = scaled(12f), height = scaled(18f))
                    .background(AuroraTheme.colors.accentPrimary, RoundedCornerShape(2.dp))
            )
        }
    }
}

/** 无封面时的盘心：改造前的强调色渐变，观感与旧版连续。 */
@Composable
private fun VinylLabelFallback() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(AuroraTheme.colors.accentPrimary, Color(0xFF00B0FF))
                )
            )
    )
}
