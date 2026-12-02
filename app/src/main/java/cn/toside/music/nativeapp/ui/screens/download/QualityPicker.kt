package cn.toside.music.nativeapp.ui.screens.download

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** 音质档位的中文名，单曲下载与下载全部共用一份，避免两处写法不一致。 */
internal val AudioQuality.displayName: String
    get() = when (this) {
        AudioQuality.STANDARD -> "标准"
        AudioQuality.HIGH -> "高品"
        AudioQuality.LOSSLESS -> "无损"
        AudioQuality.HI_RES -> "Hi-Res"
    }

/**
 * 音质选择条。
 *
 * 只渲染传入的档位——档位来自平台对这首（或这批）歌曲的声明，
 * 因此不同歌曲看到的选项可能不同，未声明能力的平台则保持四档。
 */
@Composable
internal fun QualityPickerRow(
    qualities: List<AudioQuality>,
    selected: AudioQuality,
    onSelect: (AudioQuality) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        qualities.forEach { quality ->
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
                    quality.displayName,
                    color = if (active) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                )
                // Hi-Res 的名称已写明规格，再列一遍只是重复。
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
