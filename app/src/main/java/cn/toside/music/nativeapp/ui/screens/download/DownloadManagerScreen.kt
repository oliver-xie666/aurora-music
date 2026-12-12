package cn.toside.music.nativeapp.ui.screens.download

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import cn.toside.music.nativeapp.AuroraApplication
import cn.toside.music.nativeapp.data.image.CoverLoader
import cn.toside.music.nativeapp.domain.download.DownloadBatchPolicy
import cn.toside.music.nativeapp.domain.download.DownloadQualityPolicy
import cn.toside.music.nativeapp.domain.model.AudioQuality
import cn.toside.music.nativeapp.domain.model.DownloadFilter
import cn.toside.music.nativeapp.domain.model.DownloadStatus
import cn.toside.music.nativeapp.domain.model.DownloadTask
import cn.toside.music.nativeapp.domain.model.DownloadText
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.player.MiniPlayerIsland
import cn.toside.music.nativeapp.ui.theme.AppIcons
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * 下载管理页。
 *
 * 版式取成熟流媒体客户端的通行结构：概览 → 状态筛选 → 任务列表，
 * 视觉沿用极光的玻璃卡片与强调色体系。
 */
@Composable
fun DownloadManagerScreen(
    playbackViewModel: PlaybackViewModel,
    modifier: Modifier = Modifier
) {
    val state by playbackViewModel.uiState.collectAsState()
    val tasks = state.downloadTasks
    val filtered = remember(tasks, state.downloadFilter) { tasks.filter(state.downloadFilter::matches) }
    val hasActive = tasks.any { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.WAITING }
    val hasResumable = tasks.any { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
    // 删除会真的删文件，先弹确认再落到仓库。
    var pendingRemove by remember { mutableStateOf<DownloadTask?>(null) }
    // 没有文件浏览器可用时，退回展示路径让用户自己找。
    var pathFallback by remember { mutableStateOf<String?>(null) }
    var clearCompletedOpen by remember { mutableStateOf(false) }
    // 失败项改音质重试的目标；为 null 时不展示面板。
    var qualityRetry by remember { mutableStateOf<DownloadTask?>(null) }
    // 批量操作：进入后每行前面出现勾选圈，底部动作条承接「下载 / 删除 / 取消」。
    var batchMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    // 批量删除会连文件一起删，和单条删除一样要先确认。
    var batchRemoveOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val selectedTasks = remember(tasks, selectedIds) { tasks.filter { it.id in selectedIds } }
    val allFilteredSelected = filtered.isNotEmpty() && filtered.all { it.id in selectedIds }
    // 退出批量时顺手清空选择，避免下次进来还带着上一轮勾选。
    fun exitBatch() {
        batchMode = false
        selectedIds = emptySet()
    }

    BackHandler {
        if (batchMode) exitBatch()
        else playbackViewModel.onIntent(PlaybackIntent.SetDownloadManagerOpen(false))
    }

    Box(modifier.fillMaxSize().background(AuroraTheme.colors.bgBase)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            DownloadTopBar(
                hasActive = hasActive,
                hasResumable = hasResumable,
                hasTasks = tasks.isNotEmpty(),
                batchMode = batchMode,
                selectedCount = selectedTasks.size,
                allSelected = allFilteredSelected,
                onBack = {
                    if (batchMode) exitBatch()
                    else playbackViewModel.onIntent(PlaybackIntent.SetDownloadManagerOpen(false))
                },
                onToggleAll = {
                    playbackViewModel.onIntent(
                        if (hasActive) PlaybackIntent.PauseAllDownloads else PlaybackIntent.ResumeAllDownloads
                    )
                },
                onBatchToggle = { if (batchMode) exitBatch() else batchMode = true },
                onToggleSelectAll = {
                    selectedIds = if (allFilteredSelected) {
                        emptySet()
                    } else {
                        filtered.map { it.id }.toSet()
                    }
                }
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize().weight(1f),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                item(key = "summary") { DownloadSummary(tasks, state.downloadFolder) }
                item(key = "filters") {
                    FilterRow(
                        selected = state.downloadFilter,
                        tasks = tasks,
                        onSelect = { playbackViewModel.onIntent(PlaybackIntent.SetDownloadFilter(it)) },
                        // 只在「已完成」视图里给批量清理入口，避免在别的筛选下误删。
                        onClearCompleted = if (state.downloadFilter == DownloadFilter.COMPLETED) {
                            { clearCompletedOpen = true }
                        } else {
                            null
                        }
                    )
                }
                if (filtered.isEmpty()) {
                    // 恢复未完成时列表本来就是空的，不能据此判断「没有下载」。
                    item(key = "empty") {
                        if (state.downloadRestoring) {
                            DownloadRestoringState()
                        } else {
                            DownloadEmptyState(state.downloadFilter)
                        }
                    }
                } else {
                    items(items = filtered, key = { it.id }, contentType = { "download_row" }) { task ->
                        DownloadRow(
                            task = task,
                            selectionMode = batchMode,
                            selected = task.id in selectedIds,
                            onToggleSelected = { id ->
                                selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
                            },
                            onIntent = playbackViewModel::onIntent,
                            onRemoveRequest = { pendingRemove = it },
                            onQualityRetry = { qualityRetry = it },
                            onShowLocation = { target -> openDownloadLocation(target) { pathFallback = it } }
                        )
                        HorizontalDivider(
                            color = AuroraTheme.colors.dividerGlass,
                            thickness = 0.6.dp,
                            modifier = Modifier.padding(start = 78.dp, end = 16.dp)
                        )
                    }
                }
            }
        }

        if (clearCompletedOpen) {
            val count = tasks.count { it.status == DownloadStatus.COMPLETED }
            ClearCompletedDialog(
                count = count,
                onDismiss = { clearCompletedOpen = false },
                onConfirm = {
                    playbackViewModel.onIntent(PlaybackIntent.ClearCompletedDownloads)
                    clearCompletedOpen = false
                }
            )
        }

        if (batchRemoveOpen) {
            BatchRemoveDialog(
                count = selectedTasks.size,
                completedCount = selectedTasks.count { it.status == DownloadStatus.COMPLETED },
                onDismiss = { batchRemoveOpen = false },
                onConfirm = {
                    selectedTasks.forEach {
                        playbackViewModel.onIntent(PlaybackIntent.RemoveDownload(it.id))
                    }
                    batchRemoveOpen = false
                    exitBatch()
                }
            )
        }

        pathFallback?.let { path ->
            PathFallbackDialog(
                path = path,
                onCopy = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("下载路径", path))
                    Toast.makeText(context, "路径已复制", Toast.LENGTH_SHORT).show()
                    pathFallback = null
                },
                onDismiss = { pathFallback = null }
            )
        }

        pendingRemove?.let { target ->
            RemoveConfirmDialog(
                task = target,
                onDismiss = { pendingRemove = null },
                onConfirm = {
                    playbackViewModel.onIntent(PlaybackIntent.RemoveDownload(target.id))
                    pendingRemove = null
                }
            )
        }

        qualityRetry?.let { target ->
            QualityRetryDialog(
                task = target,
                onDismiss = { qualityRetry = null },
                onConfirm = { quality ->
                    playbackViewModel.onIntent(PlaybackIntent.RetryDownloadWithQuality(target.id, quality))
                    qualityRetry = null
                }
            )
        }

        // 批量模式下底栏让位给动作条：同一处放两块可点区域容易误触。
        if (batchMode) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                BatchActionBar(
                    selectedCount = selectedTasks.size,
                    startableCount = DownloadBatchPolicy.startable(selectedTasks).size,
                    onDownload = {
                        DownloadBatchPolicy.startable(selectedTasks).forEach {
                            playbackViewModel.onIntent(PlaybackIntent.RetryDownload(it.id))
                        }
                        exitBatch()
                    },
                    onDelete = { batchRemoveOpen = true },
                    onCancel = { exitBatch() }
                )
            }
        } else if (state.currentSong != null) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                MiniPlayerIsland(uiState = state, onIntent = playbackViewModel::onIntent)
            }
        }
    }
}

