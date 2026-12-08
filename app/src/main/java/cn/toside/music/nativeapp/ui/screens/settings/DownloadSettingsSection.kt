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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.domain.download.DownloadFolder
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * 设置页的「下载设置」分组。
 *
 * 并发数与目录都会影响正在运行的任务，因此改完立刻生效，
 * 而不是等下次启动；目录只影响新任务，旧文件留在原处。
 */
@Composable
fun DownloadSettingsSection(
    concurrency: Int,
    folder: String,
    onConcurrencyChange: (Int) -> Unit,
    onFolderChange: (String) -> Unit
) {
    var folderDialogOpen by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("下载设置", color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)

        Column(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(AuroraTheme.colors.cardBackground)
                .border(0.8.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SettingRow(
                title = "同时下载数量",
                subtitle = "上限 $concurrency 首，调高会让队列跑得更快"
            ) {
                Stepper(
                    value = concurrency,
                    min = 1,
                    max = 5,
                    onChange = onConcurrencyChange
                )
            }

            SettingRow(
                title = "下载目录",
                subtitle = "新下载保存到该目录，已下载的文件不受影响"
            ) {
                Text(
                    folder,
                    color = AuroraTheme.colors.accentPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AuroraTheme.colors.accentPrimary.copy(alpha = 0.12f))
                        .clickable { folderDialogOpen = true }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }

    if (folderDialogOpen) {
        FolderDialog(
            current = folder,
            onDismiss = { folderDialogOpen = false },
            onConfirm = {
                onFolderChange(it)
                folderDialogOpen = false
            }
        )
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String, trailing: @Composable () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = AuroraTheme.colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                color = AuroraTheme.colors.textTertiary,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

/** 1~5 的步进器：到达边界后按钮变淡但仍可见，避免布局跳动。 */
@Composable
private fun Stepper(value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepperButton(
            icon = AppIcons.Remove,
            enabled = value > min,
            description = "减少并发数",
            onClick = { onChange(value - 1) }
        )
        Text(
            "$value",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(34.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        StepperButton(
            icon = AppIcons.Add,
            enabled = value < max,
            description = "增加并发数",
            onClick = { onChange(value + 1) }
        )
    }
}

@Composable
private fun StepperButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    description: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier.size(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(AuroraTheme.colors.bgSurface)
            .border(0.6.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(9.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (enabled) AuroraTheme.colors.textPrimary else AuroraTheme.colors.textTertiary.copy(alpha = 0.4f),
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun FolderDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var custom by remember { mutableStateOf(current) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuroraTheme.colors.cardBackground,
        title = {
            Text("下载目录", color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DownloadFolder.presets.forEach { preset ->
                    // 高亮跟随当前输入，点了预设就能立刻看到选中效果。
                    val active = preset == custom
                    Text(
                        preset,
                        color = if (active) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (active) AuroraTheme.colors.accentPrimary.copy(alpha = 0.12f)
                                else AuroraTheme.colors.bgSurface
                            )
                            .clickable {
                                error = null
                                custom = preset
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
                Text(
                    "自定义（相对外部存储）",
                    color = AuroraTheme.colors.textTertiary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Box(
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AuroraTheme.colors.bgSurface)
                        .border(0.6.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = custom,
                        onValueChange = {
                            custom = it
                            error = null
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = AuroraTheme.colors.textPrimary, fontSize = 12.sp),
                        cursorBrush = SolidColor(AuroraTheme.colors.accentPrimary)
                    )
                }
                error?.let {
                    Text(it, color = androidx.compose.ui.graphics.Color(0xFFFF8A80), fontSize = 10.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val normalized = DownloadFolder.normalize(custom)
                if (normalized == null) {
                    error = "请填写相对路径，不能以 / 开头，也不能包含 .."
                } else {
                    onConfirm(normalized)
                }
            }) { Text("确定", fontSize = 13.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = AuroraTheme.colors.textSecondary, fontSize = 13.sp)
            }
        }
    )
}
