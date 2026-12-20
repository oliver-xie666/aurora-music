package cn.toside.music.nativeapp.ui.screens.my

import androidx.activity.compose.BackHandler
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
import cn.toside.music.nativeapp.domain.download.DownloadFolder
import cn.toside.music.nativeapp.domain.download.LocalDownloadIndex
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.domain.model.ListSelection
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.components.SelectionAction
import cn.toside.music.nativeapp.ui.components.SelectionActionBar
import cn.toside.music.nativeapp.ui.components.SelectionCheckbox
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.mvi.PlaylistDownloadProgress
import cn.toside.music.nativeapp.ui.screens.download.DownloadAllSheet
import cn.toside.music.nativeapp.ui.screens.download.DownloadBatch
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** 本地已下载标记的绿色，用于收藏曲目行小勾与歌单卡片角标。 */
internal val LocalDownloadedGreen = Color(0xFF34C759)

/** 「我的」页的两个收藏分类。 */
private enum class MyLibraryCategory(
    val label: String,
    /** 计数单位，用在「已选 N 首 / 张」。 */
    val countUnit: String,
    /** 批量态空选时的提示名词，避免拼出「请选择首目」这类病句。 */
    val noun: String
) {
    SONGS("收藏曲目", "首", "歌曲"),
    PLAYLISTS("收藏歌单", "张", "歌单")
}

