package cn.toside.music.nativeapp.ui.navigation

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.toside.music.nativeapp.domain.ui.NavigationStyle
import cn.toside.music.nativeapp.domain.ui.ResponsiveLayoutResolver
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.player.FullPlayerSheet
import cn.toside.music.nativeapp.ui.player.MiniPlayerIsland
import cn.toside.music.nativeapp.ui.player.PlayQueueBottomSheet
import cn.toside.music.nativeapp.ui.screens.download.DownloadManagerScreen
import cn.toside.music.nativeapp.ui.screens.download.SongActionSheet
import cn.toside.music.nativeapp.ui.screens.leaderboard.LeaderboardScreen
import cn.toside.music.nativeapp.ui.screens.local.LocalLibraryScreen
import cn.toside.music.nativeapp.ui.screens.my.MyLibraryScreen
import cn.toside.music.nativeapp.ui.screens.playlist.PlaylistDetailScreen
import cn.toside.music.nativeapp.ui.screens.search.UniversalSearchScreen
import cn.toside.music.nativeapp.ui.screens.settings.SettingsScreen
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Root Navigation Scaffold mounting all 4 primary tabs,
 * floating mini player island, full-screen player modal and queue drawer.
 * Aligned with Spotify / Apple Music full-screen gesture and back-stack handling.
 *
 * 响应式分流（详见 [ResponsiveLayoutResolver]）：
 * - COMPACT（< 600dp）：底部导航，与改造前行为一致，手机竖屏不受影响；
 * - MEDIUM / EXPANDED：窄侧边导航 + 按屏宽限宽的内容区；
 * - LARGE（>= 1440dp）或超宽屏：展开式侧边导航（图标 + 文字），适合电视。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(
    playbackViewModel: PlaybackViewModel,
    modifier: Modifier = Modifier,
    openDownloadsOnLaunch: Boolean = false
) {
    val uiState by playbackViewModel.uiState.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(playbackViewModel) {
        playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.RefreshLeaderboard)
        playbackViewModel.uiEffect.collect { effect ->
            when (effect) {
                is cn.toside.music.nativeapp.ui.mvi.PlaybackEffect.ShowToast ->
                    Toast.makeText(context, effect.message, Toast.LENGTH_LONG).show()
                cn.toside.music.nativeapp.ui.mvi.PlaybackEffect.RelaunchApp -> {
                    // 解锁后重建界面：新实例会重新读取本地配置，下载入口随之出现。
                    Toast.makeText(context, "下载功能已解锁，正在重新载入", Toast.LENGTH_SHORT).show()
                    runCatching {
                        context.startActivity(
                            android.content.Intent(context, cn.toside.music.nativeapp.MainActivity::class.java).apply {
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            }
                        )
                    }
                }
                else -> Unit
            }
        }
    }
    LaunchedEffect(openDownloadsOnLaunch) {
        if (openDownloadsOnLaunch) {
            playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.SetDownloadManagerOpen(true))
        }
    }
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Leaderboard) }

    // Intercept full-screen system back swipe to return to Home (Leaderboard) before app exit
    BackHandler(enabled = currentScreen != Screen.Leaderboard) {
        currentScreen = Screen.Leaderboard
    }

    val navigateToSettings: () -> Unit = { currentScreen = Screen.Settings }
    val navigateToLeaderboard: () -> Unit = { currentScreen = Screen.Leaderboard }
    val openDownloadManager: () -> Unit = {
        playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.SetDownloadManagerOpen(true))
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // 捕获到局部变量，避免嵌套 Box 作用域丢失 BoxWithConstraintsScope 接收者
        val availableWidth = maxWidth
        val availableHeight = maxHeight
        val layoutSpec = ResponsiveLayoutResolver.resolve(availableWidth.value, availableHeight.value)

        if (layoutSpec.navigation != NavigationStyle.BOTTOM_BAR) {
            // 平板 / 车机 / 电视：侧边导航 + 按屏宽限宽的内容区
            val railExpanded = layoutSpec.navigation == NavigationStyle.RAIL_EXPANDED
            val railWidth = if (railExpanded) WideNavigationRailExpandedWidth else WideNavigationRailWidth

            Row(modifier = Modifier.fillMaxSize()) {
                WideNavigationRail(
                    currentScreen = currentScreen,
                    onTabSelected = { currentScreen = it },
                    expanded = railExpanded
                )
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(0.5.dp)
                        .background(AuroraTheme.colors.borderGlass)
                )
                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val availableForContent = availableWidth - railWidth
                    // 0 表示不限制；否则取「规格上限」与「实际可用宽」的较小值，
                    // 保证窄屏不被强行截窄，超宽屏两侧自然留白。
                    val contentWidth = if (layoutSpec.contentMaxWidthDp <= 0f) {
                        availableForContent
                    } else {
                        minOf(layoutSpec.contentMaxWidthDp.dp, availableForContent)
                    }

                    Box(
                        modifier = Modifier
                            .width(contentWidth)
                            .fillMaxHeight()
                            .background(AuroraTheme.colors.bgBase)
                    ) {
                        ScreenHost(
                            currentScreen = currentScreen,
                            playbackViewModel = playbackViewModel,
                            onNavigateToSettings = navigateToSettings,
                            onNavigateToLeaderboard = navigateToLeaderboard,
                            onOpenDownloads = openDownloadManager
                        )

                        if (uiState.currentSong != null) {
                            MiniPlayerIsland(
                                uiState = uiState,
                                onIntent = playbackViewModel::onIntent,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 12.dp)
                                    .then(
                                        if (layoutSpec.miniPlayerMaxWidthDp > 0f) {
                                            Modifier.widthIn(max = layoutSpec.miniPlayerMaxWidthDp.dp)
                                        } else {
                                            Modifier
                                        }
                                    )
                            )
                        }
                    }
                }
            }
        } else {
            // 手机 / 横屏手机 / 平板：保持改造前的底部导航布局
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = AuroraTheme.colors.bgBase,
                // 状态栏内边距由各页面自己声明（statusBarsPadding），宽屏分支无 Scaffold 也依赖同一约定。
                // 若 Scaffold 再计入 systemBars，页面会被顶下去一个状态栏高度（实测设置页标题 top=276px = 120×2 + 12dp）。
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    BottomNavBar(
                        currentScreen = currentScreen,
                        onTabSelected = { currentScreen = it }
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .background(AuroraTheme.colors.bgBase)
                ) {
                    ScreenHost(
                        currentScreen = currentScreen,
                        playbackViewModel = playbackViewModel,
                        onNavigateToSettings = navigateToSettings,
                        onNavigateToLeaderboard = navigateToLeaderboard,
                        onOpenDownloads = openDownloadManager
                    )

                    // Floating Mini Player Island (Z: 300) anchored 8dp above bottom navigation bar
                    if (uiState.currentSong != null) {
                        MiniPlayerIsland(
                            uiState = uiState,
                            onIntent = playbackViewModel::onIntent,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 8.dp)
                        )
                    }
                }
            }
        }
    }

    // Full Screen Playlist Detail (Z: 380)
    if (uiState.openedPlaylist != null) {
        PlaylistDetailScreen(
            playlist = uiState.openedPlaylist!!,
            playbackViewModel = playbackViewModel
        )
    }

    // Modal Full Screen Vinyl & Lyric Player (Z: 400)
    if (uiState.isFullPlayerOpen && uiState.currentSong != null) {
        FullPlayerSheet(
            uiState = uiState,
            onIntent = playbackViewModel::onIntent
        )
    }

    // Spotify-Grade Play Queue BottomSheet (Z: 500)
    if (uiState.isQueueSheetOpen) {
        PlayQueueBottomSheet(
            uiState = uiState,
            onIntent = playbackViewModel::onIntent
        )
    }

    // Download manager (Z: 380)
    if (uiState.isDownloadManagerOpen) {
        DownloadManagerScreen(playbackViewModel = playbackViewModel)
    }

    // Song long-press actions (Z: 520)
    val actionTarget = uiState.songActionTarget
    if (actionTarget != null) {
        val liked = uiState.favoriteSongs.any { it.id == actionTarget.id && it.source == actionTarget.source }
        SongActionSheet(
            song = actionTarget,
            isLiked = liked,
            defaultQuality = playbackViewModel.settingsRepository.settings.value.preferredQuality,
            downloadsUnlocked = uiState.downloadsUnlocked,
            onDismiss = { playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.OpenSongActions(null)) },
            onDownload = { quality ->
                playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.OpenSongActions(null))
                playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.EnqueueDownload(listOf(actionTarget), quality))
            },
            onPlayNext = {
                playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.OpenSongActions(null))
                playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.InsertNext(actionTarget))
            },
            onToggleLike = {
                playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.ToggleFavoriteSong(actionTarget))
                playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.OpenSongActions(null))
            }
        )
    }
}

/**
 * 四个主标签页内容，两种屏幕形态共用，避免布局分支重复渲染逻辑。
 */
@Composable
private fun ScreenHost(
    currentScreen: Screen,
    playbackViewModel: PlaybackViewModel,
    onNavigateToSettings: () -> Unit,
    onNavigateToLeaderboard: () -> Unit,
    onOpenDownloads: () -> Unit
) {
    Crossfade(
        targetState = currentScreen,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "screenCrossfade"
    ) { screen ->
        when (screen) {
            Screen.Leaderboard -> LeaderboardScreen(
                playbackViewModel = playbackViewModel,
                onNavigateToSettings = onNavigateToSettings
            )
            Screen.Search -> UniversalSearchScreen(
                playbackViewModel = playbackViewModel,
                onNavigateToSettings = onNavigateToSettings
            )
            Screen.My -> MyLibraryScreen(
                playbackViewModel = playbackViewModel,
                onOpenDownloads = onOpenDownloads
            )
            Screen.Local -> LocalLibraryScreen(
                playbackViewModel = playbackViewModel
            )
            Screen.Settings -> SettingsScreen(
                playbackViewModel = playbackViewModel,
                onNavigateToLeaderboard = onNavigateToLeaderboard
            )
        }
    }
}
