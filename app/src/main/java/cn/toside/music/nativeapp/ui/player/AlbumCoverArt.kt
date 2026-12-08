package cn.toside.music.nativeapp.ui.player

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.toside.music.nativeapp.data.image.CoverLoader
import cn.toside.music.nativeapp.domain.media.CoverSourceResolver
import cn.toside.music.nativeapp.domain.model.SongItem

/**
 * 歌曲封面。播放页盘心与底栏圆盘共用，保证两处取图、缓存与回退行为完全一致。
 *
 * 封面走 [CoverLoader]（内部已按来源与尺寸档位缓存），这里只负责淡入与占位：
 * 拿不到图时交给 [fallback]，调用方各自的唱片渐变样式因此得以保留，
 * 不会出现「有封面时是唱片、没封面时是空白方块」的割裂。
 *
 * 封面本身不设 contentDescription：歌名与歌手在相邻文本里已经播报过，
 * 再读一次「某某的封面」对读屏用户是噪声。
 */
@Composable
fun AlbumCoverArt(
    song: SongItem,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    fallback: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    val source = remember(song.id, song.picUrl, song.source, song.playUrl) {
        CoverSourceResolver.resolve(song)
    }
    val bitmap by produceState<Bitmap?>(initialValue = null, source, sizePx) {
        value = CoverLoader.load(context, source, sizePx)
    }

    Box(
        modifier = modifier.size(size).clip(shape),
        contentAlignment = Alignment.Center
    ) {
        val artwork = bitmap
        if (artwork == null) {
            fallback()
        } else {
            Crossfade(targetState = artwork, animationSpec = tween(220), label = "albumCoverFade") { frame ->
                Image(
                    bitmap = frame.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