/**
 * Screen 06: My Library Screen.
 * 顶部是身份信息与下载入口，下面用「收藏曲目 / 收藏歌单」两个分类承载两类收藏：
 *
 * - 收藏曲目：单曲维度的红心收藏，支持「下载全部」与批量操作；
 * - 收藏歌单：歌单维度的收藏，只存歌单元信息，点击回源打开原歌单；
 *   详情页的红心只切换这张歌单是否被收藏，不会把歌单里的歌写进收藏曲目。
 *
 * 批量态：长按任意一行 / 一张卡即进入批量（等同于点「批量」），并把该项选中，
 * 与歌单详情页、下载管理的多选手势保持一致。批量态下分类胶囊常驻，下方追加选择条，
 * 底部浮出动作条；点胶囊可切换分类，两个分类的勾选彼此独立，不会丢另一边的选中。
 *
 * @author AI-Generated
 */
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
    val localDownloads = uiState.localDownloadIndex
    val defaultQuality = playbackViewModel.settingsRepository.settings.value.preferredQuality

    // 分类选择跨配置变更保留，避免转屏后跳回「收藏曲目」。
    var category by rememberSaveable { mutableStateOf(MyLibraryCategory.SONGS) }

    // 点「下载全部」时把当时的收藏定格成批次，面板打开期间收藏变动不会让内容漂移。
    var downloadBatch by remember { mutableStateOf<DownloadBatch?>(null) }

    // 批量态：两个分类各自持有，互不干扰。
    var songSelection by remember { mutableStateOf(ListSelection()) }
    var playlistSelection by remember { mutableStateOf(ListSelection()) }

    val isSongsTab = category == MyLibraryCategory.SONGS
    val selection = if (isSongsTab) songSelection else playlistSelection
    val indices = if (isSongsTab) likedSongs.indices.toList() else favoritePlaylists.indices.toList()

    fun setSelection(next: ListSelection) {
        if (isSongsTab) songSelection = next else playlistSelection = next
    }

    val exitSelection = { setSelection(selection.exit()) }

    // 批量态下返回键先退批量，而不是把用户直接甩出「我的」页。
    BackHandler(enabled = selection.isActive) { exitSelection() }

    val pickedSongs = songSelection.pick(likedSongs)
    val pickedPlaylists = playlistSelection.pick(favoritePlaylists)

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

            // 下载入口属于整个「我的」页，不随分类切换消失；批量态下让位，避免动作条与入口抢同一块注意力。
            if (uiState.downloadsUnlocked && !selection.isActive) {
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
            if (selection.isActive) {
                SelectionTopBar(
                    count = selection.count,
                    unit = category.countUnit,
                    noun = category.noun,
                    allSelected = selection.isAllSelected(indices),
                    onToggleAll = { setSelection(selection.toggleAll(indices)) },
                    onExit = exitSelection
                )
            }

            when (category) {
                MyLibraryCategory.SONGS -> SongsTab(
                    likedSongs = likedSongs,
                    localDownloads = localDownloads,
                    downloadsUnlocked = uiState.downloadsUnlocked,
                    selection = songSelection,
                    onPlayAt = { index ->
                        playbackViewModel.onIntent(PlaybackIntent.SetQueue(likedSongs, index))
                    },
                    onRowClick = { index ->
                        if (songSelection.isActive) {
                            songSelection = songSelection.toggle(index)
                        } else {
                            playbackViewModel.onIntent(PlaybackIntent.SetQueue(likedSongs, index))
                        }
                    },
                    onRowLongClick = { index -> songSelection = songSelection.toggle(index) },
                    onToggleLike = { song ->
                        playbackViewModel.onIntent(PlaybackIntent.ToggleLike(song.id))
                    },
                    onOpenActions = { song ->
                        playbackViewModel.onIntent(PlaybackIntent.OpenSongActions(song))
                    },
                    onEnterSelection = { songSelection = ListSelection(isActive = true) },
                    onDownloadAll = {
                        // 本地已有可读副本的曲目不再进入下载列表，面板里的曲目数也应是过滤后的真实数量。
                        val candidates = localDownloads.withoutDownloaded(likedSongs)
                        downloadBatch = DownloadBatch.of(candidates)
                        if (candidates.isEmpty()) {
                            // 全部已下载：仍走一次入队意图，借 ViewModel 的提示告知无需重复添加。
                            playbackViewModel.onIntent(
                                PlaybackIntent.EnqueueDownload(
                                    emptyList(),
                                    defaultQuality,
                                    skipDownloaded = true
                                )
                            )
                        }
                    }
                )

                MyLibraryCategory.PLAYLISTS -> PlaylistsTab(
                    playlists = favoritePlaylists,
                    downloadedCountFor = { playlist ->
                        localDownloads.countForFolder(
                            DownloadFolder.forPlaylist(uiState.downloadFolder, playlist.title)
                        )
                    },
                    selection = playlistSelection,
                    onCardClick = { index, playlist ->
                        if (playlistSelection.isActive) {
                            playlistSelection = playlistSelection.toggle(index)
                        } else {
                            openPlaylist(playlist)
                        }
                    },
                    onCardLongClick = { index ->
                        playlistSelection = playlistSelection.toggle(index)
                    },
                    onEnterSelection = { playlistSelection = ListSelection(isActive = true) }
                )
            }
        }

        // 批量动作条浮在内容之上，播放中要避开底部迷你播放器。
        if (selection.isActive) {
            val downloadablePickedSongs = localDownloads.withoutDownloaded(pickedSongs)
            val actions = if (isSongsTab) {
                listOf(
                    SelectionAction(
                        label = when {
                            pickedSongs.isEmpty() -> "下载"
                            downloadablePickedSongs.isEmpty() -> "已全部下载"
                            else -> "下载 ${downloadablePickedSongs.size}"
                        },
                        enabled = downloadablePickedSongs.isNotEmpty() && uiState.downloadsUnlocked,
                        color = AuroraTheme.colors.accentPrimary,
                        description = "下载所选项，跳过本地已下载的歌曲"
                    ) {
                        downloadBatch = DownloadBatch.of(
                            downloadablePickedSongs,
                            DownloadBatch.TITLE_SELECTED
                        )
                        exitSelection()
                    },
                    SelectionAction(
                        label = if (pickedSongs.isNotEmpty()) "取消收藏 ${pickedSongs.size}" else "取消收藏",
                        enabled = pickedSongs.isNotEmpty(),
                        color = Color(0xFFFF8A80),
                        description = "取消收藏所选项"
                    ) {
                        playbackViewModel.onIntent(PlaybackIntent.RemoveFavoriteSongs(pickedSongs))
                        exitSelection()
                    },
                    SelectionAction("取消", true, AuroraTheme.colors.textSecondary, "退出批量操作", exitSelection)
                )
            } else {
                listOf(
                    SelectionAction(
                        label = when {
                            uiState.isPreparingPlaylistDownload -> "解析中…"
                            pickedPlaylists.isNotEmpty() -> "下载 ${pickedPlaylists.size}"
                            else -> "下载"
                        },
                        enabled = pickedPlaylists.isNotEmpty() &&
                            uiState.downloadsUnlocked &&
                            !uiState.isPreparingPlaylistDownload,
                        color = AuroraTheme.colors.accentPrimary,
                        description = "下载所选歌单，每张歌单独立文件夹"
                    ) {
                        playbackViewModel.onIntent(
                            PlaybackIntent.PrepareFavoritePlaylistDownload(pickedPlaylists)
                        )
                        exitSelection()
                    },
                    SelectionAction(
                        label = if (pickedPlaylists.isNotEmpty()) "取消收藏 ${pickedPlaylists.size}" else "取消收藏",
                        enabled = pickedPlaylists.isNotEmpty(),
                        color = Color(0xFFFF8A80),
                        description = "取消收藏所选项"
                    ) {
                        playbackViewModel.onIntent(
                            PlaybackIntent.RemoveFavoritePlaylists(pickedPlaylists)
                        )
                        exitSelection()
                    },
                    SelectionAction("取消", true, AuroraTheme.colors.textSecondary, "退出批量操作", exitSelection)
                )
            }
            SelectionActionBar(
                actions = actions,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp)
                    // 迷你播放器浮在内容上方，动作条往上让一格，否则按钮被整块盖住。
                    .padding(bottom = if (uiState.currentSong != null) 86.dp else 12.dp)
            )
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
                    playbackViewModel.onIntent(
                        PlaybackIntent.EnqueueDownload(batch.songs, quality, skipDownloaded = true)
                    )
                    downloadBatch = null
                }
            )
        }

        // 选十几二十张歌单时回源要发很多次请求，模态进度卡明确告知在干活，并允许中途放弃。
        uiState.playlistDownloadProgress?.let { progress ->
            PlaylistDownloadProgressOverlay(
                progress = progress,
                onCancel = {
                    playbackViewModel.onIntent(PlaybackIntent.CancelFavoritePlaylistDownload)
                }
            )
        }

        // 收藏歌单的长按下载是另一条路径：曲目先回源解析，再按歌单分组入队。
        uiState.pendingPlaylistDownload?.let { batch ->
            DownloadAllSheet(
                songs = batch.songs,
                title = batch.title,
                defaultQuality = defaultQuality,
                bottomInset = if (uiState.currentSong != null) 72.dp else 0.dp,
                onDismiss = {
                    playbackViewModel.onIntent(PlaybackIntent.DismissFavoritePlaylistDownload)
                },
                onConfirm = { quality ->
                    playbackViewModel.onIntent(
                        PlaybackIntent.EnqueueFavoritePlaylistDownload(batch.groups, quality)
                    )
                }
            )
        }
    }
}

