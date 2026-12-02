package cn.toside.music.nativeapp.ui.navigation

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import cn.toside.music.nativeapp.ui.mvi.PlaybackViewModel
import cn.toside.music.nativeapp.ui.player.FullPlayerSheet
import cn.toside.music.nativeapp.ui.player.MiniPlayerIsland
import cn.toside.music.nativeapp.ui.player.PlayQueueBottomSheet
import cn.toside.music.nativeapp.ui.screens.download.DownloadManagerScreen
import cn.toside.music.nativeapp.ui.screens.download.SongActionSheet
import cn.toside.music.nativeapp.ui.screens.leaderboard.LeaderboardScreen
import cn.toside.music.nativeapp.ui.screens.my.MyLibraryScreen
import cn.toside.music.nativeapp.ui.screens.playlist.PlaylistDetailScreen
import cn.toside.music.nativeapp.ui.screens.search.UniversalSearchScreen
import cn.toside.music.nativeapp.ui.screens.settings.SettingsScreen
import cn.toside.music.nativeapp.ui.theme.AuroraTheme

/**
 * Root Navigation Scaffold mounting all 4 primary tabs,
 * floating mini player island, full-screen player modal and queue drawer.
 * Aligned with Spotify / Apple Music full-screen gesture and back-stack handling.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(
    playbackViewModel: PlaybackViewModel,
    modifier: Modifier = Modifier,
    openDownloadsOnLaunch: Boolean = false
) {
    val uiState by playbackViewModel.uiState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AuroraTheme.colors.bgBase,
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
            // Main Tab Viewport Crossfade with 120Hz smooth spring
            Crossfade(
                targetState = currentScreen,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                label = "screenCrossfade"
            ) { screen ->
                when (screen) {
                    Screen.Leaderboard -> LeaderboardScreen(
                        playbackViewModel = playbackViewModel,
                        onNavigateToSettings = { currentScreen = Screen.Settings }
                    )
                    Screen.Search -> UniversalSearchScreen(
                        playbackViewModel = playbackViewModel,
                        onNavigateToSettings = { currentScreen = Screen.Settings }
                    )
                    Screen.My -> MyLibraryScreen(
                        playbackViewModel = playbackViewModel,
                        onOpenDownloads = {
                            playbackViewModel.onIntent(cn.toside.music.nativeapp.ui.mvi.PlaybackIntent.SetDownloadManagerOpen(true))
                        }
                    )
                    Screen.Settings -> SettingsScreen(
                        playbackViewModel = playbackViewModel,
                        onNavigateToLeaderboard = { currentScreen = Screen.Leaderboard }
                    )
                }
            }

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