/** 删除前的确认：已完成的任务会连文件一起删掉，必须说清楚后果。 */
@Composable
private fun RemoveConfirmDialog(
    task: DownloadTask,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val removesFile = task.status == DownloadStatus.COMPLETED
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuroraTheme.colors.cardBackground,
        title = {
            Text(
                "删除下载",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                if (removesFile) {
                    "会同时删除设备上的「${task.fileName.ifBlank { task.song.name }}」，删除后无法恢复。"
                } else {
                    "该任务尚未完成，移除后已下载的部分会一并丢弃。"
                },
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = Color(0xFFFF8A80), fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = AuroraTheme.colors.textSecondary, fontSize = 13.sp)
            }
        }
    )
}


/**
 * 改音质重试。
 *
 * 失败往往源于某一档音质的直链不可用，原样重试多半还是失败，
 * 所以这里直接让用户换一档再开始，而不是只给一个「重试」按钮。
 */
@Composable
private fun QualityRetryDialog(
    task: DownloadTask,
    onDismiss: () -> Unit,
    onConfirm: (AudioQuality) -> Unit
) {
    val qualities = remember(task.id) { DownloadQualityPolicy.forSong(task.song) }
    var selected by remember(task.id, qualities) {
        mutableStateOf(DownloadQualityPolicy.defaultOf(qualities, task.quality))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuroraTheme.colors.cardBackground,
        title = {
            Text(
                "更换音质重试",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column {
                Text(
                    "${task.song.name} · ${task.song.singer}",
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "换一档通常能绕开当前音质不可用的直链，已下载的部分会作废。",
                    color = AuroraTheme.colors.textTertiary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
                )
                QualityPickerRow(
                    qualities = qualities,
                    selected = selected,
                    onSelect = { selected = it }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) {
                Text("重新下载", color = AuroraTheme.colors.accentPrimary, fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = AuroraTheme.colors.textSecondary, fontSize = 13.sp)
            }
        }
    )
}

/**
 * 打开文件所在目录。
 *
 * 目录型 Intent 只有真正的文件浏览器才认；像 MIUI 这类没有对应处理者的系统，
 * 会把它丢给音乐/网盘应用，弹出完全无关的选择框。所以先确认解析结果里
 * 有文件浏览器再跳，否则直接拉起文件管理器并把路径放进剪贴板。
 */
private fun openDownloadLocation(task: DownloadTask, onFallback: (String) -> Unit) {
    val context = runCatching { AuroraApplication.instance }.getOrNull()
    if (context == null) {
        onFallback(task.tempPath)
        return
    }
    val folder = relativeFolderOf(task)
    val location = task.tempPath.ifBlank { folder }
    if (folder.isNotBlank()) {
        val docUri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:" + folder.trim('/')
        )
        val folderIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val target = context.packageManager.queryIntentActivities(folderIntent, 0)
            .firstOrNull { isFileBrowser(it.activityInfo.packageName) }
        if (target != null) {
            folderIntent.setPackage(target.activityInfo.packageName)
            if (runCatching { context.startActivity(folderIntent) }.isSuccess) return
        }
    }

    // 没有目录处理者时，至少把文件管理器打开，并让路径可直接粘贴。
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText("下载路径", location))
    val launched = FILE_MANAGER_PACKAGES.any { pkg ->
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        intent != null && runCatching { context.startActivity(intent) }.isSuccess
    }
    if (launched) {
        Toast.makeText(context, "路径已复制，可在文件管理中粘贴", Toast.LENGTH_LONG).show()
        return
    }
    onFallback(location)
}