/**
 * 批量下载收藏歌单的准备进度卡。
 *
 * 每张歌单都要回源取一次曲目，张数多时耗时明显；没有反馈会让用户以为卡死。
 * 这里把已完成张数、进度条、原因说明和取消入口一次性给全，解析完成后自动消失。
 */
@Composable
private fun PlaylistDownloadProgressOverlay(
    progress: PlaylistDownloadProgress,
    onCancel: () -> Unit
) {
    BackHandler { onCancel() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AuroraTheme.colors.overlayMask),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(AuroraTheme.colors.surfaceGlass)
                .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(20.dp))
                .padding(horizontal = 22.dp, vertical = 22.dp)
        ) {
            Text(
                "正在准备歌单下载",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "已完成 ${progress.done} / ${progress.total} 张",
                color = AuroraTheme.colors.accentPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 12.dp)
            )
            Box(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(AuroraTheme.colors.borderGlass)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.ratio)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(AuroraTheme.colors.accentPrimary)
                )
            }
            Text(
                "正在回源读取每张歌单的曲目，选得越多需要的请求越多",
                color = AuroraTheme.colors.textTertiary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 12.dp)
            )
            Text(
                "取消",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(top = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .clickable(onClick = onCancel)
                    .padding(vertical = 10.dp)
            )
        }
    }
}

/**
 * 批量态的已选条：跟在常驻的分类胶囊下方，显示已选数量与全选/全不选，左侧关闭即退出批量。
 */
@Composable
private fun SelectionTopBar(
    count: Int,
    unit: String,
    noun: String,
    allSelected: Boolean,
    onToggleAll: () -> Unit,
    onExit: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(15.dp))
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onExit, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = AppIcons.Close,
                contentDescription = "退出批量操作",
                tint = AuroraTheme.colors.textPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
        Text(
            text = if (count > 0) "已选 $count $unit" else "请选择$noun",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (allSelected) "全不选" else "全选",
            color = AuroraTheme.colors.accentPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(11.dp))
                .clickable(onClick = onToggleAll)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )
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

