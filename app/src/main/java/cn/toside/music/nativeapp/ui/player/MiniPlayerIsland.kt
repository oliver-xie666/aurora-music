package cn.toside.music.nativeapp.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** 底栏圆盘转一圈的时长：只有 42dp，转得比全屏唱片快一点才看得出在转。 */
private const val MINI_ROTATION_PERIOD_MS = 12000

/** 底栏三枚播放控件的最小触控边长（Material 3 无障碍下限 48dp）。 */
private val TRANSPORT_TOUCH_SIZE = 48.dp

/** 播放 / 暂停视觉圆盘直径：比触控区小，留出误触余量。 */
private val PLAY_BUTTON_DIAMETER = 36.dp

/** 切歌图标视觉尺寸：只影响绘制，命中区由 [TRANSPORT_TOUCH_SIZE] 决定。 */
private val TRANSPORT_ICON_SIZE = 20.dp

/**
 * Floating Mini Player Island Capsule (Z: 300)
 * Aligned with Screen 01/02/06 UI Specification with reactive theme bindings.
 *
 * 左侧圆盘显示当前曲目的专辑封面，播放时缓慢旋转、暂停停在当前角度；
 * 拿不到封面时回退到改造前的黑胶渐变（霓虹心点），不出现空白圆。
 */
@Composable
fun MiniPlayerIsland(
    uiState: PlaybackUiState,
    onIntent: (PlaybackIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val song = uiState.currentSong ?: return
    // 只持有角度状态，在绘制阶段读取：底栏若按组合阶段读值，旋转会让整行（含歌名、
    // 歌手文本）每帧重组一次；graphicsLayer 的 lambda 只在绘制阶段取值，组合次数不再跟帧率挂钩。
    val rotation = rememberRecordRotationState(
        isPlaying = uiState.isPlaying,
        periodMs = MINI_ROTATION_PERIOD_MS
    )

    Box(
        modifier = modifier
            .fillMaxWidth(0.92f)
            .height(58.dp)
            .clip(RoundedCornerShape(29.dp))
            .background(AuroraTheme.colors.surfaceGlass)
            .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(29.dp))
            .clickable { onIntent(PlaybackIntent.SetFullPlayerOpen(true)) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Mini Rotating Cover (42dp)
            AlbumCoverArt(
                song = song,
                size = 42.dp,
                shape = CircleShape,
                modifier = Modifier
                    .graphicsLayer { rotationZ = rotation.value }
                    .border(1.dp, AuroraTheme.colors.borderGlass, CircleShape),
                fallback = { MiniVinylFallback() }
            )

            Spacer(modifier = Modifier.width(10.dp))

            // Track Title & Artist
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = song.name,
                    color = AuroraTheme.colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    // 取链期间主标题仍是与音频一致的旧歌，副行提示正在准备的下一首。
                    // 本地曲目直接标明来源，避免用户以为还在走在线音源。
                    text = when {
                        uiState.pendingSong != null -> "正在准备《${uiState.pendingSong.name}》"
                        SourceType.isLocal(song.source) -> "${song.singer} • 本地"
                        else -> "${song.singer} • ${song.quality.badge}"
                    },
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(2.dp))

            // Previous Track Button：与全屏播放器共用 PlaybackIntent.Previous，不重复实现切歌逻辑。
            // 命中区取 48dp、图标维持 20dp；描述挂在外层可点节点上，读屏与测试量到的都是真实触控区。
            Box(
                modifier = Modifier
                    .size(TRANSPORT_TOUCH_SIZE)
                    .clip(CircleShape)
                    .clickable { onIntent(PlaybackIntent.Previous) }
                    .semantics { contentDescription = "上一首" },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.SkipPrevious,
                    contentDescription = null,
                    tint = AuroraTheme.colors.textPrimary,
                    modifier = Modifier.size(TRANSPORT_ICON_SIZE)
                )
            }

            Spacer(modifier = Modifier.width(2.dp))

            // Play / Pause Circle Button：触控区 48dp，视觉圆盘 36dp，点按圆盘外沿同样生效。
            Box(
                modifier = Modifier
                    .size(TRANSPORT_TOUCH_SIZE)
                    .clip(CircleShape)
                    .clickable { onIntent(PlaybackIntent.TogglePlayPause) }
                    .semantics { contentDescription = if (uiState.isPlaying) "暂停" else "播放" },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(PLAY_BUTTON_DIAMETER)
                        .clip(CircleShape)
                        .background(AuroraTheme.colors.accentPrimary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (uiState.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(TRANSPORT_ICON_SIZE)
                    )
                }
            }

            Spacer(modifier = Modifier.width(2.dp))

            // Next Track Button：与全屏播放器共用 PlaybackIntent.Next，不重复实现切歌逻辑。
            Box(
                modifier = Modifier
                    .size(TRANSPORT_TOUCH_SIZE)
                    .clip(CircleShape)
                    .clickable { onIntent(PlaybackIntent.Next) }
                    .semantics { contentDescription = "下一首" },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.SkipNext,
                    contentDescription = null,
                    tint = AuroraTheme.colors.textPrimary,
                    modifier = Modifier.size(TRANSPORT_ICON_SIZE)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))
        }
    }
}

/** 无封面时的底栏圆盘：原有的黑胶渐变盘面 + 强调色心点。 */
@Composable
private fun MiniVinylFallback() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF2A2E3D), Color(0xFF10131B), Color(0xFF07090E))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(AuroraTheme.colors.accentPrimary)
        )
    }
}
