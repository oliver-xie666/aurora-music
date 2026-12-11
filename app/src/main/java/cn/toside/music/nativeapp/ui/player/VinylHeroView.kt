package cn.toside.music.nativeapp.ui.player

import androidx.compose.animation.core.FastOutSlowInEasing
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

/** 唱片默认外框直径，也是内部等比缩放的基准值。 */
private val DefaultVinylDiscSize = 310.dp

/** 黑胶盘面直径（310dp 基准下的 260dp）。 */
private val VinylPlateSize = 260f

/**
 * 盘心（帖封面处）直径。取 200dp = 盘面的 77%，满足「封面不小于盘面 75%」的验收口径。
 *
 * 改这个值会连带影响中孔、边框与纹路环带：环带只剩外侧 30dp，因此纹路改成贴合环带的
 * 半径序列，纹路密度与旧版观感保持连续。
 */
private const val CenterLabelSize = 200f

/** 纹路半径落在封面之外的环带里（半径 100→130），不再被放大的封面整圈盖住。 */
private val GrooveRadii = listOf(104f, 110f, 116f, 122f, 127f)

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
 * 逐圈递进与暂停冻结复用 [rememberRecordRotationState]，不在本文件另写一份循环。
 *
 * 返回的 lambda 需要在绘制阶段读取（例如 `graphicsLayer { rotationZ = spinDegrees() }`），
 * 这样每帧只重绘、不重组整个唱片子树。
 */
@Composable
fun rememberVinylSpinDegrees(isPlaying: Boolean): () -> Float {
    val angle = rememberRecordRotationState(isPlaying = isPlaying, periodMs = VINYL_SPIN_PERIOD_MS)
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
                .size(scaled(VinylPlateSize))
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
                GrooveRadii.forEach { r ->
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
                    .size(scaled(CenterLabelSize))
                    .border(2.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (coverSong != null) {
                    AlbumCoverArt(
                        song = coverSong,
                        size = scaled(CenterLabelSize),
                        shape = CircleShape,
                        fallback = { VinylLabelFallback() }
                    )
                } else {
                    VinylLabelFallback()
                }

                // Spindle Hole：真实唱片盘心的小孔，固定 10dp（约封面直径的 5%），不随封面放大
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
