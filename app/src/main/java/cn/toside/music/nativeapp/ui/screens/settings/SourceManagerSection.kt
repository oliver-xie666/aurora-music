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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.repository.InstalledSource
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

@Composable
fun SourceManagerSection(
    subscriptionUrl: String,
    onUrlChange: (String) -> Unit,
    onImportOnline: () -> Unit,
    onImportLocal: () -> Unit,
    installedSources: List<InstalledSource>,
    activeSourceId: String?,
    onActivateSource: (String) -> Unit,
    onRemoveSource: (String) -> Unit,
    isImporting: Boolean,
    importError: String?,
    onCopySourceLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("自定义音源管理", color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(AuroraTheme.colors.cardBackground)
                .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(14.dp)).padding(14.dp)
        ) {
            Text("在线订阅链接", color = AuroraTheme.colors.textSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(8.dp))
                    .background(AuroraTheme.colors.bgBase).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(AppIcons.Link, null, tint = AuroraTheme.colors.textSecondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (subscriptionUrl.isEmpty()) Text("粘贴音源脚本 URL", color = AuroraTheme.colors.textTertiary, fontSize = 11.sp)
                    BasicTextField(
                        value = subscriptionUrl, onValueChange = onUrlChange, singleLine = true,
                        textStyle = TextStyle(color = AuroraTheme.colors.textPrimary, fontSize = 12.sp),
                        cursorBrush = SolidColor(AuroraTheme.colors.accentPrimary), modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onImportOnline, enabled = subscriptionUrl.isNotBlank() && !isImporting,
                    colors = ButtonDefaults.buttonColors(containerColor = AuroraTheme.colors.accentPrimary, contentColor = Color.Black),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isImporting) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Text("在线导入", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                OutlinedButton(onClick = onImportLocal, enabled = !isImporting, modifier = Modifier.weight(1f)) {
                    Icon(AppIcons.FileOpen, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("本地 JS", fontSize = 12.sp)
                }
            }
        }

        if (importError != null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFFF5252).copy(alpha = .1f)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("音源导入失败", color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(importError, color = AuroraTheme.colors.textPrimary, fontSize = 11.sp)
                OutlinedButton(onClick = onCopySourceLogs) { Text("复制调试日志") }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("已添加音源", color = AuroraTheme.colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("${installedSources.size} 个", color = AuroraTheme.colors.textSecondary, fontSize = 11.sp)
        }
        if (installedSources.isEmpty()) {
            Text("列表为空。导入的本地或在线音源会保存在这里，可随时切换或删除。", color = AuroraTheme.colors.textTertiary, fontSize = 11.sp)
        } else {
            installedSources.forEach { source ->
                val active = source.id == activeSourceId
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (active) AuroraTheme.colors.accentPrimary.copy(alpha = .10f) else AuroraTheme.colors.cardBackground)
                        .border(if (active) 1.dp else .5.dp, if (active) AuroraTheme.colors.accentPrimary.copy(alpha = .45f) else AuroraTheme.colors.borderGlass, RoundedCornerShape(12.dp))
                        .clickable(enabled = !active) { onActivateSource(source.id) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(source.packageInfo.name, color = AuroraTheme.colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${source.packageInfo.origin.label} · v${source.packageInfo.version} · ${source.packageInfo.sources.joinToString().uppercase()}", color = AuroraTheme.colors.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (active) Text("当前使用", color = AuroraTheme.colors.accentPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    if (!active) Text("启用", color = AuroraTheme.colors.accentPrimary, fontSize = 12.sp, modifier = Modifier.clickable { onActivateSource(source.id) }.padding(8.dp))
                    Text("删除", color = Color(0xFFFF8A80), fontSize = 12.sp, modifier = Modifier.clickable { onRemoveSource(source.id) }.padding(8.dp))
                }
            }
        }
    }
}
