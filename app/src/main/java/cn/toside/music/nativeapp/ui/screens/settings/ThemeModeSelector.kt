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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.repository.ThemeMode
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

@Composable
fun ThemeModeSelector(
    selectedMode: ThemeMode,
    onModeSelected: (ThemeMode) -> Unit,
    selectedAccentHex: Long,
    onAccentSelected: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val modes = ThemeMode.entries
    val accents = listOf(
        0xFF00E676 to "极光绿",
        0xFF2979FF to "电光蓝",
        0xFFFFAB00 to "琥珀金",
        0xFFD500F9 to "霓虹紫",
        0xFFFF4081 to "珊瑚粉"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Text("主题", color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(AuroraTheme.colors.cardBackground)
                .border(1.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(18.dp))
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            modes.chunked(2).forEach { rowModes ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    rowModes.forEach { mode ->
                        val selected = mode == selectedMode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(if (selected) AuroraTheme.colors.accentPrimary else Color.Transparent)
                                .semantics { this.selected = selected }
                                .clickable(role = Role.RadioButton) { onModeSelected(mode) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) Color.Black else AuroraTheme.colors.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                    if (rowModes.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text("强调色", color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            accents.forEach { (hex, label) ->
                val selected = hex == selectedAccentHex
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) AuroraTheme.colors.cardBackground else Color.Transparent)
                        .border(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) Color(hex) else AuroraTheme.colors.borderGlass,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .semantics {
                            contentDescription = "$label${if (selected) "，已选中" else ""}"
                            this.selected = selected
                        }
                        .clickable(role = Role.RadioButton) { onAccentSelected(hex) }
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(hex))
                            .border(if (selected) 2.dp else 0.dp, AuroraTheme.colors.textPrimary.copy(alpha = 0.8f), CircleShape)
                    )
                    Text(
                        text = label,
                        color = if (selected) AuroraTheme.colors.textPrimary else AuroraTheme.colors.textSecondary,
                        fontSize = 9.sp,
                        maxLines = 1,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}
