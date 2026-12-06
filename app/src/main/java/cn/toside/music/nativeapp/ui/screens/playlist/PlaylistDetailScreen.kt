package cn.toside.music.nativeapp.ui.screens.playlist

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.repository.OpenedPlaylist
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.domain.ui.DetailLayout
import cn.toside.music.nativeapp.domain.ui.ResponsiveLayoutResolver
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.screens.download.DownloadAllSheet
import cn.toside.music.nativeapp.ui.player.MiniPlayerIsland
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 全屏歌单详情页。
 *
 * 交互与 LX Music 一致（详情信息 + 歌曲列表 + 播放全部 / 收藏），
 * 视觉使用极光自有设计语言：固定返回栏、居中大封面、玻璃质感信息区、当前播放高亮。
 *
 * 响应式布局（详见 [ResponsiveLayoutResolver]）：
 * - [DetailLayout.SINGLE_COLUMN]：手机竖屏，封面在上、列表在下，与改造前一致；
 * - [DetailLayout.TWO_PANE]：平板 / 车机 / 电视，左侧信息常驻、右侧列表独立滚动，
 *   避免 1280dp 宽屏上歌曲行横贯整屏导致阅读时视线跳跃。
 *
 * @author AI-Generated
 */
@Composable
fun PlaylistDetailScreen(
    playlist: OpenedPlaylist,
    playbackViewModel: PlaybackViewModel,
    modifier: Modifier = Modifier
) {
    val state by playbackViewModel.uiState.collectAsState()
    val likedKeys = state.favoriteSongs.mapTo(mutableSetOf()) { "${it.source}:${it.id}" }
    val currentKey = state.currentSong?.let { "${it.source}:${it.id}" }
    val allLiked = playlist.songs.isNotEmpty() && playlist.songs.all { "${it.source}:${it.id}" in likedKeys }
    var downloadAllOpen by remember { mutableStateOf(false) }
    val defaultQuality = playbackViewModel.settingsRepository.settings.value.preferredQuality

    BackHandler { playbackViewModel.onIntent(PlaybackIntent.CloseOpenedPlaylist) }

    val playAt: (Int) -> Unit = { index ->
        playbackViewModel.onIntent(PlaybackIntent.SetQueue(playlist.songs, index))
    }
    val openActions: (SongItem) -> Unit = { song ->
        playbackViewModel.onIntent(PlaybackIntent.OpenSongActions(song))
    }
    val toggleLike: (SongItem) -> Unit = { song ->
        playbackViewModel.onIntent(PlaybackIntent.ToggleFavoriteSong(song))
    }
    val closeDetail: () -> Unit = { playbackViewModel.onIntent(PlaybackIntent.CloseOpenedPlaylist) }

    BoxWithConstraints(modifier.fillMaxSize().background(AuroraTheme.colors.bgBase)) {
        val layoutSpec = ResponsiveLayoutResolver.resolve(maxWidth.value, maxHeight.value)
        val twoPane = layoutSpec.detailLayout == DetailLayout.TWO_PANE
        // 0 表示不限制；否则取规格上限与实际宽度的较小值，超宽屏两侧自然留白
        val contentWidth = if (layoutSpec.contentMaxWidthDp <= 0f) {
            maxWidth
        } else {
            minOf(layoutSpec.contentMaxWidthDp.dp, maxWidth)
        }

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(modifier = Modifier.width(contentWidth).fillMaxSize()) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    DetailTopBar(sourceName = playlist.source.displayName, onBack = closeDetail)

                    if (twoPane) {
                        Row(Modifier.fillMaxSize().weight(1f)) {
                            // 左：歌单信息常驻。矮车机（约 480dp 高）下信息区会超高，故可独立滚动
                            Column(
                                modifier = Modifier
                                    .weight(0.42f)
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState())
                                    .padding(bottom = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                PlaylistHero(playlist)
                                ActionRow(
                                    allLiked = allLiked,
                                    downloadsUnlocked = state.downloadsUnlocked,
                                    onPlayAll = { playbackViewModel.onIntent(PlaybackIntent.SetQueue(playlist.songs, 0)) },
                                    onDownloadAll = { downloadAllOpen = true },
                                    onCollect = { playbackViewModel.onIntent(PlaybackIntent.CollectPlaylist(playlist.songs)) }
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(0.5.dp)
                                    .background(AuroraTheme.colors.borderGlass)
                            )

                            // 右：歌曲列表独立滚动
                            Column(Modifier.weight(0.58f).fillMaxHeight()) {
                                SectionHeader(playlist.songs.size)
                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                    contentPadding = PaddingValues(bottom = 96.dp)
                                ) {
                                    songListItems(
                                        songs = playlist.songs,
                                        currentKey = currentKey,
                                        likedKeys = likedKeys,
                                        onPlayAt = playAt,
                                        onOpenActions = openActions,
                                        onToggleLike = toggleLike
                                    )
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().weight(1f),
                            contentPadding = PaddingValues(bottom = 96.dp)
                        ) {
                            item(key = "hero") { PlaylistHero(playlist) }
                            item(key = "actions") {
                                ActionRow(
                                    allLiked = allLiked,
                                    downloadsUnlocked = state.downloadsUnlocked,
                                    onPlayAll = { playbackViewModel.onIntent(PlaybackIntent.SetQueue(playlist.songs, 0)) },
                                    onDownloadAll = { downloadAllOpen = true },
                                    onCollect = { playbackViewModel.onIntent(PlaybackIntent.CollectPlaylist(playlist.songs)) }
                                )
                            }
                            item(key = "section") { SectionHeader(playlist.songs.size) }
                            songListItems(
                                songs = playlist.songs,
                                currentKey = currentKey,
                                likedKeys = likedKeys,
                                onPlayAt = playAt,
                                onOpenActions = openActions,
                                onToggleLike = toggleLike
                            )
                        }
                    }
                }

                if (state.currentSong != null) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        MiniPlayerIsland(
                            uiState = state,
                            onIntent = playbackViewModel::onIntent,
                            modifier = if (layoutSpec.miniPlayerMaxWidthDp > 0f) {
                                Modifier.widthIn(max = layoutSpec.miniPlayerMaxWidthDp.dp)
                            } else {
                                Modifier
                            }
                        )
                    }
                }
            }
        }

        if (downloadAllOpen) {
            DownloadAllSheet(
                songs = playlist.songs,
                defaultQuality = defaultQuality,
                onDismiss = { downloadAllOpen = false },
                onConfirm = { quality ->
                    playbackViewModel.onIntent(PlaybackIntent.EnqueueDownload(playlist.songs, quality))
                    downloadAllOpen = false
                }
            )
        }
    }
}