/** 解析结果里只有文件浏览器才算数，媒体播放器不算。 */
private fun isFileBrowser(packageName: String): Boolean {
    val name = packageName.lowercase()
    return FILE_BROWSER_MARKERS.any { name.contains(it) }
}

private val FILE_BROWSER_MARKERS = listOf("documentsui", "fileexplorer", "filemanager", "files")

/** 常见系统的文件管理器包名，命中哪个就用哪个。 */
private val FILE_MANAGER_PACKAGES = listOf(
    "com.android.fileexplorer",
    "com.mi.android.globalFileexplorer",
    "com.google.android.documentsui",
    "com.android.documentsui",
    "com.android.rkexplorer"
)

/** 从落盘位置反推目录：MediaStore 记录是相对路径，低版本是绝对路径。 */
private fun relativeFolderOf(task: DownloadTask): String {
    val location = task.tempPath
    return when {
        location.isBlank() -> ""
        location.startsWith("/storage/emulated/0/") ->
            location.removePrefix("/storage/emulated/0/").substringBeforeLast('/', "")
        location.startsWith("/") -> ""
        else -> location.substringBeforeLast('/', "")
    }
}

@Composable
private fun PathFallbackDialog(path: String, onCopy: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuroraTheme.colors.cardBackground,
        title = {
            Text("文件位置", color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        },
        text = {
            Text(
                if (path.isBlank()) "无法定位文件，也没有可用的文件浏览器。" else path,
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp
            )
        },
        confirmButton = { TextButton(onClick = onCopy) { Text("复制路径", fontSize = 13.sp) } },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = AuroraTheme.colors.textSecondary, fontSize = 13.sp)
            }
        }
    )
}

