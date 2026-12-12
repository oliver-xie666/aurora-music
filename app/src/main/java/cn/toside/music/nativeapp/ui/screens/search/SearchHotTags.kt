package cn.toside.music.nativeapp.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** Material 无障碍最小触控目标；标签视觉更小，但命中区不应低于此值。 */
private val TagTouchTarget = 48.dp

/**
 * Hot Search Keywords and History Tags (Screen 02).
 *
 * 标签视觉仍是 12sp 小胶囊，外层换成 48dp 可点容器：点胶囊外沿同样生效，
 * 与底栏切歌按钮的处理方式一致。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchHotTags(
    tags: List<String>,
    onTagClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "热门搜索推荐",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 10.dp)
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            tags.forEach { tag ->
                Box(
                    modifier = Modifier
                        .height(TagTouchTarget)
                        .defaultMinSize(minWidth = TagTouchTarget)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onTagClick(tag) }
                        .semantics { contentDescription = tag },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(AuroraTheme.colors.cardBackground)
                            .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = tag,
                            color = AuroraTheme.colors.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}
