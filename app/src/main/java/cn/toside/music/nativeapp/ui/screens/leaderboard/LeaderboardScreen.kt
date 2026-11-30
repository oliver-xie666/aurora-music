package cn.toside.music.nativeapp.ui.screens.leaderboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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

@OptIn(ExperimentalMaterial3Api::class)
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
            OutlinedButton(onClick = { showOpenDialog = true }) { Text("打开歌单") }
        }

        PullToRefreshBox(
            isRefreshing = state.isRefreshingLeaderboard,
            onRefresh = { playbackViewModel.onIntent(PlaybackIntent.RefreshLeaderboard) },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.isLoadingRecommendations && state.platformPlaylists.isEmpty()) {
                    item(contentType = "loading") {
                        Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                } else {
                    items(state.platformPlaylists, key = { "platform-${it.source.id}" }) { platform ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(platform.source.displayName, color = AuroraTheme.colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                TextButton(onClick = { linkOrId = ""; playbackViewModel.onIntent(PlaybackIntent.SwitchSource(platform.source)); showOpenDialog = true }) {
                                    Text("打开歌单", color = AuroraTheme.colors.accentPrimary, fontSize = 12.sp)
                                }
                            }
                            if (platform.playlists.isEmpty()) {
                                Text(
                                    platform.error ?: "暂无推荐歌单",
                                    color = AuroraTheme.colors.textTertiary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            } else {
                                LazyRow(
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(platform.playlists, key = { "${platform.source.id}:${it.id}" }) { playlist ->
                                        PlaylistCard(playlist) {
                                            playbackViewModel.onIntent(PlaybackIntent.OpenPlaylist(platform.source, playlist.id))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (!state.isLoadingRecommendations && state.platformPlaylists.isEmpty()) {
                    item(contentType = "recommendation_failure") {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("暂无推荐歌单数据", color = AuroraTheme.colors.textSecondary, fontSize = 12.sp)
                            TextButton(onClick = { playbackViewModel.onIntent(PlaybackIntent.RefreshLeaderboard) }) { Text("重试") }
                            TextButton(onClick = { copyDiscoveryLog(context) }) { Text("复制发现页日志") }
                        }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    if (showOpenDialog) {
        AlertDialog(
            onDismissRequest = { showOpenDialog = false },
            title = { Text("打开在线歌单") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("选择歌单所属平台，然后粘贴分享链接或输入歌单 ID。暂不支持跨平台解析。", fontSize = 12.sp)
                    Text("歌单所属平台", color = AuroraTheme.colors.textSecondary, fontSize = 12.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SourceType.entries.filter { it != SourceType.CUSTOM }) { source ->
                            Text(
                                text = source.displayName,
                                color = if (state.selectedSource == source) Color.Black else AuroraTheme.colors.textSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                                    .background(if (state.selectedSource == source) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.cardBackground)
                                    .clickable { playbackViewModel.onIntent(PlaybackIntent.SwitchSource(source)) }
                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                    OutlinedTextField(value = linkOrId, onValueChange = { linkOrId = it }, singleLine = true, label = { Text("歌单链接或 ID") }, placeholder = { Text("粘贴链接，或直接输入 ID") })
                    state.openingPlaylistError?.let {
                        Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp)
                        TextButton(onClick = { copyDiscoveryLog(context) }) { Text("复制歌单解析日志") }
                    }
                    if (state.isOpeningPlaylist) CircularProgressIndicator(modifier = Modifier.size(22.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = linkOrId.isNotBlank() && !state.isOpeningPlaylist, onClick = { playbackViewModel.onIntent(PlaybackIntent.OpenPlaylist(state.selectedSource, linkOrId)) }) { Text("解析歌单") }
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
        modifier = Modifier.width(154.dp).clip(RoundedCornerShape(16.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (bitmap != null) {
            Image(bitmap!!.asImageBitmap(), null, Modifier.fillMaxWidth().height(154.dp), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxWidth().height(154.dp).background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Text("♫", color = AuroraTheme.colors.accentPrimary, fontSize = 40.sp)
            }
        }
        Text(playlist.name, color = AuroraTheme.colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 9.dp))
        Text(playlist.description.ifBlank { "播放 ${playlist.playCount}" }, color = AuroraTheme.colors.textSecondary, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 9.dp, end = 9.dp, bottom = 9.dp))
    }
}
