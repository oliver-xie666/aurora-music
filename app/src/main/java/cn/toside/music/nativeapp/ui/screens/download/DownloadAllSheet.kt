package cn.toside.music.nativeapp.ui.screens.download

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.download.DownloadQualityPolicy
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * 整张歌单下载时的音质选择面板。
 *
 * 与单曲下载共用同一套档位规则：能在整批歌曲上都成立的音质才出现，
 * 免得用户选了某一档、结果一半任务因为平台没有该档而失败。
 */
@Composable
fun DownloadAllSheet(
    songs: List<SongItem>,
    defaultQuality: AudioQuality,
    onDismiss: () -> Unit,
    onConfirm: (AudioQuality) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "下载全部",
    bottomInset: Dp = 0.dp
) {
    val qualities = remember(songs) { DownloadQualityPolicy.forSongs(songs) }
    var selected by remember(songs, qualities) {
        mutableStateOf(DownloadQualityPolicy.defaultOf(qualities, defaultQuality))
    }

    BackHandler { onDismiss() }

    Box(
        modifier = modifier.fillMaxSize().background(AuroraTheme.colors.overlayMask).clickable { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(AuroraTheme.colors.surfaceGlass)
                .clickable(enabled = false) {}
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Box(
                Modifier.padding(vertical = 10.dp).align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(AuroraTheme.colors.borderGlass)
            )

            Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                        .background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        AppIcons.Download,
                        contentDescription = null,
                        tint = AuroraTheme.colors.accentPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "共 ${songs.size} 首 · 已在队列中的同音质歌曲会跳过",
                        color = AuroraTheme.colors.textTertiary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }

            Text(
                "选择音质",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
            )
            QualityPickerRow(
                qualities = qualities,
                selected = selected,
                onSelect = { selected = it }
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "取消",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(AuroraTheme.colors.cardBackground)
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 12.dp)
                )
                Text(
                    "加入队列",
                    color = androidx.compose.ui.graphics.Color.Black,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).height(44.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(AuroraTheme.colors.accentPrimary)
                        .clickable { onConfirm(selected) }
                        .padding(vertical = 12.dp)
                )
            }

            // 底部悬浮播放岛由导航层绘制在本面板之上，面板必须自己让出这块高度，
            // 否则「取消 / 加入队列」会被整块盖住，只剩一条 12px 的可点细缝。
            if (bottomInset > 0.dp) {
                Spacer(Modifier.height(bottomInset))
            }
        }
    }
}
