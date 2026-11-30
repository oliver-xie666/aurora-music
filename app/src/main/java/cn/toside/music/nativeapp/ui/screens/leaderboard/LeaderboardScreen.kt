package cn.toside.music.nativeapp.ui.screens.leaderboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.theme.AuroraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@androidx.compose.material3.ExperimentalMaterial3Api
@Composable
fun LeaderboardScreen(
    playbackViewModel: PlaybackViewModel,
    onNavigateToSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by playbackViewModel.uiState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showOpenDialog by remember { mutableStateOf(false) }
    var linkOrId by remember { mutableStateOf("") }
    val openedTitle = state.openedPlaylistTitle
    val selectedSource = state.selectedSource
    val currentPlatform = state.platformPlaylists.firstOrNull { it.source == selectedSource }
    val currentPlaylists = currentPlatform?.playlists.orEmpty()

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("AURORA 极光音乐", color = AuroraTheme.colors.accentPrimary, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Text("发现歌单", color = AuroraTheme.colors.textSecondary, fontSize = 11.sp)
            }
            OutlinedButton(onClick = { linkOrId = ""; showOpenDialog = true }) { Text("打开歌单") }
        }

        SourceTabBar(
            selectedSource = selectedSource,
            onSourceSelected = { playbackViewModel.onIntent(PlaybackIntent.SwitchSource(it)) }
        )

        PullToRefreshBox(
            isRefreshing = state.isRefreshingLeaderboard,
            onRefresh = { playbackViewModel.onIntent(PlaybackIntent.RefreshLeaderboard) },
            modifier = Modifier.fillMaxSize().weight(1f)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.isLoadingRecommendations && currentPlaylists.isEmpty()) {
                    item(span = { GridItemSpan(2) }, contentType = "loading") {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (currentPlaylists.isEmpty()) {
                    item(span = { GridItemSpan(2) }, contentType = "empty") {
                        Column(
                            Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                currentPlatform?.error ?: "${selectedSource.displayName}暂无推荐歌单",
                                color = AuroraTheme.colors.textSecondary,
                                fontSize = 12.sp
                            )
                            TextButton(onClick = { playbackViewModel.onIntent(PlaybackIntent.RefreshLeaderboard) }) { Text("重试") }
                            TextButton(onClick = { copyDiscoveryLog(context) }) { Text("复制发现页日志") }
                        }
                    }
                } else {
                    gridItems(currentPlaylists, key = { "${selectedSource.id}:${it.id}" }) { playlist ->
                        PlaylistCard(playlist) {
                            playbackViewModel.onIntent(PlaybackIntent.OpenPlaylist(selectedSource, playlist.id))
                        }
                    }
                }
            }
        }
    }

    if (showOpenDialog) {
        AlertDialog(
            onDismissRequest = { showOpenDialog = false },
            title = { Text("打开歌单") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = linkOrId,
                        onValueChange = { linkOrId = it },
                        singleLine = true,
                        label = { Text("歌单链接或 ID") },
                        placeholder = { Text("输入歌单链接或歌单 ID") }
                    )
                    Text(
                        "1. 不支持跨源打开歌单，请确认要打开的歌单与当前选择的歌单来源是否对应\n" +
                            "2. 若遇到无法打开的歌单链接，欢迎反馈\n" +
                            "3. 酷狗源歌单不支持用歌单 ID 或概念版链接打开，但支持用普通版链接或酷狗码打开\n" +
                            "4. 网易源「私人雷达」歌单需要 Token 才能打开，企鹅源个人歌单需要将个人主页公开才能打开，请参阅软件文档的「常见问题」",
                        fontSize = 12.sp,
                        color = AuroraTheme.colors.textSecondary,
                        lineHeight = 18.sp
                    )
                    Text("歌单来源：${selectedSource.displayName}", color = AuroraTheme.colors.textSecondary, fontSize = 12.sp)
                    state.openingPlaylistError?.let {
                        Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp)
                        TextButton(onClick = { copyDiscoveryLog(context) }) { Text("复制歌单解析日志") }
                    }
                    if (state.isOpeningPlaylist) CircularProgressIndicator(modifier = Modifier.size(22.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = linkOrId.isNotBlank() && !state.isOpeningPlaylist, onClick = { playbackViewModel.onIntent(PlaybackIntent.OpenPlaylist(selectedSource, linkOrId)) }) { Text("确认") }
            },
            dismissButton = { TextButton(onClick = { showOpenDialog = false }) { Text("取消") } }
        )
    }

    if (openedTitle != null) {
        AlertDialog(
            onDismissRequest = { playbackViewModel.onIntent(PlaybackIntent.CloseOpenedPlaylist) },
            title = { Text(openedTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${state.openedPlaylistSongs.size} 首歌曲 · ${state.openedPlaylistSource?.displayName ?: "未知平台"}", color = AuroraTheme.colors.textSecondary, fontSize = 12.sp)
                    LazyColumn(modifier = Modifier.height(320.dp)) {
                        items(state.openedPlaylistSongs, key = { "${it.source}:${it.id}" }) { song ->
                            Row(modifier = Modifier.fillMaxWidth().clickable { playbackViewModel.onIntent(PlaybackIntent.Play(song)) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(song.name, color = AuroraTheme.colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(song.singer, color = AuroraTheme.colors.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("▶", color = AuroraTheme.colors.accentPrimary)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { playbackViewModel.onIntent(PlaybackIntent.SetQueue(state.openedPlaylistSongs)) }) { Text("播放全部") } },
            dismissButton = { TextButton(onClick = { playbackViewModel.onIntent(PlaybackIntent.CloseOpenedPlaylist) }) { Text("关闭") } }
        )
    }
}

private fun copyDiscoveryLog(context: Context) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Aurora Discovery Debug Log", DebugLogStore.snapshot("DISCOVERY")))
    Toast.makeText(context, "发现页调试日志已复制", Toast.LENGTH_SHORT).show()
}

@Composable
private fun PlaylistCard(playlist: PlaylistRecommendation, onClick: () -> Unit) {
    val bitmap by produceState<Bitmap?>(initialValue = null, playlist.coverUrl) {
        value = if (playlist.coverUrl.isBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                java.net.URL(playlist.coverUrl.replace("{size}", "400")).openStream().use(BitmapFactory::decodeStream)
            }.getOrNull()
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (bitmap != null) {
            Image(
                bitmap!!.asImageBitmap(),
                null,
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                    .background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Text("♫", color = AuroraTheme.colors.accentPrimary, fontSize = 36.sp)
            }
        }
        Text(
            playlist.name,
            color = AuroraTheme.colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            if (playlist.playCount > 0) "播放 ${formatPlayCount(playlist.playCount)}" else playlist.description,
            color = AuroraTheme.colors.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatPlayCount(count: Long): String = when {
    count >= 100_000_000 -> "${count / 100_000_000}亿"
    count >= 10_000 -> "${count / 10_000}万"
    else -> count.toString()
}
