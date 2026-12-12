package cn.toside.music.nativeapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * 批量态底部的动作条：一整块玻璃卡，内部按等宽排布若干动作。
 *
 * 与下载管理的批量条同款视觉，但动作与可用性由调用方给，避免每个页面各写一套壳。
 * 不可用的动作置灰而不是隐藏——位置稳定，用户不会因为少了一个按钮而点错。
 *
 * @author AI-Generated
 */
@Composable
fun SelectionActionBar(
    actions: List<SelectionAction>,
    modifier: Modifier = Modifier
) {
    if (actions.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(18.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        actions.forEach { action ->
            SelectionActionButton(action = action, modifier = Modifier.weight(1f))
        }
    }
}

/** 一个批量动作：文案、是否可用、颜色与无障碍描述。 */
data class SelectionAction(
    val label: String,
    val enabled: Boolean,
    val color: Color,
    val description: String,
    val onClick: () -> Unit
)

@Composable
private fun SelectionActionButton(action: SelectionAction, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = action.enabled, onClick = action.onClick)
            .semantics { contentDescription = action.description },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = action.label,
            color = if (action.enabled) action.color else AuroraTheme.colors.textTertiary.copy(alpha = 0.5f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
