package cn.toside.music.nativeapp.ui.screens.my

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Screen 06: My Library Screen.
 * Shows liked songs from the current playback queue. Favorites and playlists are not persisted yet.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MyLibraryScreen(
    playbackViewModel: PlaybackViewModel,
    modifier: Modifier = Modifier,
    onOpenDownloads: () -> Unit = {}
) {
    val uiState by playbackViewModel.uiState.collectAsState()
    val likedSongs = uiState.favoriteSongs
    val completedDownloads = uiState.downloadTasks.count { it.status == DownloadStatus.COMPLETED }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        // User Profile Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(AuroraTheme.colors.accentPrimary, Color(0xFF2979FF))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.Person,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column {
                Text(
                    text = "极光音乐家",
                    color = AuroraTheme.colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${likedSongs.size} 首已收藏 • 保存在本机", 
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 12.sp
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Downloads entry (only after the capability is unlocked)
            if (uiState.downloadsUnlocked) {
                item(contentType = "download_entry") {
                    DownloadEntryCard(
                        completedCount = completedDownloads,
                        onClick = onOpenDownloads
                    )
                }
            }

            // Liked Songs Section
            item(contentType = "liked_hero") {
                if (likedSongs.isNotEmpty()) {
                    LikedSongsHeroCard(
                        count = likedSongs.size,
                        onPlayAll = {
                            playbackViewModel.onIntent(PlaybackIntent.SetQueue(likedSongs, 0))
                        }
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(AuroraTheme.colors.cardBackground)
                            .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(18.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.FavoriteBorder,
                                contentDescription = null,
                                tint = Color(0xFFFF5252),
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "我喜欢的音乐",
                                color = AuroraTheme.colors.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "暂无收藏曲目。在播放器中点击红心图标即可快速收藏你喜欢的歌曲。",
                                color = AuroraTheme.colors.textSecondary,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }

            // If user has liked songs, render them
            if (likedSongs.isNotEmpty()) {
                item(contentType = "liked_header") {
                    Text(
                        text = "收藏曲目 (${likedSongs.size})",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                itemsIndexed(
                    items = likedSongs,
                    key = { index, song -> "${song.source}_${song.id}_$index" },
                    contentType = { _, _ -> "song_row" }
                ) { index, song ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = { playbackViewModel.onIntent(PlaybackIntent.SetQueue(likedSongs, index)) },
                                onLongClick = { playbackViewModel.onIntent(PlaybackIntent.OpenSongActions(song)) }
                            )
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.name,
                                color = AuroraTheme.colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${song.singer} • ${song.album.ifEmpty { "单曲" }}",
                                color = AuroraTheme.colors.textSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(
                            onClick = { playbackViewModel.onIntent(PlaybackIntent.ToggleLike(song.id)) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Favorite,
                                contentDescription = "取消收藏",
                                tint = Color(0xFFFF5252),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = { playbackViewModel.onIntent(PlaybackIntent.SetQueue(likedSongs, index)) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(AuroraTheme.colors.cardBackground)
                                    .border(0.5.dp, AuroraTheme.colors.borderGlass, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                            Icon(
                                imageVector = AppIcons.PlayArrow,
                                contentDescription = "播放",
                                tint = AuroraTheme.colors.textPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            }
                        }

                        IconButton(
                            onClick = { playbackViewModel.onIntent(PlaybackIntent.OpenSongActions(song)) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.MoreVert,
                                contentDescription = "更多操作",
                                tint = AuroraTheme.colors.textTertiary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Bottom space for floating mini island
            item(contentType = "bottom_spacer") {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }
}

/**
 * 「我的」页的下载入口，展示已完成数量与占用空间，点击进入下载管理。
 */
@Composable
private fun DownloadEntryCard(completedCount: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.Download,
                contentDescription = null,
                tint = AuroraTheme.colors.accentPrimary,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "下载管理",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (completedCount > 0) "$completedCount 首已下载 · 本地可离线播放" else "还没有下载的歌曲",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Text(
            text = "查看",
            color = AuroraTheme.colors.accentPrimary,
            fontSize = 12.sp
        )
    }
}
