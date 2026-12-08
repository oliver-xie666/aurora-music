package cn.toside.music.nativeapp.ui.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Floating Mini Player Island Capsule (Z: 300)
 * Aligned with Screen 01/02/06 UI Specification with reactive theme bindings.
 */
@Composable
fun MiniPlayerIsland(
    uiState: PlaybackUiState,
    onIntent: (PlaybackIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val song = uiState.currentSong ?: return

    // Vinyl rotation animation
    val infiniteTransition = rememberInfiniteTransition(label = "miniVinylRotation")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotationAngle"
    )
    val activeRotation = if (uiState.isPlaying) rotation else 0f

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
            // Mini Rotating Vinyl (42dp)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(Color(0xFF2A2E3D), Color(0xFF10131B), Color(0xFF07090E))
                        )
                    )
                    .border(1.dp, AuroraTheme.colors.borderGlass, CircleShape)
                    .rotate(activeRotation),
                contentAlignment = Alignment.Center
            ) {
                // Vinyl Center Dot
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(AuroraTheme.colors.accentPrimary)
                )
            }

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
                    // 本地曲目直接标明来源，避免用户以为还在走在线音源。
                    text = if (SourceType.isLocal(song.source)) {
                        "${song.singer} • 本地"
                    } else {
                        "${song.singer} • ${song.quality.badge}"
                    },
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(2.dp))

            // Previous Track Button：与全屏播放器共用 PlaybackIntent.Previous，不重复实现切歌逻辑。
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable { onIntent(PlaybackIntent.Previous) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.SkipPrevious,
                    contentDescription = "上一首",
                    tint = AuroraTheme.colors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(2.dp))

            // Play / Pause Circle Button
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(AuroraTheme.colors.accentPrimary)
                    .clickable { onIntent(PlaybackIntent.TogglePlayPause) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (uiState.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                    contentDescription = if (uiState.isPlaying) "暂停" else "播放",
                    tint = Color.Black,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(2.dp))

            // Next Track Button：与全屏播放器共用 PlaybackIntent.Next，不重复实现切歌逻辑。
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable { onIntent(PlaybackIntent.Next) },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.SkipNext,
                    contentDescription = "下一首",
                    tint = AuroraTheme.colors.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))
        }
    }
}
