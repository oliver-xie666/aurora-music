package cn.toside.music.nativeapp.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * 口令码入口。
 *
 * 仅在已导入音源的前提下接受口令；校验通过后由上层重建界面，
 * 使下载相关入口在重新载入后出现。
 */
@Composable
fun DownloadCodeSection(
    unlocked: Boolean,
    hasSource: Boolean,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var code by remember { mutableStateOf("") }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("口令码", color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            if (unlocked) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        AppIcons.Check,
                        contentDescription = null,
                        tint = AuroraTheme.colors.accentPrimary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("已启用", color = AuroraTheme.colors.accentPrimary, fontSize = 11.sp)
                }
            }
        }

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AuroraTheme.colors.cardBackground)
                .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(14.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (unlocked) {
                Text(
                    "下载能力已启用，可在「我的」页进入下载管理。",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 11.sp
                )
            } else {
                Text(
                    if (hasSource) "输入口令码以启用下载能力。" else "请先导入音源，再输入口令码。",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 11.sp
                )
                Row(
                    Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp))
                        .background(AuroraTheme.colors.bgBase).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        if (code.isEmpty()) {
                            Text("请输入口令码", color = AuroraTheme.colors.textTertiary, fontSize = 11.sp)
                        }
                        BasicTextField(
                            value = code,
                            onValueChange = { input -> code = input.filter(Char::isDigit).take(12) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            textStyle = TextStyle(color = AuroraTheme.colors.textPrimary, fontSize = 12.sp),
                            cursorBrush = SolidColor(AuroraTheme.colors.accentPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Button(
                    onClick = { onSubmit(code) },
                    enabled = hasSource && code.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AuroraTheme.colors.accentPrimary,
                        contentColor = Color.Black
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("确认", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}
