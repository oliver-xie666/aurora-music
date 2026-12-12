package cn.toside.music.nativeapp.ui.screens.leaderboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cn.toside.music.nativeapp.data.image.CoverLoader
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * 发现页：顶部平台切换 + 三列歌单网格。
 *
 * @author AI-Generated
 */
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
    LaunchedEffect(state.openedPlaylist) {
        if (state.openedPlaylist != null) showOpenDialog = false
    }
    val selectedSource = state.selectedSource
    val currentPlatform = state.platformPlaylists.firstOrNull { it.source == selectedSource }
    val currentPlaylists = currentPlatform?.playlists.orEmpty()

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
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
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.isLoadingRecommendations && currentPlaylists.isEmpty()) {
                        item(span = { GridItemSpan(3) }, contentType = "loading") {
                            Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                    } else if (currentPlaylists.isEmpty()) {
                        item(span = { GridItemSpan(3) }, contentType = "empty") {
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
                                playbackViewModel.onIntent(PlaybackIntent.OpenPlaylist(selectedSource, playlist.id, playlist))
                            }
                        }
                    }
                }
            }
        }

        if (state.isOpeningPlaylist) {
            OpeningPlaylistDialog(state.openingPlaylistSource ?: selectedSource)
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
                TextButton(
                    enabled = linkOrId.isNotBlank() && !state.isOpeningPlaylist,
                    onClick = { playbackViewModel.onIntent(PlaybackIntent.OpenPlaylist(selectedSource, linkOrId)) }
                ) { Text("确认") }
            },
            dismissButton = { TextButton(onClick = { showOpenDialog = false }) { Text("取消") } }
        )
    }
}

private fun copyDiscoveryLog(context: Context) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Aurora Discovery Debug Log", DebugLogStore.snapshot("DISCOVERY")))
    Toast.makeText(context, "发现页调试日志已复制", Toast.LENGTH_SHORT).show()
}

/** 三列网格里单个歌单卡封面的标称边长，仅用于估算取图尺寸档位。 */
private val PlaylistCoverDp = 110.dp

/**
 * 发现页歌单卡片：封面固定正方形，标题固定两行高度，播放量固定一行，
 * 保证同一行卡片等高。
 *
 * 封面统一走 CoverLoader：8s 超时、LRU 缓存、按目标尺寸降采样。请求尺寸按三列网格估算
 * （360dp 宽设备上单元格约 108dp，取 110dp 略留余量），与 [PlaylistCoverDp] 保持一致。
 */
@Composable
private fun PlaylistCard(playlist: PlaylistRecommendation, onClick: () -> Unit) {
    val coverSizePx = with(LocalDensity.current) { PlaylistCoverDp.roundToPx() }
    val bitmap by produceState<Bitmap?>(initialValue = null, playlist.coverUrl, coverSizePx) {
        value = CoverLoader.load(url = playlist.coverUrl, sizePx = coverSizePx)
    }
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                .background(AuroraTheme.colors.cardBackground)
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
                    Text("♫", color = AuroraTheme.colors.accentPrimary, fontSize = 28.sp)
                }
            }
            if (playlist.playCount > 0) {
                Row(
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("▶", color = Color.White.copy(alpha = 0.9f), fontSize = 8.sp)
                    Spacer(Modifier.width(3.dp))
                    Text(
                        formatPlayCount(playlist.playCount),
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 10.sp
                    )
                }
            }
        }
        Text(
            playlist.name,
            modifier = Modifier.fillMaxWidth().height(32.dp).padding(top = 6.dp),
            color = AuroraTheme.colors.textPrimary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            playlist.description,
            modifier = Modifier.fillMaxWidth().height(16.dp).padding(top = 1.dp),
            color = AuroraTheme.colors.textTertiary,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 打开歌单期间的阻塞式加载提示，避免用户点击后无反馈。 */
@Composable
private fun OpeningPlaylistDialog(source: SourceType) {
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Row(
            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                .background(AuroraTheme.colors.cardBackground)
                .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(16.dp))
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = AuroraTheme.colors.accentPrimary,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.width(12.dp))
            Text("正在打开${source.displayName}歌单…", color = AuroraTheme.colors.textPrimary, fontSize = 13.sp)
        }
    }
}

private fun formatPlayCount(count: Long): String = when {
    count >= 100_000_000 -> "${count / 100_000_000}亿"
    count >= 10_000 -> "${count / 10_000}万"
    else -> count.toString()
}
