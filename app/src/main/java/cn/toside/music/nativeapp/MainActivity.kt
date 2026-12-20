package cn.toside.music.nativeapp

import android.Manifest.permission.POST_NOTIFICATIONS
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import cn.toside.music.nativeapp.data.repository.ThemeMode
import cn.toside.music.nativeapp.ui.mvi.PlaybackIntent
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.navigation.AppNavigation
import cn.toside.music.nativeapp.ui.theme.AuroraColors
import cn.toside.music.nativeapp.ui.theme.AuroraMusicTheme
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Single-Activity entry point for 极光音乐 (Aurora Music).
 * Lets Android and the user select the display refresh rate, with reactive theme observation.
 */
class MainActivity : ComponentActivity() {

    // 由 Activity 的 ViewModelStore 持有：配置变更不丢播放队列与下载状态，
    // onResume 里也能直接通知它重查本地下载文件是否还在。
    private val playbackViewModel: PlaybackViewModel by viewModels()

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    /** 从下载通知进入时直接打开下载管理页。 */
    private val openDownloadsOnLaunch: Boolean
        get() = intent?.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) == true

    override fun onResume() {
        super.onResume()
        // 用户可能在文件管理器里移走 / 删除了已下载文件；回前台时重查标记与可重新下载状态。
        playbackViewModel.onIntent(PlaybackIntent.RefreshLocalDownloads)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        // Leave refresh-rate selection to Android and the user's display settings.
        // Apps cannot guarantee a particular refresh rate across devices or power modes.

        // Safe decor and window insets configuration
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
        } catch (e: Throwable) {
            Log.w("MainActivity", "Window setup warning: ${e.message}")
        }

        setContent {
            var composeCrashError by remember { mutableStateOf<String?>(null) }
            val settings by playbackViewModel.settingsRepository.settings.collectAsState()

            val accentColor = remember(settings.accentColorHex) { Color(settings.accentColorHex) }
            val systemInDark = isSystemInDarkTheme()
            val isPureBlack = settings.themeMode == ThemeMode.OLED_BLACK
            val isLight = settings.themeMode == ThemeMode.LIGHT ||
                    (settings.themeMode == ThemeMode.AUTO_SYSTEM && !systemInDark)

            AuroraMusicTheme(
                accentColor = accentColor,
                isPureBlack = isPureBlack,
                isLight = isLight
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = AuroraTheme.colors.bgBase
                ) {
                    if (composeCrashError != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF0F1420))
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "⚠️ 极光音乐界面异常",
                                    color = Color(0xFFFF5252),
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = composeCrashError ?: "",
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .verticalScroll(rememberScrollState())
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = {
                                        composeCrashError = null
                                        recreate()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = AuroraTheme.colors.accentPrimary)
                                ) {
                                    Text("重新启动应用", color = Color.Black, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        AppNavigation(
                            playbackViewModel = playbackViewModel,
                            openDownloadsOnLaunch = openDownloadsOnLaunch
                        )
                    }
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (checkSelfPermission(POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        requestNotificationPermission.launch(POST_NOTIFICATIONS)
    }

    companion object {
        /** 下载通知点击后打开下载管理页。 */
        const val EXTRA_OPEN_DOWNLOADS = "extra_open_downloads"
    }
}
