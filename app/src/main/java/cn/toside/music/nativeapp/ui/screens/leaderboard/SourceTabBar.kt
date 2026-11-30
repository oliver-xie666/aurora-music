package cn.toside.music.nativeapp.ui.screens.leaderboard

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.model.SourceType
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Search provider switcher. Only providers with native search adapters are shown.
 */
@Composable
fun SourceTabBar(
    selectedSource: SourceType,
    onSourceSelected: (SourceType) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp)
) {
    val sources = listOf(SourceType.KW, SourceType.KG, SourceType.TX, SourceType.WY, SourceType.MG)

    LazyRow(
        modifier = modifier,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(sources) { source ->
            val isSelected = source == selectedSource

            val bgColor by animateColorAsState(
                targetValue = if (isSelected) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.cardBackground,
                animationSpec = tween(200),
                label = "sourceTabBg"
            )

            val textColor by animateColorAsState(
                targetValue = if (isSelected) Color.Black else AuroraTheme.colors.textSecondary,
                animationSpec = tween(200),
                label = "sourceTabText"
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(bgColor)
                    .clickable { onSourceSelected(source) }
                    .padding(horizontal = 16.dp, vertical = 7.dp)
            ) {
                Text(
                    text = source.displayName,
                    color = textColor,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}
