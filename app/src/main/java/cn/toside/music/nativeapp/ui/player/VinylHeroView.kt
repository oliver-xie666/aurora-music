package cn.toside.music.nativeapp.ui.player

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** 唱片默认外框直径，也是内部等比缩放的基准值。 */
private val DefaultVinylDiscSize = 310.dp

/** 唱片转一整圈的时间。 */
private const val VINYL_SPIN_PERIOD_MS = 20000

/**
 * 持有唱片的自转角度，交由父级（封面 / 歌词切换区）保管。
 *
 * 把无限动画提到切换容器之外，是为了让「歌词 → 封面」重新进场时唱片接着当前角度转，
 * 而不是从 0° 重新开始，否则切回封面的瞬间会看到唱片闪一下。
 *
 * 返回的 lambda 需要在绘制阶段读取（例如 `graphicsLayer { rotationZ = spinDegrees() }`），
 * 这样每帧只重绘、不重组整个唱片子树。
 */
@Composable
fun rememberVinylSpinDegrees(): () -> Float {
    val transition = rememberInfiniteTransition(label = "vinylSpin")
    val angle = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(VINYL_SPIN_PERIOD_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spinAngle"
    )
    return remember(angle) { { angle.value } }
}

/**
 * Realistic Micro-grooved Vinyl Record with Spring-Damped Mechanical Tonearm.
 * Aligned with Screen 03 (Vinyl Hero View) in UI Spec with reactive accent theming.
 *
 * @param discSize 唱片外框直径。车机矮屏（<= 480dp 高）需传小值，否则 310dp 定尺会溢出被裁切。
 * 内部所有子元素按 310dp 基准等比缩放，视觉比例不变。
 * @param spinDegrees 唱片自转角度来源，通常用 [rememberVinylSpinDegrees] 提供，在绘制阶段读取。
 */
@Composable
fun VinylHeroView(
    isPlaying: Boolean,
    coverTitle: String,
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
                .graphicsLayer { rotationZ = if (isPlaying) spinDegrees() else 0f },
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

            // Center Label (90dp)
            Box(
                modifier = Modifier
                    .size(scaled(90f))
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(AuroraTheme.colors.accentPrimary, Color(0xFF00B0FF))
                        )
                    )
                    .border(2.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                // Spindle Hole
                Box(
                    modifier = Modifier
                        .size(scaled(18f))
                        .clip(CircleShape)
                        .background(Color(0xFF07090E))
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