@Composable
private fun DownloadTopBar(
    hasActive: Boolean,
    hasResumable: Boolean,
    hasTasks: Boolean,
    batchMode: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    onBack: () -> Unit,
    onToggleAll: () -> Unit,
    onBatchToggle: () -> Unit,
    onToggleSelectAll: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                if (batchMode) AppIcons.Close else AppIcons.ArrowBack,
                contentDescription = if (batchMode) "退出批量操作" else "返回",
                tint = AuroraTheme.colors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Text(
            if (batchMode) "已选择 $selectedCount 项" else "下载管理",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        if (batchMode) {
            // 全选/全不选只作用于当前筛选下的可见项，避免「全选」把隐藏任务也勾上。
            Text(
                if (allSelected) "全不选" else "全选",
                color = AuroraTheme.colors.accentPrimary,
                fontSize = 12.sp,
                modifier = Modifier
                    .clickable(onClick = onToggleSelectAll)
                    .semantics { contentDescription = if (allSelected) "全不选" else "全选" }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        } else {
            // 没有可操作的任务时不显示批量按钮，避免点了没反应。
            if (hasActive || hasResumable) {
                Text(
                    if (hasActive) "全部暂停" else "全部继续",
                    color = AuroraTheme.colors.accentPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable(onClick = onToggleAll).padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
            if (hasTasks) {
                Text(
                    "批量",
                    color = AuroraTheme.colors.accentPrimary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clickable(onClick = onBatchToggle)
                        .semantics { contentDescription = "批量操作" }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun DownloadSummary(tasks: List<DownloadTask>, folder: String) {
    val completed = tasks.filter { it.status == DownloadStatus.COMPLETED }
    val totalBytes = completed.sumOf { it.totalBytes }
    val running = tasks.count { it.status == DownloadStatus.RUNNING }
    val waiting = tasks.count { it.status == DownloadStatus.WAITING }
    val paused = tasks.count { it.status == DownloadStatus.PAUSED }
    val failed = tasks.count { it.status == DownloadStatus.FAILED }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "${completed.size} 首已下载",
            color = AuroraTheme.colors.textPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            "共占用 ${DownloadText.formatBytes(totalBytes)}",
            color = AuroraTheme.colors.textSecondary,
            fontSize = 12.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 4.dp)) {
            SummaryStat("下载中", running, AuroraTheme.colors.accentPrimary)
            SummaryStat("等待", waiting, AuroraTheme.colors.textSecondary)
            // 暂停的任务不算「下载中」，没有这一项时概览会漏掉它们。
            if (paused > 0) SummaryStat("暂停", paused, AuroraTheme.colors.textSecondary)
            SummaryStat("失败", failed, Color(0xFFFF8A80), highlight = failed > 0)
        }
        Text(
            "文件保存于系统音乐库 $folder",
            color = AuroraTheme.colors.textTertiary,
            fontSize = 10.sp,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@Composable
private fun SummaryStat(label: String, count: Int, color: Color, highlight: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label ", color = AuroraTheme.colors.textTertiary, fontSize = 11.sp)
        Text(
            "$count",
            color = if (highlight) color else AuroraTheme.colors.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
private fun FilterRow(
    selected: DownloadFilter,
    tasks: List<DownloadTask>,
    onSelect: (DownloadFilter) -> Unit,
    onClearCompleted: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DownloadFilter.values().forEach { filter ->
            val active = filter == selected
            val count = tasks.count(filter::matches)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (active) AuroraTheme.colors.accentPrimary.copy(alpha = 0.16f)
                        else AuroraTheme.colors.cardBackground
                    )
                    .border(
                        0.8.dp,
                        if (active) AuroraTheme.colors.accentPrimary.copy(alpha = 0.6f) else AuroraTheme.colors.borderGlass,
                        RoundedCornerShape(16.dp)
                    )
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    filter.label,
                    color = if (active) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                )
                if (count > 0) {
                    Text(
                        " $count",
                        color = if (active) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.textTertiary,
                        fontSize = 10.sp
                    )
                }
            }
        }
        if (onClearCompleted != null) {
            Spacer(Modifier.weight(1f))
            Text(
                "清空",
                color = Color(0xFFFF8A80),
                fontSize = 11.sp,
                modifier = Modifier.clickable(onClick = onClearCompleted).padding(4.dp)
            )
        }
    }
}

/** 批量删除已完成项：会把文件一起删掉，必须写明后果。 */
@Composable
private fun ClearCompletedDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuroraTheme.colors.cardBackground,
        title = {
            Text(
                "清空已完成",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                "将删除 $count 个已下载文件并移出列表，删除后无法恢复。",
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("清空", color = Color(0xFFFF8A80), fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = AuroraTheme.colors.textSecondary, fontSize = 13.sp)
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadRow(
    task: DownloadTask,
    selectionMode: Boolean,
    selected: Boolean,
    onToggleSelected: (String) -> Unit,
    onIntent: (PlaybackIntent) -> Unit,
    onRemoveRequest: (DownloadTask) -> Unit,
    onQualityRetry: (DownloadTask) -> Unit,
    onShowLocation: (DownloadTask) -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val failed = task.status == DownloadStatus.FAILED
    val playable = task.status == DownloadStatus.COMPLETED

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth()
                // 批量模式下整行就是勾选开关；单击播放在这里必须让位，否则一碰就切歌。
                .combinedClickable(
                    onClick = {
                        if (selectionMode) onToggleSelected(task.id)
                        else if (playable) onIntent(PlaybackIntent.PlayLocalDownload(task.id))
                    },
                    onLongClick = { if (!selectionMode) menuOpen = true }
                )
                .padding(start = if (selectionMode) 12.dp else 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                SelectionMark(selected = selected)
                Spacer(Modifier.width(8.dp))
            }
            DownloadCover(task)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    task.song.name,
                    color = AuroraTheme.colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    task.song.singer,
                    color = AuroraTheme.colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Text(
                    DownloadText.subtitle(task),
                    color = if (failed) Color(0xFFFF8A80) else AuroraTheme.colors.textTertiary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp)
                )
                if (task.status == DownloadStatus.RUNNING) {
                    LinearProgressIndicator(
                        progress = { task.progressRatio },
                        modifier = Modifier.fillMaxWidth().padding(top = 7.dp, end = 12.dp)
                            .height(2.dp).clip(RoundedCornerShape(1.dp)),
                        color = AuroraTheme.colors.accentPrimary,
                        trackColor = AuroraTheme.colors.borderGlass
                    )
                }
            }
            if (!selectionMode) {
                StatusAction(task, onIntent)
                Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        AppIcons.MoreVert,
                        contentDescription = "更多操作",
                        tint = AuroraTheme.colors.textTertiary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    when (task.status) {
                        DownloadStatus.RUNNING, DownloadStatus.WAITING -> {
                            MenuItem("暂停") {
                                menuOpen = false
                                onIntent(PlaybackIntent.PauseDownload(task.id))
                            }
                        }
                        DownloadStatus.PAUSED -> {
                            MenuItem("继续下载") {
                                menuOpen = false
                                onIntent(PlaybackIntent.ResumeDownload(task.id))
                            }
                        }
                        DownloadStatus.FAILED -> {
                            MenuItem("重试") {
                                menuOpen = false
                                onIntent(PlaybackIntent.RetryDownload(task.id))
                            }
                            // 同一档音质反复失败时，换档才是有效出路。
                            MenuItem("更换音质重试") {
                                menuOpen = false
                                onQualityRetry(task)
                            }
                        }
                        DownloadStatus.COMPLETED -> Unit
                    }
                    MenuItem("查看文件位置") {
                        menuOpen = false
                        onShowLocation(task)
                    }
                    MenuItem("删除", danger = true) {
                        menuOpen = false
                        onRemoveRequest(task)
                    }
                }
                }
            }
        }
    }
}

/** 批量模式下的勾选圈：视觉 22dp，整行都是点击区，无需再单独放大命中区。 */
@Composable
private fun SelectionMark(selected: Boolean) {
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(
                if (selected) AuroraTheme.colors.accentPrimary
                else AuroraTheme.colors.cardBackground
            )
            .border(
                1.dp,
                if (selected) AuroraTheme.colors.accentPrimary else AuroraTheme.colors.borderGlass,
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(
                AppIcons.Check,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * 批量动作条。
 *
 * 「下载」只对暂停/失败项生效，所以可用数量单独提示；没有可下载项时直接置灰，
 * 而不是点了没反应。
 */
@Composable
private fun BatchActionBar(
    selectedCount: Int,
    startableCount: Int,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(AuroraTheme.colors.cardBackground)
            .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(18.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        BatchAction(
            modifier = Modifier.weight(1f),
            label = if (startableCount > 0) "下载 $startableCount" else "下载",
            enabled = startableCount > 0,
            color = AuroraTheme.colors.accentPrimary,
            description = "下载所选项",
            onClick = onDownload
        )
        BatchAction(
            modifier = Modifier.weight(1f),
            label = if (selectedCount > 0) "删除 $selectedCount" else "删除",
            enabled = selectedCount > 0,
            color = Color(0xFFFF8A80),
            description = "删除所选项",
            onClick = onDelete
        )
        BatchAction(
            modifier = Modifier.weight(1f),
            label = "取消",
            enabled = true,
            color = AuroraTheme.colors.textSecondary,
            description = "退出批量操作",
            onClick = onCancel
        )
    }
}

@Composable
private fun BatchAction(
    modifier: Modifier,
    label: String,
    enabled: Boolean,
    color: Color,
    description: String,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (enabled) color else AuroraTheme.colors.textTertiary.copy(alpha = 0.5f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** 批量删除确认：说清楚会连文件一起删掉的数量。 */
@Composable
private fun BatchRemoveDialog(
    count: Int,
    completedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AuroraTheme.colors.cardBackground,
        title = {
            Text(
                "删除 $count 项下载",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                if (completedCount > 0) {
                    "其中 $completedCount 项已完成，会一并删除设备上的音频文件，删除后无法恢复。"
                } else {
                    "这些任务尚未完成，移除后已下载的部分会一并丢弃。"
                },
                color = AuroraTheme.colors.textSecondary,
                fontSize = 12.sp
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = Color(0xFFFF8A80), fontSize = 13.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = AuroraTheme.colors.textSecondary, fontSize = 13.sp)
            }
        }
    )
}

@Composable
private fun MenuItem(label: String, danger: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                label,
                color = if (danger) Color(0xFFFF8A80) else AuroraTheme.colors.textPrimary,
                fontSize = 13.sp
            )
        },
        onClick = onClick
    )
}

/** 行内快捷操作：随状态切换为暂停 / 继续 / 重试。 */
@Composable
private fun StatusAction(task: DownloadTask, onIntent: (PlaybackIntent) -> Unit) {
    when (task.status) {
        DownloadStatus.RUNNING -> ActionIcon(AppIcons.Pause, "暂停") { onIntent(PlaybackIntent.PauseDownload(task.id)) }
        DownloadStatus.WAITING, DownloadStatus.PAUSED ->
            ActionIcon(AppIcons.PlayArrow, "继续") { onIntent(PlaybackIntent.ResumeDownload(task.id)) }
        DownloadStatus.FAILED -> ActionIcon(AppIcons.Refresh, "重试") { onIntent(PlaybackIntent.RetryDownload(task.id)) }
        DownloadStatus.COMPLETED -> Icon(
            AppIcons.Check,
            contentDescription = "已完成",
            tint = AuroraTheme.colors.accentPrimary,
            modifier = Modifier.size(18.dp).padding(end = 2.dp)
        )
    }
}

@Composable
private fun ActionIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(icon, contentDescription = label, tint = AuroraTheme.colors.textSecondary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun DownloadCover(task: DownloadTask) {
    val context = LocalContext.current
    // 状态变化会换掉取图来源（完成后优先读文件内嵌封面），键里必须带上。
    val bitmaps by produceState<Bitmap?>(initialValue = null, task.song.picUrl, task.contentUri, task.status) {
        value = CoverLoader.load(context, task, 200)
    }
    val bitmap = bitmaps
    Box(
        modifier = Modifier.size(50.dp).clip(RoundedCornerShape(8.dp))
            .background(AuroraTheme.colors.bgSurface)
            .border(0.5.dp, AuroraTheme.colors.borderGlass, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(bitmap!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (task.status == DownloadStatus.COMPLETED) {
                Box(
                    Modifier.fillMaxSize().background(Color(0x66000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        AppIcons.Check,
                        contentDescription = null,
                        tint = AuroraTheme.colors.accentPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        } else {
            Icon(
                AppIcons.MusicNote,
                contentDescription = null,
                tint = AuroraTheme.colors.textTertiary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/**
 * 下载记录还在从磁盘恢复。
 *
 * 队列可能有两千余条、持久化过 1 MB，解析放在后台线程；这段时间里列表是空的，
 * 但那是「还没读出来」而不是「没有下载」，两者不能共用同一个空态。
 */
@Composable
private fun DownloadRestoringState() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(24.dp),
            color = AuroraTheme.colors.accentPrimary,
            strokeWidth = 2.dp
        )
        Text(
            "正在读取下载记录",
            color = AuroraTheme.colors.textSecondary,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun DownloadEmptyState(filter: DownloadFilter) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            AppIcons.Download,
            contentDescription = null,
            tint = AuroraTheme.colors.textTertiary,
            modifier = Modifier.size(34.dp)
        )
        Text(
            when (filter) {
                DownloadFilter.ALL -> "还没有下载的歌曲"
                DownloadFilter.ACTIVE -> "没有进行中的下载"
                DownloadFilter.COMPLETED -> "还没有完成的下载"
                DownloadFilter.FAILED -> "没有失败的下载"
            },
            color = AuroraTheme.colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            if (filter == DownloadFilter.ALL) "长按任意歌曲，选择音质即可加入下载队列" else "切换上方的筛选条件查看其它任务",
            color = AuroraTheme.colors.textTertiary,
            fontSize = 11.sp
        )
    }
}