/** 歌曲列表条目，单列与双栏两种布局共用，避免索引/收藏/播放态逻辑重复。 */
private fun LazyListScope.songListItems(
    songs: List<SongItem>,
    currentKey: String?,
    likedKeys: Set<String>,
    onPlayAt: (Int) -> Unit,
    onOpenActions: (SongItem) -> Unit,
    onToggleLike: (SongItem) -> Unit
) {
    itemsIndexed(
        items = songs,
        key = { index, song -> "${song.source}:${song.id}:$index" }
    ) { index, song ->
        SongRow(
            index = index,
            song = song,
            isPlaying = currentKey == "${song.source}:${song.id}",
            isLiked = "${song.source}:${song.id}" in likedKeys,
            onPlay = { onPlayAt(index) },
            onLongPress = { onOpenActions(song) },
            onMore = { onOpenActions(song) },
            onToggleLike = { onToggleLike(song) }
        )
    }
}

@Composable
private fun DetailTopBar(sourceName: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                AppIcons.KeyboardArrowDown,
                contentDescription = "返回",
                tint = AuroraTheme.colors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            "歌单详情",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text(
            sourceName,
            color = AuroraTheme.colors.textTertiary,
            fontSize = 11.sp,
            modifier = Modifier.padding(end = 16.dp)
        )
    }
}

