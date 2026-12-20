package cn.toside.music.nativeapp.ui.screens.local

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.local.LocalLibrary
import cn.toside.music.nativeapp.domain.local.LocalPlaylist
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackUiState
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.player.AlbumCoverArt
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Screen 05: 本地（Issue #IL33LT）。
 *
 * 位于底部导航「我的」与「设置」之间：
 * - 上方「本地歌单」按下载时建立的歌单目录分组（来源：DownloadTask.folder）；
 * - 下方「未归入歌单」展示直接下载、不属于任何歌单目录的散曲。
 *
 * 只展示文件仍可读的已完成任务；被用户从文件管理器删掉的任务由
 * PlaybackViewModel 的可读性检查统一过滤，不在这里另外判断。
 */
@Composable
fun LocalLibraryScreen(
    playbackViewModel: PlaybackViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by playbackViewModel.uiState.collectAsState()
    val library = uiState.localLibrary
    var openedFolder by rememberSaveable { mutableStateOf<String?>(null) }
    val openedPlaylist = openedFolder?.let { folder ->
        library.playlists.firstOrNull { it.folder == folder }
    }

    if (openedPlaylist != null) {
        LocalPlaylistDetailScreen(
            playlist = openedPlaylist,
            playbackViewModel = playbackViewModel,
            onBack = { openedFolder = null },
            modifier = modifier
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Column(modifier = Modifier.padding(vertical = 12.dp)) {
            Text(
                text = "本地音乐",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "已下载到本机的歌单与歌曲，离线也能直接播放",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        if (library.isEmpty) {
            LocalEmptyState(modifier = Modifier.fillMaxSize())
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(contentType = "local_playlists_header") {
                LocalSectionHeader(
                    title = "本地歌单",
                    count = library.playlists.size,
                    suffix = "张"
                )
            }

            if (library.playlists.isEmpty()) {
                item(contentType = "local_playlists_empty") {
                    LocalSectionHint("从收藏歌单批量下载后，会按歌单名在这里生成独立目录")
                }
            } else {
                items(
                    items = library.playlists,
                    key = { "local_playlist_${it.folder}" },
                    contentType = { "local_playlist_card" }
                ) { playlist ->
                    LocalPlaylistCard(
                        playlist = playlist,
                        onClick = { openedFolder = playlist.folder }
                    )
                }
            }

            item(contentType = "local_loose_header") {
                LocalSectionHeader(
                    title = "未归入歌单的歌曲",
                    count = library.looseSongs.size,
                    suffix = "首",
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            if (library.looseSongs.isEmpty()) {
                item(contentType = "local_loose_empty") {
                    LocalSectionHint("单曲下载或歌单内单独下载的歌曲会显示在这里")
                }
            } else {
                items(
                    items = library.looseSongs,
                    key = { "local_song_${it.id}" },
                    contentType = { "local_song_row" }
                ) { task ->
                    LocalSongRow(
                        task = task,
                        onClick = {
                            playbackViewModel.onIntent(PlaybackIntent.PlayLocalDownloads(listOf(task.id), 0))
                        },
                        onLongClick = {
                            playbackViewModel.onIntent(PlaybackIntent.OpenSongActions(task.song))
                        }
                    )
                }
            }

            item(contentType = "bottom_spacer") {
                Spacer(modifier = Modifier.height(88.dp))
            }
        }
    }
}

@Composable
private fun LocalEmptyState(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AuroraTheme.colors.cardBackground)
                .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
                .padding(24.dp)
        ) {
            Icon(
                imageVector = AppIcons.GraphicEq,
                contentDescription = null,
                tint = AuroraTheme.colors.textTertiary,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = "还没有本地歌曲",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "下载完成的歌曲会出现在这里；\n从收藏歌单批量下载的整张歌单会按歌单名单独成组。",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }
    }
}

@Composable
private fun LocalSectionHeader(
    title: String,
    count: Int,
    suffix: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = AuroraTheme.colors.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "$count $suffix",
            color = AuroraTheme.colors.textTertiary,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun LocalSectionHint(text: String) {
    Text(
        text = text,
        color = AuroraTheme.colors.textSecondary,
        fontSize = 12.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AuroraTheme.colors.cardBackground)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    )
}

@Composable
private fun LocalPlaylistCard(
    playlist: LocalPlaylist,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "打开本地歌单 ${playlist.name}" }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val coverSong = playlist.songs.firstOrNull()?.song
        if (coverSong != null) {
            AlbumCoverArt(
                song = coverSong,
                size = 56.dp,
                shape = RoundedCornerShape(12.dp),
                fallback = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AppIcons.QueueMusic,
                            contentDescription = null,
                            tint = AuroraTheme.colors.accentPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = AuroraTheme.colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${playlist.songCount} 首 · 已下载到本地",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
        Text(
            text = "查看 ›",
            color = AuroraTheme.colors.accentPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalSongRow(
    task: DownloadTask,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.song.name,
                color = AuroraTheme.colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${task.song.singer.ifBlank { "未知歌手" }} · ${task.quality.badge} · ${task.sizeLabel}",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.PlayArrow,
                contentDescription = "播放 ${task.song.name}",
                tint = AuroraTheme.colors.accentPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun LocalPlaylistDetailScreen(
    playlist: LocalPlaylist,
    playbackViewModel: PlaybackViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = true) { onBack() }
    val taskIds = playlist.songs.map { it.id }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AuroraTheme.colors.bgBase)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = AppIcons.ArrowBack,
                    contentDescription = "返回本地歌单列表",
                    tint = AuroraTheme.colors.textPrimary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    color = AuroraTheme.colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${playlist.songCount} 首 · 本地已下载",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (taskIds.isNotEmpty()) {
                Text(
                    text = "播放全部 ▶",
                    color = AuroraTheme.colors.accentPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            playbackViewModel.onIntent(PlaybackIntent.PlayLocalDownloads(taskIds, 0))
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(
                items = playlist.songs,
                key = { _, task -> "local_detail_${task.id}" },
                contentType = { _, _ -> "local_detail_song" }
            ) { index, task ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            playbackViewModel.onIntent(PlaybackIntent.PlayLocalDownloads(taskIds, index))
                        }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${index + 1}",
                        color = AuroraTheme.colors.textTertiary,
                        fontSize = 13.sp,
                        modifier = Modifier.width(28.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = task.song.name,
                            color = AuroraTheme.colors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${task.song.singer.ifBlank { "未知歌手" }} · ${task.quality.badge}",
                            color = AuroraTheme.colors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = AppIcons.PlayArrow,
                        contentDescription = "播放 ${task.song.name}",
                        tint = AuroraTheme.colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
