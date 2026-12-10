package cn.toside.music.nativeapp.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.toside.music.nativeapp.data.repository.DebugLogStore
import cn.toside.music.nativeapp.data.repository.ThemeMode
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Screen 07: Comprehensive Settings & Source Management Screen.
 * Fully wired to SettingsRepository and SourceRepository with auto-navigation.
 */
@Composable
fun SettingsScreen(
    playbackViewModel: PlaybackViewModel,
    onNavigateToLeaderboard: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val settings by playbackViewModel.settingsRepository.settings.collectAsState()
    val uiState by playbackViewModel.uiState.collectAsState()
    var subscriptionUrl by remember(playbackViewModel.sourceRepository.subscriptionUrl.value) {
        mutableStateOf(playbackViewModel.sourceRepository.subscriptionUrl.value)
    }
    var sourceToRemove by remember { mutableStateOf<cn.toside.music.nativeapp.data.repository.InstalledSource?>(null) }
    // 缓存条数在进入设置页时读一次，清理后刷新，避免用户点完看不到任何变化。
    var cachedEntryCount by remember { mutableStateOf(0) }

    val context = LocalContext.current

    LaunchedEffect(Unit) {
        cachedEntryCount = playbackViewModel.sourceRepository.cacheSize()
    }

    // Local JS File Import Launcher
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val scriptContent = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                if (scriptContent.isNotBlank()) {
                    playbackViewModel.onIntent(PlaybackIntent.ImportLocalScript(scriptContent) {
                        onNavigateToLeaderboard()
                    })
                } else {
                    Toast.makeText(context, "脚本文件为空", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Log.e("SettingsScreen", "Failed to read local script file", e)
                Toast.makeText(context, "无法读取所选文件：${e.message ?: "请检查文件权限"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Column(modifier = Modifier.padding(vertical = 12.dp)) {
            Text(
                text = "系统设置",
                color = AuroraTheme.colors.textPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Theme & Color Selector (Dynamic real-time theme switching)
            item(contentType = "theme_selector") {
                ThemeModeSelector(
                    selectedMode = settings.themeMode,
                    onModeSelected = { playbackViewModel.settingsRepository.updateThemeMode(it) },
                    selectedAccentHex = settings.accentColorHex,
                    onAccentSelected = { playbackViewModel.settingsRepository.updateAccentColor(it) }
                )
            }

            // Sound Source Management (Zero built-in URL, user-driven configuration)
            item(contentType = "source_manager") {
                SourceManagerSection(
                    subscriptionUrl = subscriptionUrl,
                    onUrlChange = {
                        subscriptionUrl = it
                        playbackViewModel.sourceRepository.updateSubscriptionUrl(it)
                    },
                    onImportOnline = {
                        if (subscriptionUrl.isNotBlank()) {
                            playbackViewModel.onIntent(
                                PlaybackIntent.ImportSourceUrl(subscriptionUrl) {
                                    onNavigateToLeaderboard()
                                }
                            )
                        }
                    },
                    onImportLocal = {
                        filePickerLauncher.launch("*/*")
                    },
                    installedSources = uiState.installedSources,
                    activeSourceId = uiState.activeSourceId,
                    isImporting = uiState.isImportingSource,
                    importError = uiState.sourceImportError,
                    onCopySourceLogs = { copyDebugLog(context, "SOURCE") },
                    onActivateSource = { playbackViewModel.onIntent(PlaybackIntent.ActivateSource(it)) },
                    onRemoveSource = { id -> sourceToRemove = uiState.installedSources.firstOrNull { it.id == id } }
                )
            }

            // 口令码（下载能力开关）
            item(contentType = "download_code") {
                DownloadCodeSection(
                    unlocked = settings.downloadsUnlocked,
                    hasSource = uiState.installedSources.isNotEmpty() || uiState.activeSourceId != null,
                    onSubmit = { code -> playbackViewModel.onIntent(PlaybackIntent.UnlockDownloads(code)) }
                )
            }

            // 下载设置：并发数与落盘目录，仅在下载可用时展示
            if (settings.downloadsUnlocked) {
                item(contentType = "download_settings") {
                    DownloadSettingsSection(
                        concurrency = settings.downloadConcurrency,
                        folder = settings.downloadFolder,
                        onConcurrencyChange = {
                            playbackViewModel.onIntent(PlaybackIntent.SetDownloadConcurrency(it))
                        },
                        onFolderChange = {
                            playbackViewModel.onIntent(PlaybackIntent.SetDownloadFolder(it))
                        }
                    )
                }
            }

            // Audio & Playback Preferences
            item(contentType = "audio_preferences") {
                AudioPreferencesSection(
                    preferredQuality = settings.preferredQuality,
                    onQualitySelected = { playbackViewModel.settingsRepository.updatePreferredQuality(it) },
                    sleepTimerMinutes = settings.sleepTimerMinutes,
                    onSleepTimerSelected = { playbackViewModel.settingsRepository.setSleepTimer(it) },
                    cachedEntryCount = cachedEntryCount,
                    onClearCache = {
                        val cleared = playbackViewModel.sourceRepository.cacheSize()
                        playbackViewModel.sourceRepository.clearCache()
                        cachedEntryCount = playbackViewModel.sourceRepository.cacheSize()
                        Toast.makeText(
                            context,
                            if (cleared > 0) "已清理 $cleared 条播放链接缓存" else "暂无可清理的缓存",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                )
            }

            item(contentType = "debug_logs") {
                DebugLogSection(
                    onCopySourceLogs = { copyDebugLog(context, "SOURCE") },
                    onCopyPlayerLogs = { copyDebugLog(context, "PLAYER") }
                )
            }

            // About Footer
            item(contentType = "about_footer") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = "关于 极光音乐 (Aurora Music)",
                        color = AuroraTheme.colors.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "版本 v2.0.0 (Kotlin 2.0 + Jetpack Compose + C/C++ QuickJS)\n支持自定义脚本音源手动导入，无内置第三方音源，纯原生打造。",
                        color = AuroraTheme.colors.textTertiary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            // Bottom space for floating mini island
            item(contentType = "bottom_spacer") {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }

    sourceToRemove?.let { source ->
        AlertDialog(
            onDismissRequest = { sourceToRemove = null },
            title = { Text("删除音源？") },
            text = { Text("确定删除“${source.packageInfo.name}”？删除后需要重新导入才能使用。") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    playbackViewModel.onIntent(PlaybackIntent.RemoveSource(source.id))
                    sourceToRemove = null
                }) { Text("删除") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { sourceToRemove = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun DebugLogSection(onCopySourceLogs: () -> Unit, onCopyPlayerLogs: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("问题反馈", color = AuroraTheme.colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text("发生播放错误后，可复制播放日志。音源错误的详情和复制按钮显示在上方音源卡片中。日志会隐藏 URL 路径和参数。", color = AuroraTheme.colors.textSecondary, fontSize = 11.sp)
        androidx.compose.material3.OutlinedButton(onClick = onCopyPlayerLogs, modifier = Modifier.fillMaxWidth()) { Text("复制播放日志") }
    }
}

private fun copyDebugLog(context: Context, category: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Aurora $category Debug Log", DebugLogStore.snapshot(category)))
    Toast.makeText(context, "${if (category == "SOURCE") "音源" else "播放"}调试日志已复制", Toast.LENGTH_SHORT).show()
}
