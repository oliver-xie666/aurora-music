package cn.toside.music.nativeapp.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Audio quality and cache preferences (Screen 07).
 */
@Composable
fun AudioPreferencesSection(
    preferredQuality: AudioQuality,
    onQualitySelected: (AudioQuality) -> Unit,
    sleepTimerMinutes: Int,
    onSleepTimerSelected: (Int) -> Unit,
    onClearCache: () -> Unit,
    cachedEntryCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val qualities = AudioQuality.entries

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "播放与音质偏好",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        // Quality Priority Selector
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(AuroraTheme.colors.cardBackground)
                .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(14.dp))
                .padding(14.dp)
        ) {
            Text(
                text = "优先解析音质",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 8.dp)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                qualities.forEach { q ->
                    val isSelected = q == preferredQuality
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.bgBase)
                            .border(0.5.dp, if (isSelected) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.borderGlass, RoundedCornerShape(8.dp))
                            .clickable { onQualitySelected(q) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = q.badge,
                            color = if (isSelected) Color.Black else AuroraTheme.colors.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = AuroraTheme.colors.dividerGlass)
            Spacer(modifier = Modifier.height(14.dp))

            Text("睡眠定时（到时停止播放）", color = AuroraTheme.colors.textSecondary, fontSize = 12.sp)
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0 to "关闭", 15 to "15分", 30 to "30分", 60 to "60分").forEach { (minutes, label) ->
                    val selected = sleepTimerMinutes == minutes
                    Box(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .background(if (selected) AuroraTheme.colors.accentPrimary.copy(alpha = 0.18f) else AuroraTheme.colors.bgBase)
                            .border(0.5.dp, if (selected) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.borderGlass, RoundedCornerShape(8.dp))
                            .clickable { onSleepTimerSelected(minutes) }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label, color = if (selected) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textSecondary, fontSize = 12.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = AuroraTheme.colors.dividerGlass)
            Spacer(modifier = Modifier.height(14.dp))

            // Clear Cache Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "清理音频流缓存",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = if (cachedEntryCount > 0) {
                            "已缓存 $cachedEntryCount 条播放链接 · 清理后重新取链"
                        } else {
                            "暂无缓存的播放链接"
                        },
                        color = AuroraTheme.colors.textTertiary,
                        fontSize = 11.sp
                    )
                }

                Button(
                    onClick = onClearCache,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AuroraTheme.colors.bgBase,
                        contentColor = AuroraTheme.colors.textPrimary
                    ),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("清理缓存", fontSize = 11.sp)
                }
            }
        }
    }
}
