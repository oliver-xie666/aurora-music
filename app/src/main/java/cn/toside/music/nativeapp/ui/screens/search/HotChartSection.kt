package cn.toside.music.nativeapp.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.HotChart
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * 搜索页空关键词时的「热门榜单」入口：三张并排小卡（热歌 / 新歌 / 飙升等）。
 * 点击后由 ViewModel 拉取榜单歌曲，在本页内展开（docs/features/19-search-hot-charts.md）。
 */
@Composable
fun HotChartSection(
    charts: List<HotChart>,
    onChartClick: (HotChart) -> Unit,
    modifier: Modifier = Modifier
) {
    if (charts.isEmpty()) return
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "热门榜单",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 10.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            charts.forEachIndexed { index, chart ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AuroraTheme.colors.cardBackground)
                        .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(14.dp))
                        .clickable { onChartClick(chart) }
                        .semantics { contentDescription = "打开${chart.title}" }
                        .padding(horizontal = 10.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = "TOP ${index + 1}",
                        color = AuroraTheme.colors.accentPrimary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = chart.title,
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.size(2.dp))
                    Text(
                        text = chart.subtitle,
                        color = AuroraTheme.colors.textTertiary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** 榜单展开后的头部：返回按钮 + 榜单名 + 平台与副标题。 */
@Composable
fun HotChartDetailHeader(
    chart: HotChart,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack)
                .semantics { contentDescription = "返回榜单" },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.ArrowBack,
                contentDescription = null,
                tint = AuroraTheme.colors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chart.title,
                color = AuroraTheme.colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${chart.source.displayName} · ${chart.subtitle}",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