@Composable
private fun PlaylistHero(playlist: OpenedPlaylist) {
    val bitmap by produceState<Bitmap?>(initialValue = null, playlist.coverUrl) {
        value = if (playlist.coverUrl.isBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                java.net.URL(playlist.coverUrl.replace("{size}", "500")).openStream().use(BitmapFactory::decodeStream)
            }.getOrNull()
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(168.dp).clip(RoundedCornerShape(20.dp))
                .background(AuroraTheme.colors.cardBackground)
                .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(20.dp))
        ) {
            if (bitmap != null) {
                Image(
                    bitmap!!.asImageBitmap(),
                    null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("♫", color = AuroraTheme.colors.accentPrimary, fontSize = 40.sp)
                }
            }
            if (playlist.playCount > 0L) {
                Text(
                    "▶ ${formatPlayCount(playlist.playCount)}",
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x99000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Text(
            playlist.title,
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 16.dp),
            color = AuroraTheme.colors.textPrimary,
            fontSize = 18.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            buildMeta(playlist),
            modifier = Modifier.padding(top = 8.dp),
            color = AuroraTheme.colors.textTertiary,
            fontSize = 11.sp
        )

        if (playlist.description.isNotBlank()) {
            Text(
                playlist.description,
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun buildMeta(playlist: OpenedPlaylist): String {
    val parts = mutableListOf(playlist.source.displayName, "${playlist.songs.size} 首")
    val minutes = playlist.songs.sumOf { it.durationMs } / 60_000L
    when {
        minutes >= 60 -> parts += "${minutes / 60} 小时 ${minutes % 60} 分"
        minutes > 0 -> parts += "$minutes 分钟"
    }
    return parts.joinToString("  ·  ")
}

@Composable
private fun ActionRow(
    allLiked: Boolean,
    downloadsUnlocked: Boolean,
    onPlayAll: () -> Unit,
    onDownloadAll: () -> Unit,
    onCollect: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = onPlayAll,
            modifier = Modifier.weight(1f).height(46.dp),
            shape = RoundedCornerShape(23.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = AuroraTheme.colors.accentPrimary,
                contentColor = Color.Black
            ),
            contentPadding = PaddingValues(0.dp)
        ) {
            Icon(AppIcons.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("播放全部", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        if (downloadsUnlocked) {
            // 与播放全部并排：整张歌单最常用的两个动作，样式上区分主次。
            Box(
                modifier = Modifier.weight(0.82f).height(46.dp).clip(RoundedCornerShape(23.dp))
                    .background(AuroraTheme.colors.cardBackground)
                    .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(23.dp))
                    .clickable(onClick = onDownloadAll),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        AppIcons.Download,
                        contentDescription = null,
                        tint = AuroraTheme.colors.textPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("下载全部", color = AuroraTheme.colors.textPrimary, fontSize = 13.sp)
                }
            }
        }
        Box(
            modifier = Modifier.size(46.dp).clip(CircleShape)
                .background(AuroraTheme.colors.cardBackground)
                .border(
                    0.8.dp,
                    if (allLiked) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.borderGlass,
                    CircleShape
                )
                .clickable(onClick = onCollect),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (allLiked) AppIcons.Favorite else AppIcons.FavoriteBorder,
                contentDescription = if (allLiked) "取消收藏" else "收藏歌单",
                tint = if (allLiked) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textSecondary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun SectionHeader(count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("歌曲", color = AuroraTheme.colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Text("$count", color = AuroraTheme.colors.textTertiary, fontSize = 11.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(
    index: Int,
    song: SongItem,
    isPlaying: Boolean,
    isLiked: Boolean,
    onPlay: () -> Unit,
    onLongPress: () -> Unit,
    onMore: () -> Unit,
    onToggleLike: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().height(60.dp)
                .combinedClickable(onClick = onPlay, onLongClick = onLongPress)
                .padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                if (isPlaying) {
                    Icon(
                        AppIcons.GraphicEq,
                        contentDescription = "正在播放",
                        tint = AuroraTheme.colors.accentPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Text("${index + 1}", color = AuroraTheme.colors.textTertiary, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    song.name,
                    color = if (isPlaying) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 3.dp)
                ) {
                    QualityBadge(song.quality)
                    Text(
                        song.singer,
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                song.formattedDuration,
                color = AuroraTheme.colors.textTertiary,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            IconButton(onClick = onToggleLike, modifier = Modifier.size(32.dp)) {
                Icon(
                    if (isLiked) AppIcons.Favorite else AppIcons.FavoriteBorder,
                    contentDescription = if (isLiked) "取消收藏" else "收藏",
                    tint = if (isLiked) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textTertiary,
                    modifier = Modifier.size(15.dp)
                )
            }
            IconButton(onClick = onMore, modifier = Modifier.size(32.dp)) {
                Icon(
                    AppIcons.MoreVert,
                    contentDescription = "更多操作",
                    tint = AuroraTheme.colors.textTertiary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        HorizontalDivider(
            color = AuroraTheme.colors.dividerGlass,
            thickness = 0.6.dp,
            modifier = Modifier.padding(start = 52.dp, end = 16.dp)
        )
    }
}

@Composable
private fun QualityBadge(quality: AudioQuality) {
    if (quality == AudioQuality.STANDARD) return
    val color = when (quality) {
        AudioQuality.HI_RES -> AuroraTheme.colors.badgeHiRes
        AudioQuality.LOSSLESS -> AuroraTheme.colors.badgeFlac
        else -> AuroraTheme.colors.textTertiary
    }
    Text(
        quality.badge,
        color = color,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(end = 5.dp)
            .border(0.5.dp, color, RoundedCornerShape(2.dp))
            .padding(horizontal = 2.dp)
    )
}

private fun formatPlayCount(count: Long): String = when {
    count >= 100_000_000L -> "${count / 100_000_000L}亿"
    count >= 10_000L -> "${count / 10_000L}万"
    else -> count.toString()
}
