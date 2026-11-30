package cn.toside.music.nativeapp.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.PlayMode
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme
import cn.toside.music.nativeapp.ui.theme.MonoTimeStyle
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import kotlin.math.roundToInt

/**
 * Full Screen Immersive Vinyl & Lyric Player Modal Container (Z: 400).
 * Supports Android system edge back gesture, downward swipe dismissal, and fluid spring animations.
 */
@Composable
fun FullPlayerSheet(
    uiState: PlaybackUiState,
    onIntent: (PlaybackIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val song = uiState.currentSong ?: return
    val context = androidx.compose.ui.platform.LocalContext.current
    var isLyricMode by remember { mutableStateOf(false) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    // Intercept Android System Predictive Back Gesture
    BackHandler(enabled = true) {
        onIntent(PlaybackIntent.SetFullPlayerOpen(false))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .offset { IntOffset(0, offsetY.roundToInt()) }
            .draggable(
                state = rememberDraggableState { delta ->
                    if (delta > 0 || offsetY > 0) {
                        offsetY = (offsetY + delta).coerceAtLeast(0f)
                    }
                },
                orientation = Orientation.Vertical,
                onDragStopped = { velocity ->
                    if (offsetY > 300f || velocity > 1000f) {
                        onIntent(PlaybackIntent.SetFullPlayerOpen(false))
                    } else {
                        offsetY = 0f
                    }
                }
            )
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        AuroraTheme.colors.playerBackground,
                        AuroraTheme.colors.bgBase,
                        AuroraTheme.colors.bgSurface
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = { onIntent(PlaybackIntent.SetFullPlayerOpen(false)) }) {
                    Icon(
                        imageVector = AppIcons.KeyboardArrowDown,
                        contentDescription = "收起播放器",
                        tint = AuroraTheme.colors.textPrimary,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = song.name,
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${song.singer} • ${song.source.uppercase()}",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = { onIntent(PlaybackIntent.ToggleLike(song.id)) }) {
                    Icon(
                        imageVector = if (song.isLiked) AppIcons.Favorite else AppIcons.FavoriteBorder,
                        contentDescription = "收藏",
                        tint = if (song.isLiked) Color(0xFFFF5252) else AuroraTheme.colors.textSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            if (!uiState.errorMessage.isNullOrBlank()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = uiState.errorMessage.orEmpty(),
                        color = AuroraTheme.colors.accentPrimary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                    androidx.compose.material3.TextButton(onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Aurora Playback Debug Log", DebugLogStore.snapshot("PLAYER")))
                        Toast.makeText(context, "播放调试日志已复制", Toast.LENGTH_SHORT).show()
                    }) { Text("复制播放排障日志", fontSize = 11.sp) }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            // Center Hero: Vinyl vs Lyric View Toggle
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Crossfade(
                    targetState = isLyricMode,
                    animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
                    label = "vinylLyricToggle"
                ) { showLyric ->
                    if (showLyric) {
                        BilingualLyricView(
                            lyrics = uiState.lyrics,
                            activeLyricIndex = uiState.activeLyricIndex,
                            onLyricClick = { targetMs -> onIntent(PlaybackIntent.SeekTo(targetMs)) },
                            onSwitchToVinyl = { isLyricMode = false }
                        )
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            VinylHeroView(
                                isPlaying = uiState.isPlaying,
                                coverTitle = song.name,
                                onVinylClick = { isLyricMode = true }
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "轻触唱片切换双语歌词 (下滑收起)",
                                color = AuroraTheme.colors.textTertiary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // Seekbar & Timing
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                Slider(
                    value = uiState.progressRatio,
                    onValueChange = { ratio ->
                        val targetMs = (ratio * uiState.durationMs).toLong()
                        onIntent(PlaybackIntent.SeekTo(targetMs))
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = AuroraTheme.colors.accentPrimary,
                        activeTrackColor = AuroraTheme.colors.accentPrimary,
                        inactiveTrackColor = AuroraTheme.colors.borderGlass
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = SongItem.formatDuration(uiState.currentPositionMs),
                        style = MonoTimeStyle,
                        color = AuroraTheme.colors.textSecondary
                    )
                    Text(
                        text = SongItem.formatDuration(uiState.durationMs),
                        style = MonoTimeStyle,
                        color = AuroraTheme.colors.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Main Controls Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Loop Mode Button
                val modeIcon = when (uiState.playMode) {
                    PlayMode.LIST_LOOP -> AppIcons.Repeat
                    PlayMode.SINGLE_LOOP -> AppIcons.RepeatOne
                    PlayMode.SHUFFLE -> AppIcons.Shuffle
                }
                IconButton(onClick = { onIntent(PlaybackIntent.TogglePlayMode) }) {
                    Icon(
                        imageVector = modeIcon,
                        contentDescription = "循环模式",
                        tint = AuroraTheme.colors.textSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Previous
                IconButton(onClick = { onIntent(PlaybackIntent.Previous) }) {
                    Icon(
                        imageVector = AppIcons.SkipPrevious,
                        contentDescription = "上一首",
                        tint = AuroraTheme.colors.textPrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                // 64dp Glowing Play/Pause Center Disc
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(AuroraTheme.colors.accentPrimary)
                        .clickable { onIntent(PlaybackIntent.TogglePlayPause) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (uiState.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                        contentDescription = if (uiState.isPlaying) "暂停" else "播放",
                        tint = Color.Black,
                        modifier = Modifier.size(34.dp)
                    )
                }

                // Next
                IconButton(onClick = { onIntent(PlaybackIntent.Next) }) {
                    Icon(
                        imageVector = AppIcons.SkipNext,
                        contentDescription = "下一首",
                        tint = AuroraTheme.colors.textPrimary,
                        modifier = Modifier.size(36.dp)
                    )
                }

                // Queue Drawer Trigger
                IconButton(onClick = { onIntent(PlaybackIntent.SetQueueSheetOpen(true)) }) {
                    Icon(
                        imageVector = AppIcons.QueueMusic,
                        contentDescription = "播放队列",
                        tint = AuroraTheme.colors.textSecondary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}
