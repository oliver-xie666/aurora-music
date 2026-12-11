package cn.toside.music.nativeapp.ui.screens.search

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.image.CoverLoader
import cn.toside.music.nativeapp.data.repository.PlaylistRecommendation
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** 封面边长。取图与布局共用一份，避免改了卡片尺寸却仍按旧尺寸请求。 */
private val CoverSize = 64.dp

/**
 * 搜索页歌单卡片：左封面 + 右信息（标题 / 曲目数 / 播放量 / 创建者 / 平台徽标）。
 * 视觉与歌曲行、发现页歌单卡保持一致。
 */
@Composable
fun PlaylistSearchCard(
    playlist: PlaylistRecommendation,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // 封面统一走 CoverLoader：8s 超时、LRU 缓存、按目标尺寸降采样，滚动回收后不会重新下载。
    val coverSizePx = with(LocalDensity.current) { CoverSize.roundToPx() }
    val bitmap by produceState<Bitmap?>(initialValue = null, playlist.coverUrl, coverSizePx) {
        value = CoverLoader.load(url = playlist.coverUrl, sizePx = coverSizePx)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(CoverSize)
                .clip(RoundedCornerShape(10.dp))
                .background(AuroraTheme.colors.cardBackground)
                .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(10.dp))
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
                    Text("♫", color = AuroraTheme.colors.accentPrimary, fontSize = 24.sp)
                }
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = AuroraTheme.colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            // 曲目数 / 播放量 / 创建者都可能缺省（各平台字段完整度不同），拼接后再渲染，
            // 避免出现悬空的分隔符；徽标跟随元信息同一行，省一行高度。
            val meta = buildList {
                if (playlist.songCount > 0) add("${playlist.songCount} 首")
                if (playlist.playCount > 0L) add("▶ ${formatPlayCount(playlist.playCount)}")
                if (playlist.creatorName.isNotBlank()) add(playlist.creatorName)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta.joinToString(" · "),
                        color = AuroraTheme.colors.textSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0x332979FF))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = playlist.source.id.uppercase(),
                        color = Color(0xFF2979FF),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private fun formatPlayCount(count: Long): String = when {
    count >= 100_000_000L -> "${count / 100_000_000L}亿"
    count >= 10_000L -> "${count / 10_000L}万"
    else -> count.toString()
}
