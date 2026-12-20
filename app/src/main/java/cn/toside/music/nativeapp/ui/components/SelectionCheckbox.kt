package cn.toside.music.nativeapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * 批量 / 多选态的勾选圈。
 *
 * 歌单详情页、下载管理、「我的」页的三处选中标记共用同一套视觉：
 * 选中填强调色 + 黑色对勾，未选为透明底 + 描边。整行 / 整卡都是点击区，
 * 这里只负责“看得见的状态”，不放大命中范围。
 *
 * @author AI-Generated
 */
@Composable
fun SelectionCheckbox(
    checked: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp
) {
    val accent = AuroraTheme.colors.accentPrimary
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (checked) accent else Color.Transparent)
            .border(1.2.dp, if (checked) accent else AuroraTheme.colors.borderGlass, CircleShape)
            .semantics { contentDescription = if (checked) "已选中" else "未选中" },
        contentAlignment = Alignment.Center
    ) {
        if (checked) {
            Icon(
                AppIcons.Check,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(size * 0.66f)
            )
        }
    }
}
