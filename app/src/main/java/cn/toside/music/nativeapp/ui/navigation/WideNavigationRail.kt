package cn.toside.music.nativeapp.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/** 窄侧栏宽度（仅图标 + 小字），供 AppNavigation 计算剩余内容宽度复用。 */
val WideNavigationRailWidth = 88.dp

/** 展开式侧栏宽度（图标 + 文字横排），用于大屏电视。 */
val WideNavigationRailExpandedWidth = 200.dp

/**
 * 宽屏用侧边竖排导航，替代底部横向导航。
 *
 * 与 [BottomNavBar] 保持同一套视觉语言（玻璃背景、accent 高亮、Role.Tab 语义），
 * 差别在排布方向：底部栏在 1280dp 以上会把四个图标拉得极散，侧栏没有这个问题。
 *
 * @param expanded true 时为展开式（200dp，图标与文字横排），适配电视等超大屏；
 * false 时为窄栏（88dp，图标上文字下），适配平板与车机。
 */
@Composable
fun WideNavigationRail(
    currentScreen: Screen,
    onTabSelected: (Screen) -> Unit,
    expanded: Boolean = false,
    accentColor: Color = AuroraTheme.colors.accentPrimary,
    modifier: Modifier = Modifier
) {
    val railWidth = if (expanded) WideNavigationRailExpandedWidth else WideNavigationRailWidth

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(railWidth)
            .background(AuroraTheme.colors.surfaceGlass)
            .padding(horizontal = if (expanded) 12.dp else 8.dp, vertical = 16.dp),
        horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (expanded) 4.dp else 6.dp)
    ) {
        Screen.items.forEach { screen ->
            val isSelected = screen == currentScreen
            // 电视遥控器无触摸，必须让焦点可感知，否则用户不知道该按到哪里
            var isFocused by remember { mutableStateOf(false) }
            val tint by animateColorAsState(
                targetValue = if (isSelected) accentColor else AuroraTheme.colors.textTertiary,
                animationSpec = tween(200),
                label = "railTint"
            )
            val itemBackground by animateColorAsState(
                targetValue = when {
                    isSelected -> accentColor.copy(alpha = 0.14f)
                    isFocused -> AuroraTheme.colors.textPrimary.copy(alpha = 0.08f)
                    else -> Color.Transparent
                },
                animationSpec = tween(150),
                label = "railItemBackground"
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(itemBackground)
                    .border(
                        width = if (isFocused) 1.5.dp else 0.dp,
                        color = if (isFocused) accentColor else Color.Transparent,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .onFocusChanged { isFocused = it.isFocused }
                    .semantics { selected = isSelected }
                    .clickable(role = Role.Tab) { onTabSelected(screen) }
                    .padding(
                        horizontal = if (expanded) 14.dp else 0.dp,
                        vertical = if (expanded) 12.dp else 10.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center
            ) {
                Icon(
                    imageVector = screen.icon,
                    contentDescription = screen.title,
                    tint = tint,
                    modifier = Modifier.size(24.dp)
                )
                if (expanded) {
                    Text(
                        text = screen.title,
                        fontSize = 14.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = tint,
                        modifier = Modifier.padding(start = 14.dp)
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    ) {
                        Text(
                            text = screen.title,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}
