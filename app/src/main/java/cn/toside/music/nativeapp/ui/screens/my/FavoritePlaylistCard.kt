package cn.toside.music.nativeapp.ui.screens.my

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.image.CoverLoader
import cn.toside.music.nativeapp.domain.model.FavoritePlaylist
import cn.toside.music.nativeapp.ui.components.SelectionCheckbox
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** 两列网格下单个卡片的封面边长上限；实际尺寸由列宽决定，这里只用于选图档位。 */
private val FavoriteCoverSize = 160.dp

/**
 * 「收藏歌单」分类下的歌单卡片：封面 + 标题 + 曲目数 / 平台徽标。
 * 只依赖收藏记录里的元信息渲染，打开时才回源拉曲目，避免收藏页发网络请求。
 *
 * 批量态下封面左上角浮出勾选圈，整张卡片都是点击热区（点击 = 切换勾选）。
 * 本地已下载该歌单目录下的曲目时，封面右上角显示绿勾，底部用绿色标出「已下载 K 首」。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoritePlaylistCard(
    playlist: FavoritePlaylist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: () -> Unit = {},
    isSelecting: Boolean = false,
    isSelected: Boolean = false,
    downloadedCount: Int = 0
) {
    val coverSizePx = with(LocalDensity.current) { FavoriteCoverSize.roundToPx() }
    // 与搜索页歌单卡共用 CoverLoader：同尺寸档位命中缓存，滚动回来不重复下载。
    val bitmap by produceState<Bitmap?>(initialValue = null, playlist.coverUrl, coverSizePx) {
        value = CoverLoader.load(url = playlist.coverUrl, sizePx = coverSizePx)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(
                width = if (isSelected) 1.2.dp else 0.5.dp,
                color = if (isSelected) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.borderGlass,
                shape = RoundedCornerShape(14.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(AuroraTheme.colors.bgBase),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) {
                Image(
                    bitmap!!.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text("♫", color = AuroraTheme.colors.accentPrimary, fontSize = 30.sp)
            }

            if (isSelecting) {
                // 深色衬底保证勾选圈压在浅色封面上也看得清。
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(AuroraTheme.colors.bgBase.copy(alpha = 0.72f))
                        .padding(3.dp)
                ) {
                    SelectionCheckbox(checked = isSelected)
                }
            } else if (downloadedCount > 0) {
                // 绿色圆角角标压在封面右上角，滚动扫一眼就知道哪些歌单已经在本地。
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(LocalDownloadedGreen),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.Check,
                        contentDescription = "已下载 $downloadedCount 首",
                        tint = Color.Black,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }

        Spacer(Modifier.size(8.dp))

        Text(
            text = playlist.title,
            color = AuroraTheme.colors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.size(3.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (downloadedCount > 0) {
                Icon(
                    imageVector = AppIcons.Check,
                    contentDescription = null,
                    tint = LocalDownloadedGreen,
                    modifier = Modifier.size(11.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "已下载 $downloadedCount 首",
                    color = LocalDownloadedGreen,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
            } else if (playlist.songCount > 0) {
                Text(
                    text = "${playlist.songCount} 首",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(6.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0x332979FF))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = playlist.source.tag,
                    color = Color(0xFF2979FF),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/** 收藏歌单为空时的占位卡，说明入口在哪，避免用户以为是加载失败。 */
@Composable
fun EmptyFavoritePlaylistCard(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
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
            Text(
                text = "♫",
                color = AuroraTheme.colors.accentPrimary,
                fontSize = 28.sp
            )
            Text(
                text = "收藏歌单",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "暂无收藏歌单。在歌单详情页点击红心即可收藏整张歌单，收藏歌单不会把里面的歌加入收藏曲目。",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
