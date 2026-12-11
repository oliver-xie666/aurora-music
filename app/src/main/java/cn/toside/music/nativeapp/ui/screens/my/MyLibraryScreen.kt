package cn.toside.music.nativeapp.ui.screens.my

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.screens.download.DownloadAllSheet
import cn.toside.music.nativeapp.ui.screens.download.DownloadBatch
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** 「我的」页的两个收藏分类。 */
private enum class MyLibraryCategory(val label: String) {
    SONGS("收藏曲目"),
    PLAYLISTS("收藏歌单")
}

/**
 * Screen 06: My Library Screen.
 * 顶部是身份信息与下载入口，下面用「收藏曲目 / 收藏歌单」两个分类承载两类收藏：
 *
 * - 收藏曲目：单曲维度的红心收藏，支持「下载全部」（与歌单详情页共用 [DownloadAllSheet] 与 [DownloadBatch]）；
 * - 收藏歌单：歌单维度的收藏，只存歌单元信息，点击回源打开原歌单；
 *   详情页的红心只切换这张歌单是否被收藏，不会把歌单里的歌写进收藏曲目。
 *
 * @author AI-Generated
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
    val favoritePlaylists = uiState.favoritePlaylists
    val completedDownloads = uiState.downloadTasks.count { it.status == DownloadStatus.COMPLETED }
    val defaultQuality = playbackViewModel.settingsRepository.settings.value.preferredQuality

    // 分类选择跨配置变更保留，避免转屏后跳回「收藏曲目」。
    var category by rememberSaveable { mutableStateOf(MyLibraryCategory.SONGS) }

    // 点「下载全部」时把当时的收藏定格成批次，面板打开期间收藏变动不会让内容漂移。
    var downloadBatch by remember { mutableStateOf<DownloadBatch?>(null) }

    val openPlaylist: (FavoritePlaylist) -> Unit = { playlist ->
        // 带上收藏时记下的元信息作为 seed：酷狗等平台的详情接口不返回标题/封面，缺了就只能显示兜底文案。
        playbackViewModel.onIntent(
            PlaybackIntent.OpenPlaylist(
                source = playlist.source,
                linkOrId = playlist.id,
                seed = PlaylistRecommendation(
                    id = playlist.id,
                    name = playlist.title,
                    description = playlist.description,
                    coverUrl = playlist.coverUrl,
                    playCount = playlist.playCount,
                    source = playlist.source,
                    songCount = playlist.songCount
                )
            )
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            ProfileHeader(songCount = likedSongs.size, playlistCount = favoritePlaylists.size)

            // 下载入口属于整个「我的」页，不随分类切换消失。
            if (uiState.downloadsUnlocked) {
                DownloadEntryCard(
                    completedCount = completedDownloads,
                    onClick = onOpenDownloads
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            LibraryCategoryTabs(
                selected = category,
                songCount = likedSongs.size,
                playlistCount = favoritePlaylists.size,
                onSelect = { category = it }
            )

            when (category) {
                MyLibraryCategory.SONGS -> SongsTab(
                    likedSongs = likedSongs,
                    downloadsUnlocked = uiState.downloadsUnlocked,
                    onPlayAt = { index ->
                        playbackViewModel.onIntent(PlaybackIntent.SetQueue(likedSongs, index))
                    },
                    onToggleLike = { song ->
                        playbackViewModel.onIntent(PlaybackIntent.ToggleLike(song.id))
                    },
                    onOpenActions = { song ->
                        playbackViewModel.onIntent(PlaybackIntent.OpenSongActions(song))
                    },
                    onDownloadAll = { downloadBatch = DownloadBatch.of(likedSongs) }
                )

                MyLibraryCategory.PLAYLISTS -> PlaylistsTab(
                    playlists = favoritePlaylists,
                    onOpenPlaylist = openPlaylist
                )
            }
        }

        // 音质面板覆盖整页，与歌单详情页同款；确认后走同一个入队意图。
        downloadBatch?.let { batch ->
            DownloadAllSheet(
                songs = batch.songs,
                title = batch.title,
                defaultQuality = defaultQuality,
                // 播放中底部会浮起播放岛，面板要避开它与底栏，否则确认按钮被整块盖住。
                bottomInset = if (uiState.currentSong != null) 72.dp else 0.dp,
                onDismiss = { downloadBatch = null },
                onConfirm = { quality ->
                    playbackViewModel.onIntent(PlaybackIntent.EnqueueDownload(batch.songs, quality))
                    downloadBatch = null
                }
            )
        }
    }
}

@Composable
private fun ProfileHeader(songCount: Int, playlistCount: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 12.dp),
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
                text = "$songCount 首曲目 · $playlistCount 张歌单 · 保存在本机",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp
            )
        }
    }
}

/**
 * 分类切换：一段式胶囊，选中项用强调色填充。
 * 计数直接写进标签，省掉一行说明文字，也让空分类一眼可见。
 */