/** 收藏曲目分类：hero 卡 + 曲目列表 + 批量入口。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.SongsTab(
    likedSongs: List<SongItem>,
    localDownloads: LocalDownloadIndex,
    downloadsUnlocked: Boolean,
    selection: ListSelection,
    onPlayAt: (Int) -> Unit,
    onRowClick: (Int) -> Unit,
    onRowLongClick: (Int) -> Unit,
    onToggleLike: (SongItem) -> Unit,
    onOpenActions: (SongItem) -> Unit,
    onEnterSelection: () -> Unit,
    onDownloadAll: () -> Unit
) {
    val selecting = selection.isActive
    LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(contentType = "liked_hero") {
            // 批量态下 hero 卡让位，列表直接顶上来，勾选时视野更稳。
            if (!selecting) {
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
                    if (!selecting) {
                        Text(
                            text = "批量",
                            color = AuroraTheme.colors.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(onClick = onEnterSelection)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        // 下载未解锁时整块入口不渲染，与歌单页 ActionRow 的可见性规则一致。
                        if (downloadsUnlocked) {
                            Spacer(modifier = Modifier.width(6.dp))
                            DownloadAllEntry(onClick = onDownloadAll)
                        }
                    }
                }
            }

            itemsIndexed(
                items = likedSongs,
                key = { index, song -> "${song.source}_${song.id}_$index" },
                contentType = { _, _ -> "song_row" }
            ) { index, song ->
                val isSelected = selection.contains(index)
                val isDownloaded = localDownloads.isDownloaded(song)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .combinedClickable(
                            onClick = { onRowClick(index) },
                            onLongClick = { onRowLongClick(index) }
                        )
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selecting) {
                        Box(modifier = Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                            SelectionCheckbox(checked = isSelected)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = song.name,
                                color = AuroraTheme.colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            // 本地已有可读副本：歌名旁打绿勾，批量下载时这些曲目会被跳过。
                            if (isDownloaded) {
                                Spacer(modifier = Modifier.width(5.dp))
                                Icon(
                                    imageVector = AppIcons.Check,
                                    contentDescription = "已下载",
                                    tint = LocalDownloadedGreen,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Text(
                            text = "${song.singer} • ${song.album.ifEmpty { "单曲" }}",
                            color = AuroraTheme.colors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // 批量态下三个图标让位给勾选，避免误触打断勾选。
                    if (!selecting) {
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
        }

        item(contentType = "bottom_spacer") {
            // 批量态底部浮着动作条，留够空间让最后一行也能被勾到。
            Spacer(modifier = Modifier.height(if (selecting) 96.dp else 72.dp))
        }
    }
}

/** 收藏歌单分类：两列网格，点击回源打开原歌单，长按进入批量。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.PlaylistsTab(
    playlists: List<FavoritePlaylist>,
    downloadedCountFor: (FavoritePlaylist) -> Int,
    selection: ListSelection,
    onCardClick: (Int, FavoritePlaylist) -> Unit,
    onCardLongClick: (Int) -> Unit,
    onEnterSelection: () -> Unit
) {
    val selecting = selection.isActive
    LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (playlists.isEmpty()) {
            item(contentType = "empty_playlists") { EmptyFavoritePlaylistCard() }
        } else {
            item(contentType = "playlists_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "收藏歌单 (${playlists.size})",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (!selecting) {
                        Text(
                            text = "批量",
                            color = AuroraTheme.colors.textSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(onClick = onEnterSelection)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // 两列成对渲染：LazyColumn 每行一个 item，避免在 item 内再嵌一层 LazyVerticalGrid。
            itemsIndexed(
                items = playlists.chunked(2),
                key = { _, row -> row.first().key },
                contentType = { _, _ -> "playlist_row" }
            ) { rowIndex, row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEachIndexed { column, playlist ->
                        val index = rowIndex * 2 + column
                        FavoritePlaylistCard(
                            playlist = playlist,
                            downloadedCount = downloadedCountFor(playlist),
                            onClick = { onCardClick(index, playlist) },
                            onLongClick = { onCardLongClick(index) },
                            isSelecting = selecting,
                            isSelected = selection.contains(index),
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
            Spacer(modifier = Modifier.height(if (selecting) 96.dp else 72.dp))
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
