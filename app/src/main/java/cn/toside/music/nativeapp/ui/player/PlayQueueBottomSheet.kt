package cn.toside.music.nativeapp.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Spotify / Apple Music Grade Play Queue Bottom Sheet (Z: 500).
 * Supports Android system edge back gesture and fluid dismissal with reactive theme colors.
 */
@Composable
fun PlayQueueBottomSheet(
    uiState: PlaybackUiState,
    onIntent: (PlaybackIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    // Intercept Back Gesture
    BackHandler(enabled = true) {
        onIntent(PlaybackIntent.SetQueueSheetOpen(false))
    }

    // Backdrop click dismiss
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AuroraTheme.colors.overlayMask)
            .clickable { onIntent(PlaybackIntent.SetQueueSheetOpen(false)) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.68f)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(AuroraTheme.colors.surfaceGlass)
                .clickable(enabled = false) {} // Prevent click-through
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
        ) {
            // Drag Handle Bar
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AuroraTheme.colors.borderGlass)
                    .clickable { onIntent(PlaybackIntent.SetQueueSheetOpen(false)) }
            )

            // Header Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "播放队列 (${uiState.queue.size})",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${uiState.playMode.label} • 正在播放",
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 12.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onIntent(PlaybackIntent.ClearQueue) }) {
                        Icon(
                            imageVector = AppIcons.DeleteOutline,
                            contentDescription = "清空队列",
                            tint = AuroraTheme.colors.textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = { onIntent(PlaybackIntent.SetQueueSheetOpen(false)) }) {
                        Icon(
                            imageVector = AppIcons.Close,
                            contentDescription = "关闭",
                            tint = AuroraTheme.colors.textPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // Queue Song List with contentType
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (uiState.queue.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text("队列还是空的，去搜索添加歌曲吧。", color = AuroraTheme.colors.textSecondary, fontSize = 13.sp)
                        }
                    }
                }
                itemsIndexed(
                    items = uiState.queue,
                    key = { index, song -> "queue_${song.id}_$index" },
                    contentType = { _, _ -> "queue_item" }
                ) { index, song ->
                    val isCurrent = index == uiState.currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isCurrent) AuroraTheme.colors.accentPrimary.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onIntent(PlaybackIntent.PlayAt(index)) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isCurrent) {
                            Icon(
                                imageVector = AppIcons.GraphicEq,
                                contentDescription = "正在播放",
                                tint = AuroraTheme.colors.accentPrimary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .padding(end = 4.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.name,
                                color = if (isCurrent) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${song.singer} • ${song.source.uppercase()}",
                                color = AuroraTheme.colors.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(
                            onClick = { onIntent(PlaybackIntent.RemoveFromQueue(index)) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = "移除",
                                tint = AuroraTheme.colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