@Composable
private fun LibraryCategoryTabs(
    selected: MyLibraryCategory,
    songCount: Int,
    playlistCount: Int,
    onSelect: (MyLibraryCategory) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 10.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(15.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        CategoryTab(
            label = "${MyLibraryCategory.SONGS.label} ($songCount)",
            selected = selected == MyLibraryCategory.SONGS,
            onClick = { onSelect(MyLibraryCategory.SONGS) },
            modifier = Modifier.weight(1f)
        )
        CategoryTab(
            label = "${MyLibraryCategory.PLAYLISTS.label} ($playlistCount)",
            selected = selected == MyLibraryCategory.PLAYLISTS,
            onClick = { onSelect(MyLibraryCategory.PLAYLISTS) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CategoryTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) AuroraTheme.colors.accentPrimary else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else AuroraTheme.colors.textSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/** 收藏曲目分类：hero 卡 + 曲目列表 + 批量下载入口。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.SongsTab(
    likedSongs: List<SongItem>,
    downloadsUnlocked: Boolean,
    onPlayAt: (Int) -> Unit,
    onToggleLike: (SongItem) -> Unit,
    onOpenActions: (SongItem) -> Unit,
    onDownloadAll: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(contentType = "liked_hero") {
            if (likedSongs.isNotEmpty()) {
                LikedSongsHeroCard(
                    count = likedSongs.size,
                    onPlayAll = { onPlayAt(0) }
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

        if (likedSongs.isNotEmpty()) {
            item(contentType = "liked_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "收藏曲目 (${likedSongs.size})",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    // 下载未解锁时整块入口不渲染，与歌单页 ActionRow 的可见性规则一致。
                    if (downloadsUnlocked) {
                        DownloadAllEntry(onClick = onDownloadAll)
                    }
                }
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
                            onClick = { onPlayAt(index) },
                            onLongClick = { onOpenActions(song) }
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
                        onClick = { onToggleLike(song) },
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
                        onClick = { onPlayAt(index) },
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
                        onClick = { onOpenActions(song) },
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

        item(contentType = "bottom_spacer") {
            Spacer(modifier = Modifier.height(72.dp))
        }
    }
}

/** 收藏歌单分类：两列网格，点击回源打开原歌单。 */
@Composable
private fun ColumnScope.PlaylistsTab(
    playlists: List<FavoritePlaylist>,
    onOpenPlaylist: (FavoritePlaylist) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (playlists.isEmpty()) {
            item(contentType = "empty_playlists") { EmptyFavoritePlaylistCard() }
        } else {
            // 两列成对渲染：LazyColumn 每行一个 item，避免在 item 内再嵌一层 LazyVerticalGrid。
            items(
                items = playlists.chunked(2),
                key = { row -> row.first().key },
                contentType = { "playlist_row" }
            ) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { playlist ->
                        FavoritePlaylistCard(
                            playlist = playlist,
                            onClick = { onOpenPlaylist(playlist) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    // 奇数张时补一个空位，卡片不会因为拉伸而尺寸跳变。
                    if (row.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        item(contentType = "bottom_spacer") {
            Spacer(modifier = Modifier.height(72.dp))
        }
    }
}

/**
 * 「收藏曲目」区右上的批量下载入口，尺寸按小节标题行高度收敛，避免抢走歌曲行的视觉重心。
 */
@Composable
private fun DownloadAllEntry(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(15.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = AppIcons.Download,
            contentDescription = null,
            tint = AuroraTheme.colors.accentPrimary,
            modifier = Modifier.size(13.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = "下载全部",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 12.sp
        )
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
