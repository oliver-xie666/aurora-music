package cn.toside.music.nativeapp.ui.screens.download

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.SongItem
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 歌曲长按操作面板。
 *
 * 交互分两层：先给出常用操作，点「下载」再展开音质选项，
 * 避免一上来就把四个音质条目铺满屏幕。
 */
@Composable
fun SongActionSheet(
    song: SongItem,
    isLiked: Boolean,
    defaultQuality: AudioQuality,
    downloadsUnlocked: Boolean,
    onDismiss: () -> Unit,
    onDownload: (AudioQuality) -> Unit,
    onPlayNext: () -> Unit,
    onToggleLike: () -> Unit,
    modifier: Modifier = Modifier
) {
    var qualityPickerOpen by remember { mutableStateOf(false) }
    var selectedQuality by remember { mutableStateOf(defaultQuality) }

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

            ActionSheetHeader(song)

            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (downloadsUnlocked) {
                    ActionRow(
                        icon = AppIcons.Download,
                        title = "下载",
                        subtitle = if (qualityPickerOpen) "选择音质后立即加入队列" else "保存到本机，可离线播放",
                        trailing = if (qualityPickerOpen) null else selectedQuality.tag,
                        onClick = { qualityPickerOpen = !qualityPickerOpen }
                    )
                    if (qualityPickerOpen) {
                        QualityPicker(
                            selected = selectedQuality,
                            onSelect = { quality ->
                                selectedQuality = quality
                                onDownload(quality)
                            }
                        )
                    }
                }
                ActionRow(
                    icon = AppIcons.QueueMusic,
                    title = "下一首播放",
                    subtitle = null,
                    trailing = null,
                    onClick = onPlayNext
                )
                ActionRow(
                    icon = if (isLiked) AppIcons.Favorite else AppIcons.FavoriteBorder,
                    title = if (isLiked) "取消收藏" else "收藏到我喜欢",
                    subtitle = null,
                    trailing = null,
                    onClick = onToggleLike
                )
            }

            Text(
                "取消",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)
                    .clickable(onClick = onDismiss),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun ActionSheetHeader(song: SongItem) {
    val bitmap by produceState<Bitmap?>(initialValue = null, song.picUrl) {
        value = if (song.picUrl.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                java.net.URL(song.picUrl.replace("{size}", "200")).openStream().use(BitmapFactory::decodeStream)
            }.getOrNull()
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                .background(AuroraTheme.colors.bgSurface),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(bitmap!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(
                    AppIcons.MusicNote,
                    contentDescription = null,
                    tint = AuroraTheme.colors.textTertiary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.name,
                color = AuroraTheme.colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOf(song.singer, song.album).filter(String::isNotBlank).joinToString(" · "),
                color = AuroraTheme.colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
        Text(
            song.source.uppercase(),
            color = AuroraTheme.colors.textTertiary,
            fontSize = 10.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(AuroraTheme.colors.bgSurface)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String?,
    trailing: String?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = AuroraTheme.colors.textPrimary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = AuroraTheme.colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    color = AuroraTheme.colors.textTertiary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (trailing != null) {
            Text(
                trailing,
                color = AuroraTheme.colors.accentPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.12f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun QualityPicker(selected: AudioQuality, onSelect: (AudioQuality) -> Unit) {
    val options = listOf(
        AudioQuality.STANDARD to "标准",
        AudioQuality.HIGH to "高品",
        AudioQuality.LOSSLESS to "无损",
        AudioQuality.HI_RES to "Hi-Res"
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 34.dp, end = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (quality, label) ->
            val active = quality == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    // 固定最小高度，避免缺省副标题的那一档比同排其它档矮。
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (active) AuroraTheme.colors.accentPrimary.copy(alpha = 0.14f)
                        else AuroraTheme.colors.cardBackground
                    )
                    .clickable { onSelect(quality) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    label,
                    color = if (active) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                )
                // Hi-Res 的名称已写明规格，再列「HIRES」只是重复。
                if (quality != AudioQuality.HI_RES) {
                    Text(
                        quality.tag,
                        color = AuroraTheme.colors.textTertiary,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}
